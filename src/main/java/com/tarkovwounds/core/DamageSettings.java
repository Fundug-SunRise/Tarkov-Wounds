package com.tarkovwounds.core;

/**
 * Immutable balance snapshot used by the pure damage engine. The server builds it from the
 * NeoForge config, while tests construct custom variants without touching Minecraft.
 */
public record DamageSettings(
        boolean enabled,
        // limbs
        float limbHealthMultiplier,
        float limbDamageMultiplier,
        // pain & shock
        float painMultiplier,
        float painDecayPerTick,
        float faintThreshold,
        float faintChanceMultiplier,
        float shockMultiplier,
        float shockDecayPerTick,
        float criticalShockThreshold,
        boolean unconsciousnessEnabled,
        // eyes
        boolean eyeDamageEnabled,
        float eyeDamageMultiplier,
        // blood
        boolean bleedingEnabled,
        float bloodLossMultiplier,
        boolean naturalBloodRegenEnabled,
        float naturalBloodRegenPerTick,
        float criticalBloodThreshold,
        int criticalBleedoutTicks,
        // organs
        boolean organDamageEnabled,
        float organDamageMultiplier,
        // limb regeneration
        boolean naturalRegenEnabled,
        float naturalRegenPerTick,
        int regenDelayTicks,
        // integration
        boolean taczIntegrationEnabled,
        float taczDamageMultiplier,
        boolean vanillaIntegrationEnabled
) {
    /** Natural regeneration never raises blood above this percentage; transfusions/saline are needed for more. */
    public static final float NATURAL_BLOOD_CAP = 75.0f;

    public DamageSettings {
        limbHealthMultiplier = clamp(limbHealthMultiplier, 0.25f, 5.0f);
        limbDamageMultiplier = clamp(limbDamageMultiplier, 0.0f, 5.0f);
        painMultiplier = clamp(painMultiplier, 0.0f, 5.0f);
        painDecayPerTick = clamp(painDecayPerTick, 0.001f, 2.0f);
        faintThreshold = clamp(faintThreshold, 10.0f, 110.0f);
        faintChanceMultiplier = clamp(faintChanceMultiplier, 0.0f, 5.0f);
        shockMultiplier = clamp(shockMultiplier, 0.0f, 5.0f);
        shockDecayPerTick = clamp(shockDecayPerTick, 0.001f, 2.0f);
        criticalShockThreshold = clamp(criticalShockThreshold, 20.0f, 100.0f);
        eyeDamageMultiplier = clamp(eyeDamageMultiplier, 0.0f, 5.0f);
        bloodLossMultiplier = clamp(bloodLossMultiplier, 0.0f, 5.0f);
        naturalBloodRegenPerTick = clamp(naturalBloodRegenPerTick, 0.0f, 1.0f);
        criticalBloodThreshold = clamp(criticalBloodThreshold, 1.0f, 50.0f);
        criticalBleedoutTicks = Math.max(40, Math.min(12000, criticalBleedoutTicks));
        organDamageMultiplier = clamp(organDamageMultiplier, 0.0f, 5.0f);
        naturalRegenPerTick = clamp(naturalRegenPerTick, 0.0f, 1.0f);
        regenDelayTicks = Math.max(0, regenDelayTicks);
        taczDamageMultiplier = clamp(taczDamageMultiplier, 0.0f, 5.0f);
    }

    public static DamageSettings defaults() {
        return new DamageSettings(
                true,
                1.0f,
                1.0f,
                1.0f,
                0.07f,
                55.0f,
                1.0f,
                1.0f,
                0.08f,
                100.0f,
                true,
                true,
                1.0f,
                true,
                1.0f,
                true,
                0.01f,
                18.0f,
                600,
                true,
                1.0f,
                true,
                0.012f,
                100,
                true,
                1.0f,
                true
        );
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
