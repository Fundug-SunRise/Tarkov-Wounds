package com.tarkovwounds.core;

import java.util.Locale;
import java.util.Optional;

/**
 * Wound families. Every family has its own HUD decal set (three stages), pain profile,
 * bleeding/blood-loss profile, organ-damage factor, shock factor and eye-damage chance.
 */
public enum WoundType {
    // painOnHit was lowered in v2.1 (gunshot 3.6 -> 2.0, i.e. roughly 55% of the old gain) so pain
    // builds up at a playable pace instead of peaking after two hits.
    BLUNT("blunt", 0.8f, 0f, 0.5f, 0.25f, 0.8f, 10, 0.00f, 0.80f, 1.0f),
    LACERATION("laceration", 1.0f, 140f, 1.2f, 0.35f, 0.7f, 30, 0.14f, 0.50f, 1.3f),
    GUNSHOT("gunshot", 2.0f, 220f, 2.2f, 0.55f, 1.5f, 50, 0.30f, 1.00f, 2.2f),
    FRACTURE("fracture", 1.5f, 0f, 1.8f, 0.15f, 1.2f, 40, 0.00f, 0.40f, 2.0f),
    BURN("burn", 1.8f, 0f, 2.6f, 0.30f, 1.3f, 25, 0.00f, 0.70f, 2.8f),
    THROUGH_WOUND("through_wound", 2.3f, 300f, 2.6f, 0.50f, 1.7f, 55, 0.42f, 1.25f, 2.5f),
    FRAGMENTATION("fragmentation", 1.8f, 200f, 1.8f, 0.35f, 1.3f, 45, 0.28f, 1.05f, 2.2f),
    BUCKSHOT("buckshot", 1.6f, 180f, 1.3f, 0.40f, 1.0f, 35, 0.25f, 0.90f, 1.8f);

    public static final int MAX_STAGE = 3;

    private final String id;
    private final float painOnHit;
    private final float bleedTicksBase;
    private final float continuousPain;
    private final float eyeDamageChance;
    private final float faintFactor;
    private final int overlayPriority;
    private final float bloodLossPerSecond;
    private final float organFactor;
    private final float shockOnHit;

    WoundType(String id, float painOnHit, float bleedTicksBase, float continuousPain,
              float eyeDamageChance, float faintFactor, int overlayPriority,
              float bloodLossPerSecond, float organFactor, float shockOnHit) {
        this.id = id;
        this.painOnHit = painOnHit;
        this.bleedTicksBase = bleedTicksBase;
        this.continuousPain = continuousPain;
        this.eyeDamageChance = eyeDamageChance;
        this.faintFactor = faintFactor;
        this.overlayPriority = overlayPriority;
        this.bloodLossPerSecond = bloodLossPerSecond;
        this.organFactor = organFactor;
        this.shockOnHit = shockOnHit;
    }

    public String id() {
        return id;
    }

    /** Pain multiplier applied to incoming damage at the moment of the hit. */
    public float painOnHit() {
        return painOnHit;
    }

    /** Baseline natural-clotting duration in ticks for a stage-1 wound. Zero means this family does not bleed externally. */
    public float bleedTicksBase() {
        return bleedTicksBase;
    }

    public boolean canBleed() {
        return bleedTicksBase > 0f;
    }

    /** Chronic pain contributed by every wound stage while it is present. */
    public float continuousPain() {
        return continuousPain;
    }

    public float eyeDamageChance() {
        return eyeDamageChance;
    }

    public float faintFactor() {
        return faintFactor;
    }

    public int overlayPriority() {
        return overlayPriority;
    }

    /** Blood loss in percent of total blood volume per second while a stage-1 wound is actively bleeding. */
    public float bloodLossPerSecond() {
        return bloodLossPerSecond;
    }

    /** Multiplier for damage dealt to organs in the hit zone. */
    public float organFactor() {
        return organFactor;
    }

    /** Multiplier for combat shock gained at the moment of the hit. */
    public float shockOnHit() {
        return shockOnHit;
    }

    public int bleedTicksForStage(int stage) {
        if (!canBleed()) {
            return 0;
        }
        int clamped = Math.max(1, Math.min(MAX_STAGE, stage));
        float multiplier = switch (clamped) {
            case 1 -> 1.0f;
            case 2 -> 2.2f;
            default -> 4.0f;
        };
        return Math.round(bleedTicksBase * multiplier);
    }

    /**
     * Active blood loss in percent per second for a wound of the given stage.
     * Zero for wound families that do not bleed externally (blunt, fracture, burn).
     */
    public float bloodLossForStage(int stage) {
        if (!canBleed()) {
            return 0f;
        }
        int clamped = Math.max(1, Math.min(MAX_STAGE, stage));
        float multiplier = switch (clamped) {
            case 1 -> 1.0f;
            case 2 -> 1.8f;
            default -> 2.8f;
        };
        return bloodLossPerSecond * multiplier;
    }

    public String translationKey() {
        return "wound.tarkovwounds." + id;
    }

    public String overlayTexture(int stage) {
        int clamped = Math.max(1, Math.min(MAX_STAGE, stage));
        return "textures/gui/doll/wound_" + id + "_" + clamped + ".png";
    }

    public static Optional<WoundType> fromId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        String normalized = id.toLowerCase(Locale.ROOT);
        for (WoundType type : values()) {
            if (type.id.equals(normalized) || type.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
