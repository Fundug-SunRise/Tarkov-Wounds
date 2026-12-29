package com.tarkovwounds.server;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.api.WoundDamageTypes;
import com.tarkovwounds.compat.TaczDamageGuard;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.CriticalTimerRules;
import com.tarkovwounds.core.DamageEngine;
import com.tarkovwounds.core.DamageSettings;
import com.tarkovwounds.core.EyeCondition;
import com.tarkovwounds.core.EyeSide;
import com.tarkovwounds.core.FaintRules;
import com.tarkovwounds.core.FinisherRules;
import com.tarkovwounds.core.HitOutcome;
import com.tarkovwounds.core.LegRules;
import com.tarkovwounds.core.LimbState;
import com.tarkovwounds.core.Organ;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.core.WoundPath;
import com.tarkovwounds.core.WoundTicker;
import com.tarkovwounds.core.WoundType;
import com.tarkovwounds.item.ModItems;
import com.tarkovwounds.network.OtherHealthPayload;
import com.tarkovwounds.registry.ModAttachments;
import com.tarkovwounds.registry.ModSounds;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import com.tarkovwounds.api.ProneState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central server-side entry point of the v2.1 injury system.
 *
 * <p>Vanilla health is no longer the life resource of a player: {@link VanillaDamageHandler}
 * zeroes ordinary health loss and routes everything into blood, organs, shock, pain, wounds and
 * the critical condition. Death only comes from our own lethal damage types
 * ({@link WoundDamageTypes#BLOOD_LOSS} at 0% blood, {@link WoundDamageTypes#ORGAN_FAILURE} when
 * the critical countdown expires, and {@link WoundDamageTypes#GIVE_UP} when a downed player
 * holds the jump key to give up).</p>
 *
 * <p>Unconsciousness has two flavours:</p>
 * <ul>
 *     <li><b>Ordinary faint</b> ({@code unconscious=true}, {@code unconsciousTicks=600..1800}):
 *     the player wakes up on their own after 30&ndash;90 seconds (see {@link FaintRules}),
 *     unless revived earlier with adrenaline or a command or until physiology turns the state critical.</li>
 *     <li><b>Critical condition</b> ({@code criticalTicks>0}): needs an adrenaline injection or command
 *     and has its own death countdown; it replaces the ordinary recovery timer.</li>
 * </ul>
 *
 * <p>Any hit against an unconscious player is a <b>finisher hit</b> ({@link FinisherRules}):
 * multiplied wound/organ damage, instant blood loss and a capped/cut critical countdown. While
 * unconscious the player may also hold the jump key to give up ({@link #giveUp(ServerPlayer)}).</p>
 */
public final class ServerWoundHandler {
    /** Idle synchronization interval. */
    private static final int SYNC_INTERVAL_TICKS = 40;
    /** Duration of the hidden Slowness effect that pins an unconscious player in place. */
    private static final int SHORT_EFFECT_TICKS = 5;
    /** Residual Slowness I after a revive (3 seconds). */
    private static final int WAKE_RESIDUAL_TICKS = 60;
    private static final int UNCONSCIOUS_SLOWNESS_AMPLIFIER = 6;

    /** Threshold for shock feedback. */
    private static final float HIGH_DISTRESS_THRESHOLD = 55.0f;
    /** Low-blood warning is shown while bleeding below this blood percentage... */
    private static final float BLOOD_WARNING_THRESHOLD = 45.0f;
    /** ...at most once per this many ticks. */
    private static final int BLOOD_WARNING_COOLDOWN_TICKS = 100;
    /** Maximum number of sentences combined into one actionbar message. */
    private static final int MAX_ACTIONBAR_SEGMENTS = 3;

    // Systemic (non-local) damage tuning: organ damage = factor * amount * organDamageMultiplier.
    private static final float SYSTEMIC_PAIN_FACTOR = 2.0f;
    private static final float SYSTEMIC_SHOCK_FACTOR = 1.5f;
    private static final float SYSTEMIC_FACTOR_WITHER = 2.6f;
    private static final float SYSTEMIC_FACTOR_BRAIN = 4.0f;
    private static final float SYSTEMIC_FACTOR_LUNGS = 3.5f;
    private static final float SYSTEMIC_FACTOR_LIVER = 3.0f;
    private static final float SYSTEMIC_FACTOR_DEFAULT = 2.5f;

    /** Fixed id of our movement-speed modifier for leg injuries. */
    public static final ResourceLocation LEGS_MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, "legs");
    private static final double PENALTY_EPSILON = 1.0e-6;

    /** Players currently knocked out by the wound system. */
    private static final Set<UUID> KNOCKED_OUT = ConcurrentHashMap.newKeySet();
    /** Next game tick at which the low-blood warning may be shown again. */
    private static final Map<UUID, Long> NEXT_BLOOD_WARNING = new ConcurrentHashMap<>();
    /** Next game tick at which the heavy-bleeding actionbar warning may be shown again. */
    private static final Map<UUID, Long> NEXT_HEAVY_BLEEDING_WARNING = new ConcurrentHashMap<>();
    /** Next game tick at which the player may groan again (pain groans, v0.1.3). */
    private static final Map<UUID, Long> NEXT_GROAN_TICK = new ConcurrentHashMap<>();

    // --- pain groans (v0.1.3) ---
    /** Minimum pain added by a single hit for an immediate sharp groan. */
    private static final float GROAN_HIT_MIN_PAIN = 8.0f;
    /** Cooldown after a hit groan so shotgun pellets / bursts do not stack groans. */
    private static final int GROAN_HIT_COOLDOWN_TICKS = 14;
    /** Pain thresholds for periodic groans: [25, 50, 75] -> quiet / pained / heavy. */
    private static final float GROAN_PAIN_LIGHT = 25.0f;
    private static final float GROAN_PAIN_MEDIUM = 50.0f;
    private static final float GROAN_PAIN_SEVERE = 75.0f;
    /** Interval ranges (ticks) between periodic groans per pain band. */
    private static final int[] GROAN_INTERVAL_LIGHT = {130, 200};
    private static final int[] GROAN_INTERVAL_MEDIUM = {80, 130};
    private static final int[] GROAN_INTERVAL_SEVERE = {50, 90};
    /** Weak moans while unconscious/critical: interval range in ticks. */
    private static final int[] GROAN_INTERVAL_UNCONSCIOUS = {160, 300};
    /** Re-check interval (ticks) when the player is not in pain. */
    private static final int GROAN_IDLE_RECHECK = 20;
    /** Ticks between repeated heavy-bleeding actionbar warnings. */
    private static final int HEAVY_BLEEDING_WARNING_COOLDOWN_TICKS = 100;

    private static boolean initialized;

    private ServerWoundHandler() {
    }

    /**
     * Registers the medical items (mod bus) and all game-bus listeners. Called once from the
     * mod constructor; subsequent calls are no-ops.
     */
    public static synchronized void init(IEventBus modBus, IEventBus gameBus) {
        if (initialized) {
            return;
        }

        ModItems.register(modBus);

        gameBus.addListener(PlayerTickEvent.Post.class, ServerWoundHandler::onPlayerTick);
        gameBus.addListener(LivingEvent.LivingJumpEvent.class, ServerWoundHandler::onLivingJump);
        gameBus.addListener(PlayerEvent.PlayerLoggedInEvent.class, ServerWoundHandler::onPlayerLoggedIn);
        gameBus.addListener(PlayerEvent.PlayerRespawnEvent.class, ServerWoundHandler::onPlayerRespawn);
        gameBus.addListener(PlayerEvent.PlayerLoggedOutEvent.class, ServerWoundHandler::onPlayerLoggedOut);

        VanillaDamageHandler.register(gameBus);
        PlayerRestrictions.register(gameBus);

        WoundsCommands.register(gameBus);

        initialized = true;
    }

    // ------------------------------------------------------------------ hit pipeline

    /**
     * TACZ entry point: a single bullet hit resolved to a body part. Equivalent to
     * {@code applyTaczHit(player, part, bulletDamage, hitSide, WoundType.GUNSHOT, true)}.
     */
    public static HitOutcome applyTaczHit(ServerPlayer player, BodyPart part, float bulletDamage, @Nullable EyeSide hitSide) {
        return applyTaczHit(player, part, bulletDamage, hitSide, WoundType.GUNSHOT, true);
    }

    /**
     * TACZ entry point with a forced wound family. The bullet damage is scaled by
     * {@code taczDamageMultiplier} here; the global {@code limbDamageMultiplier} is applied later
     * by {@link DamageEngine}. A {@link WoundType#THROUGH_WOUND} hit with {@code allowExitWound}
     * additionally creates a {@link WoundType#GUNSHOT} exit wound (damage multiplied by
     * {@link WoundPath#EXIT_DAMAGE_FRACTION}) on {@link WoundPath#exitPart} through the full
     * pipeline; the primary outcome is returned.
     */
    public static HitOutcome applyTaczHit(ServerPlayer player, BodyPart part, float bulletDamage, @Nullable EyeSide hitSide,
                                          @Nullable WoundType forcedType, boolean allowExitWound) {
        return applyShot(player,part,bulletDamage,hitSide,forcedType,allowExitWound,null,"");
    }

    public static HitOutcome applyShot(ServerPlayer player, BodyPart part, float bulletDamage, @Nullable EyeSide hitSide,
            WoundType forcedType, boolean allowExitWound, com.tarkovwounds.api.BodyTrace.Hit hit,String ammo) {
        BodyPart resolvedPart = part != null ? part : BodyPart.THORAX;
        WoundType type = forcedType != null ? forcedType : WoundType.GUNSHOT;
        DamageSettings settings = TarkovConfig.settings();
        if (!settings.enabled() || !settings.taczIntegrationEnabled()) {
            return HitOutcome.ignored(resolvedPart, type, bulletDamage);
        }
        if (player == null || player.isCreative() || player.isSpectator() || !player.isAlive()) {
            return HitOutcome.ignored(resolvedPart, type, bulletDamage);
        }
        if (!(bulletDamage > 0f) || Float.isNaN(bulletDamage) || Float.isInfinite(bulletDamage)) {
            return HitOutcome.ignored(resolvedPart, type, bulletDamage);
        }
        var armor=Ballistics.resolve(player,resolvedPart,hit,Ballistics.penetration(ammo,type));
        if (armor.stopped()) { type=WoundType.BLUNT; hitSide=null; }
        float scaledDamage = VanillaDamageHandler.absorb(player, bulletDamage * settings.taczDamageMultiplier() * armor.factor());
        if (!(scaledDamage > 0f)) {
            return HitOutcome.ignored(resolvedPart, type, scaledDamage);
        }

        RandomSource random = player.getRandom();
        List<Component> feedback = new ArrayList<>();
        HitOutcome primary = applyResolvedHit(player, resolvedPart, scaledDamage, type, hitSide,
                random.nextFloat(), random.nextFloat(), random.nextFloat(), settings, feedback, false, true);
        if (type == WoundType.THROUGH_WOUND && allowExitWound && !primary.ignored()) {
            applyExitWound(player, hit, scaledDamage, random, settings, feedback);
        }
        announce(player, feedback);
        return primary;
    }

    /**
     * Applies a hit with explicit damage, wound type and random rolls. Intended for commands and
     * tests: no TACZ multiplier, no exit wound, creative players allowed.
     */
    public static HitOutcome applyForcedHit(ServerPlayer player, BodyPart part, float damage, WoundType type,
                                            @Nullable EyeSide hitSide, float eyeRoll, float sideRoll, float faintRoll) {
        DamageSettings settings = TarkovConfig.settings();
        BodyPart resolvedPart = part != null ? part : BodyPart.THORAX;
        WoundType resolvedType = type != null ? type : WoundType.GUNSHOT;
        if (!settings.enabled()) {
            return HitOutcome.ignored(resolvedPart, resolvedType, damage);
        }
        if (player == null || player.isSpectator() || !player.isAlive()) {
            return HitOutcome.ignored(resolvedPart, resolvedType, damage);
        }
        List<Component> feedback = new ArrayList<>();
        HitOutcome outcome = applyResolvedHit(player, resolvedPart, damage, resolvedType, hitSide, eyeRoll, sideRoll,
                faintRoll, settings, feedback, true, true);
        announce(player, feedback);
        return outcome;
    }

    /**
     * Entry point for a vanilla hit classified by {@link VanillaDamageHandler}: random rolls,
     * optional exit wound for {@link WoundType#THROUGH_WOUND}, and one combined actionbar
     * message for the entry and exit wounds.
     */
    static void applySecondaryHit(ServerPlayer player, BodyPart part, float damage, WoundType type, DamageSettings settings) {
        RandomSource rng = player.getRandom();
        applyResolvedHit(player, part, damage, type, null, rng.nextFloat(), rng.nextFloat(),
                1f, settings, new ArrayList<>(), false, false);
    }

    static HitOutcome applyVanillaHit(ServerPlayer player, BodyPart part, float damage, WoundType type,
                                      @Nullable EyeSide hitSide, DamageSettings settings, com.tarkovwounds.api.BodyTrace.Hit trace) {
        RandomSource random = player.getRandom();
        List<Component> feedback = new ArrayList<>();
        HitOutcome primary = applyResolvedHit(player, part, damage, type, hitSide,
                random.nextFloat(), random.nextFloat(), random.nextFloat(), settings, feedback, false, true);
        if (type == WoundType.THROUGH_WOUND && !primary.ignored()) {
            applyExitWound(player, trace, damage, random, settings, feedback);
        }
        announce(player, feedback);
        return primary;
    }

    /**
     * Shared hit pipeline: rescale, run the deterministic engine, apply finisher rules and
     * knockout, collect feedback into {@code feedback} (announced by the caller once all parts of
     * the hit are resolved) and sync the owner. Callers are responsible for their own eligibility
     * checks.
     *
     * <p><b>Finisher hits:</b> any hit against an unconscious player (ordinary faint or critical)
     * is a finisher hit: wound/organ damage is multiplied, blood is lost immediately, and the
     * critical countdown is capped (if this hit starts the critical state) or cut down (if the
     * player already was critical). Lethal blood loss / countdown expiry are handled by the next
     * server tick, never inside this pipeline.</p>
     */
    static HitOutcome applyResolvedHit(ServerPlayer player, BodyPart part, float damage, WoundType type,
                                       @Nullable EyeSide hitSide, float eyeRoll, float sideRoll, float faintRoll,
                                       DamageSettings settings, List<Component> feedback, boolean raw, boolean primaryHit) {
        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(settings);
        boolean wasBothLegsDisabled = state.isBothLegsDisabled();

        boolean finisher = primaryHit && TarkovConfig.FINISHER_ENABLED.get() && state.isUnconscious();
        boolean wasCriticalBefore = state.isCritical();
        // A vanilla event already contains post-armor damage. Only TaCZ and diagnostic hits are raw.
        float armorMultiplier = raw ? ArmorProtection.damageMultiplier(player, part) : 1f;
        LimbState hitLimb = state.getLimb(part);
        float escalation = 1f + 0.06f * hitLimb.getHitCount();
        float baseDamage = damage * armorMultiplier * escalation;
        float engineDamage = finisher
                ? FinisherRules.finisherDamage(baseDamage, TarkovConfig.FINISHER_DAMAGE_MULTIPLIER.get().floatValue())
                : baseDamage;
        float recoveryRoll = player.getRandom().nextFloat();
        // Hit-location roll (v0.1.3): a thorax hit primarily strikes the heart or the lungs.
        float organRoll = player.getRandom().nextFloat();

        HitOutcome outcome = DamageEngine.applyHit(state, part, engineDamage, type, hitSide, eyeRoll, sideRoll, faintRoll,
                organRoll, recoveryRoll, settings);
        if (outcome.ignored()) {
            return outcome;
        }
        TreatmentService.cancel(player);
        hitLimb.bumpHitCount();
        if (outcome.eyeBecameBlind() && state.hasLostBothEyes()) {
            killFromWounds(player, WoundDamageTypes.ORGAN_FAILURE);
            return outcome;
        }
        // Sharp pain groan on a heavy hit (throttled so bursts do not stack).
        if (TarkovConfig.PAIN_GROANS.get() && outcome.painAdded() >= GROAN_HIT_MIN_PAIN) {
            long now = player.level().getGameTime();
            Long next = NEXT_GROAN_TICK.get(player.getUUID());
            if (next == null || now >= next) {
                playGroan(player, 0, 0.85f, 0.92f + player.getRandom().nextFloat() * 0.16f);
                NEXT_GROAN_TICK.put(player.getUUID(), now + GROAN_HIT_COOLDOWN_TICKS);
            }
        }

        // Safety net: a physiological critical state must always carry its death countdown.
        // It is also set here when a finisher hit's instant blood loss pushes the player over the edge.
        boolean criticalBySafety = false;
        boolean newlyEnteredCritical = outcome.enteredCritical();
        if (finisher) {
            state.removeBlood(FinisherRules.finisherBloodLoss(baseDamage,
                    TarkovConfig.FINISHER_BLOOD_LOSS_PER_DAMAGE.get().floatValue()));
            criticalBySafety = WoundTicker.enterCriticalIfNeeded(state, settings);
            FinisherRules.applyCriticalTimerAfterFinisher(state, wasCriticalBefore,
                    TarkovConfig.FINISHER_CRITICAL_TICKS.get(), TarkovConfig.FINISHER_CRITICAL_CUT_TICKS.get());
            state.touch();
        } else {
            if (!state.isCritical() && settings.unconsciousnessEnabled() && state.isPhysiologicallyCritical(settings)) {
                criticalBySafety = WoundTicker.enterCriticalIfNeeded(state, settings);
            }
            newlyEnteredCritical |= criticalBySafety;
            if (newlyEnteredCritical && state.isCritical() && settings.unconsciousnessEnabled()) {
                // Severity-aware critical countdown (TACZ balance): a hit that newly fails an organ
                // gets a shorter death timer than a plain shock/low-blood collapse, and a single
                // high-caliber hit (>= highCaliberDamage) shortens it further. Finisher hits on an
                // already downed player are handled above via FinisherRules instead.
                int ticks = CriticalTimerRules.forNewCritical(state.getCriticalTicks(),
                        !outcome.newlyFailedOrgans().isEmpty(), engineDamage,
                        TarkovConfig.CRITICAL_ORGAN_FAILURE_TICKS.get(),
                        TarkovConfig.CRITICAL_HIGH_CALIBER_TICKS.get(),
                        TarkovConfig.CRITICAL_HIGH_CALIBER_DAMAGE.get().floatValue());
                if (ticks != state.getCriticalTicks()) {
                    state.setCriticalTicks(ticks);
                    state.touch();
                }
            }
        }

        if (state.isUnconscious()) {
            beginKnockout(player);
        }
        collectOutcomeMessages(player, state, outcome, wasBothLegsDisabled, criticalBySafety, feedback);
        sync(player);
        return outcome;
    }

    /**
     * Secondary exit wound of a perforating hit. {@code primaryDamage} is the damage passed to
     * the engine for the entry wound (already scaled by the TACZ multiplier when applicable);
     * the exit wound is a {@link WoundType#GUNSHOT} hit with
     * {@link WoundPath#EXIT_DAMAGE_FRACTION} of that damage and no further exit.
     */
    @Nullable
    static HitOutcome applyExitWound(ServerPlayer player, com.tarkovwounds.api.BodyTrace.Hit trace, float primaryDamage,
                                     RandomSource random, DamageSettings settings, List<Component> feedback) {
        BodyPart exit = trace==null ? null : trace.exit();
        if (exit == null) {
            return null;
        }
        float exitDamage = primaryDamage * WoundPath.EXIT_DAMAGE_FRACTION;
        if (!(exitDamage > 0f) || !player.isAlive()) {
            return null;
        }
        return applyResolvedHit(player, exit, exitDamage, WoundType.GUNSHOT, null,
                random.nextFloat(), random.nextFloat(), random.nextFloat(), settings, feedback, false, false);
    }

    // ------------------------------------------------------------------ systemic damage

    private record SystemicEffect(List<Organ> organs, float factor) {
    }

    /**
     * Systemic (non-local) damage: poison, magic, drowning, freezing, starvation, wither, sonic
     * boom and anything else that vanilla does not express as a local hit. Damages the affected
     * organs, adds pain and shock, never creates an external wound, and can push the player into
     * the critical condition. The caller is responsible for zeroing the vanilla health damage.
     */
    public static void applySystemicDamage(ServerPlayer player, float amount, DamageSource source, DamageSettings settings) {
        if (player == null || source == null || settings == null) {
            return;
        }
        if (!(amount > 0f) || Float.isNaN(amount) || Float.isInfinite(amount)) {
            return;
        }
        if (!settings.enabled() || player.isCreative() || player.isSpectator() || !player.isAlive()) {
            return;
        }

        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(settings);
        float shockBefore = state.getShock();

        TreatmentService.cancel(player);
        SystemicEffect effect = classifySystemic(source);
        List<Organ> newlyFailed = new ArrayList<>();
        List<Organ> newlyCritical = new ArrayList<>();
        if (settings.organDamageEnabled() && settings.organDamageMultiplier() > 0f) {
            float organDamage = effect.factor() * amount * settings.organDamageMultiplier();
            for (Organ organ : effect.organs()) {
                boolean wasFailed = state.isOrganFailed(organ);
                boolean wasCritical = state.isOrganCritical(organ);
                float removed = state.damageOrgan(organ, organDamage);
                if (removed <= 0f) {
                    continue;
                }
                boolean nowFailed = state.isOrganFailed(organ);
                boolean nowCritical = state.isOrganCritical(organ);
                if (!wasFailed && nowFailed) {
                    newlyFailed.add(organ);
                } else if (!wasFailed && !wasCritical && nowCritical) {
                    newlyCritical.add(organ);
                }
            }
        }
        state.addPain(amount * SYSTEMIC_PAIN_FACTOR * settings.painMultiplier());
        state.addShock(amount * SYSTEMIC_SHOCK_FACTOR * settings.shockMultiplier());
        state.markDamaged();

        boolean enteredCritical = WoundTicker.enterCriticalIfNeeded(state, settings);
        state.touch();
        if (state.isUnconscious()) {
            beginKnockout(player);
        }

        List<Component> lines = new ArrayList<>();
        addOrganMessages(lines, newlyFailed, newlyCritical);
        if (enteredCritical) {
            lines.add(Component.translatable("message.tarkovwounds.critical"));
            player.playSound(SoundEvents.PLAYER_HURT, 0.9f, 0.7f);
        } else if (state.getShock() >= HIGH_DISTRESS_THRESHOLD && shockBefore < HIGH_DISTRESS_THRESHOLD) {
            lines.add(Component.translatable("message.tarkovwounds.shock"));
        }
        announce(player, lines);
        sync(player);
    }

    private static SystemicEffect classifySystemic(DamageSource source) {
        String msgId = source.getMsgId();
        if ("wither".equals(msgId)) {
            return new SystemicEffect(List.of(Organ.values()), SYSTEMIC_FACTOR_WITHER);
        }
        if ("sonic_boom".equals(msgId)) {
            return new SystemicEffect(List.of(Organ.BRAIN), SYSTEMIC_FACTOR_BRAIN);
        }
        if ("drown".equals(msgId) || "freeze".equals(msgId) || "dragonBreath".equals(msgId)) {
            return new SystemicEffect(List.of(Organ.LUNGS), SYSTEMIC_FACTOR_LUNGS);
        }
        if ("starve".equals(msgId) || "magic".equals(msgId) || "indirectMagic".equals(msgId)) {
            return new SystemicEffect(List.of(Organ.LIVER), SYSTEMIC_FACTOR_LIVER);
        }
        // "generic" and anything unrecognised.
        return new SystemicEffect(List.of(Organ.LIVER), SYSTEMIC_FACTOR_DEFAULT);
    }

    // ------------------------------------------------------------------ feedback

    /** Collects actionbar feedback for a fresh hit, ordered by importance. */
    private static void collectOutcomeMessages(ServerPlayer player, PlayerWounds state, HitOutcome outcome,
                                               boolean wasBothLegsDisabled, boolean criticalBySafety, List<Component> lines) {
        addOrganMessages(lines, outcome.newlyFailedOrgans(), outcome.newlyCriticalOrgans());

        boolean critical = outcome.enteredCritical() || criticalBySafety;
        if (critical) {
            lines.add(Component.translatable("message.tarkovwounds.critical"));
            player.playSound(SoundEvents.PLAYER_HURT, 0.9f, 0.7f);
        } else if (outcome.fainted()) {
            lines.add(Component.translatable("message.tarkovwounds.fainted"));
            player.playSound(SoundEvents.PLAYER_HURT, 0.9f, 0.7f);
        }

        if (outcome.newlyDisabled()) {
            if (outcome.part().isLeg() && state.isBothLegsDisabled() && !wasBothLegsDisabled) {
                lines.add(Component.translatable("message.tarkovwounds.legs_disabled"));
            } else {
                lines.add(Component.translatable("message.tarkovwounds.limb_disabled",
                        Component.translatable(outcome.part().translationKey())));
            }
        }
        if (outcome.eyeBecameBlind()) {
            lines.add(Component.translatable("message.tarkovwounds.eye_blind",
                    Component.translatable(outcome.injuredEye().translationKey())));
        } else if (outcome.eyeInjured()) {
            lines.add(Component.translatable("message.tarkovwounds.eye_irritated",
                    Component.translatable(outcome.injuredEye().translationKey())));
        }
        float shockBefore = outcome.shockAfter() - outcome.shockAdded();
        if (!critical && outcome.shockAfter() >= HIGH_DISTRESS_THRESHOLD && shockBefore < HIGH_DISTRESS_THRESHOLD) {
            lines.add(Component.translatable("message.tarkovwounds.shock"));
        }
        if (outcome.bleedTicksAdded() > 0) {
            lines.add(Component.translatable("message.tarkovwounds.bleeding"));
        }
    }

    private static void addOrganMessages(List<Component> lines, List<Organ> failed, List<Organ> critical) {
        if (failed != null && !failed.isEmpty()) {
            lines.add(Component.translatable("message.tarkovwounds.organ_failed", joinOrgans(failed)));
        }
        if (critical != null && !critical.isEmpty()) {
            lines.add(Component.translatable("message.tarkovwounds.organ_critical", joinOrgans(critical)));
        }
    }

    /** Joins translated organ names with commas ("Heart, Lungs"). */
    static Component joinOrgans(List<Organ> organs) {
        MutableComponent joined = Component.empty();
        for (int i = 0; i < organs.size(); i++) {
            if (i > 0) {
                joined.append(", ");
            }
            joined.append(Component.translatable(organs.get(i).translationKey()));
        }
        return joined;
    }

    /**
     * Actionbar hints above the hotbar were removed in v0.1.3 (the HUD, the ACE3 health menu and
     * the groans carry this feedback now), so event announcements are collected but not displayed.
     */
    private static void announce(ServerPlayer player, List<Component> lines) {
        // Intentionally empty: no text above the hotbar/inventory.
    }

    // ------------------------------------------------------------------ knockout / revive API

    /**
     * "Hold Space to give up" network entry point (see {@code WoundsNetwork}). Accepted only
     * while the player is alive and unconscious (ordinary faint or critical condition); a stale
     * packet from a conscious player is ignored. Kills through vanilla health with
     * {@link WoundDamageTypes#GIVE_UP} — also in creative, so a downed creative player is never
     * stuck waiting for rescue.
     */
    public static void giveUp(ServerPlayer player) {
        if (player == null || !player.isAlive()) {
            return;
        }
        PlayerWounds state = WoundAccess.get(player);
        if (!state.isUnconscious()) {
            return;
        }
        killWithType(player, WoundDamageTypes.GIVE_UP, true);
    }

    /**
     * Knocks the player out for an ordinary (non-critical) faint that recovers automatically
     * after {@code recoveryTicks} ticks (unless revived or until physiology turns the state
     * critical first). Any running critical countdown is cleared.
     */
    public static void knockOut(ServerPlayer player, int recoveryTicks) {
        if (player == null || !player.isAlive()) {
            return;
        }
        PlayerWounds state = WoundAccess.get(player);
        int ticks = Math.max(1, recoveryTicks);
        state.setCriticalTicks(0);
        state.setUnconscious(true);
        state.setUnconsciousTicks(ticks);
        state.setUnconsciousCooldown(Math.max(state.getUnconsciousCooldown(), 100));
        state.touch();
        beginKnockout(player);
        player.playSound(SoundEvents.PLAYER_HURT, 0.9f, 0.7f);
        sendOverlayMessage(player, Component.translatable("message.tarkovwounds.unconscious", fmt1(ticks / 20.0f)));
        sync(player);
    }

    /**
     * Knocks the player out with a random 30&ndash;90 second recovery time
     * ({@link FaintRules#MIN_RECOVERY_TICKS}..{@link FaintRules#MAX_RECOVERY_TICKS}).
     *
     * @return the chosen recovery time in ticks (0 when the player could not be knocked out)
     */
    public static int knockOutWithRandomRecovery(ServerPlayer player) {
        if (player == null || !player.isAlive()) {
            return 0;
        }
        int ticks = randomRecoveryTicks(player);
        knockOut(player, ticks);
        return ticks;
    }

    /**
     * @deprecated ordinary unconsciousness is no longer indefinite; use
     *             {@link #knockOut(ServerPlayer, int)} or {@link #knockOutWithRandomRecovery(ServerPlayer)}.
     */
    @Deprecated
    public static void knockOutIndefinitely(ServerPlayer player) {
        knockOutWithRandomRecovery(player);
    }

    // ------------------------------------------------------------------ pain groans (v0.1.3)

    /** Plays one of the three pain groans as a 3D sound at the player so everyone nearby hears it. */
    private static void playGroan(ServerPlayer player, int index, float volume, float pitch) {
        SoundEvent[] groans = ModSounds.groans();
        SoundEvent sound = groans[Math.max(0, Math.min(groans.length - 1, index))];
        player.level().playSound(null, player.getX(), player.getY() + player.getBbHeight() * 0.7, player.getZ(),
                sound, SoundSource.PLAYERS, volume, pitch);
    }

    /**
     * Periodic pain groans: quiet groans at pain 25..50, pained groans at 50..75, heavy groans at
     * 75+, and weak slow moans while unconscious. Not in pain -> re-checked every second.
     */
    private static void tickGroans(ServerPlayer player, PlayerWounds state, long gameTime) {
        if (!TarkovConfig.PAIN_GROANS.get()) {
            return;
        }
        UUID id = player.getUUID();
        Long next = NEXT_GROAN_TICK.get(id);
        if (next != null && gameTime < next) {
            return;
        }
        RandomSource random = player.getRandom();
        if (state.isUnconscious()) {
            playGroan(player, 2, 0.35f, 0.72f + random.nextFloat() * 0.12f);
            NEXT_GROAN_TICK.put(id, gameTime + randomBetween(random, GROAN_INTERVAL_UNCONSCIOUS));
            return;
        }
        float pain = state.getPain();
        int soundIndex;
        float volume;
        int[] interval;
        if (pain >= GROAN_PAIN_SEVERE) {
            soundIndex = random.nextBoolean() ? 1 : 2;
            volume = 0.85f;
            interval = GROAN_INTERVAL_SEVERE;
        } else if (pain >= GROAN_PAIN_MEDIUM) {
            soundIndex = 1;
            volume = 0.70f;
            interval = GROAN_INTERVAL_MEDIUM;
        } else if (pain >= GROAN_PAIN_LIGHT) {
            soundIndex = random.nextBoolean() ? 0 : 1;
            volume = 0.55f;
            interval = GROAN_INTERVAL_LIGHT;
        } else {
            NEXT_GROAN_TICK.put(id, gameTime + GROAN_IDLE_RECHECK);
            return;
        }
        playGroan(player, soundIndex, volume, 0.9f + random.nextFloat() * 0.18f);
        NEXT_GROAN_TICK.put(id, gameTime + randomBetween(random, interval));
    }

    private static int randomBetween(RandomSource random, int[] range) {
        return range[0] + random.nextInt(Math.max(1, range[1] - range[0] + 1));
    }

    /** Random ordinary-faint recovery time in [600, 1800] ticks (30&ndash;90 seconds). */
    private static int randomRecoveryTicks(ServerPlayer player) {
        int span = FaintRules.MAX_RECOVERY_TICKS - FaintRules.MIN_RECOVERY_TICKS + 1;
        return FaintRules.MIN_RECOVERY_TICKS + player.getRandom().nextInt(span);
    }

    /**
     * Starts the critical condition with a death countdown of {@code ticks} ticks. Used by
     * {@code /tarkovwounds critical}; the player dies of {@link WoundDamageTypes#ORGAN_FAILURE}
     * when the countdown expires unless revived first. Any ordinary-faint recovery timer is
     * cancelled.
     */
    public static void startCritical(ServerPlayer player, int ticks) {
        if (player == null || !player.isAlive()) {
            return;
        }
        PlayerWounds state = WoundAccess.get(player);
        state.setCriticalTicks(Math.max(1, ticks));
        state.setUnconscious(true);
        state.setUnconsciousTicks(0);
        state.setUnconsciousCooldown(Math.max(state.getUnconsciousCooldown(), 100));
        state.touch();
        beginKnockout(player);
        player.playSound(SoundEvents.PLAYER_HURT, 0.9f, 0.7f);
        sendOverlayMessage(player, Component.translatable("message.tarkovwounds.critical"));
        sync(player);
    }

    /**
     * Silently clears unconsciousness, the critical countdown, the medical posture, our Slowness /
     * Nausea effects and knockout bookkeeping. Used by reset / heal commands. Does not touch
     * vitals, limb health or the unconsciousness cooldown.
     */
    public static void clearKnockout(ServerPlayer player) {
        PlayerWounds state = WoundAccess.get(player);
        KNOCKED_OUT.remove(player.getUUID());
        releaseMedicalPose(player);
        state.clearUnconsciousAndCritical();
        state.touch();
        player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
    }

    /**
     * Finishes a revive after the caller has restored the target's vitals and cleared the
     * unconsciousness / critical flags: drops the medical posture and heavy effects, adds short
     * residual Slowness I + Nausea, plays the wake-up sound and sends the revive messages
     * ({@code revived} to the target, {@code revive_other} to the reviver when different).
     */
    public static void finishRevive(ServerPlayer target, @Nullable ServerPlayer reviver) {
        if (target == null) {
            return;
        }
        PlayerWounds state = WoundAccess.get(target);
        KNOCKED_OUT.remove(target.getUUID());
        releaseMedicalPose(target);
        state.clearUnconsciousAndCritical();
        state.touch();

        target.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, WAKE_RESIDUAL_TICKS, 0, false, false, false));


        updateLegPenalty(target, state);
        target.playSound(SoundEvents.PLAYER_BREATH, 0.9f, 1.0f);
        sendOverlayMessage(target, Component.translatable("message.tarkovwounds.revived"));
        if (reviver != null && reviver != target) {
            sendOverlayMessage(reviver, Component.translatable("message.tarkovwounds.revive_other", target.getDisplayName()));
        }
        sync(target);
    }

    /**
     * Natural recovery after an ordinary faint's recovery timer ran out (the core ticker already
     * cleared the unconscious flag): drops our knockout bookkeeping, the medical posture and the
     * heavy immobility effects, leaves short residual Slowness I + Nausea and tells the player.
     * Unlike {@link #finishRevive(ServerPlayer, ServerPlayer)} this sends {@code woke_up}, not
     * {@code revived}. The caller syncs the player (with {@code forceSync}).
     */
    private static void wakeNaturally(ServerPlayer player) {
        KNOCKED_OUT.remove(player.getUUID());
        releaseMedicalPose(player);
        player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, WAKE_RESIDUAL_TICKS, 0, false, false, false));

        player.playSound(SoundEvents.PLAYER_BREATH, 0.9f, 1.0f);
        sendOverlayMessage(player, Component.translatable("message.tarkovwounds.woke_up"));
    }

    /** Applies the medical posture, movement restrictions of a knocked-out player. */
    private static void beginKnockout(ServerPlayer player) {
        KNOCKED_OUT.add(player.getUUID());
        if (player.isPassenger()) player.stopRiding();
        if (player.isSleeping()) player.stopSleepInBed(true, true);
        ProneState.set(player, ProneState.DOWN);
        player.setSprinting(false);
        if (player.isUsingItem()) {
            player.stopUsingItem();
        }
        Vec3 motion = player.getDeltaMovement();
        if (motion.x != 0.0 || motion.z != 0.0) {
            player.setDeltaMovement(0.0, motion.y, 0.0);
        }
        applyShortEffect(player, MobEffects.MOVEMENT_SLOWDOWN, SHORT_EFFECT_TICKS, UNCONSCIOUS_SLOWNESS_AMPLIFIER);
    }

    private static void releaseMedicalPose(ServerPlayer player) {
        ProneState.set(player, ProneState.NORMAL);
    }

    /**
     * Keeps a short hidden effect active without re-sending it every tick. A stronger or longer
     * existing effect is left alone and refreshed once it is about to expire.
     */
    static void applyShortEffect(ServerPlayer player, Holder<MobEffect> effect, int duration, int amplifier) {
        MobEffectInstance current = player.getEffect(effect);
        if (current != null && current.getDuration() > 1 && current.getAmplifier() >= amplifier) {
            return;
        }
        player.addEffect(new MobEffectInstance(effect, duration, amplifier, false, false, false));
    }

    /** Cancel the ground jump impulse during a leg fracture. Climbing and swimming stay available. */
    private static void onLivingJump(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        PlayerWounds state = WoundAccess.get(player);
        if (state == null) {
            return;
        }
        if (!TarkovConfig.ENABLED.get() || player.isCreative() || player.isSpectator()
                || player.onClimbable() || player.isInWaterOrBubble() || player.isInLava()) return;
        float multiplier = LegRules.jumpMultiplier(state);
        if (multiplier >= 0.999f) {
            return;
        }
        Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x, motion.y * multiplier, motion.z);
        if (multiplier <= 0.0f) {
            player.hasImpulse = true;
        }
    }

    // ------------------------------------------------------------------ leg penalty (movement speed attribute)

    /**
     * Maintains our fixed movement-speed modifier from {@link LegRules#speedPenalty(PlayerWounds)}:
     * damaged legs slow proportionally (-35% per fully damaged leg, up to -60%), one disabled leg
     * -55% (plus the other leg's damage share and the fracture -20%, capped at -95%), both legs
     * disabled (crawling) -92%. Other modifiers and other mods' ids are never touched.
     */
    private static final ResourceLocation STEP_ID = ResourceLocation.fromNamespaceAndPath("tarkovwounds","injured_step");

    private static void updateStep(ServerPlayer p, boolean assist) {
        AttributeInstance step = p.getAttribute(Attributes.STEP_HEIGHT);
        if (step == null) return;
        var old = step.getModifier(STEP_ID);
        double amount = assist ? Math.max(0, TarkovConfig.TW_STEPHEIGHT.get() - step.getBaseValue()) : 0;
        if (old != null && Math.abs(old.amount()-amount)<1e-6) return;
        if (old != null) step.removeModifier(STEP_ID);
        if (amount>0) step.addTransientModifier(new AttributeModifier(STEP_ID,amount,AttributeModifier.Operation.ADD_VALUE));
    }

    static void updateLegPenalty(ServerPlayer player, PlayerWounds state) {
        updateStep(player, state.hasLegFracture() && !state.isUnconscious() && !player.isCreative());
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        double penalty = LegRules.speedPenalty(state);

        AttributeModifier existing = speed.getModifier(LEGS_MODIFIER_ID);
        if (penalty >= 0.0) {
            if (existing != null) {
                speed.removeModifier(LEGS_MODIFIER_ID);
            }
            return;
        }
        if (existing != null
                && existing.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                && Math.abs(existing.amount() - penalty) < PENALTY_EPSILON) {
            return;
        }
        speed.addOrUpdateTransientModifier(new AttributeModifier(
                LEGS_MODIFIER_ID, penalty, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    /** Removes our leg penalty modifier (no-op when absent). */
    static void removeLegPenalty(ServerPlayer player) {
        updateStep(player,false);
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.hasModifier(LEGS_MODIFIER_ID)) {
            speed.removeModifier(LEGS_MODIFIER_ID);
        }
    }

    // ------------------------------------------------------------------ lethal finishing damage

    /**
     * Kills the player through vanilla health with one of our fatal damage types
     * ({@link WoundDamageTypes#BLOOD_LOSS} or {@link WoundDamageTypes#ORGAN_FAILURE}). Creative
     * and spectator players are never killed by physiology. {@link VanillaDamageHandler} lets
     * these types through without zeroing them.
     */
    static void killFromWounds(ServerPlayer player, ResourceKey<DamageType> damageType) {
        killWithType(player, damageType, false);
    }

    /**
     * Kills the player through vanilla health with one of our fatal damage types.
     *
     * @param allowCreative when true (only for the voluntary {@link WoundDamageTypes#GIVE_UP})
     *                      creative players are killed as well
     */
    private static void killWithType(ServerPlayer player, ResourceKey<DamageType> damageType, boolean allowCreative) {
        if (player == null || player.isSpectator() || !player.isAlive()) {
            return;
        }
        if (!allowCreative && player.isCreative()) {
            return;
        }
        PlayerWounds state = WoundAccess.get(player);
        state.touch();
        try {
            DamageSource source = player.damageSources().source(damageType);
            player.hurt(source, Float.MAX_VALUE);
        } catch (RuntimeException e) {
            TarkovWounds.LOGGER.error("Failed to apply lethal wound damage {}", damageType.location(), e);
        }
        if (player.isAlive()) {
            // Fallback (e.g. a cooldown/invulnerability edge case, or creative before the damage type
            // tags are loaded): vanilla /kill style death (generic_kill bypasses invulnerability).
            player.kill();
        }
    }

    // ------------------------------------------------------------------ player tick

    private static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.level().isClientSide() || player.isRemoved()) {
            return;
        }
        UUID id = player.getUUID();
        TaczDamageGuard.end(player.getId());
        if (player.isSpectator()) {
            TreatmentService.cancel(player);
            // Spectators are outside the simulation: no timers, no bleeding, no pose, no speed penalty.
            KNOCKED_OUT.remove(id);
            releaseMedicalPose(player);
            removeLegPenalty(player);
            return;
        }

        DamageSettings settings = TarkovConfig.settings();
        PlayerWounds state = WoundAccess.get(player);
        long gameTime = player.level().getGameTime();

        if (!player.isAlive()) {
            TreatmentService.cancel(player);
            // Dead: only clean bookkeeping. The attachment is not copied on death, the respawned body starts healthy.
            KNOCKED_OUT.remove(id);
            releaseMedicalPose(player);
            removeLegPenalty(player);
            NEXT_BLOOD_WARNING.remove(id);
            return;
        }

        boolean forceSync = false;
        state.applyBalance(settings);

        // 0. Master switch off: physiology pauses, knockout state and penalties are released, vanilla health applies.
        if (!settings.enabled()) {
            TreatmentService.cancel(player);
            boolean wasTracked = KNOCKED_OUT.remove(id);
            boolean hadKnockoutState = wasTracked || state.isUnconscious() || state.getUnconsciousCooldown() > 0;
            releaseMedicalPose(player);
            removeLegPenalty(player);
            if (hadKnockoutState) {
                player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                state.clearUnconsciousAndCritical();
                state.setUnconsciousCooldown(0);
                state.touch();
                forceSync = true;
            }
            if (forceSync || gameTime % SYNC_INTERVAL_TICKS == 0) {
                sync(player);
            }
            return;
        }

        // Migration: legacy saves may carry a plain unconscious flag without a recovery countdown
        // (older versions had indefinite faints). Give it a random 30-90 s recovery so it can never stick.
        if (settings.unconsciousnessEnabled() && state.hasUnconsciousFlag() && !state.isCritical()
                && state.getUnconsciousTicks() <= 0) {
            state.setUnconsciousTicks(randomRecoveryTicks(player));
            state.touch();
            forceSync = true;
        }

        // 1. Timers: critical countdown / ordinary-faint recovery, unconsciousness cooldown, damage timer, bleeding timers.
        int criticalBefore = state.getCriticalTicks();
        int recoveryBefore = state.getUnconsciousTicks();
        int bleedingBefore = state.countBleedingWounds();
        float shockBefore = state.getShock();
        WoundTicker.TimerResult timers = WoundTicker.advanceTimersAndBleeding(state);
        if (timers.criticalExpired() && !player.isCreative()) {
            killFromWounds(player, WoundDamageTypes.ORGAN_FAILURE);
            return;
        }

        // 2. Blood volume: loss from bleeding wounds / damaged organs, slow out-of-combat regeneration.
        if (state.hasLostBothEyes() && !player.isCreative()) {
            killFromWounds(player,WoundDamageTypes.ORGAN_FAILURE);
            return;
        }
        if (state.getBlood() <= 0f && !player.isCreative()) {
            killFromWounds(player, WoundDamageTypes.BLOOD_LOSS);
            return;
        }
        boolean bloodChanged = WoundTicker.updateBlood(state, settings);
        if (state.getBlood() <= 0f && !player.isCreative()) {
            killFromWounds(player, WoundDamageTypes.BLOOD_LOSS);
            return;
        }

        // 2b. Wound care (v0.1.3+): a worn-out dressing re-opens the wound (pain, shock, groan) and
        // sterile dressing / surgical-kit recovery heals gradually over time instead of instantly.
        boolean dressingsExpired = !timers.dressingsExpired().isEmpty();
        if (dressingsExpired) {
            int expired = timers.dressingsExpired().size();
            state.addPain(6.0f * expired);
            state.addShock(4.0f * expired);
            state.touch();
            if (TarkovConfig.PAIN_GROANS.get()) {
                playGroan(player, 2, 0.8f, 0.85f);
            }
        }
        if (gameTime % 20 == 0) {
            WoundTicker.exposure(state, player.isInWater(), player.isSprinting(), TarkovConfig.INFECTION.get());
            if (!state.isUnconscious() && !player.isCreative()) {
                if (state.getLimb(BodyPart.STOMACH).isDisabled() || state.isOrganCritical(Organ.LIVER))
                    player.causeFoodExhaustion(0.35f);
                if (state.hasFracture(BodyPart.LEFT_ARM) || state.hasFracture(BodyPart.RIGHT_ARM)
                        || state.getLimb(BodyPart.RIGHT_ARM).getHealthFraction() < 0.5f)
                    applyShortEffect(player, MobEffects.DIG_SLOWDOWN, 25, 0);
                for (LimbState limb : state.getLimbs().values()) {
                    if (limb.infected()) {
                        applyShortEffect(player, MobEffects.WEAKNESS, 25, 0);
                        player.causeFoodExhaustion(0.22f);
                        break;
                    }
                }
            }
        }
        boolean recoveryChanged = WoundTicker.recoverFromTreatment(state);

        // 3. Shock, pain, limb regeneration and the critical condition.
        boolean shockChanged = WoundTicker.updateShock(state, settings);
        boolean painChanged = WoundTicker.updatePain(state, settings);
        boolean limbsRegenerated = WoundTicker.regenerate(state, settings);
        boolean unconsciousnessActive = settings.unconsciousnessEnabled();
        boolean enteredCritical = unconsciousnessActive && WoundTicker.enterCriticalIfNeeded(state, settings);
        boolean bleedingTimersChanged = state.countBleedingWounds() != bleedingBefore;

        // 4. Consciousness: critical condition and ordinary faints (30-90 s recovery, no manual revive needed).
        List<Component> tickMessages = new ArrayList<>();
        if (!unconsciousnessActive) {
            // Unconsciousness disabled: never leave the player lying down; limbs/blood keep simulating.
            boolean wasTracked = KNOCKED_OUT.remove(id);
            boolean hadKnockoutState = wasTracked || state.isUnconscious() || state.getUnconsciousCooldown() > 0;
            if (wasTracked) releaseMedicalPose(player);
            if (hadKnockoutState) {
                player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                state.clearUnconsciousAndCritical();
                state.setUnconsciousCooldown(0);
                state.touch();
                forceSync = true;
            }
        } else if (state.isUnconscious()) {
            // Still down: critical condition, or an ordinary faint whose recovery timer has not expired yet
            // (or was turned into the critical condition by this tick's physiology update above).
            beginKnockout(player);
            if (enteredCritical) {
                player.playSound(SoundEvents.PLAYER_HURT, 0.9f, 0.7f);
                tickMessages.add(Component.translatable("message.tarkovwounds.critical"));
            }
        } else if (timers.wokeUp()) {
            // Ordinary faint recovered on its own and physiology did not re-enter critical condition this tick.
            wakeNaturally(player);
            forceSync = true;
        } else if (KNOCKED_OUT.remove(id)) {
            // Consciousness was cleared without finishRevive (e.g. an external state edit): drop pose and heavy effects silently.
            releaseMedicalPose(player);
            player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
            forceSync = true;
        }

        // 5. Hands: an item cannot be used with a blocked hand or while unconscious.
        if (player.isUsingItem() && PlayerRestrictions.isHandBlocked(player, player.getUsedItemHand())) {
            player.stopUsingItem();
        }
        TreatmentService.tick(player);
        updateLegPenalty(player, state);
        if (LegRules.bansSprint(state)) {
            player.setSprinting(false);
        }
        boolean crawling = LegRules.isCrawling(state) && !state.isUnconscious();
        if (!state.isUnconscious()) {
            ProneState.set(player, crawling ? ProneState.CRAWLING : ProneState.NORMAL);
        }
        // LegRules already slows conscious crawling. Knockout slowness would reduce it to zero.

        tickGroans(player, state, gameTime);

        // 7c. Heavy arterial bleeding warning (disabled limb or through-wound still bleeding).
        if (state.isBleedingAny() && WoundTicker.isHeavyBleeding(state)) {
            Long nextAllowed = NEXT_HEAVY_BLEEDING_WARNING.get(id);
            if (nextAllowed == null || gameTime >= nextAllowed) {
                NEXT_HEAVY_BLEEDING_WARNING.put(id, gameTime + HEAVY_BLEEDING_WARNING_COOLDOWN_TICKS);
                MutableComponent heavyNames = Component.empty();
                boolean first = true;
                for (BodyPart part : BodyPart.values()) {
                    if (!WoundTicker.isHeavyBleeding(state.getLimb(part))) {
                        continue;
                    }
                    if (!first) {
                        heavyNames.append(", ");
                    }
                    heavyNames.append(Component.translatable(part.translationKey()));
                    first = false;
                }
                if (!first) {
                    tickMessages.add(Component.translatable("message.tarkovwounds.heavy_bleeding", heavyNames));
                }
            }
        }

        // 8. Throttled low-blood warning while the player is actively bleeding.
        boolean lowBloodWarning = false;
        if (!state.isCritical() && state.getBlood() < BLOOD_WARNING_THRESHOLD && state.isBleedingAny()) {
            Long nextAllowed = NEXT_BLOOD_WARNING.get(id);
            if (nextAllowed == null || gameTime >= nextAllowed) {
                NEXT_BLOOD_WARNING.put(id, gameTime + BLOOD_WARNING_COOLDOWN_TICKS);
                lowBloodWarning = true;
            }
        }
        if (tickMessages.isEmpty()) {
            if (shockChanged && state.getShock() >= HIGH_DISTRESS_THRESHOLD && shockBefore < HIGH_DISTRESS_THRESHOLD) {
                tickMessages.add(Component.translatable("message.tarkovwounds.shock"));
            } else if (lowBloodWarning) {
                tickMessages.add(Component.translatable("message.tarkovwounds.blood_loss_warning"));
            }
        }
        announce(player, tickMessages);

        // 9. Revision + sync (every 2 ticks keeps the HUD smooth, discrete events sync immediately on their own).
        boolean tickChanged = criticalBefore > 0 || recoveryBefore != state.getUnconsciousTicks() || timers.wokeUp()
                || enteredCritical || bloodChanged || shockChanged || painChanged || limbsRegenerated || bleedingTimersChanged
                || dressingsExpired || recoveryChanged;
        if (tickChanged) {
            state.touch();
        }
        boolean active = tickChanged || state.analgesic() || state.action() != null || bleedingBefore > 0;
        if (!active) {
            for (LimbState limb : state.getLimbs().values()) {
                if (limb.hasDressing() || limb.hasTourniquet() || limb.hasOpenWound() || limb.infected()) {
                    active = true;
                    break;
                }
            }
        }
        if (forceSync || gameTime % (active ? 4 : SYNC_INTERVAL_TICKS) == 0) {
            sync(player);
        }
    }

    // ------------------------------------------------------------------ lifecycle

    private static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        DamageSettings settings = TarkovConfig.settings();
        PlayerWounds state = WoundAccess.get(player);
        // State loaded from NBT may carry the max health of an older config; rescale it.
        state.applyBalance(settings);

        if (!settings.enabled() || !settings.unconsciousnessEnabled()) {
            KNOCKED_OUT.remove(player.getUUID());
            releaseMedicalPose(player);
            if (state.isUnconscious() || state.getUnconsciousCooldown() > 0) {
                state.clearUnconsciousAndCritical();
                state.setUnconsciousCooldown(0);
                state.touch();
            }
        } else if (state.isUnconscious()) {
            // Logged out while unconscious: restore the pose and immobility. Legacy saves without a
            // recovery countdown (older indefinite faints) get a random 30-90 s timer on login.
            if (!state.isCritical() && state.getUnconsciousTicks() <= 0) {
                state.setUnconsciousTicks(randomRecoveryTicks(player));
                state.touch();
            }
            beginKnockout(player);
        } else {
            releaseMedicalPose(player);
        }
        if (settings.enabled()) {
            updateLegPenalty(player, state);
        } else {
            removeLegPenalty(player);
        }
        sync(player);
    }

    private static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        DamageSettings settings = TarkovConfig.settings();
        PlayerWounds state = WoundAccess.get(player);
        UUID id = player.getUUID();
        KNOCKED_OUT.remove(id);
        NEXT_BLOOD_WARNING.remove(id);
        NEXT_HEAVY_BLEEDING_WARNING.remove(id);
        NEXT_GROAN_TICK.remove(id);
        TreatmentService.cancel(player);
        releaseMedicalPose(player);

        if (event.isEndConquered()) {
            // Returning from the End: NeoForge copied the attachment to the new player entity, keep the injuries.
            state.applyBalance(settings);
            if (!settings.enabled() || !settings.unconsciousnessEnabled()) {
                if (state.isUnconscious() || state.getUnconsciousCooldown() > 0) {
                    state.clearUnconsciousAndCritical();
                    state.setUnconsciousCooldown(0);
                    state.touch();
                }
            } else if (state.isUnconscious()) {
                // Legacy copies without a recovery countdown get a random 30-90 s timer.
                if (!state.isCritical() && state.getUnconsciousTicks() <= 0) {
                    state.setUnconsciousTicks(randomRecoveryTicks(player));
                    state.touch();
                }
                beginKnockout(player);
            }
            if (settings.enabled()) {
                updateLegPenalty(player, state);
            } else {
                removeLegPenalty(player);
            }
        } else {
            // Death respawn: the attachment is not copied on death, the new body starts healthy.
            state.reset(settings);
            player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
            removeLegPenalty(player);
        }
        sync(player);
    }

    private static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        UUID id = player.getUUID();
        KNOCKED_OUT.remove(id);
        NEXT_BLOOD_WARNING.remove(id);
        NEXT_HEAVY_BLEEDING_WARNING.remove(id);
        NEXT_GROAN_TICK.remove(id);
        TreatmentService.cancel(player);
        releaseMedicalPose(player);
        removeLegPenalty(player);
        TaczDamageGuard.end(player.getId());
        VanillaDamageHandler.clearPlayer(id);
        PlayerRestrictions.clearPlayer(id);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Sends the full wound snapshot to the owning client. Skipped for dead players and for
     * players without an active connection.
     */
    public static void sync(ServerPlayer player) {
        if (player == null || player.connection == null || !player.isAlive()) {
            return;
        }
        player.syncData(ModAttachments.WOUNDS.get());
    }

    /**
     * Actionbar messages above the hotbar were removed in v0.1.3 by request (the HUD overlays and
     * the ACE3 health menu show the state instead). Kept as a no-op so callers stay unchanged.
     */
    public static void sendOverlayMessage(ServerPlayer player, Component message) {
        // Intentionally empty: no text above the hotbar/inventory.
    }

    /** One decimal place, locale independent (seconds inside translated components). */
    private static String fmt1(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static final double OTHER_PLAYER_MAX_DISTANCE_SQR = 16.0;

    // ------------------------------------------------------------------ examine another player's health (v0.1.3+)

    /**
     * Answers a {@link com.tarkovwounds.network.RequestOtherHealthPayload}: when the target is
     * another online, alive player within 4 blocks, sends their nickname and a wound snapshot back
     * to the viewer ({@link OtherHealthPayload}); the client opens or refreshes the ACE3 medical
     * menu showing that player (with clickable actions that use the viewer's own items on them).
     */
    public static void sendOtherHealth(ServerPlayer viewer, @Nullable UUID targetId) {
        if (viewer == null || targetId == null || !(viewer.level() instanceof ServerLevel level)) {
            return;
        }
        ServerPlayer target = level.getServer().getPlayerList().getPlayer(targetId);
        if (target == null || target == viewer || !target.isAlive() || !viewer.isAlive()) {
            return;
        }
        if (target.level() != viewer.level() || viewer.distanceToSqr(target) > OTHER_PLAYER_MAX_DISTANCE_SQR
                || !viewer.hasLineOfSight(target)) {
            return;
        }
        PlayerWounds snapshot = WoundAccess.get(target).copy();
        PacketDistributor.sendToPlayer(viewer, new OtherHealthPayload(targetId, target.getScoreboardName(), snapshot));
    }
}
