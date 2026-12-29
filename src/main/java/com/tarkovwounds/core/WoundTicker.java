package com.tarkovwounds.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure-model per-tick physiology:
 * <ul>
 *     <li>critical countdown, immunity cooldown, bleeding timers;</li>
 *     <li>blood loss from active bleeding and internal organ bleeding, slow natural blood regen;</li>
 *     <li>combat shock rising toward a floor set by blood volume, organs and bleeding, and decaying
 *     when the player is out of danger;</li>
 *     <li>pain easing toward its chronic floor (which includes shock);</li>
 *     <li>natural limb regeneration and entering the critical condition.</li>
 * </ul>
 * The server ticker calls these once per player tick and applies Minecraft-facing consequences
 * (death, medical posture, attribute modifiers, sync).
 */
public final class WoundTicker {
    private static final float ORGAN_FAILED_INTERNAL_BLEED = 0.25f;
    private static final float ORGAN_CRITICAL_INTERNAL_BLEED = 0.06f;
    private static final float SHOCK_PAIN_FACTOR = 0.30f;
    /** Extra multiplier for bleeding from a limb with heavy (arterial) bleeding. */
    public static final float HEAVY_BLEEDING_MULTIPLIER = 3.0f;
    /** Extra shock floor while any limb bleeds heavily. */
    private static final float HEAVY_BLEEDING_SHOCK_FLOOR = 8.0f;

    private WoundTicker() {
    }

    // ------------------------------------------------------------- heavy bleeding

    /**
     * Heavy arterial bleeding: a limb that is still bleeding while disabled (blacked out) or
     * any bleeding through-wound. Such bleeding drains blood {@link #HEAVY_BLEEDING_MULTIPLIER}
     * times faster (e.g. a stage-3 gunshot on a disabled limb: 0.84%/s -> 2.52%/s), so a quick
     * tourniquet (1 s) or a sterile dressing (3.2 s) is needed before blood loss knocks the player down.
     */
    public static boolean isHeavyBleeding(LimbState limb) {
        if (limb == null || !limb.isBleeding()) {
            return false;
        }
        if (limb.isDisabled()) {
            return true;
        }
        for (Wound wound : limb.getWounds()) {
            if (wound.isBleeding() && wound.type() == WoundType.THROUGH_WOUND) {
                return true;
            }
        }
        return false;
    }

