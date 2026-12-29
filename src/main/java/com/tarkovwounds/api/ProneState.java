package com.tarkovwounds.api;

import com.tarkovwounds.registry.ModAttachments;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Medical posture is independent of the forced pose owned by TaCZ or another movement mod. */
public final class ProneState {
    public static final byte NORMAL = 0, DOWN = 1, CRAWLING = 2;
    private static final Map<Player, Byte> CLIENT_SHAPES = new WeakHashMap<>();
    private ProneState() {}

    public static byte get(Player player) {
        if (!player.hasData(ModAttachments.POSTURE.get())) return NORMAL;
        return player.getData(ModAttachments.POSTURE.get());
    }

    public static void set(ServerPlayer player, byte posture) {
        if (get(player) == posture) return;
        player.setData(ModAttachments.POSTURE.get(), posture);
        player.refreshDimensions();
    }

    public static void onSize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Player p) || get(p) == NORMAL) return;
        float scale = p.getScale();
        event.setNewSize(EntityDimensions.scalable(0.6f, 0.56f).withEyeHeight(0.29f).scale(scale));
    }

    public static void clientTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (!player.level().isClientSide()) return;
        byte posture = get(player);
        if (CLIENT_SHAPES.getOrDefault(player, NORMAL) == posture) return;
        if (posture == NORMAL) CLIENT_SHAPES.remove(player);
        else CLIENT_SHAPES.put(player, posture);
        player.refreshDimensions();
    }
}
