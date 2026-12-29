package com.tarkovwounds.core;

import java.util.Locale;
import java.util.Optional;

public enum EyeSide {
    LEFT("left"),
    RIGHT("right");

    private final String id;

    EyeSide(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public EyeSide opposite() {
        return this == LEFT ? RIGHT : LEFT;
    }

    public String translationKey() {
        return "eye.tarkovwounds." + id;
    }

    public static Optional<EyeSide> fromId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        String normalized = id.toLowerCase(Locale.ROOT);
        for (EyeSide side : values()) {
            if (side.id.equals(normalized)) {
                return Optional.of(side);
            }
        }
        return Optional.empty();
    }
}
