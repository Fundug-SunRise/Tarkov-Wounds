package com.tarkovwounds.core;

import java.util.Locale;
import java.util.Optional;

public enum EyeCondition {
    HEALTHY("healthy", 0.0f, 0.0f),
    /** Bloody/irritated eye: red haze on that eye's half of the screen, mild pain. */
    IRRITATED("irritated", 0.38f, 3.0f),
    /** Lost eye: that half of the screen is black. Both eyes blind means total blackout. */
    BLIND("blind", 1.0f, 5.0f),
    SCARRED("scarred", 0.15f, 0.0f);

    private final String id;
    private final float obscuration;
    private final float painContribution;

    EyeCondition(String id, float obscuration, float painContribution) {
        this.id = id;
        this.obscuration = obscuration;
        this.painContribution = painContribution;
    }

    public String id() {
        return id;
    }

    /** 0 = clear, 1 = completely blind for this eye. Used by the client overlay. */
    public float obscuration() {
        return obscuration;
    }

    public float painContribution() {
        return painContribution;
    }

    public String translationKey() {
        return "eye_condition.tarkovwounds." + id;
    }

    public static Optional<EyeCondition> fromId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        String normalized = id.toLowerCase(Locale.ROOT);
        for (EyeCondition condition : values()) {
            if (condition.id.equals(normalized)) {
                return Optional.of(condition);
            }
        }
        return Optional.empty();
    }
}
