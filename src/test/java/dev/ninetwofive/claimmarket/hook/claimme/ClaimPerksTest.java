package dev.ninetwofive.claimmarket.hook.claimme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.api.ChunkCoord;
import dev.ninetwofive.claimme.api.ClaimInfo;
import dev.ninetwofive.claimme.api.ClaimMeApi;
import dev.ninetwofive.claimmarket.config.ClaimMeSettings;
import dev.ninetwofive.claimmarket.config.SettingsFixtures;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

class ClaimPerksTest {

    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID FRIEND = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID STRANGER = UUID.fromString("00000000-0000-0000-0000-000000000003");

    /** A claim covering a square of chunks from (x, z), trusting the given players. */
    private record FakeClaim(UUID id, UUID ownerId, int x, int z, int size, Set<UUID> trusted, boolean isAdminClaim)
            implements ClaimInfo {

        @Override public @NotNull UUID worldId() { return WORLD; }
        @Override public @NotNull String name() { return "claim"; }
        @Override public int chunkCount() { return size * size; }
        @Override public boolean isTrusted(@NotNull UUID playerId) { return ownerId.equals(playerId) || trusted.contains(playerId); }

        @Override
        public @NotNull Set<ChunkCoord> chunks() {
            Set<ChunkCoord> chunks = new HashSet<>();
            for (int dx = 0; dx < size; dx++) {
                for (int dz = 0; dz < size; dz++) {
                    chunks.add(new ChunkCoord(x + dx, z + dz));
                }
            }
            return chunks;
        }

        boolean contains(int cx, int cz) {
            return cx >= x && cx < x + size && cz >= z && cz < z + size;
        }
    }

    private static final class FakeApi implements ClaimMeApi {
        final List<FakeClaim> claims;
        final int version;

        FakeApi(List<FakeClaim> claims, int version) {
            this.claims = claims;
            this.version = version;
        }

        @Override public int apiVersion() { return version; }

        @Override
        public @NotNull Set<ClaimInfo> claimsOwnedBy(@NotNull UUID ownerId) {
            if (version < 2) {
                throw new AbstractMethodError("not in API 1");
            }
            return Set.copyOf(claims.stream().filter(c -> c.ownerId().equals(ownerId)).toList());
        }

        @Override
        public int ownedChunkCount(@NotNull UUID ownerId) {
            return claimsOwnedBy(ownerId).stream().mapToInt(ClaimInfo::chunkCount).sum();
        }
        @Override public int maxQueryRadius() { return 8; }
        @Override public long dataVersion() { return 1; }

        @Override
        public @Nullable ClaimInfo claimAt(@NotNull UUID worldId, int chunkX, int chunkZ) {
            return claims.stream().filter(c -> c.contains(chunkX, chunkZ)).findFirst().orElse(null);
        }

        @Override
        public boolean isClaimed(@NotNull UUID worldId, int chunkX, int chunkZ) {
            return claimAt(worldId, chunkX, chunkZ) != null;
        }

        @Override
        public boolean hasClaimWithin(@NotNull UUID worldId, int chunkX, int chunkZ, int radius, @Nullable UUID ignoreOwner) {
            return !claimsNear(worldId, chunkX, chunkZ, radius).isEmpty();
        }

        @Override
        public @NotNull Set<ClaimInfo> claimsNear(@NotNull UUID worldId, int chunkX, int chunkZ, int radius) {
            Set<ClaimInfo> near = new HashSet<>();
            for (FakeClaim claim : claims) {
                for (ChunkCoord chunk : claim.chunks()) {
                    if (Math.abs(chunk.x() - chunkX) <= radius && Math.abs(chunk.z() - chunkZ) <= radius) {
                        near.add(claim);
                        break;
                    }
                }
            }
            return near;
        }
    }

    private static final List<FakeClaim> CLAIMS = List.of(
            new FakeClaim(UUID.randomUUID(), OWNER, 0, 0, 4, Set.of(FRIEND), false),     // 16 chunks at 0..3
            new FakeClaim(UUID.randomUUID(), OWNER, 5, 0, 1, Set.of(), false),           // 1 chunk nearby
            new FakeClaim(UUID.randomUUID(), OWNER, 1000, 1000, 10, Set.of(), false),    // far away
            new FakeClaim(UUID.randomUUID(), OWNER, -3, -3, 2, Set.of(), true));         // admin claim

