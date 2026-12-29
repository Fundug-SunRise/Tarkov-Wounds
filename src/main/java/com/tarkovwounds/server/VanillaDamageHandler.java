package com.tarkovwounds.server;

import com.tarkovwounds.api.HitGeometry;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.api.WoundDamageTypes;
import com.tarkovwounds.compat.TaczDamageGuard;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.DamageSettings;
import com.tarkovwounds.core.EyeSide;
import com.tarkovwounds.core.LimbState;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.core.Wound;
import com.tarkovwounds.core.WoundType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Replaces vanilla health loss with the v2 physiology model.
 *
 * <p>Listens to {@link LivingDamageEvent.Pre} (after armor, enchantments and effects) for every
 * {@link ServerPlayer} and zeroes {@code newDamage} so the vanilla health bar never drops.
 * The hit is classified into a local wound (falls, projectiles, explosions, lightning, fire,
 * cactus, melee) or systemic organ damage (everything else: magic, poison, drowning, freezing,
 * starvation, wither, sonic boom, ...). Only our own fatal damage types
 * ({@link WoundDamageTypes}) and unavoidable damage tagged
 * {@link DamageTypeTags#BYPASSES_INVULNERABILITY} are allowed to reach vanilla health.</p>
 */
public final class VanillaDamageHandler {
    private static final int FIRE_THROTTLE_TICKS = 20;
    private static final int CACTUS_THROTTLE_TICKS = 10;
    /** Squared distance (4 blocks) within which a projectile's position is used as impact point. */
    private static final double PROJECTILE_HIT_RANGE_SQR = 16.0;

    private static final float FALL_MIN_DAMAGE = 3.0f;
    private static final float THROUGH_MIN_DAMAGE = 7.0f;
    private static final float THROUGH_CHANCE = 0.35f;
    private static final double CHEST_FRACTION = 0.65;

    private static final BodyPart[] ALL_PARTS = BodyPart.values();
    private static final BodyPart[] EXPLOSION_PARTS = {
            BodyPart.HEAD, BodyPart.THORAX, BodyPart.STOMACH, BodyPart.RIGHT_ARM,
            BodyPart.LEFT_ARM, BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG
    };
    private static final int[] EXPLOSION_WEIGHTS = {10, 25, 15, 10, 10, 20, 20};
    private static final int EXPLOSION_TOTAL_WEIGHT = 110;
    private static final BodyPart[] LIMB_PARTS = {
            BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM, BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG
    };
    private static final BodyPart[] NON_HEAD_PARTS = {
            BodyPart.THORAX, BodyPart.STOMACH, BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM, BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG
    };

    /** Next game tick at which the player may receive another fire / cactus wound. */
    private static final Map<UUID, Long> FIRE_THROTTLE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> CACTUS_THROTTLE = new ConcurrentHashMap<>();

    private VanillaDamageHandler() {
    }

    static void register(IEventBus gameBus) {
        gameBus.addListener(LivingDamageEvent.Pre.class, VanillaDamageHandler::onLivingDamagePre);
    }

    /** Drops per-player throttle entries on logout. */
    static void clearPlayer(UUID id) {
        FIRE_THROTTLE.remove(id);
        CACTUS_THROTTLE.remove(id);
    }

    /** A local wound hit to apply through {@link ServerWoundHandler#applyResolvedHit}. */
    private record Hit(BodyPart part, WoundType type, float damage, @Nullable EyeSide hitSide) {
    }

    /** Classification result: a local wound, systemic organ damage, or ignore (damage only zeroed). */
    private record Classification(@Nullable Hit hit, boolean systemic) {
        static final Classification IGNORE = new Classification(null, false);
        static final Classification SYSTEMIC = new Classification(null, true);

        static Classification wound(Hit hit) {
            return new Classification(hit, false);
        }
    }

    // NeoForge fires Pre after armor, before absorption. Vanilla receives zero after routing.
    static float absorb(ServerPlayer player, float amount) {
        if (!Float.isFinite(amount) || amount <= 0f) return 0;
        float absorbed = Math.min(amount, player.getAbsorptionAmount());
        if (absorbed > 0) player.setAbsorptionAmount(player.getAbsorptionAmount() - absorbed);
        return amount - absorbed;
    }

    private static void onLivingDamagePre(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        DamageSource source = event.getSource();

        // Our own lethal finishing damage must reach vanilla health untouched.
        if (WoundDamageTypes.isFatalWoundDamage(source)) {
            return;
        }
        // Void, /kill and similar unavoidable damage keep working through vanilla.
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return;
        }
        if (player.isCreative() || player.isSpectator() || !player.isAlive()) {
            return;
        }
        DamageSettings settings = TarkovConfig.settings();
        if (!settings.enabled()) return;
        long gameTime = player.level().getGameTime();
        if (TaczDamageGuard.intercept(player.getId(), gameTime, source, event.getNewDamage())) {
            event.setNewDamage(0f);
            return;
        }
        if (!settings.vanillaIntegrationEnabled()) return;

        if ((source.is(DamageTypeTags.IS_FALL) && event.getNewDamage() < TarkovConfig.TW_MINIMUMFALLDAMAGE.get())
                || (source.is(net.minecraft.world.damagesource.DamageTypes.FLY_INTO_WALL)
                && event.getNewDamage() < TarkovConfig.TW_MINIMUMCOLLISIONDAMAGE.get())) {
            event.setNewDamage(0f);
            return;
        }
        var trace = source.getDirectEntity() instanceof Projectile projectile
                ? com.tarkovwounds.api.BodyTrace.impact(player,projectile) : null;
        float incoming=event.getNewDamage();
        boolean stopped=false;
        if (trace!=null && source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.AbstractArrow
                && TarkovConfig.ARMOR_ENABLED.get() && !source.is(DamageTypeTags.BYPASSES_ARMOR) && incoming>0) {
            var armor=Ballistics.resolve(player,trace.part(),trace,Ballistics.penetration("minecraft:arrow",WoundType.LACERATION));
            incoming=(incoming+event.getContainer().getReduction(
                    net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.ARMOR))*armor.factor();
            stopped=armor.stopped();
        }
        float amount = absorb(player,incoming);
        // From this point on vanilla health loss is always suppressed: the hit is resolved by physiology.
        event.setNewDamage(0f);
        if (!(amount > 0f) || Float.isNaN(amount) || Float.isInfinite(amount)) {
            return;
        }

        Classification classification = classify(player, source, amount, gameTime);
        if (classification.hit() != null) {
            Hit hit = classification.hit();
            if (source.is(DamageTypeTags.IS_FALL) && amount >= 8f) {
                BodyPart other = hit.part() == BodyPart.LEFT_LEG ? BodyPart.RIGHT_LEG : BodyPart.LEFT_LEG;
                ServerWoundHandler.applyVanillaHit(player, hit.part(), amount * 0.60f, hit.type(), null, settings, null);
                ServerWoundHandler.applySecondaryHit(player, other, amount * 0.40f,
                        amount >= 12 ? WoundType.FRACTURE : WoundType.BLUNT, settings);
            } else if (source.is(DamageTypeTags.IS_EXPLOSION) && amount >= 5f) {
                int start = player.getRandom().nextInt(ALL_PARTS.length - 1) + 1;
                BodyPart other = ALL_PARTS[(hit.part().ordinal() + start) % ALL_PARTS.length];
                ServerWoundHandler.applyVanillaHit(player, hit.part(), amount * 0.65f, hit.type(), hit.hitSide(), settings, null);
                ServerWoundHandler.applySecondaryHit(player, other, amount * 0.35f, WoundType.FRAGMENTATION, settings);
            } else {
                var result=ServerWoundHandler.applyVanillaHit(player,hit.part(),hit.damage(),
                        stopped?WoundType.BLUNT:hit.type(),stopped?null:hit.hitSide(),settings,trace);
                if (trace!=null) com.tarkovwounds.compat.GoreBridge.record(player,source,trace,result);
            }
        } else if (classification.systemic()) {
            ServerWoundHandler.applySystemicDamage(player, amount, source, settings);
        }
    }

    // ------------------------------------------------------------------ classification

    /**
     * Maps a vanilla damage source to a local wound, systemic organ damage, or "ignore"
     * (damage is still zeroed by the caller).
     */
    private static Classification classify(ServerPlayer player, DamageSource source, float damage, long gameTime) {
        PlayerWounds state = WoundAccess.get(player);
        RandomSource random = player.getRandom();
        UUID id = player.getUUID();

        // 1. Falls (including stalagmites): a random leg fractures.
        if (source.is(DamageTypeTags.IS_FALL)) {
            if (damage < FALL_MIN_DAMAGE) {
                return Classification.wound(new Hit(pickFallLeg(state, random), WoundType.BLUNT, damage, null));
            }
            return Classification.wound(new Hit(pickFallLeg(state, random), WoundType.FRACTURE, damage, null));
        }

        // 2. Projectiles: resolve the impact point relative to the victim's body.
        Entity direct = source.getDirectEntity();
        boolean taczBullet = direct != null && isTaczEntity(direct);
        if (source.is(DamageTypeTags.IS_PROJECTILE) || direct instanceof Projectile || taczBullet) {
            Vec3 hitPos = projectileHitPosition(player, direct, taczBullet);
            var traced=com.tarkovwounds.api.BodyTrace.impact(player,direct);
            BodyPart part=traced==null?HitGeometry.resolve(player,hitPos,false):traced.part();
            EyeSide side=traced==null?null:traced.eye();
            WoundType type;
            if (source.is(DamageTypeTags.IS_FIRE)) {
                type = WoundType.BURN;
            } else if (source.is(DamageTypeTags.IS_EXPLOSION)) {
                type = WoundType.FRAGMENTATION;
            } else if (damage >= THROUGH_MIN_DAMAGE && random.nextFloat() < THROUGH_CHANCE) {
                type = WoundType.THROUGH_WOUND;
            } else {
                type = WoundType.LACERATION;
            }
            return Classification.wound(new Hit(part, type, damage, side));
        }

        // 3. Explosions: fragmentation wounds to a weighted random zone.
        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            BodyPart part = pickWeighted(random, EXPLOSION_PARTS, EXPLOSION_WEIGHTS, EXPLOSION_TOTAL_WEIGHT);
            return Classification.wound(new Hit(part, WoundType.FRAGMENTATION, damage, null));
        }

        // 4. Lightning: a burn on a random zone.
        if (source.is(DamageTypeTags.IS_LIGHTNING)) {
            return Classification.wound(new Hit(ALL_PARTS[random.nextInt(ALL_PARTS.length)], WoundType.BURN, damage, null));
        }

        // 5. Fire, lava, burning: throttled burns that prefer a limb that already burns.
        if (source.is(DamageTypeTags.IS_FIRE)) {
            if (!tryConsumeThrottle(FIRE_THROTTLE, id, gameTime, FIRE_THROTTLE_TICKS)) {
                return Classification.IGNORE;
            }
            return Classification.wound(new Hit(pickBurnPart(state, random), WoundType.BURN, damage, null));
        }

        // 6. Cactus and sweet berry bush: throttled lacerations on a random limb.
        String msgId = source.getMsgId();
        if ("cactus".equals(msgId) || "sweetBerryBush".equals(msgId)) {
            if (!tryConsumeThrottle(CACTUS_THROTTLE, id, gameTime, CACTUS_THROTTLE_TICKS)) {
                return Classification.IGNORE;
            }
            BodyPart part = LIMB_PARTS[random.nextInt(LIMB_PARTS.length)];
            return Classification.wound(new Hit(part, WoundType.LACERATION, damage, null));
        }

        // 7. Melee / direct entity attacks.
        Entity attackerEntity = source.getEntity();
        if (attackerEntity instanceof LivingEntity attacker && attacker != player) {
            return Classification.wound(classifyMelee(player, attacker, source, damage, random));
        }

        // 8. Everything else (magic, poison, wither, drowning, freezing, starvation, sonic boom, ...) is systemic.
        return Classification.SYSTEMIC;
    }

    private static Hit classifyMelee(ServerPlayer player, LivingEntity attacker, DamageSource source, float damage,
                                     RandomSource random) {
        double attackerX = attacker.getX();
        double attackerZ = attacker.getZ();
        double localX = HitGeometry.localX(player, attackerX, attackerZ);
        double distance = Math.hypot(attackerX - player.getX(), attackerZ - player.getZ());
        // -1..1: how far to the side of the victim the attacker stands (+ = victim's right).
        double lateral = localX / Math.max(0.5, distance);

        boolean fallingCrit = attacker instanceof Player attackerPlayer
                && attackerPlayer.fallDistance > 0.0f && !attackerPlayer.onGround();

        float headChance = 0.08f;
        if (attacker.getY() > player.getY() + 0.6) {
            headChance += 0.25f;
        }
        if (fallingCrit) {
            headChance += 0.15f;
        }

        BodyPart part;
        EyeSide hitSide = null;
        if (random.nextFloat() < headChance) {
            part = BodyPart.HEAD;
            if (localX > 0.0) {
                hitSide = EyeSide.RIGHT;
            } else if (localX < 0.0) {
                hitSide = EyeSide.LEFT;
            }
        } else if (Math.abs(lateral) > 0.38) {
            part = localX > 0.0 ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM;
        } else {
            part = random.nextFloat() < (2.0f / 3.0f) ? BodyPart.THORAX : BodyPart.STOMACH;
        }

        ItemStack weapon = source.getWeaponItem();
        if (weapon == null || weapon.isEmpty()) {
            weapon = attacker.getMainHandItem();
        }
        WoundType type;
        if (weapon.getItem() instanceof MaceItem) {
            type = WoundType.FRACTURE;
        } else if (weapon.getItem() instanceof SwordItem || weapon.getItem() instanceof AxeItem
                || weapon.getItem() instanceof TridentItem || weapon.getItem() instanceof ShearsItem) {
            type = WoundType.LACERATION;
        } else if (attacker instanceof net.minecraft.world.entity.monster.Zombie) {
            type = WoundType.LACERATION;
        } else if (fallingCrit) {
            type = WoundType.FRACTURE;
        } else {
            type = WoundType.BLUNT;
        }
        return new Hit(part, type, damage, hitSide);
    }

    // ------------------------------------------------------------------ classification helpers

    /**
     * Fall damage: fractures a leg at random; if exactly one leg is already disabled the other
     * one absorbs the fall; if both are disabled a random leg is picked.
     */
    private static BodyPart pickFallLeg(PlayerWounds state, RandomSource random) {
        boolean rightDisabled = state.getLimb(BodyPart.RIGHT_LEG).isDisabled();
        boolean leftDisabled = state.getLimb(BodyPart.LEFT_LEG).isDisabled();
        if (rightDisabled && !leftDisabled) {
            return BodyPart.LEFT_LEG;
        }
        if (leftDisabled && !rightDisabled) {
            return BodyPart.RIGHT_LEG;
        }
        return random.nextBoolean() ? BodyPart.RIGHT_LEG : BodyPart.LEFT_LEG;
    }

    /**
     * Impact point for positional projectiles: the projectile's own position when it is close
     * to the victim. Otherwise a TACZ bullet (which may be a whole travel segment away) uses a
     * neutral chest point, and any other projectile falls back to the victim's eye position.
     */
    private static Vec3 projectileHitPosition(ServerPlayer player, @Nullable Entity direct, boolean taczBullet) {
        if (direct != null) {
            Vec3 pos = direct.position();
            Vec3 delta = direct.getDeltaMovement();
            if (delta.lengthSqr() > 1.0E-8) {
                Vec3 impact = player.getBoundingBox().inflate(0.04).clip(pos, pos.add(delta)).orElse(null);
                if (impact != null) return impact;
            }
            double dx = pos.x - player.getX();
            double dy = pos.y - (player.getY() + player.getBbHeight() * 0.5);
            double dz = pos.z - player.getZ();
            if (dx * dx + dy * dy + dz * dz <= PROJECTILE_HIT_RANGE_SQR) {
                return pos;
            }
        }
        if (taczBullet) {
            return new Vec3(player.getX(), player.getY() + player.getBbHeight() * CHEST_FRACTION, player.getZ());
        }
        return player.position().add(0, player.getBbHeight() * CHEST_FRACTION, 0);
    }

    private static BodyPart pickWeighted(RandomSource random, BodyPart[] parts, int[] weights, int totalWeight) {
        int roll = random.nextInt(totalWeight);
        int accumulated = 0;
        for (int i = 0; i < parts.length; i++) {
            accumulated += weights[i];
            if (roll < accumulated) {
                return parts[i];
            }
        }
        return parts[parts.length - 1];
    }

    /**
     * Fire: keeps burning the limbs that already carry a burn wound; otherwise picks a random
     * non-head part with a ~10% chance of the head.
     */
    private static BodyPart pickBurnPart(PlayerWounds state, RandomSource random) {
        List<BodyPart> burning = new ArrayList<>();
        for (BodyPart part : ALL_PARTS) {
            LimbState limb = state.getLimb(part);
            for (Wound wound : limb.getWounds()) {
                if (wound.type() == WoundType.BURN) {
                    burning.add(part);
                    break;
                }
            }
        }
        if (!burning.isEmpty()) {
            return burning.get(random.nextInt(burning.size()));
        }
        if (random.nextFloat() < 0.10f) {
            return BodyPart.HEAD;
        }
        return NON_HEAD_PARTS[random.nextInt(NON_HEAD_PARTS.length)];
    }

    /** @return true when the player is allowed to receive the throttled wound now. */
    private static boolean tryConsumeThrottle(Map<UUID, Long> throttle, UUID id, long gameTime, int cooldownTicks) {
        Long nextAllowed = throttle.get(id);
        if (nextAllowed != null && gameTime < nextAllowed) {
            return false;
        }
        throttle.put(id, gameTime + cooldownTicks);
        return true;
    }

    /**
     * TACZ bullets belong to the optional {@code com.tacz} package. When the TACZ bridge did
     * not handle a bullet (guard inactive, e.g. the TACZ integration is disabled) it is still
     * classified as a projectile; this reflection-free name check only adjusts the impact point
     * fallback and keeps TACZ a compile-time optional dependency.
     */
    private static boolean isTaczEntity(Entity entity) {
        for (Class<?> type = entity.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            if (type.getName().startsWith("com.tacz.")) {
                return true;
            }
        }
        return false;
    }
}
