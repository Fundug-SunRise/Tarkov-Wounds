package com.tarkovwounds.client;

import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.EyeCondition;
import com.tarkovwounds.core.PlayerWounds;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/**
 * Full-screen wound feedback, rendered above every vanilla HUD layer and below the wound HUD
 * (registered right above {@code VanillaGuiLayers.SAVING_INDICATOR}, the last vanilla layer).
 * Pain/shock redness, vignettes, low-blood darkening, blur, eye overlays and the unconsciousness /
 * critical blackout therefore also cover the hotbar, chat and boss bar; only the wound HUD layer
 * (which also carries the unconscious / critical text) is drawn on top of them.
 *
 * <p>Draw order:</p>
 * <ol>
 *     <li><b>blindness blur</b> (real post-processing, {@link BlindBlur}, skipped while {@code fade >= 0.98}):
 *     blurs the main render target &ndash; the world plus every vanilla HUD layer drawn below this layer
 *     &ndash; before any overlay of this layer is drawn. Radius is 5.0 with one blind eye and 9.0 with both.
 *     It is independent of {@code PAIN_OVERLAY_STRENGTH};</li>
 *     <li>cosmetic effects (skipped entirely when {@code PAIN_OVERLAY_STRENGTH == 0}): pain
 *     darkening &rarr; dark vignette &rarr; low-blood tunnel vision &rarr; red vignette (pain/shock
 *     distress) &rarr; low-blood red veil &rarr; dense red pain/shock screen ({@code pain_red.png}
 *     plus a dark-red overlay fill);</li>
 *     <li>irritated eyes: bloody haze on that eye's half of the screen (scaled by the overlay strength);</li>
 *     <li><b>blind eyes: tunnel vision only</b> &ndash; {@code blind_tunnel.png} (transparent centre, nearly
 *     opaque dark periphery) with alpha 0.82 for one blind eye and 1.0 for both. No half or full black
 *     screen, no {@code blind_left/blind_right}, independent of the overlay strength;</li>
 *     <li>unconsciousness (black + light dark-red tint) or critical condition (black-crimson
 *     background with a pulsing red vignette); these always work, independent of the overlay strength, and
 *     cover the blurred/tunneled world until the player wakes up or is revived.</li>
 * </ol>
 *
 * <p>The wound HUD layer ({@code tarkovwounds:wounds_hud}) is registered above this layer and stays
 * visible and crisp on top of everything painted here: while unconscious/critical the damage panel remains
 * in the top-right corner together with the centred status text, and while blind (one or both eyes) the
 * world is blurred, tunneled and the camera sways, but the HUD panel is still shown.</p>
 *
 * <p>Open screens (chat, inventory, pause menu, ...) are drawn by the game after all GUI layers, so
 * they still cover this layer. The layer skips itself (including the blur) while {@code options.hideGui}
 * (F1) is set and while the local player is dead/dying.</p>
 */
public final class ScreenEffectsLayer implements LayeredDraw.Layer {
    public static final ScreenEffectsLayer INSTANCE = new ScreenEffectsLayer();

    /** Pain below which the dark vignette is not drawn at all. */
    private static final float VIGNETTE_MIN_PAIN = 3.0f;
    /** Distress above which the red vignette starts to appear. */
    private static final float RED_VIGNETTE_START = 35.0f;
    /** Distress at which the dense red pain/shock screen starts / reaches full strength. */
    private static final float PAIN_RED_START = 45.0f;
    private static final float PAIN_RED_FULL = 100.0f;
    /** Low-blood factor: 0 at 50% blood, 1 at 18% blood. */
    private static final float LOW_BLOOD_START = 50.0f;
    private static final float LOW_BLOOD_RANGE = 32.0f;
    /** Blood below this adds a light red veil on top of the dark tunnel vision. */
    private static final float LOW_BLOOD_VEIL_START = 35.0f;
    /** Alpha of the unconsciousness blackout when the fade is at 1. */
    private static final float UNCONSCIOUS_BLACKOUT_ALPHA = 0.97f;
    /** Alpha of the critical-condition dark-crimson background when the fade is at 1. */
    private static final float CRITICAL_BACKGROUND_ALPHA = 0.985f;

    /** At or above this unconsciousness/critical fade the blackout already covers the world, so blur is skipped. */
    private static final float BLUR_MAX_FADE = 0.98f;
    /** Post-chain blur radius (vanilla blur scale, 1..10) for one blind eye and for both blind eyes. */
    private static final float BLUR_RADIUS_ONE_EYE = 5.0f;
    private static final float BLUR_RADIUS_BOTH_EYES = 9.0f;
    /** Tunnel-vision overlay alpha for one blind eye / both blind eyes. */
    private static final float TUNNEL_ALPHA_ONE_EYE = 0.82f;
    private static final float TUNNEL_ALPHA_BOTH_EYES = 1.0f;

