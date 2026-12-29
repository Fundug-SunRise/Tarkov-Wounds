package com.tarkovwounds.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.EyeCondition;
import com.tarkovwounds.core.EyeSide;
import com.tarkovwounds.core.LimbState;
import com.tarkovwounds.core.Organ;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.core.Wound;
import com.tarkovwounds.core.WoundTicker;
import com.tarkovwounds.core.WoundType;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compact, background-less Tarkov-style v2 physiology HUD in the top-right corner plus the centred
 * unconscious / critical / waking text.
 *
 * <p>The panel has no backing plate, frame or dividers: the translucent paper doll, numbers, small
 * eye indicators, three round Project-Zomboid-style moodles (blood drop, shock bolt, pain grimace;
 * a vertical column to the right of the doll), organ labels and the bleeding warning float directly
 * over the world at {@link #HUD_OPACITY}. Everything is drawn in "panel-local" units through one
 * translate + scale transform; the effective scale is {@code HUD_SCALE * COMPACT_SCALE} (about
 * 84 GUI px wide and 94-105 GUI px tall depending on the number of organ labels, at HUD_SCALE 1.0),
 * multiplied by {@link #SMALL_GUI_FACTOR} on small GUI heights and clamped so the layout always
 * fits on screen. Hit boxes for the hover tooltip (limbs and moodles) are converted back from GUI
 * space with the same transform.</p>
 *
 * <p>Registered with {@code registerAboveAll}: the layer renders last, above the screen-effects
 * layer (blindness blur + tunnel vignette, pain/shock redness, low-blood darkening, irritated-eye haze
 * and the unconsciousness/critical blackouts), so the HUD always stays sharp and readable on top.
 * Open screens (chat, inventory, pause menu, ...) are drawn by the game after all GUI layers, so they
 * still cover this layer normally.</p>
 *
 * <p><b>Hit feedback:</b> {@link HitTracker} flags every limb that just lost health. For the duration
 * of its flash the limb gets a bright white-red pulsing fill/outline on the doll and its health digit
 * is drawn in the flash colour; the strongest hit of the tick is also shown as a "last hit" line at
 * the bottom of the panel ({@link #HIT_LINE_Y}) and, while the player is unconscious or critical, as
 * a larger line in the centred overlay under the hold-Space prompt. Limbs with heavy arterial
 * bleeding ({@link WoundTicker#isHeavyBleeding(LimbState)}) get a fast pulsing bright-red contour and
 * the warning slot of the status row shows {@code hud.tarkovwounds.heavy_bleeding} with priority
 * over the normal bleeding / low-blood warnings.</p>
 *
 * <p><b>Visibility (v2.1):</b> the layer skips itself completely only while {@code options.hideGui}
 * (F1) is set or when the local player is dead/dying. The damage panel stays visible while the player
 * is unconscious (ordinary faint or critical condition - the centred "Unconscious" / "Critical
 * condition" status, timers, hints and the hold-Space prompt are drawn around it) and while blind,
 * including both eyes blind: the effects layer blurs the world, narrows it to a tunnel vignette (the
 * centre stays visible, no half/full black screen) and the camera sways, while the HUD simply sits on
 * top of it. The panel is hidden only when {@link TarkovConfig#HUD_ENABLED} is off, or when a
 * <em>conscious, sighted</em> player is behind the dense red pain/shock screen ({@code distress > 85})
 * - then the red screen is all the player should see. Overlay text is always drawn on top of the fade;
 * it is kept centred on screen when it fits left of the panel, otherwise the whole text block moves
 * into the free area left of the panel and shrinks to fit, so it never runs under the panel.</p>
 */
public final class WoundsHudLayer implements LayeredDraw.Layer {
    public static final WoundsHudLayer INSTANCE = new WoundsHudLayer();

    // ------------------------------------------------------------------ layout (panel-local units)
    /**
     * Width of the layout box in local units (about 84 GUI px at HUD_SCALE 1.0): the paper doll with
     * its numbers on the left and the vertical column of three 24x24 moodles on the right.
     */
    static final int PANEL_W = 114;
    /**
     * Maximum height of the layout box in local units: organ labels below the eyes row (up to two
     * lines, ending at ~146) plus the reserved bottom line for the last-hit text at y = 147..~154.
     * The visible content is shorter without organ labels or without a recent hit.
     */
    static final int PANEL_H = 158;

    /**
     * Compactness factor applied on top of {@code HUD_SCALE} and the small-GUI shrink, so the
     * default HUD stays compact (0.74 -> about 84 GUI px wide).
     */
    static final float COMPACT_SCALE = 0.74f;
    /**
     * Common transparency of every element of the HUD panel: doll, tints, wound decals, numbers,
     * caption, eye indicators, moodles, organ labels, bleeding/low-blood text and the
     * disabled-limb frame/crosses.
     */
    static final float HUD_OPACITY = 0.8f;
    /** Extra fade of the small title caption on top of {@link #HUD_OPACITY} (keeps it barely noticeable). */
    private static final float TITLE_ALPHA = 0.55f;

    /** Local units per paper-doll art pixel (the doll is authored as 16x32 art pixels). */
    private static final int ART_PX = 3;
    /** Top-left of the 16x32 art-pixel figure inside the panel (shifted left to make room for the moodle column). */
    private static final int FIG_X = 17;
    private static final int FIG_Y = 15;
    /** Wound decals are 8x8 art pixels, i.e. 24x24 local units. */
    private static final int DECAL_SIZE = 8 * ART_PX;

    /** GUI heights below this shrink the whole layout by {@link #SMALL_GUI_FACTOR}. */
    private static final float SMALL_GUI_HEIGHT = 260.0f;
    private static final float SMALL_GUI_FACTOR = 0.8f;
    /** "Waking" text is shown while the fade is above this value (and the player is conscious). */
    private static final float WAKE_TEXT_MIN_FADE = 0.25f;

    private static final float TITLE_SCALE = 0.68f;
    private static final float EYE_LABEL_SCALE = 0.8f;
    /** Minimum horizontal gap in GUI px between the centred status text block and the visible HUD panel. */
    private static final float OVERLAY_PANEL_GAP = 4.0f;
    /** Row offsets below {@link #FIG_Y}: vertical centre of the eyes/bleeding row. */
    private static final int EYE_ROW_OFFSET = 112;
    /** Low blood warning text replaces the free warning slot below this smoothed blood volume (when not bleeding). */
    private static final float LOW_BLOOD_WARNING_THRESHOLD = 35.0f;
    /** Horizontal span of the eye-row warning text (bleeding / low blood), right-aligned 6 units from the panel edge. */
    private static final float WARNING_LEFT = 46.0f;
    private static final float WARNING_RIGHT = PANEL_W - 6.0f;

    // --- last-hit line at the bottom of the panel (under the organ labels, inside PANEL_H).
    private static final float HIT_LINE_Y = 147.0f;
    private static final float HIT_LINE_SCALE = 0.7f;
    /** Desired scale of the same line in the downed overlays; shrinks further if the line is too wide. */
    private static final float OVERLAY_HIT_SCALE = 1.0f;
    /** Opacity envelope of the limb hit flash: red wash + white hot core that decays slightly faster. */
    private static final float HIT_FLASH_ALPHA = 0.55f;
    private static final float HIT_CORE_ALPHA = 0.32f;
    private static final float HIT_FRAME_ALPHA = 0.95f;
    private static final float HIT_PULSE_SPEED = 12.0f;
    /** Fast pulse of the bright-red contour around limbs with heavy arterial bleeding. */
    private static final float HEAVY_BLEEDING_PULSE_SPEED = 9.0f;

    // --- Zomboid-style round moodles (blood, shock, pain) in a vertical column to the right of the doll.
    //     1 texture pixel = 1 local unit (24x24 icons), step 29 -> 5 units gap, top aligned with the figure:
    //     blood y=15..39, shock y=44..68, pain y=73..97, column x=87..111.
    private static final int MOODLE_BLOOD = 0;
    private static final int MOODLE_SHOCK = 1;
    private static final int MOODLE_PAIN = 2;
    private static final int MOODLE_SIZE = 24;
    private static final int MOODLE_X = PANEL_W - MOODLE_SIZE - 3;
    private static final int MOODLE_FIRST_Y = FIG_Y;
    private static final int MOODLE_STEP_Y = 29;
    /** Tier-0 (calm) moodles are drawn dimmed to this fraction of {@link #HUD_OPACITY}. */
    private static final float MOODLE_CALM_ALPHA = 0.6f;
    /** Tier-3 (active/critical) moodles pulse between these alphas and scale factors (~1.35 s period, around centre). */
    private static final float MOODLE_ACTIVE_ALPHA_MIN = 0.68f;
    private static final float MOODLE_ACTIVE_ALPHA_MAX = 0.92f;
    private static final float MOODLE_ACTIVE_SCALE_MIN = 1.0f;
    private static final float MOODLE_ACTIVE_SCALE_MAX = 1.06f;
    private static final float MOODLE_ACTIVE_PULSE_SPEED = 4.654f; // 2*pi / 1.35 s; per-kind phase offset avoids lockstep
    /** Soft dark drop shadow (the icon's own silhouette tinted black) offset by 1 local unit, no backing plate. */
    private static final float MOODLE_SHADOW_ALPHA = 0.35f;
    private static final float MOODLE_SHADOW_OFFSET = 1.0f;

    // --- organ labels (only damaged / critical / failed organs; below the eyes/warning row, flowing left to right, wrapping if needed)
    private static final int ORGAN_ROW_Y = 134;
    private static final int ORGAN_LINE_HEIGHT = 7;
    private static final int ORGAN_X_MIN = 8;
    private static final int ORGAN_X_MAX = PANEL_W - 6;
    private static final float ORGAN_GAP = 4.0f;
    private static final float ORGAN_SCALE = 0.55f;

    // ------------------------------------------------------------------ localisation keys
    private static final String TITLE_KEY = "hud.tarkovwounds.title";
    private static final String BLEEDING_KEY = "hud.tarkovwounds.bleeding";
    private static final String HEAVY_BLEEDING_KEY = "hud.tarkovwounds.heavy_bleeding";
    private static final String HIT_LINE_KEY = "hud.tarkovwounds.hit_line";
    private static final String BLOOD_KEY = "hud.tarkovwounds.blood";
    private static final String SHOCK_KEY = "hud.tarkovwounds.shock";
    private static final String PAIN_KEY = "hud.tarkovwounds.pain_short";
    private static final String LOW_BLOOD_KEY = "hud.tarkovwounds.low_blood";
    private static final String UNCONSCIOUS_KEY = "hud.tarkovwounds.unconscious";
    private static final String UNCONSCIOUS_HINT_KEY = "hud.tarkovwounds.unconscious_hint";
    private static final String CRITICAL_STATE_KEY = "hud.tarkovwounds.critical_state";
    private static final String CRITICAL_HINT_KEY = "hud.tarkovwounds.critical_hint";
    private static final String SECONDS_KEY = "hud.tarkovwounds.seconds";
    private static final String WAKE_IN_KEY = "hud.tarkovwounds.wake_in";
    private static final String HOLD_SPACE_TO_DIE_KEY = "hud.tarkovwounds.hold_space_to_die";
    private static final String HOLD_SPACE_PROGRESS_KEY = "hud.tarkovwounds.hold_space_progress";
    private static final String WAKING_KEY = "hud.tarkovwounds.waking";
    private static final String EYE_LEFT_KEY = "hud.tarkovwounds.eye_left_short";
    private static final String EYE_RIGHT_KEY = "hud.tarkovwounds.eye_right_short";
    private static final String TOOLTIP_WOUND_KEY = "hud.tarkovwounds.tooltip_wound";
    private static final String DISABLED_KEY = "hud.tarkovwounds.disabled";

    // ------------------------------------------------------------------ colours (panel colours get alpha from HUD_OPACITY)
    private static final int COLOR_TITLE = 0xFFE4DCC8;
    private static final int COLOR_FRAME = 0xE83030;
    private static final int COLOR_BLEEDING = 0xFF3B30;
    private static final int COLOR_LOW_BLOOD = 0xFF5A3C;
    private static final int COLOR_BLIND_CROSS = 0xFF4040;
    /** Bright red of the heavy-bleeding warning text and limb contour (faster pulse than the disabled frame). */
    private static final int COLOR_HEAVY_BLEEDING = 0xFFFF2A24;
    /** Hit flash on the doll: red wash, white hot core, bright outline and the last-hit line colours. */
    private static final int COLOR_HIT_FLASH = 0xFFFF5A48;
    private static final int COLOR_HIT_CORE = 0xFFFFFFFF;
    private static final int COLOR_HIT_FRAME = 0xFFFFE2D8;
    private static final int COLOR_HIT_LINE = 0xFFFFB454;
    /** Larger last-hit line in the unconscious / critical overlay (amber-gold, scales with the overlay fade). */
    private static final int COLOR_OVERLAY_HIT = 0xFFFFD24A;

    // Overlay text colours (full opacity; their alpha comes from the unconsciousness fade).
    private static final int COLOR_CRITICAL_TITLE = 0xFFFF4638;
    private static final int COLOR_CRITICAL_TIMER = 0xFFFFD2C4;
    private static final int COLOR_CRITICAL_HINT = 0xFFE6C2BC;
    private static final int COLOR_UNCONSCIOUS_TITLE = 0xFFF3E9DF;
    private static final int COLOR_WAKE_IN = 0xFFFFDCA8;
    private static final int COLOR_UNCONSCIOUS_HINT = 0xFFD6CDC2;
    private static final int COLOR_WAKING = 0xFFE8DFD4;
    /** Idle "hold Space to give up" prompt (dim, stays in the background) and its active/reddish progress colour. */
    private static final int COLOR_GIVE_UP_PROMPT = 0xFFAFA79E;
    private static final int COLOR_GIVE_UP_PROGRESS = 0xFFFFA090;
    /** Thin hold-progress bar: translucent white track + bright red fill, no backing plate. */
    private static final int COLOR_HOLD_BAR_TRACK_RGB = 0xFFFFFF;
    private static final int COLOR_HOLD_BAR_FILL = 0xFFFF5A48;
    private static final float HOLD_BAR_TRACK_ALPHA = 0.30f;
    private static final int HOLD_BAR_MAX_WIDTH = 140;
    private static final int HOLD_BAR_HEIGHT = 3;
    private static final float GIVE_UP_TEXT_SCALE = 0.9f;

    /** Tints multiplied with the light neutral doll textures (see {@link GuiRenderUtil#blit}). */
    private static final float[] TINT_HEALTHY = {0.78f, 0.90f, 0.78f};
    private static final float[] TINT_OK = {0.84f, 0.86f, 0.58f};
    private static final float[] TINT_WOUNDED = {0.96f, 0.64f, 0.26f};
    private static final float[] TINT_CRITICAL = {0.88f, 0.22f, 0.18f};
    private static final float[] TINT_DISABLED = {0.24f, 0.06f, 0.06f};

    // Brighter than the tints so the digits stay readable with no backing plate (drop shadows come from the font).
    /** Health digit of a limb whose hit flash is still running. */

    private WoundsHudLayer() {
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

        PlayerWounds state = WoundAccess.get(player);
        ClientVisualState visual = ClientVisualState.get();
        HitTracker hits = visual.hits();
        float fade = Mth.clamp(visual.unconsciousFade(), 0.0f, 1.0f);
        float time = visual.animationSeconds();

        boolean downed = state.isUnconscious();
        boolean blind = state.isBlind();
        // v2.1: the damage panel stays visible while downed (ordinary faint or critical condition) and while
        // blind (even both eyes blind - the effects layer blurs the world and narrows it to a tunnel vignette,
        // or paints the black/black-crimson downed backdrop, and the HUD sits sharp on top of it). It is hidden
        // only when HUD_ENABLED is off or when a conscious, sighted player is behind the dense red pain/shock
        // screen (distress > 85).
        boolean panelVisible = TarkovConfig.HUD_ENABLED.get()
                && (downed || blind || visual.distress() <= ClientVisualState.DISTRESS_HIDE_HUD);

        int guiWidth = graphics.guiWidth();
        int guiHeight = graphics.guiHeight();
        float scale = 0.0f;
        float originX = 0.0f;
        float originY = 0.0f;
        if (panelVisible) {
            scale = computeScale(guiWidth, guiHeight);
            int xOffset = Mth.clamp(TarkovConfig.HUD_X_OFFSET.get(), 0, 300);
            int yOffset = Mth.clamp(TarkovConfig.HUD_Y_OFFSET.get(), 0, 300);
            originX = guiWidth - xOffset - PANEL_W * scale;
            originY = yOffset;
            if (originX < 2.0f) {
                originX = 2.0f;
            }
            if (originY + PANEL_H * scale > guiHeight - 2.0f) {
                originY = Math.max(2.0f, guiHeight - 2.0f - PANEL_H * scale);
            }
        }
        float panelLeft = panelVisible ? originX : (float) guiWidth;

        // State messages are drawn above the blackout / red screen even when the panel itself is hidden or
        // HUD_ENABLED is off. Critical condition has priority over plain unconsciousness; all keep their own
        // fade alpha. The text block is laid out so it never runs under the visible panel.
        if (state.isCritical()) {
            renderCriticalOverlay(graphics, mc.font, state, visual, hits, fade, time, panelLeft);
        } else if (downed) {
            renderUnconsciousOverlay(graphics, mc.font, state, visual, hits, fade, time, panelLeft);
        } else if (fade > WAKE_TEXT_MIN_FADE) {
            renderWakingOverlay(graphics, mc.font, fade, panelLeft);
        }

        if (!panelVisible) {
            return;
        }
        renderPanel(graphics, mc.font, state, visual, hits, originX, originY, scale);
        renderHoverTooltip(graphics, mc, state, originX, originY, scale);
    }

    // ------------------------------------------------------------------ scale & layout

    private static float computeScale(int guiWidth, int guiHeight) {
        float scale = (float) Mth.clamp(TarkovConfig.HUD_SCALE.get(), 0.5, 2.0) * COMPACT_SCALE;
        if (guiHeight < SMALL_GUI_HEIGHT) {
            scale *= SMALL_GUI_FACTOR;
        }
        float maxByHeight = (guiHeight - 8.0f) / PANEL_H;
        float maxByWidth = (guiWidth - 8.0f) / PANEL_W;
        float maxFit = Math.min(maxByHeight, maxByWidth);
        if (scale > maxFit) {
            scale = maxFit;
        }
        return Mth.clamp(scale, 0.25f, 4.0f);
    }

    /** Local rectangle in panel units. */
    private record Rect(int x1, int y1, int x2, int y2) {
        int w() {
            return this.x2 - this.x1;
        }

        int h() {
            return this.y2 - this.y1;
        }

        int cx() {
            return (this.x1 + this.x2) / 2;
        }

        int cy() {
            return (this.y1 + this.y2) / 2;
        }
    }

    private static Rect artRect(int artX, int artY, int artW, int artH) {
        int x1 = FIG_X + artX * ART_PX;
        int y1 = FIG_Y + artY * ART_PX;
        return new Rect(x1, y1, x1 + artW * ART_PX, y1 + artH * ART_PX);
    }

    /**
     * Body zones on the 16x32 front-view figure. The viewer's left is the character's right,
     * so {@link BodyPart#RIGHT_ARM} / {@link BodyPart#RIGHT_LEG} sit on the left of the screen.
     * The 8x12 torso texture is shared: thorax = upper 8x6, stomach = lower 8x6.
     */
    private static Rect limbRect(BodyPart part) {
        return switch (part) {
            case HEAD -> artRect(4, 0, 8, 8);
            case THORAX -> artRect(4, 8, 8, 6);
            case STOMACH -> artRect(4, 14, 8, 6);
            case RIGHT_ARM -> artRect(0, 8, 4, 12);
            case LEFT_ARM -> artRect(12, 8, 4, 12);
            case RIGHT_LEG -> artRect(4, 20, 4, 12);
            case LEFT_LEG -> artRect(8, 20, 4, 12);
        };
    }

    // ------------------------------------------------------------------ panel

    private static void renderPanel(GuiGraphics graphics, Font font, PlayerWounds state, ClientVisualState visual,
                                    HitTracker hits, float originX, float originY, float scale) {
        float time = visual.animationSeconds();

        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(originX, originY, 0.0f);
        pose.scale(scale, scale, 1.0f);

        // Small, faint caption: no backing plate and no divider lines anywhere in the panel.
        GuiRenderUtil.drawCenteredScaled(graphics, font, Component.translatable(TITLE_KEY),
                PANEL_W * 0.5f, 3.0f, TITLE_SCALE, GuiRenderUtil.withAlpha(COLOR_TITLE, HUD_OPACITY * TITLE_ALPHA));

        renderDoll(graphics, state, originX, originY, scale, time, hits);
        renderStatusRow(graphics, font, state, visual, time);
        renderMoodles(graphics, visual, time);
        renderOrganLabels(graphics, font, state, time);
        renderHitLine(graphics, font, hits);

        pose.popPose();
    }

    /**
     * Last-hit line at the bottom of the panel (local y = {@link #HIT_LINE_Y}): the body part that took
     * the most recent hit and the health amount it lost, fading out over the final ticks of the record.
     */
    private static void renderHitLine(GuiGraphics graphics, Font font, HitTracker hits) {
        Component line = hitLine(hits);
        if (line == null) {
            return;
        }
        drawCenteredFit(graphics, font, line, PANEL_W * 0.5f, HIT_LINE_Y, HIT_LINE_SCALE, PANEL_W - 8.0f,
                COLOR_HIT_LINE, HUD_OPACITY * hits.lastHitFade());
    }

    /**
     * Builds the {@code hud.tarkovwounds.hit_line} text for the current last-hit record, or null when
     * there is no visible record (never hit since reset, or already faded out).
     */
    @Nullable
    private static Component hitLine(HitTracker hits) {
        BodyPart part = hits.lastHitPart();
        if (part == null) {
            return null;
        }
        float fade = hits.lastHitFade();
        if (fade <= 0.0f) {
            return null;
        }
        return Component.translatable(HIT_LINE_KEY, Component.translatable(part.translationKey()));
    }

    // ------------------------------------------------------------------ paper doll

    private static void renderDoll(GuiGraphics graphics, PlayerWounds state, float originX, float originY,
                                   float scale, float time, HitTracker hits) {
        float[] tint = new float[3];

        // Head.
        Rect head = limbRect(BodyPart.HEAD);
        fillTint(state.getLimb(BodyPart.HEAD), tint);
        GuiRenderUtil.blit(graphics, ClientAssets.DOLL_HEAD, head.x1(), head.y1(), head.w(), head.h(),
                8, 8, 8, 8, tint[0], tint[1], tint[2], HUD_OPACITY);

        // Torso: one 8x12 texture, clipped and tinted separately for the thorax and stomach halves.
        Rect torsoArt = artRect(4, 8, 8, 12);
        renderTorsoHalf(graphics, state, BodyPart.THORAX, torsoArt, originX, originY, scale, tint);
        renderTorsoHalf(graphics, state, BodyPart.STOMACH, torsoArt, originX, originY, scale, tint);

        // Arms and legs reuse one 4x12 texture each.
        for (BodyPart part : new BodyPart[]{BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM}) {
            Rect r = limbRect(part);
            fillTint(state.getLimb(part), tint);
            GuiRenderUtil.blit(graphics, ClientAssets.DOLL_ARM, r.x1(), r.y1(), r.w(), r.h(),
                    4, 12, 4, 12, tint[0], tint[1], tint[2], HUD_OPACITY);
        }
        for (BodyPart part : new BodyPart[]{BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG}) {
            Rect r = limbRect(part);
            fillTint(state.getLimb(part), tint);
            GuiRenderUtil.blit(graphics, ClientAssets.DOLL_LEG, r.x1(), r.y1(), r.w(), r.h(),
                    4, 12, 4, 12, tint[0], tint[1], tint[2], HUD_OPACITY);
        }

        // Wound decals: dominant wound of each part, 8x8 art pixels centred on the part and clipped to it
        // (the decal is wider than an arm/leg and taller than a torso half).
        for (BodyPart part : BodyPart.values()) {
            Wound wound = state.getLimb(part).getDominantWound();
            if (wound == null) {
                continue;
            }
            Rect r = limbRect(part);
            int dx = r.cx() - DECAL_SIZE / 2;
            int dy = r.cy() - DECAL_SIZE / 2;
            ResourceLocation decal = ClientAssets.woundDecal(wound);
            withScissor(graphics, originX, originY, scale, r, () ->
                    GuiRenderUtil.blit(graphics, decal, dx, dy, DECAL_SIZE, DECAL_SIZE, 8, 8, 8, 8,
                            1.0f, 1.0f, 1.0f, HUD_OPACITY));
        }

        // Pulsing red frame around disabled ("blacked out") parts.
        float pulse = 0.55f + 0.45f * (0.5f + 0.5f * Mth.sin(time * 4.5f));
        int frameColor = GuiRenderUtil.argb(pulse * HUD_OPACITY, COLOR_FRAME);
        for (BodyPart part : BodyPart.values()) {
            if (state.getLimb(part).isDisabled()) {
                drawFrame(graphics, limbRect(part), 1, frameColor);
            }
        }

        // Heavy arterial bleeding (disabled limb still bleeding or any bleeding through-wound): a
        // brighter, faster pulsing red contour around every affected limb (kept on top of the
        // disabled frame, so a disabled limb with heavy bleeding pulses faster and brighter).
        float heavyPulse = 0.50f + 0.50f * (0.5f + 0.5f * Mth.sin(time * HEAVY_BLEEDING_PULSE_SPEED));
        int heavyColor = GuiRenderUtil.argb(heavyPulse * HUD_OPACITY, COLOR_HEAVY_BLEEDING);
        for (BodyPart part : BodyPart.values()) {
            if (WoundTicker.isHeavyBleeding(state.getLimb(part))) {
                drawFrame(graphics, limbRect(part), 1, heavyColor);
            }
        }

        // Hit feedback: the limb that just took damage gets a pulsing white-red wash whose opacity
        // follows the 50-tick flash timer, plus a bright outline. Drawn last so it sits on top of the
        // paper doll, wounds and frames - and stays visible while the player is downed (the panel is
        // shown during unconsciousness / critical condition, see render()).
        for (BodyPart part : BodyPart.values()) {
            int flash = hits.flashTicks(part);
            if (flash <= 0) {
                continue;
            }
            Rect r = limbRect(part);
            float remaining = Mth.clamp(flash / (float) HitTracker.HIT_FLASH_TICKS, 0.0f, 1.0f);
            float hitPulse = 0.70f + 0.30f * (0.5f + 0.5f * Mth.sin(time * HIT_PULSE_SPEED));
            float envelope = remaining * hitPulse;
            graphics.fill(r.x1(), r.y1(), r.x2(), r.y2(),
                    GuiRenderUtil.argb(HIT_FLASH_ALPHA * HUD_OPACITY * envelope, COLOR_HIT_FLASH));
            graphics.fill(r.x1(), r.y1(), r.x2(), r.y2(),
                    GuiRenderUtil.argb(HIT_CORE_ALPHA * HUD_OPACITY * envelope * envelope, COLOR_HIT_CORE));
            drawFrame(graphics, r, 1, GuiRenderUtil.argb(HIT_FRAME_ALPHA * HUD_OPACITY * envelope, COLOR_HIT_FRAME));
        }
    }

    /** Draws a rectangular outline of {@code thickness} local units just inside the rectangle edges. */
    private static void drawFrame(GuiGraphics graphics, Rect r, int thickness, int color) {
        graphics.fill(r.x1(), r.y1(), r.x2(), r.y1() + thickness, color);
        graphics.fill(r.x1(), r.y2() - thickness, r.x2(), r.y2(), color);
        graphics.fill(r.x1(), r.y1() + thickness, r.x1() + thickness, r.y2() - thickness, color);
        graphics.fill(r.x2() - thickness, r.y1() + thickness, r.x2(), r.y2() - thickness, color);
    }

    private static void renderTorsoHalf(GuiGraphics graphics, PlayerWounds state, BodyPart part, Rect torsoArt,
                                        float originX, float originY, float scale, float[] tint) {
        fillTint(state.getLimb(part), tint);
        float red = tint[0];
        float green = tint[1];
        float blue = tint[2];
        Rect clip = limbRect(part);
        withScissor(graphics, originX, originY, scale, clip, () ->
                GuiRenderUtil.blit(graphics, ClientAssets.DOLL_TORSO, torsoArt.x1(), torsoArt.y1(), torsoArt.w(), torsoArt.h(),
                        8, 12, 8, 12, red, green, blue, HUD_OPACITY));
    }

    /**
     * Enables a scissor rectangle given in panel-local units. {@link GuiGraphics#enableScissor} works in
     * absolute GUI coordinates, so the current translate + scale transform is applied by hand.
     */
    private static void withScissor(GuiGraphics graphics, float originX, float originY, float scale, Rect local, Runnable action) {
        int sx1 = Mth.clamp(Mth.floor(originX + local.x1() * scale), 0, graphics.guiWidth());
        int sy1 = Mth.clamp(Mth.floor(originY + local.y1() * scale), 0, graphics.guiHeight());
        int sx2 = Mth.clamp(Mth.ceil(originX + local.x2() * scale), 0, graphics.guiWidth());
        int sy2 = Mth.clamp(Mth.ceil(originY + local.y2() * scale), 0, graphics.guiHeight());
        graphics.enableScissor(sx1, sy1, sx2, sy2);
        try {
            action.run();
        } finally {
            graphics.disableScissor();
        }
    }

    // ------------------------------------------------------------------ limb colours

    private static void fillTint(LimbState limb, float[] out) {
        if (limb.isDisabled()) {
            copyColor(TINT_DISABLED, out);
            return;
        }
        float fraction = Mth.clamp(limb.getHealthFraction(), 0.0f, 1.0f);
        if (fraction > 0.6f) {
            // Light green -> soft green-yellow while approaching the 60% band.
            float t = Mth.clamp((0.9f - fraction) / 0.3f, 0.0f, 1.0f);
            lerpColor(TINT_HEALTHY, TINT_OK, t, out);
        } else if (fraction > 0.3f) {
            // Green-yellow -> orange across 60%..30%.
            float t = (fraction - 0.3f) / 0.3f;
            lerpColor(TINT_WOUNDED, TINT_OK, t, out);
        } else {
            // Orange -> red across 30%..0%.
            float t = fraction / 0.3f;
            lerpColor(TINT_CRITICAL, TINT_WOUNDED, t, out);
        }
    }

    private static void copyColor(float[] from, float[] out) {
        out[0] = from[0];
        out[1] = from[1];
        out[2] = from[2];
    }

    private static void lerpColor(float[] from, float[] to, float t, float[] out) {
        out[0] = Mth.lerp(t, from[0], to[0]);
        out[1] = Mth.lerp(t, from[1], to[1]);
        out[2] = Mth.lerp(t, from[2], to[2]);
    }

    // ------------------------------------------------------------------ eyes, bleeding & low-blood warning row

    private static void renderStatusRow(GuiGraphics graphics, Font font, PlayerWounds state, ClientVisualState visual, float time) {
        int centerY = FIG_Y + EYE_ROW_OFFSET;
        drawEyeIndicator(graphics, font, 8, centerY, state.getLeftEye(), EyeSide.LEFT);
        drawEyeIndicator(graphics, font, 28, centerY, state.getRightEye(), EyeSide.RIGHT);

        // One warning slot right of the eye indicators. Priority: heavy arterial bleeding (bright red, fast
        // pulse) > any active bleeding > low blood. The text always shrinks to fit the slot.
        Component warning = null;
        int warningColor = COLOR_BLEEDING;
        float pulseSpeed = 6.2f;
        float pulseFloor = 0.62f;
        if (WoundTicker.isHeavyBleeding(state)) {
            warning = Component.translatable(HEAVY_BLEEDING_KEY);
            warningColor = COLOR_HEAVY_BLEEDING;
            pulseSpeed = 10.5f;
            pulseFloor = 0.50f;
        } else if (state.countBleedingWounds() > 0) {
            warning = Component.translatable(BLEEDING_KEY);
        } else if (visual.smoothedBlood() < LOW_BLOOD_WARNING_THRESHOLD) {
            warning = Component.translatable(LOW_BLOOD_KEY);
            warningColor = COLOR_LOW_BLOOD;
            pulseSpeed = 5.2f;
        }
        if (warning == null) {
            int tourniquet = 0;
            boolean infection = false;
            for (LimbState limb : state.getLimbs().values()) {
                tourniquet = Math.max(tourniquet, limb.tourniquetTicks());
                infection |= limb.infected();
            }
            if (tourniquet > 0) {
                warning = Component.translatable("field.tarkovwounds.tq", tourniquet / 20);
                warningColor = tourniquet >= 700 ? COLOR_HEAVY_BLEEDING : 0xFFFFCA6C;
            } else if (infection) {
                warning = Component.translatable("field.tarkovwounds.infected");
                warningColor = 0xFFFFCA6C;
            } else if (WoundTicker.needsRedressing(state)) {
                warning = Component.translatable("field.tarkovwounds.change");
                warningColor = 0xFFFFCA6C;
            }
        }
        if (warning != null) {
            float rawWidth = Math.max(1, font.width(warning));
            float available = WARNING_RIGHT - WARNING_LEFT; // free room between the second eye indicator (ends at x = 43) and the right margin
            float textScale = Math.min(0.62f, available / rawWidth);
            float pulse = 0.5f + 0.5f * Mth.sin(time * pulseSpeed);
            int color = GuiRenderUtil.withAlpha(warningColor, (pulseFloor + (1.0f - pulseFloor) * pulse) * HUD_OPACITY);
            GuiRenderUtil.drawScaled(graphics, font, warning, WARNING_RIGHT - rawWidth * textScale,
                    centerY - 4.0f * textScale, textScale, color);
        }
    }

    /**
     * Background-less eye indicator: a small colour dot, the short "Л"/"П" label with a drop shadow and,
     * for a destroyed eye, a tiny red cross. Occupies x .. x+15 local units, vertically centred on {@code centerY}.
     */
    private static void drawEyeIndicator(GuiGraphics graphics, Font font, int x, int centerY, EyeCondition condition, EyeSide side) {
        int dot;
        int textColor;
        switch (condition) {
            case HEALTHY -> {
                dot = 0xFF9BC98A;
                textColor = 0xFFD6E6CC;
            }
            case SCARRED -> {
                dot = 0xFF86BCE8;
                textColor = 0xFFB6DFFF;
            }
            case IRRITATED -> {
                dot = 0xFFF2A232;
                textColor = 0xFFFFD08A;
            }
            default -> {
                dot = 0xFFE22626;
                textColor = 0xFFFF8A84;
            }
        }
        // 4x4 status dot.
        graphics.fill(x, centerY - 2, x + 4, centerY + 2, GuiRenderUtil.withAlpha(dot, HUD_OPACITY));
        // Short "Л" / "П" label.
        String key = side == EyeSide.LEFT ? EYE_LEFT_KEY : EYE_RIGHT_KEY;
        GuiRenderUtil.drawScaled(graphics, font, Component.translatable(key), x + 6.0f,
                centerY - 4.0f * EYE_LABEL_SCALE, EYE_LABEL_SCALE, GuiRenderUtil.withAlpha(textColor, HUD_OPACITY));
        if (condition == EyeCondition.BLIND) {
            // Tiny red cross (3x3 pixel "x") right after the label.
            int crossX = x + 12;
            int crossY = centerY - 1;
            int cross = GuiRenderUtil.withAlpha(COLOR_BLIND_CROSS, HUD_OPACITY);
            graphics.fill(crossX, crossY, crossX + 1, crossY + 1, cross);
            graphics.fill(crossX + 2, crossY, crossX + 3, crossY + 1, cross);
            graphics.fill(crossX + 1, crossY + 1, crossX + 2, crossY + 2, cross);
            graphics.fill(crossX, crossY + 2, crossX + 1, crossY + 3, cross);
            graphics.fill(crossX + 2, crossY + 2, crossX + 3, crossY + 3, cross);
        }
    }

    // ------------------------------------------------------------------ Zomboid-style moodles (blood / shock / pain)

    /** Blood tiers: 0 &ge; 60, 1 = 35..59.99, 2 = 18..34.99, 3 &lt; 18 (critical blood loss). */
    static int bloodTier(float blood) {
        if (blood >= 60.0f) {
            return 0;
        }
        if (blood >= 35.0f) {
            return 1;
        }
        if (blood >= 18.0f) {
            return 2;
        }
        return 3;
    }

    /** Shock tiers: 0 &lt; 25, 1 = 25..49.99, 2 = 50..74.99, 3 &ge; 75. */
    static int shockTier(float shock) {
        if (shock < 25.0f) {
            return 0;
        }
        if (shock < 50.0f) {
            return 1;
        }
        if (shock < 75.0f) {
            return 2;
        }
        return 3;
    }

    /** Pain tiers: 0 &lt; 10, 1 = 10..34.99, 2 = 35..64.99, 3 &ge; 65. */
    static int painTier(float pain) {
        if (pain < 10.0f) {
            return 0;
        }
        if (pain < 35.0f) {
            return 1;
        }
        if (pain < 65.0f) {
            return 2;
        }
        return 3;
    }

    /** Top-left local y of a moodle column entry: 0 = blood, 1 = shock, 2 = pain (15, 44, 73). */
    private static int moodleY(int kind) {
        return MOODLE_FIRST_Y + kind * MOODLE_STEP_Y;
    }

    /**
     * Three round Project-Zomboid-style moodles (blood drop, shock bolt, pain grimace) in a vertical column to
     * the right of the doll; they replace the old blood/shock/pain bars. All three are always shown: tier 0 is
     * dimmed, tiers 1-2 use the normal HUD opacity and tier 3 pulses (alpha 0.68..0.92 and scale 1.0..1.06
     * around the icon centre, period ~1.35 s) like an active moodle in Project Zomboid.
     */
    private static void renderMoodles(GuiGraphics graphics, ClientVisualState visual, float time) {
        float blood = Mth.clamp(visual.smoothedBlood(), 0.0f, PlayerWounds.MAX_BLOOD);
        float shock = Mth.clamp(visual.smoothedShock(), 0.0f, PlayerWounds.MAX_SHOCK);
        float pain = Mth.clamp(visual.smoothedPain(), 0.0f, PlayerWounds.MAX_PAIN);
        drawMoodle(graphics, MOODLE_BLOOD, bloodTier(blood), time);
        drawMoodle(graphics, MOODLE_SHOCK, shockTier(shock), time);
        drawMoodle(graphics, MOODLE_PAIN, painTier(pain), time);
    }

    /** Draws one 24x24 local-unit moodle icon (1 texture pixel = 1 local unit) with its soft dark drop shadow. */
    private static void drawMoodle(GuiGraphics graphics, int kind, int tier, float time) {
        float centreX = MOODLE_X + MOODLE_SIZE * 0.5f;
        float centreY = moodleY(kind) + MOODLE_SIZE * 0.5f;

        float alpha;
        float iconScale = 1.0f;
        if (tier <= 0) {
            // Calm: dimmed so active problems stand out.
            alpha = HUD_OPACITY * MOODLE_CALM_ALPHA;
        } else if (tier >= 3) {
            // Active/critical: pulse alpha and a slight zoom around the icon centre (per-kind phase offset).
            float wave = 0.5f + 0.5f * Mth.sin(time * MOODLE_ACTIVE_PULSE_SPEED + kind * 1.1f);
            alpha = Mth.lerp(wave, MOODLE_ACTIVE_ALPHA_MIN, MOODLE_ACTIVE_ALPHA_MAX);
            iconScale = Mth.lerp(wave, MOODLE_ACTIVE_SCALE_MIN, MOODLE_ACTIVE_SCALE_MAX);
        } else {
            alpha = HUD_OPACITY;
        }

        ResourceLocation texture = ClientAssets.moodle(kind, tier);

        // Soft drop shadow: the icon's own silhouette tinted black, offset by 1 local unit (no backing plate).
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(centreX + MOODLE_SHADOW_OFFSET, centreY + MOODLE_SHADOW_OFFSET, 0.0f);
        pose.scale(iconScale, iconScale, 1.0f);
        GuiRenderUtil.blit(graphics, texture, -MOODLE_SIZE / 2, -MOODLE_SIZE / 2, MOODLE_SIZE, MOODLE_SIZE,
                MOODLE_SIZE, MOODLE_SIZE, MOODLE_SIZE, MOODLE_SIZE, 0.0f, 0.0f, 0.0f, MOODLE_SHADOW_ALPHA * alpha);
        pose.popPose();

        // The icon itself, scaled around its centre.
        pose.pushPose();
        pose.translate(centreX, centreY, 0.0f);
        pose.scale(iconScale, iconScale, 1.0f);
        GuiRenderUtil.blit(graphics, texture, -MOODLE_SIZE / 2, -MOODLE_SIZE / 2, MOODLE_SIZE, MOODLE_SIZE,
                MOODLE_SIZE, MOODLE_SIZE, MOODLE_SIZE, MOODLE_SIZE, 1.0f, 1.0f, 1.0f, alpha);
        pose.popPose();
    }

    // ------------------------------------------------------------------ organ labels

    /**
     * Compact labels only for organs below the damaged threshold (health &lt; 60): amber = damaged,
     * red-orange = critical, bright pulsing red with "!" = failed. Nothing is drawn while every organ
     * is healthy. Labels flow left to right between x = 8 and x = PANEL_W - 6 and wrap to a second line if needed.
     */
    private static void renderOrganLabels(GuiGraphics graphics, Font font, PlayerWounds state, float time) {
        float x = ORGAN_X_MIN;
        float y = ORGAN_ROW_Y;
        boolean placed = false;
        for (Organ organ : Organ.values()) {
            if (!state.isOrganDamaged(organ)) {
                continue;
            }
            boolean failed = state.isOrganFailed(organ);
            boolean critical = !failed && state.isOrganCritical(organ);
            Component text = Component.translatable(organ.translationKey());
            if (failed) {
                text = Component.empty().append(text).append("!");
            }
            float width = font.width(text) * ORGAN_SCALE;
            if (placed && x + width > ORGAN_X_MAX) {
                x = ORGAN_X_MIN;
                y += ORGAN_LINE_HEIGHT;
            }
            int rgb;
            float alpha = HUD_OPACITY;
            if (failed) {
                rgb = 0xFF3B30;
                float pulse = 0.5f + 0.5f * Mth.sin(time * 6.5f);
                alpha = HUD_OPACITY * (0.62f + 0.38f * pulse);
            } else if (critical) {
                rgb = 0xFF7A30;
            } else {
                rgb = 0xFFC24D;
            }
            GuiRenderUtil.drawScaled(graphics, font, text, x, y, ORGAN_SCALE, GuiRenderUtil.withAlpha(0xFF000000 | rgb, alpha));
            x += width + ORGAN_GAP;
            placed = true;
        }
    }

    // ------------------------------------------------------------------ unconsciousness / critical text

    /**
     * Draws text horizontally centred on {@code centerX}, scaled down automatically (never above
     * {@code desiredScale}) so it fits into {@code maxWidth}.
     */
    private static void drawCenteredFit(GuiGraphics graphics, Font font, Component text, float centerX, float topY,
                                        float desiredScale, float maxWidth, int rgb, float alpha) {
        float rawWidth = Math.max(1.0f, font.width(text));
        float scale = Math.min(desiredScale, maxWidth / rawWidth);
        GuiRenderUtil.drawCenteredScaled(graphics, font, text, centerX, topY, scale, GuiRenderUtil.withAlpha(0xFF000000 | rgb, alpha));
    }

    /** Horizontal layout of the centred status block: screen-centred, or shifted left of the visible HUD panel. */
    private record TextArea(float centerX, float maxWidth) {
    }

    private static float scaledWidth(Font font, Component text, float scale) {
        return Math.max(1.0f, font.width(text)) * scale;
    }

    /** Widest of the two possible hold-Space lines at its desired scale (layout estimate for the text block). */
    private static float giveUpDesiredWidth(Font font) {
        float idle = scaledWidth(font, Component.translatable(HOLD_SPACE_TO_DIE_KEY), GIVE_UP_TEXT_SCALE);
        float active = scaledWidth(font, Component.translatable(HOLD_SPACE_PROGRESS_KEY, "0.0"), GIVE_UP_TEXT_SCALE);
        return Math.max(idle, active);
    }

    /**
     * Picks the horizontal layout for the centred status text so it never runs under the visible HUD panel.
     * The block stays centred on the whole screen whenever its widest line fits left of {@code panelLeft}
     * (minus a small gap); otherwise the whole block moves into the free area left of the panel and shrinks
     * to fit there. {@code panelLeft >= guiWidth} means no panel is visible and the full screen is used.
     */
    private static TextArea overlayTextArea(int guiWidth, float panelLeft, float widestDesiredWidth) {
        float screenCenter = guiWidth * 0.5f;
        float fullMaxWidth = Math.max(40.0f, guiWidth - 24.0f);
        float widest = Math.min(widestDesiredWidth, fullMaxWidth);
        if (panelLeft >= guiWidth || screenCenter + widest * 0.5f <= panelLeft - OVERLAY_PANEL_GAP) {
            return new TextArea(screenCenter, fullMaxWidth);
        }
        float freeRight = Math.max(24.0f, panelLeft - OVERLAY_PANEL_GAP);
        return new TextArea(freeRight * 0.5f, Math.max(40.0f, freeRight - 12.0f));
    }

    /**
     * Critical condition: title, death countdown in seconds, revive hint, the hold-Space give-up line
     * and - underneath it - the larger last-hit line while a recent hit is visible (takes priority over
     * plain unconsciousness). The HUD damage panel stays visible in the top-right corner.
     * The last-hit line sits in a reserved slot below the give-up bar and is not part of the widest-line
     * estimate, so the block never moves or jumps when a hit arrives or fades out; if the line is wider
     * than the chosen text area it simply shrinks to fit.
     */
    private static void renderCriticalOverlay(GuiGraphics graphics, Font font, PlayerWounds state, ClientVisualState visual,
                                              HitTracker hits, float fade, float time, float panelLeft) {
        int guiWidth = graphics.guiWidth();
        float centerY = graphics.guiHeight() * 0.5f;
        float alpha = Mth.clamp(0.30f + 0.70f * fade, 0.0f, 1.0f);
        int seconds = Math.max(1, (int) Math.ceil(state.getCriticalTicks() / 20.0));
        float titlePulse = 0.85f + 0.15f * Mth.sin(time * 5.0f);

        Component title = Component.translatable(CRITICAL_STATE_KEY);
        Component timer = Component.translatable(SECONDS_KEY, seconds);
        Component hint = Component.translatable(CRITICAL_HINT_KEY);
        float widest = Math.max(scaledWidth(font, title, 1.9f),
                Math.max(Math.max(scaledWidth(font, timer, 1.45f), scaledWidth(font, hint, 1.0f)), giveUpDesiredWidth(font)));
        TextArea area = overlayTextArea(guiWidth, panelLeft, widest);
        float centerX = area.centerX();
        float maxWidth = area.maxWidth();

        drawCenteredFit(graphics, font, title, centerX, centerY - 48.0f, 1.9f, maxWidth, COLOR_CRITICAL_TITLE, alpha * titlePulse);
        drawCenteredFit(graphics, font, timer, centerX, centerY - 24.0f, 1.45f, maxWidth, COLOR_CRITICAL_TIMER, alpha);
        drawCenteredFit(graphics, font, hint, centerX, centerY - 4.0f, 1.0f, maxWidth, COLOR_CRITICAL_HINT, alpha);
        drawGiveUpPrompt(graphics, font, visual, centerX, centerY + 14.0f, Math.round(centerY) + 24, maxWidth, alpha, time);
        // Reserved slot under the give-up bar (bar ends at round(centerY) + 27): text top at centerY + 34.
        drawOverlayHitLine(graphics, font, hits, centerX, centerY + 34.0f, maxWidth, alpha);
    }

    /**
     * Ordinary faint: title, automatic wake-up countdown ("wakes up in N s", shown while the server has
     * scheduled one), revive hint, the hold-Space give-up line and - underneath it - the larger last-hit
     * line while a recent hit is visible. Reviving with adrenaline still works at any time.
     * The HUD damage panel stays visible in the top-right corner.
     */
    private static void renderUnconsciousOverlay(GuiGraphics graphics, Font font, PlayerWounds state, ClientVisualState visual,
                                                 HitTracker hits, float fade, float time, float panelLeft) {
        int guiWidth = graphics.guiWidth();
        float centerY = graphics.guiHeight() * 0.5f;
        float alpha = Mth.clamp(0.30f + 0.70f * fade, 0.0f, 1.0f);
        int wakeTicks = state.getUnconsciousTicks();

        Component title = Component.translatable(UNCONSCIOUS_KEY);
        Component hint = Component.translatable(UNCONSCIOUS_HINT_KEY);
        Component wakeIn = wakeTicks > 0
                ? Component.translatable(WAKE_IN_KEY, Math.max(1, (int) Math.ceil(wakeTicks / 20.0)))
                : null;
        float widest = Math.max(scaledWidth(font, title, 1.8f),
                Math.max(Math.max(scaledWidth(font, hint, 1.0f), giveUpDesiredWidth(font)),
                        wakeIn != null ? scaledWidth(font, wakeIn, 1.3f) : 0.0f));
        TextArea area = overlayTextArea(guiWidth, panelLeft, widest);
        float centerX = area.centerX();
        float maxWidth = area.maxWidth();

        if (wakeIn != null) {
            // Normal faint: the player comes to on their own after 30-90 s unless revived earlier.
            drawCenteredFit(graphics, font, title, centerX, centerY - 50.0f, 1.8f, maxWidth, COLOR_UNCONSCIOUS_TITLE, alpha);
            drawCenteredFit(graphics, font, wakeIn, centerX, centerY - 28.0f, 1.3f, maxWidth, COLOR_WAKE_IN, alpha);
            drawCenteredFit(graphics, font, hint, centerX, centerY - 8.0f, 1.0f, maxWidth, COLOR_UNCONSCIOUS_HINT, alpha);
            drawGiveUpPrompt(graphics, font, visual, centerX, centerY + 10.0f, Math.round(centerY) + 20, maxWidth, alpha, time);
            // Reserved slot under the give-up bar (bar ends at round(centerY) + 23): text top at centerY + 30.
            drawOverlayHitLine(graphics, font, hits, centerX, centerY + 30.0f, maxWidth, alpha);
        } else {
            // Legacy / unscheduled faint without automatic recovery: no timer, revive hint only.
            drawCenteredFit(graphics, font, title, centerX, centerY - 42.0f, 1.8f, maxWidth, COLOR_UNCONSCIOUS_TITLE, alpha);
            drawCenteredFit(graphics, font, hint, centerX, centerY - 16.0f, 1.0f, maxWidth, COLOR_UNCONSCIOUS_HINT, alpha);
            drawGiveUpPrompt(graphics, font, visual, centerX, centerY + 2.0f, Math.round(centerY) + 12, maxWidth, alpha, time);
            // Reserved slot under the give-up bar (bar ends at round(centerY) + 15): text top at centerY + 22.
            drawOverlayHitLine(graphics, font, hits, centerX, centerY + 22.0f, maxWidth, alpha);
        }
    }

    /**
     * Large last-hit line for the downed overlays (ordinary faint or critical condition): the body part
     * that was just hit. Drawn at
     * {@link #OVERLAY_HIT_SCALE} (shrinking if the line is wider than the text area) and scaled by the
     * overlay fade alpha times the last-hit fade (the line simply fades out after ~5 s and reappears at
     * full strength on every new hit, e.g. while the player is being finished off on the ground).
     */
    private static void drawOverlayHitLine(GuiGraphics graphics, Font font, HitTracker hits, float centerX, float topY,
                                           float maxWidth, float alpha) {
        Component line = hitLine(hits);
        if (line == null) {
            return;
        }
        drawCenteredFit(graphics, font, line, centerX, topY, OVERLAY_HIT_SCALE, maxWidth,
                COLOR_OVERLAY_HIT, alpha * hits.lastHitFade());
    }

    /**
     * Hold-Space-to-give-up UI, drawn under the hint lines of both downed overlays:
     * <ul>
     *     <li>Space not held: a dim {@code hold_space_to_die} prompt;</li>
     *     <li>Space held: brighter, gently pulsing {@code hold_space_progress} with the remaining seconds
     *     ({@code "%.1f"}) plus a thin translucent progress bar ({@code barTop .. barTop + 3});</li>
     *     <li>request already sent: the same progress line at 0.0 s with a full bar until the server kills the player.</li>
     * </ul>
     * Everything is drawn at the overlay fade alpha (no backing plates).
     */
    private static void drawGiveUpPrompt(GuiGraphics graphics, Font font, ClientVisualState visual, float centerX,
                                         float textTop, int barTop, float maxWidth, float alpha, float time) {
        int holdTicks = visual.giveUpHoldTicks();
        int need = visual.giveUpHoldRequiredTicks();
        boolean sent = visual.giveUpSent();
        boolean active = sent || holdTicks > 0;

        Component line;
        int rgb;
        float lineAlpha = alpha;
        if (active) {
            float remainingSeconds = Math.max(0, need - holdTicks) / 20.0f;
            String secondsText = String.format(Locale.ROOT, "%.1f", remainingSeconds);
            line = Component.translatable(HOLD_SPACE_PROGRESS_KEY, secondsText);
            rgb = COLOR_GIVE_UP_PROGRESS;
            lineAlpha = alpha * (0.82f + 0.18f * Mth.sin(time * 8.0f));
        } else {
            line = Component.translatable(HOLD_SPACE_TO_DIE_KEY);
            rgb = COLOR_GIVE_UP_PROMPT;
        }
        drawCenteredFit(graphics, font, line, centerX, textTop, GIVE_UP_TEXT_SCALE, maxWidth, rgb, lineAlpha);

        if (active) {
            int barWidth = Math.max(40, Math.min(HOLD_BAR_MAX_WIDTH, Math.round(maxWidth)));
            int barX = Math.round(centerX - barWidth * 0.5f);
            float fraction = Mth.clamp(holdTicks / (float) need, 0.0f, 1.0f);
            graphics.fill(barX, barTop, barX + barWidth, barTop + HOLD_BAR_HEIGHT,
                    GuiRenderUtil.withAlpha(COLOR_HOLD_BAR_TRACK_RGB, HOLD_BAR_TRACK_ALPHA * alpha));
            int fillWidth = Math.max(1, Math.round(barWidth * fraction));
            graphics.fill(barX, barTop, barX + fillWidth, barTop + HOLD_BAR_HEIGHT,
                    GuiRenderUtil.withAlpha(COLOR_HOLD_BAR_FILL, alpha));
        }
    }

    /** Short "waking up" message while the fade decays after a revive or an automatic wake-up. */
    private static void renderWakingOverlay(GuiGraphics graphics, Font font, float fade, float panelLeft) {
        int guiWidth = graphics.guiWidth();
        float centerY = graphics.guiHeight() * 0.5f;
        float alpha = Mth.clamp((fade - WAKE_TEXT_MIN_FADE) / 0.35f, 0.0f, 1.0f);
        Component text = Component.translatable(WAKING_KEY);
        TextArea area = overlayTextArea(guiWidth, panelLeft, scaledWidth(font, text, 1.3f));
        drawCenteredFit(graphics, font, text, area.centerX(), centerY - 8.0f, 1.3f, area.maxWidth(), COLOR_WAKING, alpha);
    }

    // ------------------------------------------------------------------ hover tooltip

    private static void renderHoverTooltip(GuiGraphics graphics, Minecraft mc, PlayerWounds state,
                                           float originX, float originY, float scale) {
        if (mc.screen != null) {
            return; // only while the HUD is actually the topmost thing on screen
        }
        int screenWidth = mc.getWindow().getScreenWidth();
        int screenHeight = mc.getWindow().getScreenHeight();
        if (screenWidth <= 0 || screenHeight <= 0) {
            return;
        }
        double mouseGuiX = mc.mouseHandler.xpos() * graphics.guiWidth() / screenWidth;
        double mouseGuiY = mc.mouseHandler.ypos() * graphics.guiHeight() / screenHeight;
        float localX = (float) ((mouseGuiX - originX) / scale);
        float localY = (float) ((mouseGuiY - originY) / scale);

        // Moodle column: exact value on hover (blood in percent, shock and pain as whole numbers 0..100).
        ClientVisualState visual = ClientVisualState.get();
        for (int kind = MOODLE_BLOOD; kind <= MOODLE_PAIN; kind++) {
            int moodleTop = moodleY(kind);
            if (localX >= MOODLE_X && localX < MOODLE_X + MOODLE_SIZE && localY >= moodleTop && localY < moodleTop + MOODLE_SIZE) {
                Component line;
                if (kind == MOODLE_BLOOD) {
                    line = Component.translatable(BLOOD_KEY).append(": " + Math.round(visual.smoothedBlood()) + "%")
                            .withStyle(ChatFormatting.RED);
                } else if (kind == MOODLE_SHOCK) {
                    line = Component.translatable(SHOCK_KEY).append(": " + Math.round(visual.smoothedShock()))
                            .withStyle(ChatFormatting.GOLD);
                } else {
                    line = Component.translatable(PAIN_KEY).append(": " + Math.round(visual.smoothedPain()))
                            .withStyle(ChatFormatting.YELLOW);
                }
                graphics.renderComponentTooltip(mc.font, List.of(line), (int) mouseGuiX, (int) mouseGuiY);
                return;
            }
        }

        BodyPart hovered = null;
        for (BodyPart part : BodyPart.values()) {
            Rect r = limbRect(part);
            if (localX >= r.x1() && localX < r.x2() && localY >= r.y1() && localY < r.y2()) {
                hovered = part;
                break;
            }
        }
        if (hovered == null) {
            return;
        }

        LimbState limb = state.getLimb(hovered);
        List<Component> lines = new ArrayList<>(5);
        lines.add(Component.translatable(hovered.translationKey()).withStyle(ChatFormatting.GOLD));
        Wound wound = limb.getDominantWound();
        if (wound != null) {
            lines.add(Component.translatable(TOOLTIP_WOUND_KEY,
                    Component.translatable(wound.type().translationKey()),
                    wound.stage(),
                    WoundType.MAX_STAGE).withStyle(ChatFormatting.WHITE));
        }
        if (limb.isBleeding()) {
            lines.add(Component.translatable(BLEEDING_KEY).withStyle(ChatFormatting.RED));
        }
        if (limb.isDisabled()) {
            lines.add(Component.translatable(DISABLED_KEY).withStyle(ChatFormatting.RED));
        }
        // Standard vanilla tooltip rendering (opaque background, no HUD_OPACITY).
        graphics.renderComponentTooltip(mc.font, lines, (int) mouseGuiX, (int) mouseGuiY);
    }
}
