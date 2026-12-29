package com.tarkovwounds.server;

import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.ArmorRules;
import com.tarkovwounds.core.BodyPart;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Maps vanilla armor pieces worn by a player to the {@link ArmorRules} tiers used by the
 * wound engine: iron = tier 1, diamond = tier 2, netherite = tier 3, anything else = tier 0.
 *
 * <p>Coverage follows the vanilla slot that protects a body zone: helmet for the head,
 * chestplate for the thorax, stomach and both arms, leggings for both legs. Boots are not
 * tracked (legs are covered by leggings only).</p>
 */
public final class ArmorProtection {
    private ArmorProtection() {
    }

    /** Vanilla equipment slot whose piece protects the given body part. */
    public static EquipmentSlot slotFor(BodyPart part) {
        return switch (part) {
            case HEAD -> EquipmentSlot.HEAD;
            case THORAX, STOMACH, RIGHT_ARM, LEFT_ARM -> EquipmentSlot.CHEST;
            case RIGHT_LEG, LEFT_LEG -> EquipmentSlot.LEGS;
        };
    }

    /** Armor tier of a single item stack: 1 iron, 2 diamond, 3 netherite, 0 anything else. */
    public static int tierOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return ArmorRules.TIER_NONE;
        }
        if (stack.is(Items.NETHERITE_HELMET) || stack.is(Items.NETHERITE_CHESTPLATE)
                || stack.is(Items.NETHERITE_LEGGINGS) || stack.is(Items.NETHERITE_BOOTS)) {
            return ArmorRules.TIER_NETHERITE;
        }
        if (stack.is(Items.DIAMOND_HELMET) || stack.is(Items.DIAMOND_CHESTPLATE)
                || stack.is(Items.DIAMOND_LEGGINGS) || stack.is(Items.DIAMOND_BOOTS)) {
            return ArmorRules.TIER_DIAMOND;
        }
        if (stack.is(Items.IRON_HELMET) || stack.is(Items.IRON_CHESTPLATE)
                || stack.is(Items.IRON_LEGGINGS) || stack.is(Items.IRON_BOOTS)) {
            return ArmorRules.TIER_IRON;
        }
        return ArmorRules.TIER_NONE;
    }

    /** Armor tier worn on the slot covering {@code part} (0 when nothing relevant is worn). */
    public static int tierFor(LivingEntity entity, BodyPart part) {
        if (entity == null || part == null) {
            return ArmorRules.TIER_NONE;
        }
        return tierOf(entity.getItemBySlot(slotFor(part)));
    }

    /**
     * Damage multiplier for a hit on {@code part}, read from the configured tier reductions.
     * Returns 1.0 when armor protection is disabled or no protecting piece is worn.
     */
    public static float damageMultiplier(LivingEntity entity, BodyPart part) {
        if (!TarkovConfig.ARMOR_ENABLED.get()) {
            return 1f;
        }
        int tier = tierFor(entity, part);
        if (tier == ArmorRules.TIER_NONE) {
            return 1f;
        }
        return ArmorRules.damageMultiplier(tier,
                TarkovConfig.ARMOR_IRON_REDUCTION.get().floatValue(),
                TarkovConfig.ARMOR_DIAMOND_REDUCTION.get().floatValue(),
                TarkovConfig.ARMOR_NETHERITE_REDUCTION.get().floatValue());
    }
}
