package com.tarkovwounds.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.DamageSettings;
import com.tarkovwounds.core.EyeCondition;
import com.tarkovwounds.core.EyeSide;
import com.tarkovwounds.core.HitOutcome;
import com.tarkovwounds.core.LimbState;
import com.tarkovwounds.core.Organ;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.core.Wound;
import com.tarkovwounds.core.WoundType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * GameMaster-only testing and administration commands under {@code /tarkovwounds}.
 * Every sub-command targets the executing player and syncs the wound snapshot immediately.
 */
public final class WoundsCommands {
    public static final int DEFAULT_CRITICAL_TICKS = 600;
    public static final int MIN_CRITICAL_TICKS = 20;
    public static final int MAX_CRITICAL_TICKS = 1200;
    public static final int MIN_FAINT_TICKS = 20;
    public static final int MAX_FAINT_TICKS = 3600;

    /** Rolls used by {@code /tarkovwounds damage}: always damages the (left) eye on head hits and maximises faint chance. */
    private static final float FORCED_EYE_ROLL = 0.0f;
    private static final float FORCED_SIDE_ROLL = 0.1f;
    private static final float FORCED_FAINT_ROLL = 0.0f;

    private static final List<String> PART_IDS = Arrays.stream(BodyPart.values()).map(BodyPart::id).toList();
    private static final List<String> TYPE_IDS = Arrays.stream(WoundType.values()).map(WoundType::id).toList();
    private static final List<String> EYE_SIDE_IDS = Arrays.stream(EyeSide.values()).map(EyeSide::id).toList();
    private static final List<String> EYE_CONDITION_IDS = Arrays.stream(EyeCondition.values()).map(EyeCondition::id).toList();
    private static final List<String> ORGAN_IDS = Arrays.stream(Organ.values()).map(Organ::id).toList();

    private WoundsCommands() {
    }

