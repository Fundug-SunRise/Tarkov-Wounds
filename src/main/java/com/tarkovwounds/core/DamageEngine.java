package com.tarkovwounds.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic, Minecraft-free damage rules for the v2 physiology model: limbs, wounds,
 * organs, pain, blood volume, combat shock, eye trauma, unconsciousness and critical condition.
 * Rolls are passed in as floats in [0, 1) so the complete logic can be unit-tested.
 */
public final class DamageEngine {
    /**
     * Brain damage factor per point of damage to the head (head is a small, vital zone).
     * Tuned against TACZ weapon data: a 9mm pistol headshot (brain ~50) is survivable, an AK
     * headshot (~74) leaves the brain critical, while .308/DMR/sniper headshots (110+) fail it.
     */
    public static final float BRAIN_FACTOR = 5.5f;
    /**
     * Heart damage factor per point of damage for a hit whose primary organ is the heart.
     * Since v0.1.3 a thorax hit strikes ONE primary organ (heart or lungs) plus a smaller
     * collateral share of the other one, so the primary factors are higher than in v2.1.
     */
    public static final float HEART_FACTOR = 4.0f;
    /** Lung damage factor per point of damage for a hit whose primary organ is the lungs. */
    public static final float LUNG_FACTOR = 3.2f;
    /** Liver damage factor per point of damage to the stomach zone. */
    public static final float LIVER_FACTOR = 3.4f;

    /** Chance that a thorax hit primarily strikes the heart; otherwise the lungs are primary. */
    public static final float HEART_HIT_CHANCE = 0.35f;
    /** Collateral share of the lung factor when the heart is the primary organ. */
    public static final float LUNG_SECONDARY_FACTOR = 0.35f;
    /** Collateral share of the heart factor when the lungs are the primary organ. */
    public static final float HEART_SECONDARY_FACTOR = 0.20f;
    /** Organ roll used by the shorter overloads (lungs primary). */
    public static final float DEFAULT_ORGAN_ROLL = 0.5f;

    private static final float FAILED_ORGAN_PAIN = 14.0f;
    private static final float CRITICAL_ORGAN_PAIN = 5.0f;
    private static final float FAILED_ORGAN_SHOCK = 22.0f;
    private static final float CRITICAL_ORGAN_SHOCK = 6.0f;

    private DamageEngine() {
    }

    /**
     * Applies one hit to one limb and its associated organs (deterministic overload: recovery
     * roll 0.5 and organ roll 0.5, i.e. a thorax hit primarily strikes the lungs).
     *
     * @param state          player state to mutate
     * @param part           hit body part
     * @param incomingDamage damage before {@code limbDamageMultiplier}
     * @param type           wound family
     * @param hitSide        side of the head the hit came from, or null for a random eye side
     * @param eyeRoll        random roll in [0, 1) for eye damage
     * @param sideRoll       random roll in [0, 1) used to pick an eye when {@code hitSide} is null
     * @param faintRoll      random roll in [0, 1) for ordinary unconsciousness
     * @param settings       balance snapshot
     */
    public static HitOutcome applyHit(PlayerWounds state, BodyPart part, float incomingDamage,
                                      WoundType type, EyeSide hitSide, float eyeRoll, float sideRoll,
                                      float faintRoll, DamageSettings settings) {
        return applyHit(state, part, incomingDamage, type, hitSide, eyeRoll, sideRoll, faintRoll,
                DEFAULT_ORGAN_ROLL, FaintRules.MID_RECOVERY_ROLL, settings);
    }

    /**
     * Overload with an explicit recovery roll for the 30&ndash;90 second ordinary faint and the
     * default organ roll (lungs primary on thorax hits).
     */
    public static HitOutcome applyHit(PlayerWounds state, BodyPart part, float incomingDamage,
                                      WoundType type, EyeSide hitSide, float eyeRoll, float sideRoll,
                                      float faintRoll, float recoveryRoll, DamageSettings settings) {
        return applyHit(state, part, incomingDamage, type, hitSide, eyeRoll, sideRoll, faintRoll,
                DEFAULT_ORGAN_ROLL, recoveryRoll, settings);
    }

