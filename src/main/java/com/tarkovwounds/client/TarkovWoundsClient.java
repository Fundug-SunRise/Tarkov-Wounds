package com.tarkovwounds.client;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.EyeCondition;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.PlayerWounds;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client entry point for the v2 physiology HUD and screen effects. The main mod class calls
 * {@link #init(IEventBus, IEventBus)} from its client-side initialisation hook; nothing in this
 * package may be class-loaded on a dedicated server.
 *
 * <p>GUI layers registered here (effects first, HUD last):</p>
 * <ul>
 *     <li>{@code tarkovwounds:screen_effects} &ndash; above every vanilla HUD layer, below the wound HUD.
 *     It is inserted right above {@link VanillaGuiLayers#SAVING_INDICATOR}, which is the last vanilla
 *     layer in {@code Gui}'s layer list (after hotbar, health/food/experience, boss bar, title, chat,
 *     tab list and subtitles), so the blindness blur/tunnel, pain/shock redness, low-blood darkening and
 *     the unconsciousness/critical blackout also cover the hotbar, chat and boss bar instead of being
 *     drawn underneath them;</li>
 *     <li>{@code tarkovwounds:wounds_hud} &ndash; above every other layer, including the screen effects,
 *     so the HUD stays readable and sharp over the blurred/tunneled blind view, over the red pain screen's
 *     edge cases and on top of the black / black-crimson unconsciousness and critical backdrop.</li>
 * </ul>
 * <p>Vanilla health is replaced by the v2 physiology model: {@link VanillaGuiLayers#PLAYER_HEALTH}
 * (hearts) and {@link VanillaGuiLayers#ARMOR_LEVEL} are replaced with no-op layers when both
 * {@link TarkovConfig#ENABLED} and {@link TarkovConfig#VANILLA_INTEGRATION_ENABLED} are on; otherwise
 * the vanilla indicators are left untouched.</p>
 * <p>Blind eyes (from v2.1+) no longer black out halves of the screen: the effects layer blurs the world
 * ({@link BlindBlur}, registered here as a client reload listener so resource reloads recreate the post
 * chain), narrows vision with a tunnel vignette and this class sways the camera. The HUD stays visible.</p>
 * <p>Open screens (chat, inventory, pause menu, ...) are drawn by the game after all GUI layers, so
 * they still appear above both layers. Both layers skip themselves while {@code options.hideGui} (F1)
 * is set.</p>
 * <p><b>Health menu:</b> {@link #HEALTH_MENU_KEY} (default H, rebindable in Controls) opens the
 * Tarkov-style {@link HealthMenuScreen} during normal gameplay (no screen open, player alive and not
 * dying). The screen does not pause the game and closes with ESC or by pressing the key again.</p>
 */
public final class TarkovWoundsClient {
    private static final ResourceLocation SCREEN_EFFECTS_LAYER = id("screen_effects");
    private static final ResourceLocation WOUNDS_HUD_LAYER = id("wounds_hud");

    /** Opens / closes the health menu. Translation keys: {@code key.tarkovwounds.health_menu} and its category. */
    public static final KeyMapping HEALTH_MENU_KEY = new KeyMapping(
            "key.tarkovwounds.health_menu", GLFW.GLFW_KEY_H, "key.categories.tarkovwounds");

    /** Replacement for vanilla layers that the v2 blood/shock/organ model makes obsolete. */
    private static final LayeredDraw.Layer NO_OP_LAYER = (graphics, deltaTracker) -> {
    };

    /** Camera roll added at full unconscious fade, in degrees. */
    private static final float UNCONSCIOUS_ROLL_DEGREES = 72.0f;
    /** Camera pitch drop at full unconscious fade, in degrees. */
    private static final float UNCONSCIOUS_PITCH_DEGREES = 18.0f;
    /** Below this fade the camera is left untouched to avoid rendering noise. */
    private static final float CAMERA_FADE_EPSILON = 0.01f;
    /** Vanilla look limits; keeps added pitch from flipping the view when looking straight up/down. */
    private static final float MIN_PITCH = -90.0f;
    private static final float MAX_PITCH = 90.0f;

    /** Blindness dizziness strength for one blind eye / both blind eyes. */
    private static final float BLIND_SWAY_ONE_EYE = 0.55f;
    private static final float BLIND_SWAY_BOTH_EYES = 1.0f;

    private TarkovWoundsClient() {
    }

    /** Registers GUI layers, key mappings and the reload listener (mod bus) plus client tick / camera listeners (game bus). */
    public static void init(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener(TarkovWoundsClient::onRegisterGuiLayers);
        modBus.addListener(TarkovWoundsClient::onRegisterKeyMappings);
        modBus.addListener(TarkovWoundsClient::onRegisterReloadListeners);
        gameBus.addListener(TarkovWoundsClient::onClientTick);
        gameBus.addListener(TarkovWoundsClient::movement);
        gameBus.addListener(Vision::world);
        gameBus.addListener(TarkovWoundsClient::onComputeCameraAngles);
        gameBus.addListener(PlayerInteractEvent.EntityInteract.class, TarkovWoundsClient::onInspectInteract);
        gameBus.addListener(PlayerInteractEvent.EntityInteractSpecific.class, TarkovWoundsClient::onInspectInteractSpecific);
    }

    /** Last client tick a medical-menu request was sent for a player (both interact events fire for one click). */
    private static final Map<UUID, Long> LAST_INSPECT_REQUEST = new HashMap<>();

    private static void onInspectInteract(PlayerInteractEvent.EntityInteract event) {
        handleInspect(event.getEntity(), event.getTarget(), event.getLevel());
    }

    private static void onInspectInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        handleInspect(event.getEntity(), event.getTarget(), event.getLevel());
    }

    /**
     * Shift + right-click on another player asks the server for their wound snapshot; when the
     * answer arrives ({@code ClientOtherHealth}) the ACE3 medical menu opens showing that player's
     * nickname and state. A second interact event for the same click is swallowed by a short cooldown.
     */
    private static void handleInspect(Player actor, Entity target, Level level) {
        if (level == null || !level.isClientSide() || !(actor instanceof LocalPlayer local)) {
            return;
        }
        if (!(target instanceof Player other) || other == local || !other.isAlive() || !local.isShiftKeyDown()) {
            return;
        }
        long now = level.getGameTime();
        Long last = LAST_INSPECT_REQUEST.get(other.getUUID());
        if (last != null && now >= last && now - last < 10L) {
            return;
        }
        LAST_INSPECT_REQUEST.put(other.getUUID(), now);
        ClientOtherHealth.request(other.getUUID(), now);
    }

    private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        // Order matters: effects go above all vanilla layers first, then the HUD is appended above everything.
        event.registerAbove(VanillaGuiLayers.SAVING_INDICATOR, SCREEN_EFFECTS_LAYER, ScreenEffectsLayer.INSTANCE);
        event.registerAboveAll(WOUNDS_HUD_LAYER, WoundsHudLayer.INSTANCE);

        // v2 physiology: the HUD shows blood, shock and organs instead of vanilla health. When the wound
        // system is enabled and drives vanilla damage through the vanilla integration, hide the vanilla
        // hearts and armor bar; otherwise leave them untouched.
        if (TarkovConfig.ENABLED.get() && TarkovConfig.VANILLA_INTEGRATION_ENABLED.get()) {
            event.replaceLayer(VanillaGuiLayers.PLAYER_HEALTH, NO_OP_LAYER);
            event.replaceLayer(VanillaGuiLayers.ARMOR_LEVEL, NO_OP_LAYER);
        }
    }

    private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(HEALTH_MENU_KEY);
    }

    private static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        // BlindBlur is also the reload listener: after a resource reload it closes the old post chain and clears a
        // previous failure, so the lazily created blur chain is rebuilt from the (possibly changed) shader files.
        event.registerReloadListener(BlindBlur.INSTANCE);
    }

    private static LocalPlayer crouchOwner;
    private static boolean keepCrouch;

    static void capturePose(LocalPlayer p) {
        crouchOwner=p;
        keepCrouch=p!=null && p.isShiftKeyDown() && !p.isPassenger();
    }

    private static void movement(net.neoforged.neoforge.client.event.MovementInputUpdateEvent event) {
        var p=event.getEntity();
        var mc=Minecraft.getInstance();
        if (p!=mc.player || !TarkovConfig.ENABLED.get() || p.isSpectator()) return;
        var input=event.getInput();
        if (keepCrouch && crouchOwner==p) {
            if (mc.screen==null && (input.shiftKeyDown || input.jumping || p.isInWater() || p.isPassenger())) keepCrouch=false;
            else input.shiftKeyDown=true;
        }
        var state=WoundAccess.get(p);
        if (state.isUnconscious()) {
            input.jumping=false;
            input.forwardImpulse=0;
            input.leftImpulse=0;
        } else if (state.hasLegFracture() && !p.onClimbable() && !p.isInWaterOrBubble() && !p.isInLava()
                && !p.getAbilities().flying && !p.isCreative() && !p.isPassenger()) input.jumping=false;
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        // Eases pain/shock/blood, drives the unconsciousness fade, the give-up gesture and the hit tracker.
        ClientVisualState.get().tick(mc);
        if (mc.player!=crouchOwner) { crouchOwner=null; keepCrouch=false; }
        // Health menu (default H): only from normal gameplay with a living, non-dying local player.
        // While a screen is open the key press is routed to that screen (HealthMenuScreen closes on the
        // same key), so this loop never reopens it on the same press.
        while (HEALTH_MENU_KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null && mc.player.isAlive() && !mc.player.isDeadOrDying()) {
                mc.setScreen(new HealthMenuScreen());
            }
        }
    }

    private static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) {
            return;
        }
        // Only affect the local player's own view, never a spectated entity or a detached camera.
        if (event.getCamera().getEntity() != player) {
            return;
        }
        ClientVisualState visual = ClientVisualState.get();
        PlayerWounds state = WoundAccess.get(player);
        float time = visual.animationSeconds();

        float motion = TarkovConfig.CAMERA_MOTION.get().floatValue();
        if (motion <= 0 || !TarkovConfig.ENABLED.get()) return;
        if (!state.isUnconscious()) {
            MedicHands.camera(event,mc.player);
            float strain = Mth.clamp((visual.distress() - 30f) / 70f, 0, 1);
            float arm = 1 - Math.min(state.getLimb(BodyPart.LEFT_ARM).getHealthFraction(),
                    state.getLimb(BodyPart.RIGHT_ARM).getHealthFraction());
            float tremor = motion * arm * arm * (state.analgesic() ? 0.35f : 1);
            float breath = motion * strain * strain;
            event.setYaw(event.getYaw() + Mth.sin(time * 2.2f) * 1.5f * breath
                    + Mth.sin(time * 18f) * 0.52f * tremor);
            event.setPitch(Mth.clamp(event.getPitch() + Mth.cos(time * 2.7f) * 1.2f * breath
                    + Mth.cos(time * 14f) * 0.42f * tremor, MIN_PITCH, MAX_PITCH));
            event.setRoll(event.getRoll() + Mth.sin(time * 1.6f) * 2.8f * breath);
        }

        int blindEyes = (state.getLeftEye() == EyeCondition.BLIND ? 1 : 0)
                + (state.getRightEye() == EyeCondition.BLIND ? 1 : 0);
        if (blindEyes > 0) {
            float sway = motion * 0.35f * (blindEyes >= 2 ? BLIND_SWAY_BOTH_EYES : BLIND_SWAY_ONE_EYE);
            event.setYaw(event.getYaw() + (Mth.sin(time * 0.9f) * 5.0f + Mth.sin(time * 2.3f) * 2.0f) * sway);
            event.setPitch(Mth.clamp(event.getPitch()
                    + (Mth.cos(time * 1.1f) * 3.0f + Mth.sin(time * 2.9f) * 1.2f) * sway, MIN_PITCH, MAX_PITCH));
            event.setRoll(event.getRoll() + (Mth.sin(time * 0.75f) * 8.0f + Mth.sin(time * 1.9f) * 3.0f) * sway);
        }

        // Unconsciousness / critical condition: roll the camera over and drop the pitch; fades back smoothly on revive.
        float fade = visual.unconsciousFade() * motion;
        if (fade > CAMERA_FADE_EPSILON) {
            float rollDirection = Math.signum(com.tarkovwounds.api.ProneState.rest(player).cheek());
            float fall=com.tarkovwounds.api.ProneState.fall(player,event.getPartialTick() > 1 ? 1f : (float)event.getPartialTick());
            fade*=fall;
            event.setRoll(event.getRoll() + UNCONSCIOUS_ROLL_DEGREES * fade * rollDirection);
            event.setPitch(Mth.clamp(event.getPitch() - UNCONSCIOUS_PITCH_DEGREES * fade, MIN_PITCH, MAX_PITCH));
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TarkovWounds.MOD_ID, path);
    }
}
