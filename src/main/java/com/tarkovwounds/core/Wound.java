package com.tarkovwounds.core;

/**
 * One wound on one body part. Immutable and cheap to copy.
 *
 * @param type       wound family (determines texture set, pain and bleeding profile)
 * @param stage      visual/logic stage, 1..3
 * @param bleedTicks remaining active bleeding time in ticks; 0 means clotted/not bleeding
 */
public record Wound(WoundType type, int stage, int bleedTicks) {
    public Wound {
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        stage = Math.max(1, Math.min(WoundType.MAX_STAGE, stage));
        bleedTicks = Math.max(0, bleedTicks);
    }

    public static Wound of(WoundType type, int stage) {
        return new Wound(type, stage, 0);
    }

    public boolean isBleeding() {
        return bleedTicks > 0;
    }

    public float continuousPain() {
        return type.continuousPain() * stage;
    }

    /** Higher value wins when the HUD selects the decal shown on a body part. */
    public int displayPriority() {
        return type.overlayPriority() * 10 + stage;
    }

    public Wound withBleedTicks(int ticks) {
        return new Wound(type, stage, ticks);
    }

    public Wound withStage(int newStage) {
        return new Wound(type, newStage, bleedTicks);
    }

    public Wound stoppedBleeding() {
        return new Wound(type, stage, 0);
    }

    /** Combines two wounds of the same family: worst stage and longest remaining bleeding. */
    public Wound merge(Wound other) {
        if (other == null || other.type != this.type) {
            return this;
        }
        return new Wound(type, Math.max(stage, other.stage), Math.max(bleedTicks, other.bleedTicks));
    }
}
