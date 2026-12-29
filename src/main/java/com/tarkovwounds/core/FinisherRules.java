package com.tarkovwounds.core;

/**
 * Rules for finishing off a downed (unconscious) player. Hits against an unconscious target
 * deal multiplied wound/organ damage, cause immediate blood loss, and shorten the critical
 * death countdown so a downed player can be finished with a few shots instead of tanking a
 * full magazine.
 */
public final class FinisherRules {
    /** Wound and organ damage multiplier for hits on an unconscious player. */
    public static final float DEFAULT_DAMAGE_MULTIPLIER = 2.0f;
    /** Percent of total blood lost per point of base hit damage against an unconscious player. */
    public static final float DEFAULT_BLOOD_LOSS_PER_DAMAGE = 2.0f;
    /** Critical countdown (ticks) applied when a finisher hit first triggers the critical state. */
    public static final int DEFAULT_CRITICAL_TICKS = 120;
    /** Ticks removed from an already running critical countdown by every further finisher hit. */
    public static final int DEFAULT_CRITICAL_CUT_TICKS = 80;

    private FinisherRules() {
    }

    public static float finisherDamage(float baseDamage, float multiplier) {
        if (!(baseDamage > 0f) || !(multiplier > 0f)) {
            return 0f;
        }
        return baseDamage * multiplier;
    }

    /** Immediate blood loss in percent of total blood volume caused by a finisher hit. */
    public static float finisherBloodLoss(float baseDamage, float bloodLossPerDamage) {
        if (!(baseDamage > 0f) || !(bloodLossPerDamage > 0f)) {
            return 0f;
        }
        return baseDamage * bloodLossPerDamage;
    }

    /**
     * Adjusts the critical countdown after a finisher hit.
     * <ul>
     *     <li>If the hit newly started the critical state, the countdown is capped to
     *     {@code finisherCriticalTicks} (a downed player does not get the full normal bleed-out
     *     time after being finished).</li>
     *     <li>If the player was already critical, {@code criticalCutTicks} are removed; the
     *     countdown never drops below 1 here, so the server tick reliably observes the expiry on
     *     its next tick.</li>
     * </ul>
     */
    public static void applyCriticalTimerAfterFinisher(PlayerWounds state, boolean wasCriticalBeforeHit,
                                                       int finisherCriticalTicks, int criticalCutTicks) {
        if (state == null || !state.isCritical()) {
            return;
        }
        int cap = Math.max(1, finisherCriticalTicks);
        int cut = Math.max(0, criticalCutTicks);
        if (wasCriticalBeforeHit) {
            state.setCriticalTicks(Math.max(1, state.getCriticalTicks() - cut));
        } else {
            state.setCriticalTicks(Math.min(state.getCriticalTicks(), cap));
        }
    }
}
