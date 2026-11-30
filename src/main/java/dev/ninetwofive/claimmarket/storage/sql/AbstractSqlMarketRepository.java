package dev.ninetwofive.claimmarket.storage.sql;

import static dev.ninetwofive.claimmarket.storage.sql.MoneyColumns.fromColumn;
import static dev.ninetwofive.claimmarket.storage.sql.MoneyColumns.toColumn;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.ninetwofive.claimmarket.model.BinEntry;
import dev.ninetwofive.claimmarket.model.BinSource;
import dev.ninetwofive.claimmarket.model.BuyOrder;
import dev.ninetwofive.claimmarket.model.BuyOrderStatus;
import dev.ninetwofive.claimmarket.model.ItemSnapshot;
import dev.ninetwofive.claimmarket.model.Listing;
import dev.ninetwofive.claimmarket.model.ListingStatus;
import dev.ninetwofive.claimmarket.model.MarketNotice;
import dev.ninetwofive.claimmarket.model.NoticeType;
import dev.ninetwofive.claimmarket.model.PendingPayout;
import dev.ninetwofive.claimmarket.model.TransactionRecord;
import dev.ninetwofive.claimmarket.model.TransactionType;
import dev.ninetwofive.claimmarket.storage.ListingQuery;
import dev.ninetwofive.claimmarket.storage.MarketRepository;
import dev.ninetwofive.claimmarket.storage.OrderQuery;
import dev.ninetwofive.claimmarket.storage.Page;
import dev.ninetwofive.claimmarket.storage.Results;
import dev.ninetwofive.claimmarket.storage.StorageException;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * JDBC implementation of {@link MarketRepository} shared by the SQLite and MySQL/MariaDB repositories.
 *
 * <p>Work runs on a pool of database threads sized to the connection pool (one for SQLite). Each market
 * operation is one transaction that locks the row it changes ({@code SELECT ... FOR UPDATE} on MySQL; SQLite
 * serialises writers), re-checks it with the model's rules, writes the change with a version check, and
 * writes every row the change implies before committing.</p>
 *
 * <p>Listing and order limits are counted and enforced in the same transaction as the insert, and creations
 * for one player are serialised in-process, so fast double-clicks cannot slip a player past their limit.</p>
 */
public abstract class AbstractSqlMarketRepository implements MarketRepository {

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 30L;
    private static final int PLAYER_LOCK_STRIPES = 64;

    private static final String LISTING_COLUMNS = "id, seller_id, seller_name, material, amount, item_name, "
            + "item_data, price, sales_tax, category, listed_at, expires_at, status, buyer_id, closed_at, version";
    private static final String ORDER_COLUMNS = "id, buyer_id, buyer_name, material, quantity, delivered, "
            + "unit_price, escrow, created_at, expires_at, status, closed_at, version";
    private static final String BIN_COLUMNS = "id, owner_id, source, material, amount, item_name, item_data, "
            + "reference_id, created_at";
    private static final String TX_COLUMNS = "id, type, reference_id, payer_id, payee_id, material, amount, "
            + "gross, tax, net, created_at";
    private static final String PAYOUT_COLUMNS = "id, player_id, amount, reason, reference_id, created_at";
    private static final String NOTICE_COLUMNS = "id, player_id, type, reference_id, material, amount, item_name, "
            + "money, other_name, created_at";

    protected final Logger logger;
    protected final SqlDialect dialect;
    protected final TableNames tables;
    private final HikariDataSource dataSource;
    private final ExecutorService executor;
    private final SchemaMigrator migrator;
    private final ReentrantLock[] playerLocks = new ReentrantLock[PLAYER_LOCK_STRIPES];
    private volatile boolean closed;

    /**
     * Opens the connection pool. This connects immediately, so a wrong host or password fails here.
     *
     * @param config  the Hikari configuration, with URL and credentials set
     * @param threads database worker threads; match the pool size
     * @param dialect the SQL dialect
     * @param tables  the table names
     * @param logger  the plugin logger
     * @throws StorageException if the pool cannot connect
     */
    protected AbstractSqlMarketRepository(@NotNull HikariConfig config, int threads, @NotNull SqlDialect dialect,
                                          @NotNull TableNames tables, @NotNull Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.tables = Objects.requireNonNull(tables, "tables");
        this.migrator = new SchemaMigrator(dialect, tables, Migrations.ALL, logger);
        for (int i = 0; i < playerLocks.length; i++) {
            playerLocks[i] = new ReentrantLock();
        }
        try {
            this.dataSource = new HikariDataSource(config);
        } catch (RuntimeException e) {
            throw new StorageException("Could not connect to the database: " + rootMessage(e), e);
        }
        this.executor = Executors.newFixedThreadPool(Math.max(1, threads), namedThreads("ClaimMarket-DB"));
    }

    // ================================================================== lifecycle

