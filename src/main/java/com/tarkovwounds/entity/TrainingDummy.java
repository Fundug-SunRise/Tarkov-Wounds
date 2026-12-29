package com.tarkovwounds.entity;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

import java.util.Locale;

/**
 * Shootable training dummy ("Манекен"): a stationary black-and-orange test mannequin.
 *
 * <p>It has no AI, cannot move, be pushed or despawn, and takes every hit as plain HP loss
 * (invulnerability frames are ignored so each TACZ bullet counts). Its name tag shows the
 * remaining HP ("Манекен 87/100"); at 0 HP it "breaks" with a sound and particles and is
 * immediately restored to full health, so it can be used as a permanent shooting target.
 * Only players are handled by the mod's physiology rules; the dummy uses ordinary health.</p>
 */
public class TrainingDummy extends PathfinderMob {
    public static final float MAX_HEALTH = 100.0f;
    public static final String HP_KEY = "DummyHealth";

    public TrainingDummy(EntityType<? extends TrainingDummy> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        refreshNameTag();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, MAX_HEALTH)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.MOVEMENT_SPEED, 0.0)
                .add(Attributes.FOLLOW_RANGE, 0.0)
                .add(Attributes.ARMOR, 0.0);
    }

    // ------------------------------------------------------------------ no AI / immovable

    @Override
    protected void registerGoals() {
        // No goals: the dummy never moves, attacks or looks around.
    }

    @Override
    public void checkDespawn() {
        // Never despawn.
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean requiresCustomPersistence() {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void pushEntities() {
        // Other entities do not push the dummy.
    }

    @Override
    public void push(Entity entity) {
        // Never pushed by players, mobs or projectiles.
    }

    @Override
    public boolean canBeCollidedWith() {
        return true;
    }

    @Override
    public boolean isPickable() {
        return !this.isRemoved();
    }

    // ------------------------------------------------------------------ damage

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide) {
            return false;
        }
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            // /kill and similar: let the dummy be removed normally.
            this.discard();
            return true;
        }
        if (this.isInvulnerableTo(source) || !(amount > 0.0f) || Float.isNaN(amount)) {
            return false;
        }
        float next = Math.max(0.0f, this.getHealth() - amount);
        if (next <= 0.0f) {
            breakAndReset(source);
        } else {
            this.setHealth(next);
            this.playSound(this.getHurtSound(source), 1.0f, 0.9f + this.random.nextFloat() * 0.2f);
            this.refreshNameTag();
        }
        return true;
    }

    /** The dummy "breaks" (sound + particles) and is restored to full health instead of dying. */
    private void breakAndReset(DamageSource source) {
        this.setHealth(this.getMaxHealth());
        this.playSound(SoundEvents.ARMOR_STAND_BREAK, 1.0f, 0.9f);
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(ParticleTypes.CRIT, this.getX(), this.getY() + 1.0, this.getZ(),
                    18, 0.35, 0.6, 0.35, 0.15);
            serverLevel.sendParticles(ParticleTypes.SMOKE, this.getX(), this.getY() + 1.0, this.getZ(),
                    8, 0.25, 0.5, 0.25, 0.02);
        }
        this.refreshNameTag();
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return source.is(DamageTypeTags.IS_FALL) || super.isInvulnerableTo(source);
    }

    @Override
    public void die(DamageSource source) {
        // Never removed by damage: hurt() resets the dummy instead.
    }

    // ------------------------------------------------------------------ name tag with HP

    /** Rebuilds the custom name "Манекен 87/100" from the current health. */
    public void refreshNameTag() {
        int hp = (int) Math.ceil(Math.max(0.0f, this.getHealth()));
        int max = (int) Math.ceil(this.getMaxHealth());
        Component hpText = Component.literal(String.format(Locale.ROOT, "%d/%d", hp, max));
        this.setCustomName(Component.translatable("entity.tarkovwounds.training_dummy").append(" ").append(hpText));
        this.setCustomNameVisible(true);
    }

    // ------------------------------------------------------------------ sounds

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.ARMOR_STAND_HIT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ARMOR_STAND_BREAK;
    }

    @Override
    protected void playStepSound(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        // Silent steps.
    }

    @Override
    public SoundEvent getAmbientSound() {
        return null;
    }

    // ------------------------------------------------------------------ serialization

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.contains(HP_KEY)) {
            this.setHealth(compound.getFloat(HP_KEY));
        }
        refreshNameTag();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putFloat(HP_KEY, this.getHealth());
    }
}
