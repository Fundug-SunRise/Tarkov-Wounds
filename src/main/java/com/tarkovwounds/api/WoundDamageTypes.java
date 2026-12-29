package com.tarkovwounds.api;

import com.tarkovwounds.TarkovWounds;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

/**
 * Custom damage types used for the only vanilla-health deaths in the physiology system:
 * exsanguination (blood reaches 0%) and critical organ failure (death countdown expires).
 * Their data files live in {@code data/tarkovwounds/damage_type/} and vanilla damage tags
 * make them bypass armor, shields, resistances, cooldowns and invulnerability frames.
 */
public final class WoundDamageTypes {
    public static final ResourceKey<DamageType> BLOOD_LOSS = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "blood_loss"));
    public static final ResourceKey<DamageType> ORGAN_FAILURE = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "organ_failure"));
    /** Self-inflicted death while downed: the player held the jump key to give up. */
    public static final ResourceKey<DamageType> GIVE_UP = ResourceKey.create(
            Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "give_up"));

    private WoundDamageTypes() {
    }

    /** True for our own lethal finishing damage, which must pass through to vanilla health. */
    public static boolean isFatalWoundDamage(DamageSource source) {
        if (source == null) {
            return false;
        }
        return source.is(BLOOD_LOSS) || source.is(ORGAN_FAILURE) || source.is(GIVE_UP);
    }
}
