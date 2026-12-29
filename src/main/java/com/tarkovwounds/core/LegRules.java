package com.tarkovwounds.core;

/** Leg wounds limit speed independently from the fracture jump restriction. */
public final class LegRules {
    /** Speed modifier for one disabled (0 HP) leg. */
    public static final double ONE_LEG_PENALTY = -0.55;
    /** Speed modifier when both legs are disabled: the player just crawls. */
    public static final double CRAWL_PENALTY = -0.92;
    /** Extra speed modifier for an untreated leg fracture. */
    public static final double LEG_FRACTURE_PENALTY = -0.20;
    /** Speed modifier per fully damaged (but still working) leg; scaled by the missing health fraction. */
    public static final double LEG_DAMAGE_PENALTY = -0.35;
    /** Hard cap for one disabled leg + other leg damage + fracture. */
    public static final double MAX_DISABLED_LEG_PENALTY = -0.95;
    /** Hard cap for damaged (not disabled) legs + fracture. */
    public static final double MAX_DAMAGED_LEGS_PENALTY = -0.60;

    /** Missing health fraction above which sprinting is no longer allowed. */
    public static final float SPRINT_BAN_DAMAGE = 0.20f;

    private LegRules() {
    }

    /** True when both legs are disabled (0 HP): the player can only crawl. */
    public static boolean isCrawling(PlayerWounds state) {
        return state != null && state.isBothLegsDisabled();
    }

    /** True when leg injuries forbid sprinting: any disabled leg, a fracture or >20% missing leg health. */
    public static boolean bansSprint(PlayerWounds state) {
        if (state == null) {
            return false;
        }
        if (state.isAnyLegDisabled() || state.hasLegFracture() || state.isOrganCritical(Organ.LUNGS) || state.getBlood() < 35) {
            return true;
        }
        if (state.analgesic()) return false;
        return legDamage(state, BodyPart.RIGHT_LEG) > SPRINT_BAN_DAMAGE
                || legDamage(state, BodyPart.LEFT_LEG) > SPRINT_BAN_DAMAGE;
    }

    /** Missing health fraction (0..1) of a working leg; disabled legs return 0 (counted separately). */
    private static float legDamage(PlayerWounds state, BodyPart leg) {
        LimbState limb = state.getLimb(leg);
        if (limb.isDisabled()) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, 1f - limb.getHealthFraction()));
    }

    /**
     * Additive movement-speed modifier (0 = no penalty). Examples: both legs at half health ->
     * -35%; one leg disabled -> -55%; both legs disabled (crawl) -> -92%.
     */
    public static double speedPenalty(PlayerWounds state) {
        if (state == null) {
            return 0.0;
        }
        int disabled = state.getDisabledLegCount();
        if (disabled >= 2) {
            return CRAWL_PENALTY;
        }
        double penalty = disabled == 1 ? ONE_LEG_PENALTY : 0.0;
        double damage = legDamage(state, BodyPart.LEFT_LEG) + legDamage(state, BodyPart.RIGHT_LEG);
        penalty += damage * LEG_DAMAGE_PENALTY * (state.analgesic() ? 0.45 : 1);
        if (state.getBlood() < 50) penalty -= (50 - state.getBlood()) * 0.004;
        if (state.isOrganDamaged(Organ.LUNGS) || state.isOrganCritical(Organ.LUNGS)) penalty -= 0.12;
        if (state.hasLegFracture()) {
            penalty += LEG_FRACTURE_PENALTY;
        }
        return disabled == 1
                ? Math.max(penalty, MAX_DISABLED_LEG_PENALTY)
                : Math.max(penalty, MAX_DAMAGED_LEGS_PENALTY);
    }

    public static float jumpMultiplier(PlayerWounds state) {
        return state != null && state.hasLegFracture() ? 0f : 1f;
    }
}
