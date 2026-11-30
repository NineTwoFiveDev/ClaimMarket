package dev.ninetwofive.claimmarket.storage.sql;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Every schema migration ClaimMarket ships, in order. Append new migrations to {@link #ALL}; never change
 * one that has been released.
 *
 * <p>Money columns are {@code BIGINT} in units of 1/10,000 ({@link MoneyColumns}), so amounts are exact on
 * SQLite (which has no true decimal type) and sort correctly in SQL. Times are epoch milliseconds.</p>
 */
public final class Migrations {

    /** Longest stored player name, with headroom for Bedrock prefixes. */
    static final int PLAYER_NAME_LENGTH = 32;
    /** Longest stored plain item name. Longer names are cut when saved; the item itself keeps its name. */
    static final int ITEM_NAME_LENGTH = 128;
    /** Longest stored material, category or enum name. */
    static final int KEY_LENGTH = 64;
    /** Longest stored payout reason. */
    static final int REASON_LENGTH = 128;

    /** Version 1: listings, orders, bin, ledger, payouts and notices. */
    static final Migration V1_INITIAL_SCHEMA = new Migration() {
        @Override
        public int version() {
            return 1;
        }

        @Override
        public @NotNull String description() {
            return "Create listings, buy_orders, bin_entries, transactions, payouts and notices";
        }

        @Override
        public @NotNull List<String> statements(@NotNull SqlDialect d, @NotNull TableNames t) {
            String uuid = d.uuidType();
            String key = d.textType(KEY_LENGTH);
            String name = d.textType(PLAYER_NAME_LENGTH);
            String itemName = d.textType(ITEM_NAME_LENGTH);
            List<String> sql = new ArrayList<>();

            table(sql, d, t, t.listings(), ""
                    + "id " + uuid + " NOT NULL PRIMARY KEY, "
                    + "seller_id " + uuid + " NOT NULL, "
                    + "seller_name " + name + " NOT NULL, "
                    + "material " + key + " NOT NULL, "
                    + "amount INT NOT NULL, "
                    + "item_name " + itemName + " NOT NULL, "
                    + "item_data " + d.blobType() + " NOT NULL, "
                    + "price BIGINT NOT NULL, "
                    + "sales_tax BIGINT NOT NULL, "
                    + "category " + key + " NOT NULL, "
                    + "listed_at BIGINT NOT NULL, "
                    + "expires_at BIGINT NOT NULL, "
                    + "status " + key + " NOT NULL, "
                    + "buyer_id " + uuid + ", "
                    + "closed_at BIGINT, "
                    + "version BIGINT NOT NULL",
                    List.of(
                            new String[] {"listings_browse", "status, category, listed_at"},
                            new String[] {"listings_expiry", "status, expires_at"},
                            new String[] {"listings_seller", "seller_id, status"}));

            table(sql, d, t, t.orders(), ""
                    + "id " + uuid + " NOT NULL PRIMARY KEY, "
                    + "buyer_id " + uuid + " NOT NULL, "
                    + "buyer_name " + name + " NOT NULL, "
                    + "material " + key + " NOT NULL, "
                    + "quantity INT NOT NULL, "
                    + "delivered INT NOT NULL, "
                    + "unit_price BIGINT NOT NULL, "
                    + "escrow BIGINT NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "expires_at BIGINT NOT NULL, "
                    + "status " + key + " NOT NULL, "
                    + "closed_at BIGINT, "
                    + "version BIGINT NOT NULL",
                    List.of(
                            new String[] {"orders_browse", "status, material, unit_price"},
                            new String[] {"orders_expiry", "status, expires_at"},
                            new String[] {"orders_buyer", "buyer_id, status"}));

            table(sql, d, t, t.bin(), ""
                    + "id " + uuid + " NOT NULL PRIMARY KEY, "
                    + "owner_id " + uuid + " NOT NULL, "
                    + "source " + key + " NOT NULL, "
                    + "material " + key + " NOT NULL, "
                    + "amount INT NOT NULL, "
                    + "item_name " + itemName + " NOT NULL, "
                    + "item_data " + d.blobType() + " NOT NULL, "
                    + "reference_id " + uuid + ", "
                    + "created_at BIGINT NOT NULL",
                    List.of(
                            new String[] {"bin_owner", "owner_id, created_at"},
                            new String[] {"bin_age", "created_at"}));

            table(sql, d, t, t.transactions(), ""
                    + "id " + uuid + " NOT NULL PRIMARY KEY, "
                    + "type " + key + " NOT NULL, "
                    + "reference_id " + uuid + " NOT NULL, "
                    + "payer_id " + uuid + ", "
                    + "payee_id " + uuid + ", "
                    + "material " + key + " NOT NULL, "
                    + "amount INT NOT NULL, "
                    + "gross BIGINT NOT NULL, "
                    + "tax BIGINT NOT NULL, "
                    + "net BIGINT NOT NULL, "
                    + "created_at BIGINT NOT NULL",
                    List.of(
                            new String[] {"tx_payer", "payer_id, created_at"},
                            new String[] {"tx_payee", "payee_id, created_at"},
                            new String[] {"tx_reference", "reference_id"}));

            table(sql, d, t, t.payouts(), ""
                    + "id " + uuid + " NOT NULL PRIMARY KEY, "
                    + "player_id " + uuid + " NOT NULL, "
                    + "amount BIGINT NOT NULL, "
                    + "reason " + d.textType(REASON_LENGTH) + " NOT NULL, "
                    + "reference_id " + uuid + " NOT NULL, "
                    + "created_at BIGINT NOT NULL",
                    List.<String[]>of(
                            new String[] {"payouts_age", "created_at"}));

            table(sql, d, t, t.notices(), ""
                    + "id " + uuid + " NOT NULL PRIMARY KEY, "
                    + "player_id " + uuid + " NOT NULL, "
                    + "type " + key + " NOT NULL, "
                    + "reference_id " + uuid + " NOT NULL, "
                    + "material " + key + " NOT NULL, "
                    + "amount INT NOT NULL, "
                    + "item_name " + itemName + " NOT NULL, "
                    + "money BIGINT NOT NULL, "
                    + "other_name " + name + ", "
                    + "created_at BIGINT NOT NULL",
                    List.<String[]>of(
                            new String[] {"notices_player", "player_id, created_at"}));

            return sql;
        }
    };

    /** All migrations, oldest first. */
    public static final List<Migration> ALL = List.of(V1_INITIAL_SCHEMA);

    private Migrations() {
    }

    /**
     * Returns the newest schema version this build understands.
     *
     * @return the latest version
     */
    public static int latestVersion() {
        return ALL.getLast().version();
    }

    /**
     * Adds a {@code CREATE TABLE IF NOT EXISTS} and its indexes. MySQL 8 has no
     * {@code CREATE INDEX IF NOT EXISTS} and commits DDL implicitly, so there the indexes go inside the
     * table definition, which keeps a retried migration harmless. SQLite gets separate
     * {@code CREATE INDEX IF NOT EXISTS} statements.
     *
     * @param sql     the statement list to add to
     * @param d       the dialect
     * @param t       the table names
     * @param table   the table name
     * @param columns the column definitions, comma separated
     * @param indexes pairs of index suffix and column list
     */
    private static void table(@NotNull List<String> sql, @NotNull SqlDialect d, @NotNull TableNames t,
                              @NotNull String table, @NotNull String columns, @NotNull List<String[]> indexes) {
        boolean mysql = d == SqlDialect.MYSQL;
        StringBuilder create = new StringBuilder("CREATE TABLE IF NOT EXISTS ").append(table).append(" (")
                .append(columns);
        if (mysql) {
            for (String[] index : indexes) {
                create.append(", INDEX ").append(t.index(index[0])).append(" (").append(index[1]).append(')');
            }
        }
        sql.add(create.append(')').append(d.tableOptions()).toString());
        if (!mysql) {
            for (String[] index : indexes) {
                sql.add("CREATE INDEX IF NOT EXISTS " + t.index(index[0]) + " ON " + table + " (" + index[1] + ")");
            }
        }
    }
}
