package dev.ninetwofive.claimmarket.hook.claimme;

/** How a player relates to the claim they are standing in. */
public enum ClaimStanding {
    /** No claim here, or ClaimMe is not in use. */
    UNCLAIMED,
    /** Someone else's claim, and the player is not trusted in it. */
    OUTSIDER,
    /** Someone else's claim that trusts the player. */
    TRUSTED,
    /** The player's own claim. */
    OWNER;

    /**
     * Returns whether the player belongs to this claim, as owner or trusted member.
     *
     * @return {@code true} for {@link #TRUSTED} and {@link #OWNER}
     */
    public boolean isMember() {
        return this == TRUSTED || this == OWNER;
    }
}
