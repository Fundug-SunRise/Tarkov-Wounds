package com.tarkovwounds.core;

/**
 * Severity-aware critical countdown for a direct hit that <em>newly</em> triggers the critical
 * state (TACZ weapon balance). A plain collapse from pain/shock/low blood keeps the full
 * {@code criticalBleedoutTicks} (600 = 30 s), while:
 * <ul>
 *     <li>a hit that newly fails an organ (brain, heart, lungs or liver) caps the countdown at
 *     {@code organFailureTicks} (default 300 = 15 s);</li>
 *     <li>a single hit of at least {@code highCaliberDamage} (after the TACZ damage multiplier
 *     and body armor, before limb multipliers) caps it at {@code highCaliberTicks} (default
 *     120 = 6 s). This catches .338/.50 BMG body shots, heavy sniper body shots and
 *     high-multiplier sniper headshots.</li>
 * </ul>
 *
 * <p>Only hits that start the critical state go through these rules. Further hits on an already
 * downed player are finisher hits and are governed by {@link FinisherRules} instead.</p>
 */
public final class CriticalTimerRules {
    private CriticalTimerRules() {
    }

    /**
     * Returns the critical countdown to use after a direct hit newly started the critical state.
     *
     * @param currentTicks      countdown already set by the engine (usually the full bleed-out time)
     * @param newlyFailedOrgan  whether this hit newly failed at least one organ
     * @param hitDamage         single-hit damage after the TACZ multiplier, before limb multipliers
     * @param organFailureTicks cap (ticks) for hits that fail an organ
     * @param highCaliberTicks  cap (ticks) for hits at or above {@code highCaliberDamage}
     * @param highCaliberDamage damage threshold for the high-caliber cap
     * @return the adjusted countdown, never below 1 or above {@code currentTicks}
     */
    public static int forNewCritical(int currentTicks, boolean newlyFailedOrgan, float hitDamage,
                                     int organFailureTicks, int highCaliberTicks, float highCaliberDamage) {
        int ticks = Math.max(1, currentTicks);
        if (newlyFailedOrgan) {
            ticks = Math.min(ticks, Math.max(1, organFailureTicks));
        }
        if (Float.isFinite(hitDamage) && hitDamage >= highCaliberDamage) {
            ticks = Math.min(ticks, Math.max(1, highCaliberTicks));
        }
        return ticks;
    }
}
