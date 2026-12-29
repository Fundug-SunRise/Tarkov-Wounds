package com.tarkovwounds.client;

import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.network.OtherHealthPayload;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side cache of other players' wound snapshots received from the server (v0.1.3+), used by
 * the ACE3 medical menu when examining another player. A snapshot arrives as an answer to
 * {@link com.tarkovwounds.network.RequestOtherHealthPayload}; the first answer opens the menu for
 * that player, later answers simply refresh the data while it is open.
 */
public final class ClientOtherHealth {
    private record Entry(String name, PlayerWounds state) {
    }

    private static final Map<UUID, Entry> ENTRIES = new ConcurrentHashMap<>();

    private static UUID awaiting;
    private static long expires;

    public static void request(UUID target, long tick) {
        awaiting = target;
        expires = tick + 60;
        com.tarkovwounds.network.WoundsNetwork.sendRequestOtherHealth(target);
    }

    private ClientOtherHealth() {
    }

    /** Called on the client thread when an {@link OtherHealthPayload} arrives. */
    public static void receive(OtherHealthPayload payload) {
        if (payload == null || payload.target() == null || payload.state() == null) {
            return;
        }
        UUID target = payload.target();
        ENTRIES.put(target, new Entry(payload.name() != null ? payload.name() : "?", payload.state()));
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        if (mc.screen instanceof HealthMenuScreen menu) {
            // Already showing this player (refresh) or another screen: never steal the open screen.
            return;
        }
        if (!target.equals(awaiting)) return;
        awaiting = null;
        if (mc.screen == null && mc.level != null && mc.level.getGameTime() <= expires) {
            mc.setScreen(new HealthMenuScreen(target, payload.name()));
        }
    }

    /** Latest synced snapshot of the given player, or null when none has arrived yet. */
    @Nullable
    public static PlayerWounds state(UUID target) {
        Entry entry = target == null ? null : ENTRIES.get(target);
        return entry == null ? null : entry.state();
    }

    /** Latest known nickname of the given player, or null when none has arrived yet. */
    @Nullable
    public static String name(UUID target) {
        Entry entry = target == null ? null : ENTRIES.get(target);
        return entry == null ? null : entry.name();
    }

    /** Drops all cached snapshots (player change, disconnect, death). */
    public static void clear() {
        ENTRIES.clear();
        awaiting = null;
    }
}
