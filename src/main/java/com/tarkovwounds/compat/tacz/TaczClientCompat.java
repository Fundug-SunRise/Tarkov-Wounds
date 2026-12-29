package com.tarkovwounds.compat.tacz;

import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.PlayerWounds;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Client-only TACZ hook. Must only be loaded from client initialization code after checking that
 * TACZ is loaded ({@code ModList.get().isLoaded("tacz")}). No {@code @EventBusSubscriber}.
 *
 * <p>When the local player cannot hold a weapon steady (either arm disabled, or unconscious),
 * any active aim-down-sights state is dropped once per tick while it is present. TACZ's
 * {@code LocalPlayerAim.aim(false)} clears the client aiming flag immediately and sends a single
 * {@code ClientMessagePlayerAim(false)} packet to the server, so the call is guarded by the
 * current aiming flag and never runs for a healthy player or while the mod is disabled.</p>
 */
public final class TaczClientCompat {
    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    private TaczClientCompat() {
    }

    /** Registers the client tick listener on the game bus. Idempotent. */
    public static void register(IEventBus gameBus) {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        gameBus.register(TaczClientCompat.class);
    }

    // LOWEST so this runs after TACZ's own NORMAL-priority aim key handler (AimKey.onAimHoldingPreInput),
    // which would otherwise re-enable aiming for the rest of the tick when hold-to-aim is enabled.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        if (!TarkovConfig.ENABLED.get() || !TarkovConfig.TACZ_INTEGRATION_ENABLED.get()) {
            return;
        }
        PlayerWounds wounds = WoundAccess.get(player);
        if (!wounds.isRightArmDisabled() && !wounds.isLeftArmDisabled() && !wounds.isUnconscious() && wounds.action() == null) {
            return;
        }
        // LocalPlayer implements IClientPlayerGunOperator through TACZ's mixin.
        if (!(player instanceof IClientPlayerGunOperator operator)) {
            return;
        }
        if (operator.isAim()) {
            // Only sends a packet when the local aiming flag is actually set. If TACZ's own
            // hold-to-aim handler flips it back on next tick, we drop it again after that handler
            // has run, so aiming progress never builds up while the restriction is active.
            operator.aim(false);
        }
    }
}