    /**
     * Full overload. The server passes fresh random rolls for eyes, faint, organ selection and
     * the ordinary-faint recovery time; tests pass fixed values.
     *
     * @param organRoll random roll in [0, 1) that picks the primary organ of a thorax hit:
     *                  {@code < HEART_HIT_CHANCE} strikes the heart, otherwise the lungs
     */
    public static HitOutcome applyHit(PlayerWounds state, BodyPart part, float incomingDamage,
                                      WoundType type, EyeSide hitSide, float eyeRoll, float sideRoll,
                                      float faintRoll, float organRoll, float recoveryRoll,
                                      DamageSettings settings) {
        if (state == null || part == null || type == null || settings == null) {
            throw new IllegalArgumentException("state, part, type and settings are required");
        }
        if (!settings.enabled() || !(incomingDamage > 0f) || Float.isNaN(incomingDamage) || Float.isInfinite(incomingDamage)) {
            return HitOutcome.ignored(part, type, incomingDamage);
        }

        LimbState limb = state.getLimb(part);
        float healthBefore = limb.getHealth();
        float painBefore = state.getPain();
        float shockBefore = state.getShock();
        boolean wasDisabled = limb.isDisabled();
        boolean wasUnconscious = state.isUnconscious();
        boolean wasCritical = state.isCritical();

        float amount = incomingDamage * settings.limbDamageMultiplier();
        float maxHealth = limb.getMaxHealth();
        float ratio = maxHealth <= 0f ? 0f : amount / maxHealth;

        // 1. Limb health + wound.
        if (!(amount > 0) || !Float.isFinite(amount)) return HitOutcome.ignored(part, type, incomingDamage);
        float limbDamage = limb.damage(amount);
        // Only excess damage travels. Secondary damage never creates an extra hit or a recursive finisher.
        float overflow = amount - limbDamage;
        if (overflow > 0 && part != BodyPart.HEAD && part != BodyPart.THORAX) {
            float spread = overflow * (part.isArm() ? 0.7f : part.isLeg() ? 1f : 1.25f);
            float pool = 0;
            for (LimbState other : state.getLimbs().values()) pool += other.getHealth();
            if (pool > 0) {
                for (LimbState other : state.getLimbs().values()) other.damage(spread * other.getHealth() / pool);
            }
            state.addShock(spread * 0.7f * settings.shockMultiplier());
        }
        if (type.canBleed() || type == WoundType.BURN) {
            limb.setDressing(0);
            limb.setRecoveryTicks(0);
        }
        if ((type == WoundType.FRAGMENTATION && ratio >= 0.18f)
                || (type == WoundType.GUNSHOT && ratio >= 0.4f)) limb.setFragment(true);
        boolean nowDisabled = limb.isDisabled();
        boolean newlyDisabled = !wasDisabled && nowDisabled;

        int stage = stageFor(ratio, type, amount, newlyDisabled);
        int bleedTicks = settings.bleedingEnabled() && !limb.hasTourniquet() ? type.bleedTicksForStage(stage) : 0;
        limb.addWound(new Wound(type, stage, bleedTicks));

        // 2. Organ damage in vital zones.
        Map<Organ, Float> organDamage = new EnumMap<>(Organ.class);
        List<Organ> newlyCritical = new ArrayList<>();
        List<Organ> newlyFailed = new ArrayList<>();
        if (settings.organDamageEnabled() && settings.organDamageMultiplier() > 0f && type.organFactor() > 0f) {
            switch (part) {
                case HEAD -> applyOrganDamage(state, Organ.BRAIN, amount * BRAIN_FACTOR, type, settings,
                        organDamage, newlyCritical, newlyFailed);
                case THORAX -> {
                    // Hit location roll: the bullet primarily strikes either the heart or the lungs;
                    // the other organ only takes a smaller collateral share.
                    boolean heartHit = organRoll < HEART_HIT_CHANCE;
                    Organ primary = heartHit ? Organ.HEART : Organ.LUNGS;
                    Organ secondary = heartHit ? Organ.LUNGS : Organ.HEART;
                    float primaryFactor = heartHit ? HEART_FACTOR : LUNG_FACTOR;
                    float secondaryFactor = heartHit
                            ? LUNG_FACTOR * LUNG_SECONDARY_FACTOR
                            : HEART_FACTOR * HEART_SECONDARY_FACTOR;
                    applyOrganDamage(state, primary, amount * primaryFactor, type, settings,
                            organDamage, newlyCritical, newlyFailed);
                    applyOrganDamage(state, secondary, amount * secondaryFactor, type, settings,
                            organDamage, newlyCritical, newlyFailed);
                }
                case STOMACH -> applyOrganDamage(state, Organ.LIVER, amount * LIVER_FACTOR, type, settings,
                        organDamage, newlyCritical, newlyFailed);
                default -> {
                    // Arms and legs contain no tracked vital organs.
                }
            }
        }

        // 3. Immediate pain and combat shock.
        float rawPain = amount * type.painOnHit() * settings.painMultiplier();
        if (newlyDisabled) {
            rawPain += 10.0f;
        }
        if (part == BodyPart.HEAD) {
            rawPain *= 1.1f;
        }
        rawPain += newlyFailed.size() * FAILED_ORGAN_PAIN + newlyCritical.size() * CRITICAL_ORGAN_PAIN;
        if ((part.isArm() || part.isLeg()) && stage == 3 && (type == WoundType.BLUNT
                || (type == WoundType.GUNSHOT && ratio >= 0.65f) || type == WoundType.FRAGMENTATION)) {
            limb.addWound(Wound.of(WoundType.FRACTURE, 2));
            rawPain += 4;
        }
        state.addPain(rawPain * (state.analgesic() ? 0.4f : 1f));

        float rawShock = amount * type.shockOnHit() * settings.shockMultiplier();
        if (nowDisabled && (part == BodyPart.HEAD || part == BodyPart.THORAX)) {
            rawShock = Math.max(rawShock, settings.criticalShockThreshold());
        }
        if (newlyDisabled) {
            rawShock += 6.0f;
        }
        if (part == BodyPart.HEAD) {
            rawShock *= 1.05f;
        }
        rawShock += newlyFailed.size() * FAILED_ORGAN_SHOCK + newlyCritical.size() * CRITICAL_ORGAN_SHOCK;
        state.addShock(rawShock);

        // 4. Eye trauma (head hits only, never while both eyes are already lost).
        EyeSide injuredEye = null;
        EyeCondition newEyeCondition = null;
        // Only a traced face intersection supplies a side. Never redirect to the other eye.
        if (part == BodyPart.HEAD && hitSide != null && settings.eyeDamageEnabled()
                && settings.eyeDamageMultiplier() > 0 && type != WoundType.BLUNT) {
            EyeCondition before = state.getEye(hitSide);
            if (before == EyeCondition.HEALTHY || before == EyeCondition.IRRITATED) {
                float injury = amount * settings.eyeDamageMultiplier();
                EyeCondition after = newlyDisabled || injury >= maxHealth * (before == EyeCondition.IRRITATED ? .25f : .50f)
                        ? EyeCondition.BLIND : EyeCondition.IRRITATED;
                if (after != before) {
                    state.setEye(hitSide, after);
                    injuredEye = hitSide;
                    newEyeCondition = after;
                    state.addPain(after.painContribution() + (after == EyeCondition.BLIND ? 3f : 0f));
                    state.addShock(after == EyeCondition.BLIND ? 8f : 3f);
                }
            }
        }

        float painAfter = state.getPain();
        float shockAfter = state.getShock();
        float effectivePainAdded = painAfter - painBefore;
        float effectiveShockAdded = shockAfter - shockBefore;

        // 5. Critical condition (severe blood loss, failed organ or maximum shock). It takes
        // priority over an ordinary faint and sets its own death countdown.
        boolean enteredCritical = false;
        boolean fainted = false;
        if (settings.unconsciousnessEnabled() && state.isPhysiologicallyCritical(settings)) {
            if (!wasCritical) {
                state.setCriticalTicks(settings.criticalBleedoutTicks());
                state.setUnconscious(true);
                // Critical condition has its own death countdown; the ordinary recovery timer is cancelled.
                state.setUnconsciousTicks(0);
                state.setUnconsciousCooldown(Math.max(state.getUnconsciousCooldown(), 100));
                enteredCritical = true;
            } else {
                state.setUnconscious(true);
                state.setUnconsciousTicks(0);
            }
        } else if (settings.unconsciousnessEnabled() && !wasUnconscious && !state.isCritical()
                && state.getUnconsciousCooldown() <= 0) {
            // 6. Ordinary shock faint: recovers on its own after 30-90 s. Fainting is deliberately
            // conservative - pain must exceed faintThreshold, the shock excess starts only at 65,
            // every term is halved versus the first v2.1 tuning and the roll is capped at 75%, so
            // a couple of rifle hits rarely knock the player out.
            float painExcess = Math.max(0f, painAfter - settings.faintThreshold());
            float shockExcess = Math.max(0f, shockAfter - 65.0f) * 0.4f;
            if (painExcess > 0f || shockExcess > 0f) {
                float chance = painExcess / 90.0f
                        + shockExcess / 90.0f
                        + (type.faintFactor() * amount / 90.0f)
                        + (newlyDisabled ? 0.08f : 0f)
                        + (newEyeCondition == EyeCondition.BLIND ? 0.08f : 0f);
                if (part.isVital() && stage >= 3) {
                    chance += 0.06f;
                }
                if (part == BodyPart.HEAD && newlyDisabled) {
                    chance += 0.10f;
                }
                chance = Math.max(0f, Math.min(0.75f, chance * settings.faintChanceMultiplier()));
                if (faintRoll < chance) {
                    state.setUnconscious(true);
                    // Ordinary faints recover on their own after 30-90 seconds unless revived or
                    // unless blood loss / organ failure turns the state critical first.
                    state.setUnconsciousTicks(FaintRules.recoveryTicks(recoveryRoll));
                    state.setUnconsciousCooldown(Math.max(state.getUnconsciousCooldown(), 100));
                    fainted = true;
                }
            }
        }

        state.markDamaged();
        state.touch();

        return new HitOutcome(
                part, type, stage, incomingDamage, limbDamage,
                healthBefore, limb.getHealth(), wasDisabled, nowDisabled,
                Math.max(0f, effectivePainAdded), painAfter,
                Math.max(0f, effectiveShockAdded), shockAfter,
                bleedTicks,
                injuredEye, newEyeCondition,
                fainted, enteredCritical,
                organDamage, newlyCritical, newlyFailed,
                false
        );
    }

