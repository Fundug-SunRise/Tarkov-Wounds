package com.tarkovwounds.core;

/**
 * Body-armor tiers for the physiology model. Vanilla armor pieces map to three tiers:
 * iron = tier 1, diamond = tier 2, netherite = tier 3; anything else (leather, gold,
 * chainmail, turtle, modded) is tier 0 and gives no physiological protection.
 *
 * <p>Only the piece covering the hit zone counts: helmet for the head, chestplate for the
 * thorax/stomach/arms and leggings for the legs. The reduction is applied to the incoming
 * damage before the wound engine runs, so limb, organ, pain, shock and bleeding effects all
 * scale with the protected hit. Default reductions: iron 30%, diamond 45%, netherite 60%.</p>
 */
public final class ArmorRules {
    public static final int TIER_NONE = 0;
    public static final int TIER_IRON = 1;
    public static final int TIER_DIAMOND = 2;
    public static final int TIER_NETHERITE = 3;

    /** Damage can never be reduced below this fraction of the original hit (90% reduction cap). */
    public static final float MIN_DAMAGE_FRACTION = 0.1f;

    private ArmorRules() {
    }

    /**
     * Incoming-damage multiplier for an armor tier.
     *
     * @param tier               armor tier (0 = none, 1 = iron, 2 = diamond, 3 = netherite)
     * @param ironReduction      damage reduction (0..1) for tier 1
     * @param diamondReduction   damage reduction (0..1) for tier 2
     * @param netheriteReduction damage reduction (0..1) for tier 3
     * @return multiplier in [0.1, 1.0] applied to the hit damage
     */
    public static float damageMultiplier(int tier, float ironReduction, float diamondReduction,
                                         float netheriteReduction) {
        float reduction = switch (tier) {
            case TIER_IRON -> ironReduction;
            case TIER_DIAMOND -> diamondReduction;
            case TIER_NETHERITE -> netheriteReduction;
            default -> 0f;
        };
        if (!(reduction > 0f)) {
            return 1f;
        }
        if (reduction > 1f) {
            reduction = 1f;
        }
        return Math.max(MIN_DAMAGE_FRACTION, 1f - reduction);
    }
}
