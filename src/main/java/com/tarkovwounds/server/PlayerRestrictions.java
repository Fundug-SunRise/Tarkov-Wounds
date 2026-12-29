package com.tarkovwounds.server;

import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.item.MedicalItem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hand restrictions caused by disabled arms and unconsciousness.
 *
 * <p>Main hand is blocked while the right arm is disabled or the player is unconscious; off
 * hand is blocked while the left arm is disabled or the player is unconscious. Everything
 * runs on both logical sides so the client prediction agrees with the server; the actionbar
 * warning is only sent by the server, at most once every 40 ticks per player. Inventory,
 * chat and inspection screens are never blocked.</p>
 */
public final class PlayerRestrictions {
    private static final long NOTICE_COOLDOWN_TICKS = 40L;

    /** Next game tick at which the player may see the "arm blocked" actionbar again. */
    private static final Map<UUID, Long> LAST_BLOCKED_NOTICE = new ConcurrentHashMap<>();

    private PlayerRestrictions() {
    }

    static void register(IEventBus gameBus) {
        gameBus.addListener(PlayerInteractEvent.RightClickBlock.class, PlayerRestrictions::onInteract);
        gameBus.addListener(PlayerInteractEvent.RightClickItem.class, PlayerRestrictions::onInteract);
        gameBus.addListener(PlayerInteractEvent.EntityInteract.class, PlayerRestrictions::onInteract);
        gameBus.addListener(PlayerInteractEvent.EntityInteractSpecific.class, PlayerRestrictions::onInteract);
        gameBus.addListener(PlayerInteractEvent.LeftClickBlock.class, PlayerRestrictions::onLeftClickBlock);
        gameBus.addListener(AttackEntityEvent.class, PlayerRestrictions::onAttackEntity);
        gameBus.addListener(BlockEvent.BreakEvent.class, PlayerRestrictions::onBreakBlock);
        gameBus.addListener(LivingEntityUseItemEvent.Start.class, PlayerRestrictions::onUseItemStart);
        gameBus.addListener(LivingEntityUseItemEvent.Tick.class, PlayerRestrictions::onUseItemTick);
    }

    /** Drops the per-player notification cooldown on logout. */
    static void clearPlayer(UUID id) {
        LAST_BLOCKED_NOTICE.remove(id);
    }

    /**
     * @return true when the given hand cannot be used by the player right now. Always false
     *         while the master switch is disabled.
     */
    public static boolean isHandBlocked(Player player, InteractionHand hand) {
        if (player == null || hand == null) {
            return false;
        }
        if (!TarkovConfig.ENABLED.get()) {
            return false;
        }
        PlayerWounds state = WoundAccess.get(player);
        if (state.isUnconscious()) {
            return true;
        }
        return hand == InteractionHand.MAIN_HAND ? state.isRightArmDisabled() : state.isLeftArmDisabled();
    }

    // ------------------------------------------------------------------ interaction events

    private static void onInteract(PlayerInteractEvent event) {
        Player player = event.getEntity();
        InteractionHand hand = event.getHand();
        if (!isHandBlocked(player, hand)) {
            return;
        }
        if (event instanceof ICancellableEvent cancellable) {
            cancellable.setCanceled(true);
        }

        // The disabled right arm blocks the main hand, but a working left arm must still be able
        // to use the off hand. Returning PASS makes vanilla continue its interaction loop with
        // OFF_HAND (items, medkits, shields, block placement from the off hand). FAIL would abort
        // the whole click and make off-hand healing impossible while aiming at a block.
        PlayerWounds state = WoundAccess.get(player);
        boolean allowOffhandFallback = hand == InteractionHand.MAIN_HAND
                && !state.isUnconscious() && !state.isLeftArmDisabled();
        InteractionResult result = allowOffhandFallback ? InteractionResult.PASS : InteractionResult.FAIL;
        if (event instanceof PlayerInteractEvent.RightClickBlock rightClickBlock) {
            rightClickBlock.setCancellationResult(result);
        } else if (event instanceof PlayerInteractEvent.RightClickItem rightClickItem) {
            rightClickItem.setCancellationResult(result);
        } else if (event instanceof PlayerInteractEvent.EntityInteract entityInteract) {
            entityInteract.setCancellationResult(result);
        } else if (event instanceof PlayerInteractEvent.EntityInteractSpecific entityInteractSpecific) {
            entityInteractSpecific.setCancellationResult(result);
        }

        if (allowOffhandFallback) {
            // Helpful hint when a medical item is stuck in the dead hand: tell the player to move
            // it to the off hand. No hint is sent when the off hand already holds a medical item.
            if (event.getItemStack().getItem() instanceof MedicalItem
                    && !(player.getOffhandItem().getItem() instanceof MedicalItem)) {
                notifyBlocked(player, Component.translatable("message.tarkovwounds.need_offhand"));
            }
            return;
        }
        notifyBlocked(player, blockMessage(player, hand, event.getItemStack()));
    }

    /**
     * Picks the actionbar hint: a medical item in a blocked main hand gets the dedicated
     * "use it in your off hand" hint when the off hand is still usable.
     */
    private static Component blockMessage(Player player, InteractionHand hand, ItemStack stack) {
        if (hand == InteractionHand.MAIN_HAND && !stack.isEmpty() && stack.getItem() instanceof MedicalItem) {
            PlayerWounds state = WoundAccess.get(player);
            if (!state.isLeftArmDisabled() && !state.isUnconscious()) {
                return Component.translatable("message.tarkovwounds.need_offhand");
            }
        }
        return Component.translatable("message.tarkovwounds.arm_blocked");
    }

    private static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        Player player = event.getEntity();
        if (isHandBlocked(player, InteractionHand.MAIN_HAND)) {
            event.setCanceled(true);
            notifyBlocked(player);
        }
    }

    private static void onAttackEntity(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (isHandBlocked(player, InteractionHand.MAIN_HAND)) {
            event.setCanceled(true);
            notifyBlocked(player);
        }
    }

    private static void onBreakBlock(BlockEvent.BreakEvent event) {
        Player player = event.getPlayer();
        if (isHandBlocked(player, InteractionHand.MAIN_HAND)) {
            event.setCanceled(true);
            notifyBlocked(player);
        }
    }

    // ------------------------------------------------------------------ item use events

    private static void onUseItemStart(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof Player player && isHandBlocked(player, event.getHand())) {
            event.setCanceled(true);
            notifyBlocked(player, blockMessage(player, event.getHand(), event.getItem()));
        }
    }

    private static void onUseItemTick(LivingEntityUseItemEvent.Tick event) {
        if (event.getEntity() instanceof Player player && isHandBlocked(player, event.getHand())) {
            // Deliberately not canceled: in NeoForge 21.1 a canceled Tick reports duration -1,
            // which vanilla treats as "use completed" and passes on to finishUsingItem().
            // Stopping the use directly ends the action on both sides without applying the item.
            player.stopUsingItem();
        }
    }

    // ------------------------------------------------------------------ feedback

    private static void notifyBlocked(Player player) {
        notifyBlocked(player, Component.translatable("message.tarkovwounds.arm_blocked"));
    }

    /**
     * Actionbar hints above the hotbar were removed in v0.1.3 by request: blocked-hand actions
     * still fail silently (no text above the inventory).
     */
    private static void notifyBlocked(Player player, Component message) {
        // Intentionally empty: no text above the hotbar/inventory.
    }
}