    private ScreenEffectsLayer() {
    }

    @Override
    public void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null || mc.options.hideGui) {
            return;
        }
        if (!player.isAlive() || player.isDeadOrDying()) {
            return;
        }
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        if (width <= 0 || height <= 0) {
            return;
        }

        PlayerWounds state = WoundAccess.get(player);
        ClientVisualState visual = ClientVisualState.get();

        float strength = Mth.clamp(TarkovConfig.PAIN_OVERLAY_STRENGTH.get().floatValue(), 0.0f, 2.0f);
        float fade = Mth.clamp(visual.unconsciousFade(), 0.0f, 1.0f);
        float pain = Mth.clamp(visual.smoothedPain(), 0.0f, PlayerWounds.MAX_PAIN);
        float shock = Mth.clamp(visual.smoothedShock(), 0.0f, PlayerWounds.MAX_SHOCK);
        float blood = Mth.clamp(visual.smoothedBlood(), 0.0f, PlayerWounds.MAX_BLOOD);
        float pulse = Mth.clamp(visual.painPulse(), 0.0f, 1.0f);
        float time = visual.animationSeconds();

        EyeCondition leftEye = state.getLeftEye();
        EyeCondition rightEye = state.getRightEye();
        int blindEyes = (leftEye == EyeCondition.BLIND ? 1 : 0) + (rightEye == EyeCondition.BLIND ? 1 : 0);

        // 1. Blindness blur first: it processes the main render target (world + everything drawn before this layer),
        //    so all overlays below and the HUD layer above stay sharp. Works even with PAIN_OVERLAY_STRENGTH = 0.
        if (blindEyes > 0 && fade < BLUR_MAX_FADE) {
            applyBlindBlur(graphics, mc, deltaTracker, blindEyes);
        }

        // 2. Cosmetic pain/shock/blood overlays.
        if (strength > 0.0f || blood < TarkovConfig.TW_START.get()) {
            renderPainAndBloodEffects(graphics, width, height, pain, shock, blood, pulse, time, strength);
        }

        // 3. Eye effects: irritated haze, then tunnel vision for blind eyes.
        renderIrritatedHaze(graphics, width, height, leftEye, rightEye, strength);
        renderBlindTunnel(graphics, width, height, blindEyes);

        // 4. Unconsciousness / critical condition blackout on top of everything else.
        renderUnconscious(graphics, width, height, fade, state.isCritical(), time);
    }

    // ------------------------------------------------------------------ blindness blur

    /**
     * Runs the post-processing blur over the main render target. Everything queued in the GuiGraphics buffer is
     * flushed first so the target is complete; {@link BlindBlur#apply} rebinds the main target afterwards.
     */
    private static void applyBlindBlur(GuiGraphics graphics, Minecraft mc, DeltaTracker deltaTracker, int blindEyes) {
        float radius = blindEyes >= 2 ? BLUR_RADIUS_BOTH_EYES : BLUR_RADIUS_ONE_EYE;
        float partialTicks = deltaTracker.getGameTimeDeltaPartialTick(false);
        graphics.flush();
        BlindBlur.apply(mc, partialTicks, radius);
    }

    // ------------------------------------------------------------------ pain, shock & blood loss

    private static void renderPainAndBloodEffects(GuiGraphics graphics, int width, int height, float pain, float shock,
                                                  float blood, float pulse, float time, float strength) {
        float painNorm = pain / PlayerWounds.MAX_PAIN;
        float distress = Math.max(pain, shock * 0.85f);
        float cappedStrength = Math.min(strength, 1.2f);

        float loss=Vision.darkness(blood);
        float dark=Math.max((float)Math.pow(painNorm,1.35)*.22f*strength+pulse*.12f*strength,
                Math.max(0,loss-.16f)*.73f);
        if(dark>.004f) graphics.fill(0,0,width,height,GuiRenderUtil.argb(Math.min(.69f,dark),0));
        float rim=Math.max(loss*.94f,pain>=VIGNETTE_MIN_PAIN?(.05f+.60f*painNorm)*strength:0);
        if(rim>.004f) GuiRenderUtil.blitFullscreen(graphics,ClientAssets.VIGNETTE,width,height,Math.min(.94f,rim));

        // 4. Red vignette: fades in earlier (35 distress, was 45), stronger and flares harder on every spike.
        float redBase = Mth.clamp((distress - RED_VIGNETTE_START) / (PlayerWounds.MAX_PAIN - RED_VIGNETTE_START), 0.0f, 1.0f);
        if (redBase > 0.0f || pulse > 0.0f) {
            float red = (float) (Math.pow(redBase, 1.22) * 0.70 * strength) + pulse * 0.50f * strength;
            if (redBase > 0.0f) {
                float throb = 0.88f + 0.12f * Mth.sin(time * 4.8f);
                red *= Mth.lerp(redBase, 1.0f, throb);
            }
            GuiRenderUtil.blitFullscreen(graphics, ClientAssets.VIGNETTE_RED, width, height, Mth.clamp(red, 0.0f, 1.0f));
        }

        // Keep the world visible through intense pain. Low blood mainly affects peripheral vision.
        float ramp = Mth.clamp((distress - PAIN_RED_START) / (PAIN_RED_FULL - PAIN_RED_START), 0.0f, 1.0f);
        if (ramp > 0.001f) {
            float throb = 0.90f + 0.10f * Mth.sin(time * 5.6f);
            float redScreen = (float) (Math.pow(ramp, 1.3) * 0.35 * cappedStrength) * throb + pulse * 0.12f * cappedStrength;
            GuiRenderUtil.blitFullscreen(graphics, ClientAssets.PAIN_RED, width, height, Mth.clamp(redScreen, 0.0f, 1.0f));
            float wash = Mth.clamp(0.09f * ramp * strength, 0.0f, 0.16f);
            if (wash > 0.004f) {
                graphics.fill(0, 0, width, height, GuiRenderUtil.argb(wash, 0x8A0606));
            }
        }
    }

    // ------------------------------------------------------------------ eyes

    /** Irritated eyes: bloody haze on that eye's half of the screen (scaled by the cosmetic overlay strength). */
    private static void renderIrritatedHaze(GuiGraphics graphics, int width, int height,
                                            EyeCondition leftEye, EyeCondition rightEye, float strength) {
        float hazeAlpha = Mth.clamp(strength, 0.0f, 1.0f);
        if (hazeAlpha <= 0.0f) {
            return;
        }
        if (leftEye == EyeCondition.IRRITATED) {
            GuiRenderUtil.blitFullscreen(graphics, ClientAssets.HAZE_LEFT, width, height, hazeAlpha);
        }
        if (rightEye == EyeCondition.IRRITATED) {
            GuiRenderUtil.blitFullscreen(graphics, ClientAssets.HAZE_RIGHT, width, height, hazeAlpha);
        }
    }

    /**
     * Blind eyes only lose peripheral vision: {@code blind_tunnel.png} keeps a clear window in the centre and
     * fades to nearly opaque black at the edges. One blind eye = moderate tunnel (alpha 0.82), both eyes = strong
     * tunnel (alpha 1.0). There is no half-screen or full-screen blackout any more, and the effect is a gameplay
     * state rather than cosmetic pain feedback, so it ignores {@code PAIN_OVERLAY_STRENGTH}.
     */
    private static void renderBlindTunnel(GuiGraphics graphics, int width, int height, int blindEyes) {
        if (blindEyes <= 0) {
            return;
        }
        float alpha = blindEyes >= 2 ? TUNNEL_ALPHA_BOTH_EYES : TUNNEL_ALPHA_ONE_EYE;
        GuiRenderUtil.blitFullscreen(graphics, ClientAssets.BLIND_TUNNEL, width, height, alpha);
    }

    // ------------------------------------------------------------------ unconsciousness & critical condition

    private static void renderUnconscious(GuiGraphics graphics, int width, int height, float fade, boolean critical, float time) {
        // Deliberately independent of PAIN_OVERLAY_STRENGTH: fainting and the critical condition always black the screen out.
        if (fade <= 0.001f) {
            return;
        }
        if (critical) {
            // Critical condition: black-crimson background with a pulsing red vignette; the countdown text
            // is drawn by the HUD layer on top of this.
            graphics.fill(0, 0, width, height, GuiRenderUtil.argb(CRITICAL_BACKGROUND_ALPHA * fade, 0x1A0303));
            float pulse = 0.55f + 0.20f * Mth.sin(time * 4.8f);
            GuiRenderUtil.blitFullscreen(graphics, ClientAssets.VIGNETTE_RED, width, height, pulse * fade);
        } else {
            // Plain unconsciousness: black with a faint dark-red tint.
            float black = Math.min(0.985f, UNCONSCIOUS_BLACKOUT_ALPHA * fade);
            graphics.fill(0, 0, width, height, GuiRenderUtil.argb(black, 0x000000));
            graphics.fill(0, 0, width, height, GuiRenderUtil.argb(0.08f * fade, 0x5A0A0A));
        }
    }
}