    /** True when any limb currently bleeds heavily (see {@link #isHeavyBleeding(LimbState)}). */
    public static boolean isHeavyBleeding(PlayerWounds state) {
        if (state == null) {
            return false;
        }
        for (LimbState limb : state.getLimbs().values()) {
            if (isHeavyBleeding(limb)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Outcome of advancing timers on one tick.
     *
     * @param criticalExpired true when the critical-condition death countdown reached zero; the
     *                        caller must kill the player (unless they were revived before the tick)
     * @param wokeUp          true when an ordinary faint's 30&ndash;90 second recovery countdown
     *                        reached zero and the unconscious flag was cleared automatically
     */
    public record TimerResult(boolean criticalExpired, boolean wokeUp, List<BodyPart> dressingsExpired) {
        public static final TimerResult NONE = new TimerResult(false, false, List.of());
    }

    // --- wound care (v0.1.3+): dressings wear out, recovery from treatment is gradual ---
    /** Dressing freshness lost per tick: 1.0 / 3600 -> a fresh bandage wears out in 3 minutes. */
    public static final float DRESSING_WEAR_PER_TICK = 1.0f / 3600.0f;
    public static final float DRESSING_CHANGE_THRESHOLD = 0.5f;

    public static boolean needsRedressing(LimbState limb) {
        return limb != null && limb.hasDressing() && limb.getDressing() < DRESSING_CHANGE_THRESHOLD;
    }

    /** True when any limb carries a worn dressing that should be changed. */
    public static boolean needsRedressing(PlayerWounds state) {
        if (state == null) {
            return false;
        }
        for (LimbState limb : state.getLimbs().values()) {
            if (needsRedressing(limb)) {
                return true;
            }
        }
        return false;
    }

    /** Re-opens the worst bleed-capable wound on the limb with its full natural bleeding time. */
    /** One second of exposure. Infection persists until cleaned. Wet or dirty dressings wear faster. */
    public static void exposure(PlayerWounds state, boolean wet, boolean sprinting, boolean infectionEnabled) {
        for (LimbState limb : state.getLimbs().values()) {
            if (limb.hasTourniquet() && limb.tourniquetTicks() >= 900) {
                limb.damage(0.16f);
                state.addPain(0.6f);
            }
            if (limb.hasDressing() && (wet || sprinting)) {
                // Expiry is handled centrally by advanceTimersAndBleeding.
                limb.setDressing(Math.max(0.0002f, limb.getDressing() - (wet ? 40 : 12) * DRESSING_WEAR_PER_TICK));
            }
            if (!infectionEnabled) {
                limb.setContamination(0);
                continue;
            }
            if (limb.infected()) {
                state.addShock(0.6f);
                state.addPain(1.1f);
            } else if (limb.hasOpenWound() && (!limb.hasDressing() || limb.getDressing() < 0.25f)) {
                limb.setContamination(limb.contamination() + (wet ? 3 : 1) + (limb.hasFragment() ? 1 : 0));
            } else {
                limb.setContamination(limb.contamination() - 2);
            }
        }
    }

    private static boolean reopenWound(LimbState limb) {
        Wound best = null;
        for (Wound w : limb.getWounds()) {
            if (!w.type().canBleed()) continue;
            if (best == null || w.stage() > best.stage()) best = w;
        }
        if (best == null || (best.stage() == 1 && !limb.hasFragment() && !limb.infected())) return false;
        limb.addWound(best.withBleedTicks(best.type().bleedTicksForStage(best.stage()) / 2));
        return true;
    }

    public static boolean recoverFromTreatment(PlayerWounds state) {
        boolean changed = false;
        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            if (limb.recoveryTicks() <= 0) continue;
            changed = true;
            limb.setRecoveryTicks(limb.recoveryTicks() - 1);
            if (limb.isBleeding() || limb.hasTourniquet() || limb.infected()) continue;
            if (!limb.isDisabled() && (!limb.hasFragment() || limb.getHealthFraction() < 0.65f)) {
                limb.heal(0.025f);
                if (limb.getHealthFraction() >= 0.9999f) limb.setHitCount(0);
            }
            if (limb.recoveryTicks() % 180 == 0 && !limb.hasFragment()) {
                limb.softenWoundsExcept(WoundType.FRACTURE);
                if (!limb.hasOpenWound()) limb.setDressing(0);
            }
            Organ organ = part == BodyPart.THORAX ? Organ.LUNGS : part == BodyPart.STOMACH ? Organ.LIVER : null;
            if (organ != null && !state.isOrganFailed(organ)) state.healOrgan(organ, 0.04f);
        }
        return changed;
    }

    public static TimerResult advanceTimersAndBleeding(PlayerWounds state) {
        if (state.analgesic()) state.setAnalgesiaTicks(state.analgesiaTicks() - 1);
        boolean criticalExpired = false;
        boolean wokeUp = false;
        if (state.getCriticalTicks() > 0) {
            state.setCriticalTicks(state.getCriticalTicks() - 1);
            if (state.getCriticalTicks() == 0) {
                criticalExpired = true;
            }
        } else if (state.hasUnconsciousFlag() && state.getUnconsciousTicks() > 0) {
            state.setUnconsciousTicks(state.getUnconsciousTicks() - 1);
            if (state.getUnconsciousTicks() == 0) {
                // Ordinary faint recovery: clear the flag; the server tick applies wake-up
                // effects unless the same tick's physiology update re-enters the critical state.
                state.setUnconscious(false);
                wokeUp = true;
            }
        }
        if (state.getUnconsciousCooldown() > 0) {
            state.setUnconsciousCooldown(state.getUnconsciousCooldown() - 1);
        }
        state.setTicksSinceDamage(state.getTicksSinceDamage() + 1);
        List<BodyPart> dressingsExpired = null;
        for (Map.Entry<BodyPart, LimbState> entry : state.getLimbs().entrySet()) {
            LimbState limb = entry.getValue();
            boolean hadDressing = limb.hasDressing();
            if (limb.hasTourniquet()) {
                limb.setTourniquetTicks(limb.tourniquetTicks() + 1);
                if (limb.isBleeding()) limb.stopBleeding();
            }
            limb.tickBleeding();
            if (hadDressing) {
                // Dressings wear out over time; a worn-out bandage lets the wound bleed again.
                float next = limb.getDressing() - DRESSING_WEAR_PER_TICK;
                if (next <= 0f) {
                    limb.setDressing(0f);
                    if (reopenWound(limb)) {
                        if (dressingsExpired == null) {
                            dressingsExpired = new ArrayList<>();
                        }
                        dressingsExpired.add(entry.getKey());
                    }
                } else {
                    limb.setDressing(next);
                }
            }
        }
        return new TimerResult(criticalExpired, wokeUp, dressingsExpired == null ? List.of() : dressingsExpired);
    }

    // --------------------------------------------------------------------- blood

    /** External blood loss from actively bleeding wounds, in percent of total blood per second. */
    public static float externalBloodLossPerSecond(PlayerWounds state, DamageSettings settings) {
        if (!settings.bleedingEnabled() || settings.bloodLossMultiplier() <= 0f) {
            return 0f;
        }
        float rate = 0f;
        for (LimbState limb : state.getLimbs().values()) {
            if (limb.hasTourniquet()) continue;
            float limbRate = 0f;
            for (Wound wound : limb.getWounds()) {
                if (wound.isBleeding()) {
                    limbRate += wound.type().bloodLossForStage(wound.stage());
                }
            }
            if (limbRate > 0f && isHeavyBleeding(limb)) {
                limbRate *= HEAVY_BLEEDING_MULTIPLIER;
            }
            rate += limbRate;
        }
        return rate * settings.bloodLossMultiplier();
    }

    /** Hidden internal bleeding from damaged organs, in percent of total blood per second. */
    public static float internalBloodLossPerSecond(PlayerWounds state, DamageSettings settings) {
        if (!settings.bleedingEnabled() || !settings.organDamageEnabled()) {
            return 0f;
        }
        float rate = 0f;
        for (Organ organ : Organ.values()) {
            if (state.isOrganFailed(organ)) {
                rate += ORGAN_FAILED_INTERNAL_BLEED;
            } else if (state.isOrganCritical(organ)) {
                rate += ORGAN_CRITICAL_INTERNAL_BLEED;
            }
        }
        return rate * settings.organDamageMultiplier() * settings.bloodLossMultiplier();
    }

    /** Total active blood loss in percent per second. */
    public static float bloodLossPerSecond(PlayerWounds state, DamageSettings settings) {
        return externalBloodLossPerSecond(state, settings) + internalBloodLossPerSecond(state, settings);
    }

    /**
     * Applies one tick of blood loss or slow natural blood regeneration. Natural regeneration
     * only starts after the out-of-combat delay, never while externally bleeding or with a
     * failed organ, and never raises blood above {@link DamageSettings#NATURAL_BLOOD_CAP}.
     *
     * @return true if blood volume changed
     */
    public static boolean updateBlood(PlayerWounds state, DamageSettings settings) {
        float ratePerSecond = bloodLossPerSecond(state, settings);
        if (ratePerSecond > 0f) {
            float before = state.getBlood();
            state.removeBlood(ratePerSecond / 20.0f);
            return state.getBlood() != before;
        }
        if (!settings.naturalBloodRegenEnabled() || settings.naturalBloodRegenPerTick() <= 0f) {
            return false;
        }
        if (state.getTicksSinceDamage() < settings.regenDelayTicks() || state.isUnconscious()) {
            return false;
        }
        if (state.isBleedingAny() || state.hasFailedOrgan() || state.isCritical()) {
            return false;
        }
        if (state.getBlood() >= DamageSettings.NATURAL_BLOOD_CAP) {
            return false;
        }
        float before = state.getBlood();
        float next = Math.min(DamageSettings.NATURAL_BLOOD_CAP, before + settings.naturalBloodRegenPerTick());
        state.setBlood(next);
        return next != before;
    }

    // --------------------------------------------------------------------- shock

    /**
     * Minimum combat shock caused by the current physiological state: hypovolemia (low blood),
     * organ damage/failure and active external bleeding. Shock decays toward this floor when
     * above it and rises toward it when below it.
     */
    public static float shockFloor(PlayerWounds state, DamageSettings settings) {
        float floor = 0f;
        float blood = state.getBlood();
        if (blood < 60.0f) {
            floor += (60.0f - blood) / 60.0f * 35.0f;
        }
        if (blood < 35.0f) {
            floor += (35.0f - blood) / 35.0f * 40.0f;
        }
        if (blood < 18.0f) {
            floor += (18.0f - blood) / 18.0f * 25.0f;
        }
        if (settings.organDamageEnabled()) {
            for (Organ organ : Organ.values()) {
                if (state.isOrganFailed(organ)) {
                    floor += 28.0f;
                } else if (state.isOrganCritical(organ)) {
                    floor += 8.0f;
                } else if (state.isOrganDamaged(organ)) {
                    floor += 2.0f;
                }
            }
        }
        int bleeding = settings.bleedingEnabled() ? state.countBleedingWounds() : 0;
        if (bleeding > 0) {
            floor += Math.min(12.0f, bleeding * 3.0f);
        }
        if (settings.bleedingEnabled() && isHeavyBleeding(state)) {
            floor += HEAVY_BLEEDING_SHOCK_FLOOR;
        }
        return Math.max(0f, Math.min(100.0f, floor));
    }

    /**
     * Moves combat shock toward its physiological floor. Spikes from hits decay with
     * {@code shockDecayPerTick}; if shock is below the floor (e.g. blood is still falling) it
     * climbs gradually.
     *
     * @return true if shock changed
     */
    public static boolean updateShock(PlayerWounds state, DamageSettings settings) {
        float floor = shockFloor(state, settings);
        float current = state.getShock();
        if (current > floor) {
            float rate = settings.shockDecayPerTick() * (state.isUnconscious() ? 0.5f : 1.0f);
            current = Math.max(floor, current - rate);
        } else if (current < floor) {
            current = Math.min(floor, current + 0.04f);
        }
        current = Math.max(0f, Math.min(PlayerWounds.MAX_SHOCK, current));
        if (current == state.getShock()) {
            return false;
        }
        state.setShock(current);
        return true;
    }

    // ---------------------------------------------------------------------- pain

    /**
     * Moves pain toward its chronic floor plus a shock component. Pain decays faster than it
     * rises from chronic sources; while unconscious the decay is halved so waking up (after a
     * revive) still hurts.
     *
     * @return true if pain changed
     */
    public static boolean updatePain(PlayerWounds state, DamageSettings settings) {
        float baseline = Math.min(PlayerWounds.MAX_PAIN,
                state.getBaselinePain() + state.getShock() * SHOCK_PAIN_FACTOR);
        if (state.analgesic()) baseline *= 0.35f;
        float current = state.getPain();
        if (current > baseline) {
            float rate = settings.painDecayPerTick() * (state.isUnconscious() ? 0.45f : 1.0f);
            current = Math.max(baseline, current - rate);
        } else if (current < baseline) {
            current = Math.min(baseline, current + 0.02f);
        }
        if (current == state.getPain()) {
            return false;
        }
        state.setPain(current);
        return true;
    }

    // ------------------------------------------------------------- critical state

    /**
     * Starts the critical condition (with its death countdown) when the player is
     * physiologically critical and not already critical.
     *
     * @return true if the critical condition started on this call
     */
    public static boolean enterCriticalIfNeeded(PlayerWounds state, DamageSettings settings) {
        if (!settings.enabled() || !settings.unconsciousnessEnabled() || state.isCritical()) {
            return false;
        }
        if (!state.isPhysiologicallyCritical(settings)) {
            return false;
        }
        state.setCriticalTicks(settings.criticalBleedoutTicks());
        state.setUnconscious(true);
        // Critical condition replaces the ordinary recovery countdown with the death countdown.
        state.setUnconsciousTicks(0);
        state.setUnconsciousCooldown(Math.max(state.getUnconsciousCooldown(), 100));
        state.touch();
        return true;
    }

    // -------------------------------------------------------------------- limbs

    /**
     * Natural regeneration of non-disabled limbs after the configured out-of-combat delay.
     * Disabled limbs stay disabled until a medical item or command restores health above zero.
     *
     * @return true if anything changed
     */
    public static boolean regenerate(PlayerWounds state, DamageSettings settings) {
        if (!settings.naturalRegenEnabled() || settings.naturalRegenPerTick() <= 0f) {
            return false;
        }
        if (state.getTicksSinceDamage() < settings.regenDelayTicks() || state.isUnconscious()) {
            return false;
        }
        boolean changed = false;
        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            if (limb.isDisabled() || limb.isBleeding() || limb.infected() || limb.hasTourniquet()
                    || limb.hasFragment() || state.hasFracture(part)) continue;
            if (limb.getHealth() < limb.getMaxHealth()) {
                float factor = limb.hasOpenWound() && !limb.hasDressing() ? 0.25f : 1f;
                float healed = limb.heal(settings.naturalRegenPerTick() * factor);
                changed |= healed > 0f;
                if (limb.getHealth() >= limb.getMaxHealth() - 0.001f) {
                    // A fully recovered body part no longer suffers repeated-hit escalation.
                    limb.setHitCount(0);
                }
            }
            if (limb.getHealthFraction() >= 0.9999f && limb.hasSoftWound()) {
                limb.clearWounds();
                changed = true;
            }
        }
        return changed;
    }
}
