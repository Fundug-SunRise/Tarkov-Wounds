package com.tarkovwounds.core;

/**
 * Pure geometry rules for perforating (through-and-through) projectiles: where the bullet
 * exits and how much energy it has left for the exit wound.
 */
public final class WoundPath {
    /** Fraction of the bullet damage that is applied to the exit zone. */
    public static final float EXIT_DAMAGE_FRACTION = 0.55f;

    private WoundPath() {
    }

    /**
     * Determines the secondary body zone for a through-and-through hit.
     *
     * @param entry entry body part
     * @param roll  deterministic roll in [0, 1)
     * @return exit body part, or null when a perforating hit should not create a second wound
     *         (currently only head hits, where the primary wound is already severe enough)
     */
    public static BodyPart exitPart(BodyPart entry, float roll) {
        if (entry == null) {
            return null;
        }
        float r = roll;
        if (Float.isNaN(r)) {
            r = 0.5f;
        }
        r = Math.max(0f, Math.min(0.9999f, r));
        return switch (entry) {
            case HEAD -> null;
            case THORAX -> r < 0.55f ? BodyPart.STOMACH : (r < 0.80f ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM);
            case STOMACH -> r < 0.50f ? BodyPart.THORAX : (r < 0.80f ? BodyPart.RIGHT_LEG : BodyPart.LEFT_LEG);
            case RIGHT_ARM, LEFT_ARM -> BodyPart.THORAX;
            case RIGHT_LEG -> BodyPart.LEFT_LEG;
            case LEFT_LEG -> BodyPart.RIGHT_LEG;
        };
    }
}
