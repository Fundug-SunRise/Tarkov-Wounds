package com.tarkovwounds.core;

import java.util.List;
import java.util.Map;

/**
 * Result of applying one damage event to {@link PlayerWounds}.
 * {@code injuredEye} and {@code newEyeCondition} are null when no eye changed.
 * {@code organDamage} maps affected organs to the actual health removed; the two organ lists
 * contain organs that crossed into the critical zone or failed during this hit.
 */
public record HitOutcome(
        BodyPart part,
        WoundType type,
        int woundStage,
        float incomingDamage,
        float limbDamage,
        float healthBefore,
        float healthAfter,
        boolean wasDisabled,
        boolean nowDisabled,
        float painAdded,
        float painAfter,
        float shockAdded,
        float shockAfter,
        int bleedTicksAdded,
        EyeSide injuredEye,
        EyeCondition newEyeCondition,
        boolean fainted,
        boolean enteredCritical,
        Map<Organ, Float> organDamage,
        List<Organ> newlyCriticalOrgans,
        List<Organ> newlyFailedOrgans,
        boolean ignored
) {
    public HitOutcome {
        organDamage = Map.copyOf(organDamage);
        newlyCriticalOrgans = List.copyOf(newlyCriticalOrgans);
        newlyFailedOrgans = List.copyOf(newlyFailedOrgans);
    }

    public boolean newlyDisabled() {
        return !wasDisabled && nowDisabled;
    }

    public boolean eyeInjured() {
        return injuredEye != null && newEyeCondition != null;
    }

    public boolean eyeBecameBlind() {
        return eyeInjured() && newEyeCondition == EyeCondition.BLIND;
    }

    public boolean organInjured() {
        return !organDamage.isEmpty();
    }

    /** True when the player collapsed for any reason (ordinary faint or critical condition). */
    public boolean collapsed() {
        return fainted || enteredCritical;
    }

    public static HitOutcome ignored(BodyPart part, WoundType type, float incomingDamage) {
        return new HitOutcome(part, type, 0, incomingDamage, 0f, 0f, 0f, false, false,
                0f, 0f, 0f, 0f, 0, null, null, false, false,
                Map.of(), List.of(), List.of(), true);
    }
}