    @Override
    public @NotNull CompletableFuture<Void> initialize() {
        return submit(connection -> {
            int version = migrator.migrate(connection);
            logger.info("Database schema is at version " + version + " (" + describe() + ").");
            return null;
        });
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                logger.severe("Database work was still running " + SHUTDOWN_TIMEOUT_SECONDS
                        + "s after shutdown began; it was interrupted and rolled back.");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        } finally {
            dataSource.close();
        }
    }

    // ================================================================== listings

    @Override
    public @NotNull CompletableFuture<Results.Create> createListing(@NotNull Listing listing, int maxActive,
                                                                    int maxBinItems, @Nullable TransactionRecord fee) {
        Objects.requireNonNull(listing, "listing");
        return submitLocked(listing.sellerId(), connection -> {
            if (count(connection, "SELECT COUNT(*) FROM " + tables.listings() + " WHERE seller_id = ? AND status = ?",
                    listing.sellerId().toString(), ListingStatus.ACTIVE.name()) >= maxActive) {
                return Results.Create.LIMIT_REACHED;
            }
            if (count(connection, "SELECT COUNT(*) FROM " + tables.bin() + " WHERE owner_id = ?",
                    listing.sellerId().toString()) >= maxBinItems) {
                return Results.Create.BIN_FULL;
            }
            insertListing(connection, listing);
            if (fee != null) {
                insertTransaction(connection, fee);
            }
            return Results.Create.CREATED;
        });
    }

    @Override
    public @NotNull CompletableFuture<Optional<Listing>> findListing(@NotNull UUID id) {
        Objects.requireNonNull(id, "id");
        return submit(connection -> selectListing(connection, id, false));
    }

    @Override
    public @NotNull CompletableFuture<Page<Listing>> listings(@NotNull ListingQuery query, @NotNull Instant now) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(now, "now");
        return submit(connection -> {
            StringBuilder where = new StringBuilder(" WHERE status = ? AND expires_at > ?");
            List<Object> args = new ArrayList<>(List.of(ListingStatus.ACTIVE.name(), now.toEpochMilli()));
            if (query.category() != null) {
                where.append(" AND category = ?");
                args.add(query.category());
            }
            if (query.seller() != null) {
                where.append(" AND seller_id = ?");
                args.add(query.seller().toString());
            }
            if (query.search() != null) {
                String text = query.search().toLowerCase(Locale.ROOT);
                where.append(" AND (LOWER(item_name) LIKE ? ESCAPE '!' OR LOWER(material) LIKE ? ESCAPE '!')");
                args.add("%" + escapeLike(text) + "%");
                args.add("%" + escapeLike(text.replace(' ', '_')) + "%");
            }
            String order = switch (query.sort()) {
                case NEWEST -> " ORDER BY listed_at DESC, id";
                case OLDEST -> " ORDER BY listed_at ASC, id";
                case PRICE_LOW -> " ORDER BY price ASC, listed_at DESC, id";
                case PRICE_HIGH -> " ORDER BY price DESC, listed_at DESC, id";
                case ENDING_SOON -> " ORDER BY expires_at ASC, id";
            };
            int total = count(connection, "SELECT COUNT(*) FROM " + tables.listings() + where, args.toArray());
            List<Listing> items = new ArrayList<>();
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(query.limit());
            pageArgs.add(query.offset());
            try (PreparedStatement statement = prepare(connection, "SELECT " + LISTING_COLUMNS + " FROM "
                    + tables.listings() + where + order + " LIMIT ? OFFSET ?", pageArgs.toArray());
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(readListing(rows));
                }
            }
            return new Page<>(items, Math.max(total, items.size()));
        });
    }

    @Override
    public @NotNull CompletableFuture<Integer> countActiveListings(@NotNull UUID sellerId) {
        Objects.requireNonNull(sellerId, "sellerId");
        return submit(connection -> count(connection, "SELECT COUNT(*) FROM " + tables.listings()
                + " WHERE seller_id = ? AND status = ?", sellerId.toString(), ListingStatus.ACTIVE.name()));
    }

    @Override
    public @NotNull CompletableFuture<Optional<Results.Purchase>> purchase(@NotNull UUID listingId,
                                                                          @NotNull UUID buyerId,
                                                                          @NotNull String buyerName,
                                                                          long expectedVersion,
                                                                          @NotNull BigDecimal tax,
                                                                          @NotNull Instant now) {
        Objects.requireNonNull(listingId, "listingId");
        Objects.requireNonNull(buyerId, "buyerId");
        Objects.requireNonNull(buyerName, "buyerName");
        Objects.requireNonNull(tax, "tax");
        Objects.requireNonNull(now, "now");
        return submit(connection -> {
            Optional<Listing> found = selectListing(connection, listingId, true);
            if (found.isEmpty()) {
                return Optional.empty();
            }
            Listing listing = found.get();
            if (listing.version() != expectedVersion || !listing.isPurchasable(now)
                    || listing.sellerId().equals(buyerId)) {
                return Optional.empty();
            }
            if (tax.signum() < 0 || tax.compareTo(listing.price()) > 0) {
                throw new StorageException("Tax " + tax + " is outside 0-" + listing.price());
            }
            Listing sold = listing.sold(buyerId, now);
            if (!updateListingState(connection, sold, listing.version())) {
                return Optional.empty();
            }
            TransactionRecord record = TransactionRecord.sale(listing, buyerId, tax, now);
            insertTransaction(connection, record);
            PendingPayout payout = null;
            if (record.net().signum() > 0) {
                payout = PendingPayout.create(listing.sellerId(), record.net(), "sale of listing " + listing.id(),
                        listing.id(), now);
                insertPayout(connection, payout);
            }
            insertNotice(connection, MarketNotice.create(listing.sellerId(), NoticeType.LISTING_SOLD, listing.id(),
                    listing.item().material(), listing.item().amount(), listing.item().plainName(), record.net(),
                    buyerName, now));
            BinEntry delivery = BinEntry.create(buyerId, BinSource.PURCHASE, listing.item(), listing.id(), now);
            insertBinEntry(connection, delivery);
            return Optional.of(new Results.Purchase(sold, payout, delivery.id()));
        });
    }

    @Override
    public @NotNull CompletableFuture<Optional<Listing>> cancelListing(@NotNull UUID listingId, @NotNull UUID sellerId,
                                                                       @NotNull Instant now) {
        Objects.requireNonNull(listingId, "listingId");
        Objects.requireNonNull(sellerId, "sellerId");
        Objects.requireNonNull(now, "now");
        return submit(connection -> {
            Optional<Listing> found = selectListing(connection, listingId, true);
            if (found.isEmpty() || !found.get().sellerId().equals(sellerId)
                    || found.get().status() != ListingStatus.ACTIVE) {
                return Optional.empty();
            }
            Listing listing = found.get();
            Listing cancelled = listing.cancelled(now);
            if (!updateListingState(connection, cancelled, listing.version())) {
                return Optional.empty();
            }
            insertBinEntry(connection, BinEntry.create(sellerId, BinSource.CANCELLED_LISTING, listing.item(),
                    listing.id(), now));
            return Optional.of(cancelled);
        });
    }

    @Override
    public @NotNull CompletableFuture<Optional<Listing>> removeListing(@NotNull UUID listingId, @NotNull Instant now) {
        Objects.requireNonNull(listingId, "listingId");
        Objects.requireNonNull(now, "now");
        return submit(connection -> closeListing(connection, listingId, ListingStatus.REMOVED, now));
    }

    @Override
    public @NotNull CompletableFuture<List<Listing>> expireListings(@NotNull Instant now, int limit) {
        Objects.requireNonNull(now, "now");
        return submit(connection -> {
            List<UUID> due = dueIds(connection, tables.listings(), now, limit);
            List<Listing> expired = new ArrayList<>(due.size());
            for (UUID id : due) {
                // Each in its own transaction, so one bad row cannot hold back the rest.
                inNestedTransaction(connection, () -> closeListing(connection, id, ListingStatus.EXPIRED, now))
                        .ifPresent(expired::add);
            }
            return expired;
        });
    }

    // ================================================================== buy orders

    @Override
    public @NotNull CompletableFuture<Results.Create> createOrder(@NotNull BuyOrder order, int maxActive,
                                                                  @NotNull TransactionRecord escrowRecord,
                                                                  @Nullable TransactionRecord fee) {
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(escrowRecord, "escrowRecord");
        return submitLocked(order.buyerId(), connection -> {
            if (count(connection, "SELECT COUNT(*) FROM " + tables.orders() + " WHERE buyer_id = ? AND status = ?",
                    order.buyerId().toString(), BuyOrderStatus.ACTIVE.name()) >= maxActive) {
                return Results.Create.LIMIT_REACHED;
            }
            insertOrder(connection, order);
            insertTransaction(connection, escrowRecord);
            if (fee != null) {
                insertTransaction(connection, fee);
            }
            return Results.Create.CREATED;
        });
    }

    @Override
    public @NotNull CompletableFuture<Optional<BuyOrder>> findOrder(@NotNull UUID id) {
        Objects.requireNonNull(id, "id");
        return submit(connection -> selectOrder(connection, id, false));
    }

    @Override
    public @NotNull CompletableFuture<Page<BuyOrder>> orders(@NotNull OrderQuery query, @NotNull Instant now) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(now, "now");
        return submit(connection -> {
            StringBuilder where = new StringBuilder(" WHERE status = ? AND expires_at > ?");
            List<Object> args = new ArrayList<>(List.of(BuyOrderStatus.ACTIVE.name(), now.toEpochMilli()));
            if (query.material() != null) {
                where.append(" AND material = ?");
                args.add(query.material().name());
            }
            if (query.buyer() != null) {
                where.append(" AND buyer_id = ?");
                args.add(query.buyer().toString());
            }
            String order = switch (query.sort()) {
                case NEWEST -> " ORDER BY created_at DESC, id";
                case UNIT_PRICE_HIGH -> " ORDER BY unit_price DESC, created_at ASC, id";
                case ENDING_SOON -> " ORDER BY expires_at ASC, id";
            };
            int total = count(connection, "SELECT COUNT(*) FROM " + tables.orders() + where, args.toArray());
            List<BuyOrder> items = new ArrayList<>();
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(query.limit());
            pageArgs.add(query.offset());
            try (PreparedStatement statement = prepare(connection, "SELECT " + ORDER_COLUMNS + " FROM "
                    + tables.orders() + where + order + " LIMIT ? OFFSET ?", pageArgs.toArray());
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(readOrder(rows));
                }
            }
            return new Page<>(items, Math.max(total, items.size()));
        });
    }

    @Override
    public @NotNull CompletableFuture<Integer> countActiveOrders(@NotNull UUID buyerId) {
        Objects.requireNonNull(buyerId, "buyerId");
        return submit(connection -> count(connection, "SELECT COUNT(*) FROM " + tables.orders()
                + " WHERE buyer_id = ? AND status = ?", buyerId.toString(), BuyOrderStatus.ACTIVE.name()));
    }

    @Override
    public @NotNull CompletableFuture<Optional<Results.Delivery>> deliver(@NotNull UUID orderId,
                                                                          @NotNull UUID sellerId,
                                                                          @NotNull String sellerName,
                                                                          @NotNull List<ItemSnapshot> items,
                                                                          @NotNull BigDecimal tax,
                                                                          @NotNull Instant now) {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(sellerId, "sellerId");
        Objects.requireNonNull(sellerName, "sellerName");
        Objects.requireNonNull(tax, "tax");
        Objects.requireNonNull(now, "now");
        List<ItemSnapshot> delivered = List.copyOf(items);
        if (delivered.isEmpty()) {
            throw new IllegalArgumentException("A delivery needs at least one item");
        }
        long unitSum = 0;
        for (ItemSnapshot item : delivered) {
            unitSum += item.amount();
        }
        if (unitSum > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Too many items in one delivery");
        }
        int units = (int) unitSum;
        return submit(connection -> {
            Optional<BuyOrder> found = selectOrder(connection, orderId, true);
            if (found.isEmpty()) {
                return Optional.empty();
            }
            BuyOrder order = found.get();
            boolean matches = delivered.stream().allMatch(item -> item.material() == order.material());
            if (!matches || !order.acceptsDeliveries(now) || order.buyerId().equals(sellerId)
                    || units > order.remaining()) {
                return Optional.empty();
            }
            BigDecimal gross = order.payoutFor(units);
            if (tax.signum() < 0 || tax.compareTo(gross) > 0) {
                throw new StorageException("Tax " + tax + " is outside 0-" + gross);
            }
            BuyOrder after = order.deliver(units, now);
            if (!updateOrderState(connection, after, order.version())) {
                return Optional.empty();
            }
            TransactionRecord record = TransactionRecord.delivery(order, sellerId, units, tax, now);
            insertTransaction(connection, record);
            PendingPayout payout = null;
            if (record.net().signum() > 0) {
                payout = PendingPayout.create(sellerId, record.net(), "delivery to order " + order.id(), order.id(),
                        now);
                insertPayout(connection, payout);
            }
            for (ItemSnapshot item : delivered) {
                insertBinEntry(connection, BinEntry.create(order.buyerId(), BinSource.ORDER_DELIVERY, item,
                        order.id(), now));
            }
            NoticeType type = after.status() == BuyOrderStatus.COMPLETED
                    ? NoticeType.ORDER_COMPLETED : NoticeType.ORDER_DELIVERED;
            insertNotice(connection, MarketNotice.create(order.buyerId(), type, order.id(), order.material(), units,
                    delivered.getFirst().plainName(), gross, sellerName, now));
            return Optional.of(new Results.Delivery(after, payout));
        });
    }

    @Override
    public @NotNull CompletableFuture<Optional<Results.OrderClosure>> closeOrder(@NotNull UUID orderId,
                                                                                @NotNull BuyOrderStatus reason,
                                                                                @Nullable UUID requiredBuyer,
                                                                                @NotNull Instant now) {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(now, "now");
        if (reason == BuyOrderStatus.ACTIVE || reason == BuyOrderStatus.COMPLETED) {
            throw new IllegalArgumentException("Orders are closed as EXPIRED, CANCELLED or REMOVED, not " + reason);
        }
        return submit(connection -> closeOrderNow(connection, orderId, reason, requiredBuyer, now));
    }

    @Override
    public @NotNull CompletableFuture<List<Results.OrderClosure>> expireOrders(@NotNull Instant now, int limit) {
        Objects.requireNonNull(now, "now");
        return submit(connection -> {
            List<UUID> due = dueIds(connection, tables.orders(), now, limit);
            List<Results.OrderClosure> closed = new ArrayList<>(due.size());
            for (UUID id : due) {
                inNestedTransaction(connection,
                        () -> closeOrderNow(connection, id, BuyOrderStatus.EXPIRED, null, now)).ifPresent(closed::add);
            }
            return closed;
        });
    }

    // ================================================================== collection bin

    @Override
    public @NotNull CompletableFuture<Void> addBinEntries(@NotNull List<BinEntry> entries) {
        List<BinEntry> copy = List.copyOf(entries);
        return submit(connection -> {
            for (BinEntry entry : copy) {
                insertBinEntry(connection, entry);
            }
            return null;
        });
    }

    @Override
    public @NotNull CompletableFuture<Page<BinEntry>> binEntries(@NotNull UUID ownerId, int offset, int limit) {
        Objects.requireNonNull(ownerId, "ownerId");
        if (offset < 0 || limit < 1 || limit > ListingQuery.MAX_LIMIT) {
            throw new IllegalArgumentException("Invalid page: offset " + offset + ", limit " + limit);
        }
        return submit(connection -> {
            int total = count(connection, "SELECT COUNT(*) FROM " + tables.bin() + " WHERE owner_id = ?",
                    ownerId.toString());
            List<BinEntry> items = new ArrayList<>();
            try (PreparedStatement statement = prepare(connection, "SELECT " + BIN_COLUMNS + " FROM " + tables.bin()
                    + " WHERE owner_id = ? ORDER BY created_at ASC, id LIMIT ? OFFSET ?",
                    ownerId.toString(), limit, offset);
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    items.add(readBinEntry(rows));
                }
            }
            return new Page<>(items, Math.max(total, items.size()));
        });
    }

    @Override
    public @NotNull CompletableFuture<Optional<BinEntry>> takeBinEntry(@NotNull UUID entryId, @NotNull UUID ownerId) {
        Objects.requireNonNull(entryId, "entryId");
        Objects.requireNonNull(ownerId, "ownerId");
        return submit(connection -> {
            BinEntry entry;
            try (PreparedStatement statement = prepare(connection, "SELECT " + BIN_COLUMNS + " FROM " + tables.bin()
                    + " WHERE id = ? AND owner_id = ?" + dialect.forUpdate(), entryId.toString(), ownerId.toString());
                 ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                entry = readBinEntry(rows);
            }
            int deleted = update(connection, "DELETE FROM " + tables.bin() + " WHERE id = ? AND owner_id = ?",
                    entryId.toString(), ownerId.toString());
            return deleted == 1 ? Optional.of(entry) : Optional.empty();
        });
    }

    @Override
    public @NotNull CompletableFuture<Integer> purgeBin(@NotNull Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff");
        return submit(connection -> update(connection, "DELETE FROM " + tables.bin() + " WHERE created_at < ?",
                cutoff.toEpochMilli()));
    }

    // ================================================================== payouts

    @Override
    public @NotNull CompletableFuture<List<PendingPayout>> pendingPayouts(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return submit(connection -> {
            List<PendingPayout> payouts = new ArrayList<>();
            try (PreparedStatement statement = prepare(connection, "SELECT " + PAYOUT_COLUMNS + " FROM "
                    + tables.payouts() + " ORDER BY created_at ASC, id LIMIT ?", limit);
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    payouts.add(new PendingPayout(uuid(rows, "id"), uuid(rows, "player_id"),
                            fromColumn(rows.getLong("amount")), rows.getString("reason"), uuid(rows, "reference_id"),
                            Instant.ofEpochMilli(rows.getLong("created_at"))));
                }
            }
            return payouts;
        });
    }

    @Override
    public @NotNull CompletableFuture<Boolean> claimPayout(@NotNull UUID payoutId) {
        Objects.requireNonNull(payoutId, "payoutId");
        return submit(connection -> update(connection, "DELETE FROM " + tables.payouts() + " WHERE id = ?",
                payoutId.toString()) == 1);
    }

    @Override
    public @NotNull CompletableFuture<Void> restorePayout(@NotNull PendingPayout payout) {
        Objects.requireNonNull(payout, "payout");
        return submit(connection -> {
            insertPayout(connection, payout);
            return null;
        });
    }

    // ================================================================== notices and history

    @Override
    public @NotNull CompletableFuture<List<MarketNotice>> takeNotices(@NotNull UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        return submit(connection -> {
            List<MarketNotice> notices = new ArrayList<>();
            try (PreparedStatement statement = prepare(connection, "SELECT " + NOTICE_COLUMNS + " FROM "
                    + tables.notices() + " WHERE player_id = ? ORDER BY created_at ASC, id" + dialect.forUpdate(),
                    playerId.toString());
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    notices.add(readNotice(rows));
                }
            }
            // Delete exactly the rows read, so a notice written meanwhile is kept for next time.
            try (PreparedStatement delete = connection.prepareStatement("DELETE FROM " + tables.notices()
                    + " WHERE id = ?")) {
                for (MarketNotice notice : notices) {
                    delete.setString(1, notice.id().toString());
                    delete.addBatch();
                }
                if (!notices.isEmpty()) {
                    delete.executeBatch();
                }
            }
            return notices;
        });
    }

    @Override
    public @NotNull CompletableFuture<List<TransactionRecord>> history(@NotNull UUID playerId, int limit) {
        Objects.requireNonNull(playerId, "playerId");
        if (limit < 1 || limit > ListingQuery.MAX_LIMIT) {
            throw new IllegalArgumentException("Invalid limit " + limit);
        }
        return submit(connection -> {
            List<TransactionRecord> records = new ArrayList<>();
            try (PreparedStatement statement = prepare(connection, "SELECT " + TX_COLUMNS + " FROM "
                    + tables.transactions() + " WHERE payer_id = ? OR payee_id = ? ORDER BY created_at DESC, id LIMIT ?",
                    playerId.toString(), playerId.toString(), limit);
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    records.add(readTransaction(rows));
                }
            }
            return records;
        });
    }

    // ================================================================== shared operations

    private @NotNull Optional<Listing> closeListing(@NotNull Connection connection, @NotNull UUID listingId,
                                                    @NotNull ListingStatus reason, @NotNull Instant now)
            throws SQLException {
        Optional<Listing> found = selectListing(connection, listingId, true);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Listing listing = found.get();
        boolean allowed = reason == ListingStatus.EXPIRED ? listing.isDueToExpire(now)
                : listing.status() == ListingStatus.ACTIVE;
        if (!allowed) {
            return Optional.empty();
        }
        Listing closedListing = reason == ListingStatus.EXPIRED ? listing.expired(now) : listing.removed(now);
        if (!updateListingState(connection, closedListing, listing.version())) {
            return Optional.empty();
        }
        BinSource source = reason == ListingStatus.EXPIRED ? BinSource.EXPIRED_LISTING : BinSource.REMOVED_LISTING;
        NoticeType notice = reason == ListingStatus.EXPIRED ? NoticeType.LISTING_EXPIRED : NoticeType.LISTING_REMOVED;
        insertBinEntry(connection, BinEntry.create(listing.sellerId(), source, listing.item(), listing.id(), now));
        insertNotice(connection, MarketNotice.create(listing.sellerId(), notice, listing.id(),
                listing.item().material(), listing.item().amount(), listing.item().plainName(), BigDecimal.ZERO,
                null, now));
        return Optional.of(closedListing);
    }

    private @NotNull Optional<Results.OrderClosure> closeOrderNow(@NotNull Connection connection, @NotNull UUID orderId,
                                                                  @NotNull BuyOrderStatus reason,
                                                                  @Nullable UUID requiredBuyer, @NotNull Instant now)
            throws SQLException {
        Optional<BuyOrder> found = selectOrder(connection, orderId, true);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        BuyOrder order = found.get();
        if (order.status() != BuyOrderStatus.ACTIVE
                || (requiredBuyer != null && !order.buyerId().equals(requiredBuyer))
                || (reason == BuyOrderStatus.EXPIRED && !order.isDueToExpire(now))) {
            return Optional.empty();
        }
        BigDecimal refund = order.escrow();
        BuyOrder closedOrder = order.close(reason, now);
        if (!updateOrderState(connection, closedOrder, order.version())) {
            return Optional.empty();
        }
        PendingPayout payout = null;
        if (refund.signum() > 0) {
            insertTransaction(connection, TransactionRecord.refund(order, now));
            payout = PendingPayout.create(order.buyerId(), refund, "refund of order " + order.id(), order.id(), now);
            insertPayout(connection, payout);
        }
        if (reason != BuyOrderStatus.CANCELLED) {
            NoticeType type = reason == BuyOrderStatus.EXPIRED ? NoticeType.ORDER_EXPIRED : NoticeType.ORDER_REMOVED;
            insertNotice(connection, MarketNotice.create(order.buyerId(), type, order.id(), order.material(),
                    order.delivered(), order.material().name(), refund, null, now));
        }
        return Optional.of(new Results.OrderClosure(closedOrder, refund, payout));
    }

    private @NotNull List<UUID> dueIds(@NotNull Connection connection, @NotNull String table, @NotNull Instant now,
                                       int limit) throws SQLException {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        List<UUID> ids = new ArrayList<>();
        try (PreparedStatement statement = prepare(connection, "SELECT id FROM " + table
                + " WHERE status = 'ACTIVE' AND expires_at <= ? ORDER BY expires_at ASC LIMIT ?",
                now.toEpochMilli(), limit);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                ids.add(uuid(rows, "id"));
            }
        }
        connection.commit();
        return ids;
    }

    // ================================================================== row mapping

    private @NotNull Optional<Listing> selectListing(@NotNull Connection connection, @NotNull UUID id, boolean lock)
            throws SQLException {
        try (PreparedStatement statement = prepare(connection, "SELECT " + LISTING_COLUMNS + " FROM "
                + tables.listings() + " WHERE id = ?" + (lock ? dialect.forUpdate() : ""), id.toString());
             ResultSet rows = statement.executeQuery()) {
            return rows.next() ? Optional.of(readListing(rows)) : Optional.empty();
        }
    }

    private @NotNull Optional<BuyOrder> selectOrder(@NotNull Connection connection, @NotNull UUID id, boolean lock)
            throws SQLException {
        try (PreparedStatement statement = prepare(connection, "SELECT " + ORDER_COLUMNS + " FROM "
                + tables.orders() + " WHERE id = ?" + (lock ? dialect.forUpdate() : ""), id.toString());
             ResultSet rows = statement.executeQuery()) {
            return rows.next() ? Optional.of(readOrder(rows)) : Optional.empty();
        }
    }

    private void insertListing(@NotNull Connection connection, @NotNull Listing l) throws SQLException {
        update(connection, "INSERT INTO " + tables.listings() + " (" + LISTING_COLUMNS
                        + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                l.id().toString(), l.sellerId().toString(), cut(l.sellerName(), Migrations.PLAYER_NAME_LENGTH),
                l.item().material().name(), l.item().amount(), cut(l.item().plainName(), Migrations.ITEM_NAME_LENGTH),
                l.item().data(), toColumn(l.price()), toColumn(l.salesTaxPercent()), l.category(),
                l.listedAt().toEpochMilli(), l.expiresAt().toEpochMilli(), l.status().name(),
                l.buyerId() == null ? null : l.buyerId().toString(),
                l.closedAt() == null ? null : l.closedAt().toEpochMilli(), l.version());
    }

    private boolean updateListingState(@NotNull Connection connection, @NotNull Listing after, long expectedVersion)
            throws SQLException {
        return update(connection, "UPDATE " + tables.listings()
                        + " SET status = ?, buyer_id = ?, closed_at = ?, version = ? WHERE id = ? AND version = ?",
                after.status().name(), after.buyerId() == null ? null : after.buyerId().toString(),
                after.closedAt() == null ? null : after.closedAt().toEpochMilli(), after.version(),
                after.id().toString(), expectedVersion) == 1;
    }

    private @NotNull Listing readListing(@NotNull ResultSet rows) throws SQLException {
        ItemSnapshot item = new ItemSnapshot(material(rows.getString("material")), rows.getInt("amount"),
                rows.getString("item_name"), rows.getBytes("item_data"));
        String buyer = rows.getString("buyer_id");
        long closedAt = rows.getLong("closed_at");
        boolean hasClosedAt = !rows.wasNull();
        return new Listing(uuid(rows, "id"), uuid(rows, "seller_id"), rows.getString("seller_name"), item,
                fromColumn(rows.getLong("price")), fromColumn(rows.getLong("sales_tax")), rows.getString("category"),
                Instant.ofEpochMilli(rows.getLong("listed_at")), Instant.ofEpochMilli(rows.getLong("expires_at")),
                ListingStatus.valueOf(rows.getString("status")), buyer == null ? null : UUID.fromString(buyer),
                hasClosedAt ? Instant.ofEpochMilli(closedAt) : null, rows.getLong("version"));
    }

    private void insertOrder(@NotNull Connection connection, @NotNull BuyOrder o) throws SQLException {
        update(connection, "INSERT INTO " + tables.orders() + " (" + ORDER_COLUMNS
                        + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                o.id().toString(), o.buyerId().toString(), cut(o.buyerName(), Migrations.PLAYER_NAME_LENGTH),
                o.material().name(), o.quantity(), o.delivered(), toColumn(o.unitPrice()), toColumn(o.escrow()),
                o.createdAt().toEpochMilli(), o.expiresAt().toEpochMilli(), o.status().name(),
                o.closedAt() == null ? null : o.closedAt().toEpochMilli(), o.version());
    }

    private boolean updateOrderState(@NotNull Connection connection, @NotNull BuyOrder after, long expectedVersion)
            throws SQLException {
        return update(connection, "UPDATE " + tables.orders() + " SET delivered = ?, escrow = ?, status = ?, "
                        + "closed_at = ?, version = ? WHERE id = ? AND version = ?",
                after.delivered(), toColumn(after.escrow()), after.status().name(),
                after.closedAt() == null ? null : after.closedAt().toEpochMilli(), after.version(),
                after.id().toString(), expectedVersion) == 1;
    }

    private @NotNull BuyOrder readOrder(@NotNull ResultSet rows) throws SQLException {
        long closedAt = rows.getLong("closed_at");
        boolean hasClosedAt = !rows.wasNull();
        return new BuyOrder(uuid(rows, "id"), uuid(rows, "buyer_id"), rows.getString("buyer_name"),
                material(rows.getString("material")), rows.getInt("quantity"), rows.getInt("delivered"),
                fromColumn(rows.getLong("unit_price")), fromColumn(rows.getLong("escrow")),
                Instant.ofEpochMilli(rows.getLong("created_at")), Instant.ofEpochMilli(rows.getLong("expires_at")),
                BuyOrderStatus.valueOf(rows.getString("status")), hasClosedAt ? Instant.ofEpochMilli(closedAt) : null,
                rows.getLong("version"));
    }

    private void insertBinEntry(@NotNull Connection connection, @NotNull BinEntry e) throws SQLException {
        update(connection, "INSERT INTO " + tables.bin() + " (" + BIN_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                e.id().toString(), e.ownerId().toString(), e.source().name(), e.item().material().name(),
                e.item().amount(), cut(e.item().plainName(), Migrations.ITEM_NAME_LENGTH), e.item().data(),
                e.referenceId() == null ? null : e.referenceId().toString(), e.createdAt().toEpochMilli());
    }

    private @NotNull BinEntry readBinEntry(@NotNull ResultSet rows) throws SQLException {
        ItemSnapshot item = new ItemSnapshot(material(rows.getString("material")), rows.getInt("amount"),
                rows.getString("item_name"), rows.getBytes("item_data"));
        String reference = rows.getString("reference_id");
        return new BinEntry(uuid(rows, "id"), uuid(rows, "owner_id"), BinSource.valueOf(rows.getString("source")),
                item, reference == null ? null : UUID.fromString(reference),
                Instant.ofEpochMilli(rows.getLong("created_at")));
    }

    private void insertTransaction(@NotNull Connection connection, @NotNull TransactionRecord t) throws SQLException {
        update(connection, "INSERT INTO " + tables.transactions() + " (" + TX_COLUMNS
                        + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                t.id().toString(), t.type().name(), t.referenceId().toString(),
                t.payerId() == null ? null : t.payerId().toString(),
                t.payeeId() == null ? null : t.payeeId().toString(), t.material().name(), t.amount(),
                toColumn(t.gross()), toColumn(t.tax()), toColumn(t.net()), t.createdAt().toEpochMilli());
    }

    private @NotNull TransactionRecord readTransaction(@NotNull ResultSet rows) throws SQLException {
        String payer = rows.getString("payer_id");
        String payee = rows.getString("payee_id");
        return new TransactionRecord(uuid(rows, "id"), TransactionType.valueOf(rows.getString("type")),
                uuid(rows, "reference_id"), payer == null ? null : UUID.fromString(payer),
                payee == null ? null : UUID.fromString(payee), material(rows.getString("material")),
                rows.getInt("amount"), fromColumn(rows.getLong("gross")), fromColumn(rows.getLong("tax")),
                fromColumn(rows.getLong("net")), Instant.ofEpochMilli(rows.getLong("created_at")));
    }

    private void insertPayout(@NotNull Connection connection, @NotNull PendingPayout p) throws SQLException {
        update(connection, "INSERT INTO " + tables.payouts() + " (" + PAYOUT_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?)",
                p.id().toString(), p.playerId().toString(), toColumn(p.amount()),
                cut(p.reason(), Migrations.REASON_LENGTH), p.referenceId().toString(), p.createdAt().toEpochMilli());
    }

    private void insertNotice(@NotNull Connection connection, @NotNull MarketNotice n) throws SQLException {
        update(connection, "INSERT INTO " + tables.notices() + " (" + NOTICE_COLUMNS
                        + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                n.id().toString(), n.playerId().toString(), n.type().name(), n.referenceId().toString(),
                n.material().name(), n.amount(), cut(n.itemName(), Migrations.ITEM_NAME_LENGTH), toColumn(n.money()),
                n.otherName() == null ? null : cut(n.otherName(), Migrations.PLAYER_NAME_LENGTH),
                n.createdAt().toEpochMilli());
    }

    private @NotNull MarketNotice readNotice(@NotNull ResultSet rows) throws SQLException {
        return new MarketNotice(uuid(rows, "id"), uuid(rows, "player_id"), NoticeType.valueOf(rows.getString("type")),
                uuid(rows, "reference_id"), material(rows.getString("material")), rows.getInt("amount"),
                rows.getString("item_name"), fromColumn(rows.getLong("money")), rows.getString("other_name"),
                Instant.ofEpochMilli(rows.getLong("created_at")));
    }

    // ================================================================== JDBC plumbing

    /**
     * Runs work in one transaction on a database thread.
     */
    private <T> @NotNull CompletableFuture<T> submit(@NotNull SqlWork<T> work) {
        if (closed) {
            return CompletableFuture.failedFuture(new StorageException("The database connection is closed"));
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try (Connection connection = dataSource.getConnection()) {
                    future.complete(inTransaction(connection, work));
                } catch (StorageException e) {
                    future.completeExceptionally(e);
                } catch (SQLException | RuntimeException e) {
                    future.completeExceptionally(new StorageException("Database operation failed: " + rootMessage(e), e));
                }
            });
        } catch (RejectedExecutionException e) {
            future.completeExceptionally(new StorageException("The database connection is closed", e));
        }
        return future;
    }

    /**
     * Runs work for one player's listings or orders in a transaction, serialised with that player's other
     * creations on this server.
     */
    private <T> @NotNull CompletableFuture<T> submitLocked(@NotNull UUID playerId, @NotNull SqlWork<T> work) {
        ReentrantLock lock = playerLocks[Math.floorMod(playerId.hashCode(), playerLocks.length)];
        return submit(connection -> {
            lock.lock();
            try {
                return work.run(connection);
            } finally {
                lock.unlock();
            }
        });
    }

    private static <T> T inTransaction(@NotNull Connection connection, @NotNull SqlWork<T> work) throws SQLException {
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            T result = work.run(connection);
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    /**
     * Runs one step of a batch job in its own transaction on a connection already inside
     * {@link #inTransaction}: commits it on success, rolls back only this step on failure and logs it, so
     * the job continues with the next row.
     */
    private <T> @NotNull Optional<T> inNestedTransaction(@NotNull Connection connection,
                                                         @NotNull SqlStep<Optional<T>> step) throws SQLException {
        try {
            Optional<T> result = step.run();
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            connection.rollback();
            logger.warning("Skipped one row in a batch job: " + rootMessage(e));
            return Optional.empty();
        }
    }

    private static @NotNull PreparedStatement prepare(@NotNull Connection connection, @NotNull String sql,
                                                      @NotNull Object... args) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            bind(statement, args);
            return statement;
        } catch (SQLException | RuntimeException e) {
            statement.close();
            throw e;
        }
    }

    private static int update(@NotNull Connection connection, @NotNull String sql, @NotNull Object... args)
            throws SQLException {
        try (PreparedStatement statement = prepare(connection, sql, args)) {
            return statement.executeUpdate();
        }
    }

    private static int count(@NotNull Connection connection, @NotNull String sql, @NotNull Object... args)
            throws SQLException {
        try (PreparedStatement statement = prepare(connection, sql, args); ResultSet rows = statement.executeQuery()) {
            return rows.next() ? rows.getInt(1) : 0;
        }
    }

    private static void bind(@NotNull PreparedStatement statement, @NotNull Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object arg = args[i];
            int index = i + 1;
            switch (arg) {
                case null -> statement.setNull(index, Types.NULL);
                case String s -> statement.setString(index, s);
                case Integer n -> statement.setInt(index, n);
                case Long n -> statement.setLong(index, n);
                case byte[] bytes -> statement.setBytes(index, bytes);
                default -> throw new IllegalArgumentException("Unsupported parameter type " + arg.getClass());
            }
        }
    }

    private static @NotNull UUID uuid(@NotNull ResultSet rows, @NotNull String column) throws SQLException {
        String raw = rows.getString(column);
        if (raw == null) {
            throw new SQLException("Column " + column + " is null");
        }
        return UUID.fromString(raw);
    }

    /**
     * Resolves a stored material. A material removed in a Minecraft update shows as a barrier; the stored
     * item data is untouched, and the server's data upgrader decides what the item becomes.
     */
    private static @NotNull Material material(@NotNull String name) {
        Material material = Material.getMaterial(name);
        return material == null ? Material.BARRIER : material;
    }

    private static @NotNull String cut(@NotNull String text, int maxLength) {
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    private static @NotNull String escapeLike(@NotNull String text) {
        return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static @NotNull ThreadFactory namedThreads(@NotNull String name) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, name + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    /**
     * Returns the innermost message of an exception chain, which is usually the database's own explanation.
     *
     * @param error the exception
     * @return the message
     */
    protected static @NotNull String rootMessage(@NotNull Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return message == null ? root.getClass().getSimpleName() : message;
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run(@NotNull Connection connection) throws SQLException;
    }

    @FunctionalInterface
    private interface SqlStep<T> {
        T run() throws SQLException;
    }
}