    static void register(IEventBus gameBus) {
        gameBus.addListener(RegisterCommandsEvent.class, WoundsCommands::onRegisterCommands);
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    /** Registers the command tree on the given dispatcher. */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("tarkovwounds")
                .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("reset")
                        .executes(WoundsCommands::reset))
                .then(Commands.literal("damage")
                        .then(Commands.argument("part", StringArgumentType.word())
                                .suggests(suggestions(PART_IDS))
                                .then(Commands.argument("amount", FloatArgumentType.floatArg(0.01f, 1000.0f))
                                        .executes(ctx -> damage(ctx, WoundType.GUNSHOT))
                                        .then(Commands.argument("type", StringArgumentType.word())
                                                .suggests(suggestions(TYPE_IDS))
                                                .executes(ctx -> damage(ctx, parseType(ctx)))))))
                .then(Commands.literal("eye")
                        .then(Commands.argument("side", StringArgumentType.word())
                                .suggests(suggestions(EYE_SIDE_IDS))
                                .then(Commands.argument("condition", StringArgumentType.word())
                                        .suggests(suggestions(EYE_CONDITION_IDS))
                                        .executes(WoundsCommands::eye))))
                .then(Commands.literal("faint")
                        .executes(ctx -> faint(ctx, -1))
                        .then(Commands.argument("ticks", IntegerArgumentType.integer(MIN_FAINT_TICKS, MAX_FAINT_TICKS))
                                .executes(ctx -> faint(ctx, IntegerArgumentType.getInteger(ctx, "ticks")))))
                .then(Commands.literal("critical")
                        .executes(ctx -> critical(ctx, DEFAULT_CRITICAL_TICKS))
                        .then(Commands.argument("ticks", IntegerArgumentType.integer(MIN_CRITICAL_TICKS, MAX_CRITICAL_TICKS))
                                .executes(ctx -> critical(ctx, IntegerArgumentType.getInteger(ctx, "ticks")))))
                .then(Commands.literal("revive")
                        .executes(WoundsCommands::revive))
                .then(Commands.literal("pain")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0.0f, PlayerWounds.MAX_PAIN))
                                .executes(WoundsCommands::pain)))
                .then(Commands.literal("blood")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0.0f, PlayerWounds.MAX_BLOOD))
                                .executes(WoundsCommands::blood)))
                .then(Commands.literal("shock")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0.0f, PlayerWounds.MAX_SHOCK))
                                .executes(WoundsCommands::shock)))
                .then(Commands.literal("organ")
                        .then(Commands.argument("organ", StringArgumentType.word())
                                .suggests(suggestions(ORGAN_IDS))
                                .then(Commands.argument("value", FloatArgumentType.floatArg(0.0f, Organ.MAX_HEALTH))
                                        .executes(WoundsCommands::organ))))
                .then(Commands.literal("heal")
                        .executes(ctx -> heal(ctx, null))
                        .then(Commands.argument("part", StringArgumentType.word())
                                .suggests(suggestions(PART_IDS))
                                .executes(ctx -> heal(ctx, parsePart(ctx, "part")))))
                .then(Commands.literal("status")
                        .executes(WoundsCommands::status)));
    }

    // ------------------------------------------------------------------ sub-commands

    /** {@code /tarkovwounds reset}: full reset of the caller's wound state, pose and timers. */
    private static int reset(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        DamageSettings settings = TarkovConfig.settings();
        PlayerWounds state = WoundAccess.get(player);
        ServerWoundHandler.clearKnockout(player);
        state.reset(settings);
        ServerWoundHandler.updateLegPenalty(player, state);
        ServerWoundHandler.sync(player);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.reset.success"), false);
        return 1;
    }

    /** {@code /tarkovwounds damage <part> <amount> [type]}: forced hit on the caller (no exit wound). */
    private static int damage(CommandContext<CommandSourceStack> ctx, WoundType type) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        BodyPart part = parsePart(ctx, "part");
        float amount = FloatArgumentType.getFloat(ctx, "amount");
        if (!TarkovConfig.settings().enabled()) {
            ctx.getSource().sendFailure(Component.translatable("command.tarkovwounds.error.disabled"));
            return 0;
        }
        HitOutcome outcome = ServerWoundHandler.applyForcedHit(player, part, amount, type, null,
                FORCED_EYE_ROLL, FORCED_SIDE_ROLL, FORCED_FAINT_ROLL);
        if (outcome.ignored()) {
            ctx.getSource().sendFailure(Component.translatable("command.tarkovwounds.error.hit_ignored"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.damage.success",
                Component.translatable(outcome.part().translationKey()),
                Component.translatable(outcome.type().translationKey()),
                fmt1(outcome.incomingDamage()),
                outcome.woundStage()), false);
        return 1;
    }

    /** {@code /tarkovwounds eye <left|right> <healthy|irritated|blind>}. */
    private static int eye(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String rawSide = StringArgumentType.getString(ctx, "side");
        String rawCondition = StringArgumentType.getString(ctx, "condition");
        EyeSide side = EyeSide.fromId(rawSide)
                .orElseThrow(() -> unknownValue("command.tarkovwounds.error.unknown_eye", rawSide));
        EyeCondition condition = EyeCondition.fromId(rawCondition)
                .orElseThrow(() -> unknownValue("command.tarkovwounds.error.unknown_condition", rawCondition));

        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(TarkovConfig.settings());
        state.setEye(side, condition);
        state.touch();
        ServerWoundHandler.sync(player);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.eye.success",
                Component.translatable(side.translationKey()),
                Component.translatable(condition.translationKey())), false);
        return 1;
    }

    /**
     * {@code /tarkovwounds faint [ticks]}: ordinary faint that recovers on its own. Without
     * {@code ticks} a random 30&ndash;90 s recovery time is chosen; with {@code ticks} the
     * recovery takes exactly that many ticks (20..3600, for tests).
     */
    private static int faint(CommandContext<CommandSourceStack> ctx, int ticks) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        DamageSettings settings = TarkovConfig.settings();
        if (!settings.enabled()) {
            ctx.getSource().sendFailure(Component.translatable("command.tarkovwounds.error.disabled"));
            return 0;
        }
        if (!settings.unconsciousnessEnabled()) {
            ctx.getSource().sendFailure(Component.translatable("command.tarkovwounds.error.unconsciousness_disabled"));
            return 0;
        }
        int chosenTicks;
        if (ticks > 0) {
            chosenTicks = ticks;
            ServerWoundHandler.knockOut(player, chosenTicks);
        } else {
            chosenTicks = ServerWoundHandler.knockOutWithRandomRecovery(player);
        }
        if (chosenTicks <= 0) {
            return 0;
        }
        String seconds = fmt1(chosenTicks / 20.0f);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.faint.success", seconds), false);
        return 1;
    }

    /** {@code /tarkovwounds critical [ticks]}: starts the critical condition with a death countdown. */
    private static int critical(CommandContext<CommandSourceStack> ctx, int ticks) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        DamageSettings settings = TarkovConfig.settings();
        if (!settings.enabled()) {
            ctx.getSource().sendFailure(Component.translatable("command.tarkovwounds.error.disabled"));
            return 0;
        }
        if (!settings.unconsciousnessEnabled()) {
            ctx.getSource().sendFailure(Component.translatable("command.tarkovwounds.error.unconsciousness_disabled"));
            return 0;
        }
        ServerWoundHandler.startCritical(player, ticks);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.critical.success", ticks), false);
        return 1;
    }

    /** {@code /tarkovwounds revive}: revives the caller without consuming any item. */
    private static int revive(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!TarkovConfig.settings().enabled()) {
            ctx.getSource().sendFailure(Component.translatable("command.tarkovwounds.error.disabled"));
            return 0;
        }
        if (!TreatmentService.reviveSelf(player)) {
            // Already conscious: nothing to revive.
            ctx.getSource().sendFailure(Component.translatable("command.tarkovwounds.error.not_unconscious"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.revive.success"), false);
        return 1;
    }

    /** {@code /tarkovwounds pain <value>}. */
    private static int pain(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        float value = FloatArgumentType.getFloat(ctx, "value");
        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(TarkovConfig.settings());
        state.setPain(value);
        state.touch();
        ServerWoundHandler.sync(player);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.pain.success",
                fmt1(state.getPain())), false);
        return 1;
    }

    /** {@code /tarkovwounds blood <value>}: sets blood volume (0..100). */
    private static int blood(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        float value = FloatArgumentType.getFloat(ctx, "value");
        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(TarkovConfig.settings());
        state.setBlood(value);
        state.touch();
        ServerWoundHandler.sync(player);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.blood.success",
                fmt1(state.getBlood())), false);
        return 1;
    }

    /** {@code /tarkovwounds shock <value>}: sets combat shock (0..100). */
    private static int shock(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        float value = FloatArgumentType.getFloat(ctx, "value");
        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(TarkovConfig.settings());
        state.setShock(value);
        state.touch();
        ServerWoundHandler.sync(player);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.shock.success",
                fmt1(state.getShock())), false);
        return 1;
    }

    /** {@code /tarkovwounds organ <brain|heart|lungs|liver> <value>}: sets an organ's health (0..100). */
    private static int organ(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String rawOrgan = StringArgumentType.getString(ctx, "organ");
        Organ organ = Organ.fromId(rawOrgan)
                .orElseThrow(() -> unknownValue("command.tarkovwounds.error.unknown_organ", rawOrgan));
        float value = FloatArgumentType.getFloat(ctx, "value");
        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(TarkovConfig.settings());
        state.setOrganHealth(organ, value);
        state.touch();
        ServerWoundHandler.sync(player);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.tarkovwounds.organ.success",
                Component.translatable(organ.translationKey()), organCondition(state,organ)), false);
        return 1;
    }

    /**
     * {@code /tarkovwounds heal [part]}: without a part restores the whole body (all limbs to
     * full health, all wounds cleared, bleeding stopped, irritated eyes healed, all organs 100,
     * blood 100, shock 0, pain 0, unconsciousness/critical cleared); with a part only that limb
     * is restored (blood, organs, eyes and consciousness are left alone). Blind eyes are never
     * healed here.
     */
    private static int heal(CommandContext<CommandSourceStack> ctx, @Nullable BodyPart only) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        DamageSettings settings = TarkovConfig.settings();
        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(settings);

        List<BodyPart> restored = new ArrayList<>();
        if (only != null) {
            LimbState limb = state.getLimb(only);
            boolean wasDisabled = limb.isDisabled();
            limb.setHealth(limb.getMaxHealth());
            limb.stopBleeding();
            limb.clearWounds();
            if (wasDisabled) {
                restored.add(only);
            }
            state.touch();
            ServerWoundHandler.updateLegPenalty(player, state);
            ServerWoundHandler.sync(player);

            Component restoredNote = restoredNote(restored);
            ctx.getSource().sendSuccess(() -> withRestored(Component.translatable(
                    "command.tarkovwounds.heal.part.success", Component.translatable(only.translationKey())), restoredNote), false);
            return 1;
        }

        // Whole-body heal: also clears unconsciousness, the critical countdown, pose and effects.
        ServerWoundHandler.clearKnockout(player);
        state.setUnconsciousCooldown(0);
        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            boolean wasDisabled = limb.isDisabled();
            limb.setHealth(limb.getMaxHealth());
            limb.stopBleeding();
            limb.clearWounds();
            if (wasDisabled) {
                restored.add(part);
            }
        }
        for (EyeSide side : EyeSide.values()) {
            if (state.getEye(side) == EyeCondition.IRRITATED) {
                state.setEye(side, EyeCondition.HEALTHY);
            }
        }
        for (Organ organ : Organ.values()) {
            state.setOrganHealth(organ, Organ.MAX_HEALTH);
        }
        state.setBlood(PlayerWounds.MAX_BLOOD);
        state.setShock(0f);
        state.setPain(0f);
        state.touch();
        ServerWoundHandler.updateLegPenalty(player, state);
        ServerWoundHandler.sync(player);

        Component restoredNote = restoredNote(restored);
        ctx.getSource().sendSuccess(() -> withRestored(Component.translatable(
                "command.tarkovwounds.heal.success", player.getDisplayName()), restoredNote), false);
        return 1;
    }

    /** {@code /tarkovwounds status}: multiline chat report of the caller's physiology. */
    private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        PlayerWounds state = WoundAccess.get(player);
        state.applyBalance(TarkovConfig.settings());
        CommandSourceStack source = ctx.getSource();

        source.sendSuccess(() -> Component.translatable("command.tarkovwounds.status.header", player.getDisplayName())
                .withStyle(ChatFormatting.GOLD), false);

        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            Component partName = Component.translatable(part.translationKey());
            Component flags = limbFlags(limb);
            Component wound = woundSummary(limb);
            source.sendSuccess(() -> Component.translatable("command.tarkovwounds.status.limb",
                    partName, flags, wound), false);
        }

        source.sendSuccess(() -> Component.translatable("command.tarkovwounds.status.blood",
                fmt1(state.getBlood())), false);
        source.sendSuccess(() -> Component.translatable("command.tarkovwounds.status.shock",
                fmt1(state.getShock())), false);
        source.sendSuccess(() -> Component.translatable("command.tarkovwounds.status.pain",
                fmt1(state.getPain()), fmt1(state.getBaselinePain())), false);

        for (Organ organ : Organ.values()) {
            Component organName = Component.translatable(organ.translationKey());
            Component organHealth = organCondition(state,organ);
            source.sendSuccess(() -> Component.translatable("command.tarkovwounds.status.organ",
                    organName, organHealth), false);
        }

        source.sendSuccess(() -> Component.translatable("command.tarkovwounds.status.eyes",
                Component.translatable(state.getLeftEye().translationKey()),
                Component.translatable(state.getRightEye().translationKey())), false);

        Component consciousText = Component.translatable(state.isUnconscious()
                ? "command.tarkovwounds.conscious.no"
                : "command.tarkovwounds.conscious.yes");
        String faintSeconds = fmt1(state.getUnconsciousTicks() / 20.0f);
        String criticalSeconds = fmt1(state.getCriticalTicks() / 20.0f);
        source.sendSuccess(() -> Component.translatable("command.tarkovwounds.status.unconscious",
                consciousText, faintSeconds, criticalSeconds), false);
        return 1;
    }

    // ------------------------------------------------------------------ helpers

    private static BodyPart parsePart(CommandContext<CommandSourceStack> ctx, String argument) throws CommandSyntaxException {
        String raw = StringArgumentType.getString(ctx, argument);
        return BodyPart.fromId(raw)
                .orElseThrow(() -> unknownValue("command.tarkovwounds.error.unknown_part", raw));
    }

    private static WoundType parseType(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String raw = StringArgumentType.getString(ctx, "type");
        return WoundType.fromId(raw)
                .orElseThrow(() -> unknownValue("command.tarkovwounds.error.unknown_type", raw));
    }

    private static CommandSyntaxException unknownValue(String translationKey, String rawValue) {
        return new SimpleCommandExceptionType(Component.translatable(translationKey, rawValue)).create();
    }

    private static SuggestionProvider<CommandSourceStack> suggestions(List<String> values) {
        return (ctx, builder) -> SharedSuggestionProvider.suggest(values, builder);
    }

    private static Component organCondition(PlayerWounds state, Organ organ) {
        return Component.translatable("field.tarkovwounds." + (state.isOrganFailed(organ) ? "failed" :
                state.isOrganCritical(organ) ? "severe" :
                state.getOrganHealth(organ) < Organ.MAX_HEALTH - 0.01f ? "injured" : "healthy"));
    }

    private static Component limbFlags(LimbState limb) {
        List<Component> flags = new ArrayList<>();
        if (limb.isDisabled()) {
            flags.add(Component.translatable("command.tarkovwounds.status.limb.disabled"));
        } else if (limb.getHealthFraction() < 0.9999f) {
            flags.add(Component.translatable(limb.getHealthFraction() <= 0.3f
                    ? "field.tarkovwounds.severe" : "field.tarkovwounds.injured"));
        }
        if (limb.hasFragment()) flags.add(Component.translatable("field.tarkovwounds.fragment"));
        if (limb.infected()) flags.add(Component.translatable("field.tarkovwounds.infected"));
        if (limb.hasTourniquet()) flags.add(Component.translatable("field.tarkovwounds.tq", limb.tourniquetTicks()/20));
        int bleeding = limb.bleedingWoundCount();
        if (bleeding > 0) {
            flags.add(Component.translatable("command.tarkovwounds.status.limb.bleeding", bleeding));
        }
        if (flags.isEmpty()) {
            return Component.translatable("command.tarkovwounds.status.limb.ok");
        }
        MutableComponent joined = Component.empty();
        for (int i = 0; i < flags.size(); i++) {
            if (i > 0) {
                joined.append(", ");
            }
            joined.append(flags.get(i));
        }
        return joined;
    }

    private static Component woundSummary(LimbState limb) {
        Wound wound = limb.getDominantWound();
        if (wound == null) {
            return Component.translatable("command.tarkovwounds.status.limb.nowound");
        }
        return Component.translatable("command.tarkovwounds.status.limb.wound",
                Component.translatable(wound.type().translationKey()), wound.stage());
    }

    @Nullable
    private static Component restoredNote(List<BodyPart> restored) {
        return restored.isEmpty() ? null : TreatmentService.joinParts(restored);
    }

    private static Component withRestored(Component base, @Nullable Component restoredParts) {
        if (restoredParts == null) {
            return base;
        }
        return base.copy().append(". ").append(Component.translatable("message.tarkovwounds.limb_restored", restoredParts));
    }

    /** One decimal place, locale independent (numbers inside translated components). */
    private static String fmt1(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