    private static void applyOrganDamage(PlayerWounds state, Organ organ, float scaledAmount, WoundType type,
                                         DamageSettings settings, Map<Organ, Float> organDamage,
                                         List<Organ> newlyCritical, List<Organ> newlyFailed) {
        float requested = scaledAmount * type.organFactor() * settings.organDamageMultiplier();
        if (!(requested > 0f)) {
            return;
        }
        float before = state.getOrganHealth(organ);
        boolean wasFailed = state.isOrganFailed(organ);
        boolean wasCritical = state.isOrganCritical(organ);
        float removed = state.damageOrgan(organ, requested);
        if (removed <= 0f) {
            return;
        }
        organDamage.merge(organ, removed, Float::sum);
        boolean nowFailed = state.isOrganFailed(organ);
        boolean nowCritical = state.isOrganCritical(organ);
        if (!wasFailed && nowFailed) {
            newlyFailed.add(organ);
        } else if (!wasFailed && !wasCritical && nowCritical) {
            newlyCritical.add(organ);
        }
    }

    private static int stageFor(float ratio, WoundType type, float amount, boolean newlyDisabled) {
        int stage;
        if (ratio >= 0.5f) {
            stage = 3;
        } else if (ratio >= 0.22f) {
            stage = 2;
        } else {
            stage = 1;
        }
        if (newlyDisabled) {
            stage = 3;
        } else if ((type == WoundType.GUNSHOT || type == WoundType.THROUGH_WOUND || type == WoundType.BUCKSHOT)
                && amount >= 5.0f) {
            stage = Math.max(stage, 2);
        }
        return stage;
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
