package dev.ninetwofive.claimmarket.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Something that happened to a player's listing or order, saved in the same database transaction as the
 * change so the player hears about it even if they were offline or the server restarted. Shown and deleted
 * when they next join, or straight away if they are online.
 *
 * @param id           unique id
 * @param playerId     who to tell
 * @param type         what happened
 * @param referenceId  the listing or order
 * @param material     the item involved
 * @param amount       item count involved
 * @param itemName     the item's plain display name
 * @param money        the money involved (earnings, payment or refund), possibly zero
 * @param otherName    the other player's name, or {@code null} if there is none
 * @param createdAt    when it happened
 */
public record MarketNotice(@NotNull UUID id, @NotNull UUID playerId, @NotNull NoticeType type,
                           @NotNull UUID referenceId, @NotNull Material material, int amount,
                           @NotNull String itemName, @NotNull BigDecimal money, @Nullable String otherName,
                           @NotNull Instant createdAt) {

    /** Validates the record components. */
    public MarketNotice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(referenceId, "referenceId");
        Objects.requireNonNull(material, "material");
        Objects.requireNonNull(itemName, "itemName");
        Objects.requireNonNull(money, "money");
        Objects.requireNonNull(createdAt, "createdAt");
        if (amount < 0 || money.signum() < 0) {
            throw new IllegalArgumentException("amount and money must not be negative");
        }
    }

    /**
     * Creates a notice with a fresh id.
     *
     * @param playerId    who to tell
     * @param type        what happened
     * @param referenceId the listing or order
     * @param material    the item
     * @param amount      item count
     * @param itemName    plain item name
     * @param money       money involved
     * @param otherName   the other player's name, or {@code null}
     * @param now         when it happened
     * @return the notice
     */
    public static @NotNull MarketNotice create(@NotNull UUID playerId, @NotNull NoticeType type,
                                               @NotNull UUID referenceId, @NotNull Material material, int amount,
                                               @NotNull String itemName, @NotNull BigDecimal money,
                                               @Nullable String otherName, @NotNull Instant now) {
        return new MarketNotice(UUID.randomUUID(), playerId, type, referenceId, material, amount, itemName, money,
                otherName, now);
    }
}
