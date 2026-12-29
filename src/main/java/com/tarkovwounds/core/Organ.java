package com.tarkovwounds.core;

import java.util.Locale;
import java.util.Optional;

/**
 * Vital organs tracked separately from limb health. Organs are damaged by hits to their
 * associated body zone and by systemic effects (poison, drowning, starvation, shock).
 * A failed organ (health &lt;= 0) is a critical condition that requires stabilization and kills the
 * player when the critical countdown runs out.
 */
public enum Organ {
    BRAIN("brain", BodyPart.HEAD),
    HEART("heart", BodyPart.THORAX),
    LUNGS("lungs", BodyPart.THORAX),
    LIVER("liver", BodyPart.STOMACH);

    public static final float MAX_HEALTH = 100.0f;
    /** Below this value the organ is shown as critical on the HUD. */
    public static final float CRITICAL_THRESHOLD = 30.0f;
    /** Below this value the organ is shown as damaged on the HUD. */
    public static final float DAMAGED_THRESHOLD = 60.0f;

    private final String id;
    private final BodyPart part;

    Organ(String id, BodyPart part) {
        this.id = id;
        this.part = part;
    }

    public String id() {
        return id;
    }

    public BodyPart part() {
        return part;
    }

    public String translationKey() {
        return "organ.tarkovwounds." + id;
    }

    public static Optional<Organ> fromId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        String normalized = id.toLowerCase(Locale.ROOT);
        for (Organ organ : values()) {
            if (organ.id.equals(normalized) || organ.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                return Optional.of(organ);
            }
        }
        return Optional.empty();
    }
}
