package com.tarkovwounds.compat.tacz;

import com.tarkovwounds.api.HitGeometry;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.compat.TaczDamageGuard;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.EyeSide;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.core.WoundType;
import com.tarkovwounds.server.ServerWoundHandler;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.api.event.common.EntityKillByGunEvent;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunDamageSourcePart;
import com.tacz.guns.api.event.common.GunFireSelectEvent;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import com.tacz.guns.util.HitboxHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.LogicalSide;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optional bridge to Timeless and Classics Zero (TACZ).
 *
 * <p>This class references TACZ types directly, so it must only be loaded after the caller has
 * verified that TACZ is present ({@code ModList.get().isLoaded("tacz")}) and only through
 * {@link #register(IEventBus)}. It deliberately carries no {@code @EventBusSubscriber} annotation
 * so that the mod still loads and runs when TACZ is absent.</p>
 *
 * <p>Responsibilities:</p>
 * <ul>
 *     <li>Translate TACZ bullet hits ({@code EntityHurtByGunEvent.Pre}) into wound engine calls via
 *     {@link ServerWoundHandler#applyTaczHit}, using the real impact point, the bullet damage TACZ
 *     is about to apply, TACZ's headshot flag and the wound family chosen by
 *     {@link TaczWoundClassifier} (GUNSHOT, BUCKSHOT, BURN or THROUGH_WOUND). The event is never
 *     canceled: TaCZ runs its normal damage callbacks. {@link TaczDamageGuard} keeps the
 *     vanilla projectile listener from processing the same bullet a second time.</li>
 *     <li>Cancel TACZ weapon actions that require a working arm or consciousness
 *     ({@code GunShootEvent}, {@code GunFireEvent}, {@code GunReloadEvent},
 *     {@code GunFireSelectEvent}, {@code GunMeleeEvent}).</li>
 * </ul>
 */
public final class TaczCompat {
    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    /** Horizontal distance (blocks) within which a reconstructed impact point is trusted. */
    private static final double MAX_IMPACT_HORIZONTAL_DISTANCE = 4.0;
    private static final double MAX_IMPACT_HORIZONTAL_DISTANCE_SQR =
            MAX_IMPACT_HORIZONTAL_DISTANCE * MAX_IMPACT_HORIZONTAL_DISTANCE;

    private TaczCompat() {
    }

    /**
     * Registers the TACZ listeners on the game bus. Idempotent. Must only be called when TACZ is
     * loaded.
     */
    public static void register(IEventBus gameBus) {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        gameBus.register(TaczCompat.class);
    }

    // ------------------------------------------------------------------------------------------
    // Bullet hits
    // ------------------------------------------------------------------------------------------

    /**
     * TACZ posts this on {@code NeoForge.EVENT_BUS} from {@code EntityKineticBullet.onHitEntity}
     * on the server, right before it calls {@code hurt()} on the victim. The event is cancellable;
     * we run late (LOWEST) and do not cancel it ourselves.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityHurtPre(EntityHurtByGunEvent.Pre event) {
        if (event.getLogicalSide() != LogicalSide.SERVER) {
            return;
        }
        if (event.isCanceled()) {
            // Another mod vetoed the hit; TACZ will return without calling hurt().
            return;
        }
        if (!(event.getHurtEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.isCreative() || player.isSpectator()) {
            return;
        }
        if (!TarkovConfig.ENABLED.get() || !TarkovConfig.TACZ_INTEGRATION_ENABLED.get()) {
            return;
        }

        float bulletDamage = computeAppliedBulletDamage(event);
        if (!(bulletDamage > 0.0f) || !Float.isFinite(bulletDamage)) {
            // Nothing to apply: leave the guard untouched so a later vanilla hit is never eaten.
            return;
        }

        var trace=com.tarkovwounds.api.BodyTrace.impact(player,event.getBullet());
        Vec3 impact=trace==null?resolveImpactPosition(player,event.getBullet(),event.getAttacker()):trace.point();
        BodyPart part=trace!=null?trace.part():impact!=null?HitGeometry.resolve(player,impact,event.isHeadShot())
                :event.isHeadShot()?BodyPart.HEAD:BodyPart.THORAX;
        WoundType type=TaczWoundClassifier.classify(player,event,bulletDamage,event.getBullet());
        String ammo=event.getBullet() instanceof com.tacz.guns.entity.EntityKineticBullet kinetic && kinetic.getAmmoId()!=null
                && !kinetic.getAmmoId().getPath().contains("empty") ? kinetic.getAmmoId().toString():String.valueOf(event.getGunId());
        var normal=event.getDamageSource(GunDamageSourcePart.NON_ARMOR_PIERCING);
        var ap=event.getDamageSource(GunDamageSourcePart.ARMOR_PIERCING);
        TaczDamageGuard.begin(player.getId(),player.level().getGameTime(),normal,ap,()->{
            var result=ServerWoundHandler.applyShot(player,part,bulletDamage,trace==null?null:trace.eye(),type,true,trace,ammo);
            com.tarkovwounds.compat.GoreBridge.record(player,normal!=null?normal:ap,trace,result);
        });
    }

    /**
     * TACZ posts this after it has applied damage, but only when the victim is still alive.
     * A lethal hit fires {@link EntityKillByGunEvent} instead, which is handled below.
     */
    @SubscribeEvent
    public static void onEntityHurtPost(EntityHurtByGunEvent.Post event) {
        if (event.getLogicalSide() != LogicalSide.SERVER) return;
        Entity hurt = event.getHurtEntity();
        if (hurt != null) {
            TaczDamageGuard.end(hurt.getId());
        }
    }

    /**
     * TACZ swaps {@code EntityHurtByGunEvent.Post} for this event when the hit kills the victim.
     * Releasing the guard here keeps it from lingering into the next tick after a lethal hit.
     */
    @SubscribeEvent
    public static void onEntityKillByGun(EntityKillByGunEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER) {
            return;
        }
        LivingEntity killed = event.getKilledEntity();
        if (killed != null) {
            TaczDamageGuard.end(killed.getId());
        }
    }

    /**
     * Mirrors the damage TACZ is about to apply in {@code EntityKineticBullet.onHitEntity}:
     * {@code if (isHeadShot) amount = baseAmount * headshotMultiplier;} followed by two hurt()
     * calls (non-armor-piercing and armor-piercing) whose fractions sum to that amount.
     *
     * <p>Note that TACZ's own {@code getAmount()} multiplies by the headshot multiplier
     * unconditionally, even for body shots, so it must NOT be used as the applied damage. The
     * multiplier is clamped at 0 exactly like TACZ does when it constructs the bullet. Armor
     * reduction happens later inside vanilla hurt(), so the result is pre-armor raw bullet
     * damage.</p>
     */
    private static float computeAppliedBulletDamage(EntityHurtByGunEvent event) {
        float base = event.getBaseAmount();
        float multiplier = event.isHeadShot() ? Math.max(0.0f, event.getHeadshotMultiplier()) : 1.0f;
        return base * multiplier;
    }

    /**
     * Estimates the real impact point on the victim.
     *
     * <p>TACZ posts {@code Pre} from {@code EntityKineticBullet.onBulletTick()}, which runs before
     * the bullet is moved for the current tick. At that moment {@code bullet.position()} is the
     * START of the travel segment the bullet just ray-traced ({@code start -> start + delta}),
     * which for rifle rounds (dozens of blocks per tick) can be far away from the victim. We
     * therefore clip that segment against the very same hitbox TACZ used for hit detection
     * ({@code HitboxHelper.getFixedBoundingBox}, which includes TACZ's latency compensation),
     * reproducing the hit position TACZ itself used for its headshot test. If that fails (e.g.
     * another mod moved the bullet, or a non-TACZ bullet sits still on the victim) we fall back
     * to the raw bullet position when it is within {@value #MAX_IMPACT_HORIZONTAL_DISTANCE} blocks
     * horizontally, and otherwise return {@code null} so the caller uses HEAD/THORAX.</p>
     */
    @Nullable
    private static Vec3 resolveImpactPosition(ServerPlayer player, @Nullable Entity bullet,
                                               @Nullable LivingEntity attacker) {
        if (bullet == null) {
            return null;
        }
        Vec3 start = bullet.position();
        if (!isFinite(start)) {
            return null;
        }

        Vec3 delta = bullet.getDeltaMovement();
        if (delta != null && isFinite(delta) && delta.lengthSqr() > 1.0E-10) {
            Vec3 end = start.add(delta);
            Vec3 clipped = clipToVictim(player, attacker, start, end);
            if (clipped != null && isNearVictim(player, clipped)) {
                return clipped;
            }
        }

        if (isNearVictim(player, start)) {
            return start;
        }
        return null;
    }

    @Nullable
    private static Vec3 clipToVictim(ServerPlayer player, @Nullable LivingEntity attacker, Vec3 start, Vec3 end) {
        // Same box TACZ clips against in EntityUtil.getHitResult (includes hitbox latency fix).
        // HitboxHelper is an internal TACZ class; if a future TACZ version moves it, degrade to
        // the live hitbox instead of failing the whole bullet event.
        try {
            AABB taczBox = HitboxHelper.getFixedBoundingBox(player, attacker);
            if (taczBox != null) {
                Optional<Vec3> hit = taczBox.clip(start, end);
                if (hit.isPresent()) {
                    return hit.get();
                }
            }
        } catch (LinkageError | RuntimeException ignored) {
            // Fall through to the live hitbox.
        }
        // Safety net: the player's live hitbox, slightly inflated to absorb small desyncs.
        Optional<Vec3> hit = player.getBoundingBox().inflate(0.1).clip(start, end);
        return hit.orElse(null);
    }

    private static boolean isNearVictim(ServerPlayer player, Vec3 pos) {
        double dx = pos.x - player.getX();
        double dz = pos.z - player.getZ();
        return dx * dx + dz * dz <= MAX_IMPACT_HORIZONTAL_DISTANCE_SQR;
    }

    private static boolean isFinite(Vec3 vec) {
        return Double.isFinite(vec.x) && Double.isFinite(vec.y) && Double.isFinite(vec.z);
    }

    // ------------------------------------------------------------------------------------------
    // Limb / unconsciousness restrictions
    // ------------------------------------------------------------------------------------------

    /** Firing a gun needs the right arm and consciousness. */
    @SubscribeEvent
    public static void onGunShoot(GunShootEvent event) {
        if (isRightHandBlocked(event.getShooter())) {
            event.setCanceled(true);
        }
    }

    /** Second gate for the actual shot (client: local effects, server: bullet spawn). */
    @SubscribeEvent
    public static void onGunFire(GunFireEvent event) {
        if (isRightHandBlocked(event.getShooter())) {
            event.setCanceled(true);
        }
    }

    /** Reloading needs both arms and consciousness. */
    @SubscribeEvent
    public static void onGunReload(GunReloadEvent event) {
        if (isAnyHandBlocked(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Switching fire mode needs the right arm. */
    @SubscribeEvent
    public static void onGunFireSelect(GunFireSelectEvent event) {
        if (isRightHandBlocked(event.getShooter())) {
            event.setCanceled(true);
        }
    }

    /** Gun melee needs the right arm. */
    @SubscribeEvent
    public static void onGunMelee(GunMeleeEvent event) {
        if (isRightHandBlocked(event.getShooter())) {
            event.setCanceled(true);
        }
    }

    private static boolean isRightHandBlocked(@Nullable LivingEntity shooter) {
        if (!(shooter instanceof Player player) || !TarkovConfig.ENABLED.get() || !TarkovConfig.TACZ_INTEGRATION_ENABLED.get()) {
            return false;
        }
        PlayerWounds wounds = WoundAccess.get(player);
        if (!wounds.isRightArmDisabled() && !wounds.isUnconscious() && wounds.action() == null) {
            return false;
        }
        return true;
    }

    private static boolean isAnyHandBlocked(@Nullable LivingEntity entity) {
        if (!(entity instanceof Player player) || !TarkovConfig.ENABLED.get() || !TarkovConfig.TACZ_INTEGRATION_ENABLED.get()) {
            return false;
        }
        PlayerWounds wounds = WoundAccess.get(player);
        if (!wounds.isRightArmDisabled() && !wounds.isLeftArmDisabled() && !wounds.isUnconscious() && wounds.action() == null) {
            return false;
        }
        return true;
    }
}
