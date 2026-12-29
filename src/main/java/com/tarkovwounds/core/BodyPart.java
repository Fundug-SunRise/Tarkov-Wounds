package com.tarkovwounds.core;

import java.util.Locale;
import java.util.Optional;

/**
 * The seven Tarkov-style body zones tracked for every player.
 * Pure Java on purpose: the core model is unit-testable without Minecraft.
 */
public enum BodyPart {
    HEAD("head", 12.0f, Kind.HEAD),
    THORAX("thorax", 32.0f, Kind.TORSO),
    STOMACH("stomach", 24.0f, Kind.TORSO),
    RIGHT_ARM("right_arm", 18.0f, Kind.ARM),
    LEFT_ARM("left_arm", 18.0f, Kind.ARM),
    RIGHT_LEG("right_leg", 22.0f, Kind.LEG),
    LEFT_LEG("left_leg", 22.0f, Kind.LEG);

    public enum Kind {
        HEAD, TORSO, ARM, LEG
    }

    private final String id;
    private final float defaultMaxHealth;
    private final Kind kind;

    BodyPart(String id, float defaultMaxHealth, Kind kind) {
        this.id = id;
        this.defaultMaxHealth = defaultMaxHealth;
        this.kind = kind;
    }

    public String id() {
        return id;
    }

    public float defaultMaxHealth() {
        return defaultMaxHealth;
    }

    public Kind kind() {
        return kind;
    }

    public boolean isArm() {
        return kind == Kind.ARM;
    }

    public boolean isLeg() {
        return kind == Kind.LEG;
    }

    public boolean isVital() {
        return kind == Kind.HEAD || kind == Kind.TORSO;
    }

    public boolean isRight() {
        return this == RIGHT_ARM || this == RIGHT_LEG;
    }

    public String translationKey() {
        return "part.tarkovwounds." + id;
    }

    public static Optional<BodyPart> fromId(String id) {
        if (id == null) {
            return Optional.empty();
        }
        String normalized = id.toLowerCase(Locale.ROOT);
        for (BodyPart part : values()) {
            if (part.id.equals(normalized) || part.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                return Optional.of(part);
            }
        }
        return Optional.empty();
    }
}