    private static final FakeApi API = new FakeApi(CLAIMS, 2);
    private static final FakeApi OLD_API = new FakeApi(CLAIMS, 1);

    private static ClaimMeSettings settings(String yaml) throws Exception {
        return SettingsFixtures.parse(yaml).claimMe();
    }

    @Test
    void standingReflectsOwnershipAndTrust() {
        ClaimMeHook hook = new ClaimMeHook(() -> API);
        assertTrue(hook.isAvailable());
        assertEquals("ClaimMe (API 2)", hook.describe());
        assertEquals(ClaimStanding.OWNER, hook.standing(OWNER, WORLD, 1, 1));
        assertEquals(ClaimStanding.TRUSTED, hook.standing(FRIEND, WORLD, 1, 1));
        assertEquals(ClaimStanding.OUTSIDER, hook.standing(STRANGER, WORLD, 1, 1));
        assertEquals(ClaimStanding.UNCLAIMED, hook.standing(OWNER, WORLD, 50, 50));
    }

    @Test
    void ownedChunksCountsEveryClaimWithApi2() {
        ClaimMeHook hook = new ClaimMeHook(() -> API);
        assertEquals(16 + 1 + 100 + 4, hook.ownedChunks(OWNER, WORLD, 1, 1));
        assertEquals(0, hook.ownedChunks(FRIEND, WORLD, 1, 1));
    }

    @Test
    void olderClaimMeFallsBackToNearbyClaims() {
        ClaimMeHook hook = new ClaimMeHook(() -> OLD_API);
        assertEquals(17, hook.ownedChunks(OWNER, WORLD, 1, 1), "16 + 1, not the far or admin claims");
        assertEquals(0, hook.ownedChunks(FRIEND, WORLD, 1, 1));
    }

    @Test
    void hookSurvivesClaimMeGoingAway() {
        AtomicReference<ClaimMeApi> api = new AtomicReference<>(API);
        ClaimMeHook hook = new ClaimMeHook(api::get);
        api.set(null);
        assertFalse(hook.isAvailable());
        assertEquals(ClaimStanding.UNCLAIMED, hook.standing(OWNER, WORLD, 1, 1));
        assertEquals(0, hook.ownedChunks(OWNER, WORLD, 1, 1));
    }

    @Test
    void defaultsAllowEverythingAndGiveNoPerks() throws Exception {
        ClaimPerks perks = new ClaimPerks(new ClaimMeHook(() -> API), settings(""));
        ClaimPerks.Context stranger = perks.evaluate(STRANGER, WORLD, 50, 50);
        assertTrue(stranger.mayOpen() && stranger.maySell());
        assertEquals(0, stranger.taxDiscount().signum());
        assertEquals(0, stranger.bonusListings());
    }

    @Test
    void claimRulesAndTiersApply() throws Exception {
        ClaimPerks perks = new ClaimPerks(new ClaimMeHook(() -> API), settings("""
                claimme:
                  require-claim-to-open: true
                  require-claim-to-sell: true
                  tax-discounts:
                    enabled: true
                  bonus-listings:
                    enabled: true
                """));
        assertTrue(perks.isActive());

        ClaimPerks.Context owner = perks.evaluate(OWNER, WORLD, 1, 1);
        assertEquals(ClaimStanding.OWNER, owner.standing());
        assertTrue(owner.mayOpen() && owner.maySell());
        assertEquals(121, owner.ownedChunks());
        assertEquals(0, new BigDecimal("3").compareTo(owner.taxDiscount()), "64+ chunk tier");
        assertEquals(5, owner.bonusListings());

        ClaimPerks.Context friend = perks.evaluate(FRIEND, WORLD, 1, 1);
        assertTrue(friend.mayOpen());
        assertFalse(friend.maySell(), "selling needs your own claim");

        ClaimPerks.Context stranger = perks.evaluate(STRANGER, WORLD, 1, 1);
        assertFalse(stranger.mayOpen());
        assertFalse(stranger.maySell());
    }

    @Test
    void withoutClaimMeRulesAreIgnored() throws Exception {
        ClaimPerks perks = new ClaimPerks(ClaimHook.NONE, settings("""
                claimme:
                  require-claim-to-open: true
                  require-claim-to-sell: true
                """));
        assertFalse(perks.isActive());
        ClaimPerks.Context anyone = perks.evaluate(STRANGER, WORLD, 0, 0);
        assertTrue(anyone.mayOpen() && anyone.maySell());
    }
}
