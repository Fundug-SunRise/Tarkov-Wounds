package com.tarkovwounds.api;

import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.registry.ModAttachments;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import org.jetbrains.annotations.Nullable;

/**
 * Single entry point for reading wound data on both logical sides.
 *
 * <p>On the server this returns the authoritative attachment. On the client it returns the
 * synced snapshot for the local player. Because the sync predicate only sends a player's
 * wounds to that player, client callers must only query the local player (TACZ's own events
 * for the local input path satisfy this).</p>
 */
public final class WoundAccess {
    private WoundAccess() {
    }

    public static PlayerWounds get(Player player) {
        return player.getData(ModAttachments.WOUNDS);
    }

    @Nullable
    public static PlayerWounds getOrNull(@Nullable Entity entity) {
        return entity instanceof Player player ? get(player) : null;
    }

    public static boolean isRightArmDisabled(Player player) {
        return get(player).isRightArmDisabled();
    }

    public static boolean isLeftArmDisabled(Player player) {
        return get(player).isLeftArmDisabled();
    }

    public static boolean isAnyArmDisabled(Player player) {
        return get(player).isAnyArmDisabled();
    }

    public static boolean isAnyLegDisabled(Player player) {
        return get(player).isAnyLegDisabled();
    }

    public static boolean isLimbDisabled(Player player, BodyPart part) {
        return get(player).isLimbDisabled(part);
    }

    public static boolean isUnconscious(Player player) {
        return get(player).isUnconscious();
    }
}
