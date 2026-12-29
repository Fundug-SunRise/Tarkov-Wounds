package com.tarkovwounds.server;

import net.neoforged.bus.api.IEventBus;

/**
 * Formerly revived/treat other players by right-clicking them with a medkit in hand.
 *
 * <p>Since v0.1.3+ all medical items are used only from the ACE3 medical menu: another player is
 * treated by opening their medical menu (Shift + right-click on them) and clicking the action
 * button there, which uses the viewer's own carried item on them. Direct medkit right-click
 * revive is therefore disabled; this class is kept so the registration call stays valid.</p>
 */
public final class WoundsReviveHandler {
    private WoundsReviveHandler() {
    }

    static void register(IEventBus gameBus) {
        // Intentionally empty: direct medkit right-click revive was replaced by the medical menu.
    }
}
