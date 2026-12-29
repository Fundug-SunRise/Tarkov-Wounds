package com.tarkovwounds.core;

/**
 * Rules for ordinary (non-critical) unconsciousness in v2.1: the player is out for a random
 * 30&ndash;90 seconds and then wakes up on their own, unless revived earlier or unless the
 * condition becomes critical (which replaces the recovery countdown with the death countdown).
 */
public final class FaintRules {
    /** Minimum ordinary recovery time: 30 seconds. */
    public static final int MIN_RECOVERY_TICKS = 600;
    /** Maximum ordinary recovery time: 90 seconds. */
    public static final int MAX_RECOVERY_TICKS = 1800;
    /** Midpoint used by the deterministic 9-argument {@link DamageEngine#applyHit} overload. */
    public static final float MID_RECOVERY_ROLL = 0.5f;

    private FaintRules() {
    }

    /** Maps a roll in [0, 1] to a recovery time in [600, 1800] ticks (30&ndash;90 seconds). */
    public static int recoveryTicks(float roll) {
        float clamped = Float.isNaN(roll) ? 0.5f : Math.max(0f, Math.min(1f, roll));
        int span = MAX_RECOVERY_TICKS - MIN_RECOVERY_TICKS;
        return MIN_RECOVERY_TICKS + Math.round(clamped * span);
    }
}
