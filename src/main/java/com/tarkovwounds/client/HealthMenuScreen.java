package com.tarkovwounds.client;

import com.tarkovwounds.core.Treatment;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.LimbState;
import com.tarkovwounds.core.Organ;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.core.Wound;
import com.tarkovwounds.core.WoundTicker;
import com.tarkovwounds.core.WoundType;
import com.tarkovwounds.item.MedicalSupplies;
import com.tarkovwounds.network.WoundsNetwork;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Two-column field chart. The same zone drives diagnosis and treatment. */
public final class HealthMenuScreen extends Screen {
    // ------------------------------------------------------------------ base layout (logical px at scale 1)
    /** Doll panel size (base units); origin (0, 0) is the doll panel's top-left corner. */
    private static final int PANEL_W = 128;
    private static final int PANEL_H = 108;
    /** Activity log panel directly below the doll panel. */
    private static final int JOURNAL_GAP = 4;
    private static final int JOURNAL_Y = PANEL_H + JOURNAL_GAP;
    private static final int JOURNAL_H = 44;
    private static final int JOURNAL_BOTTOM = JOURNAL_Y + JOURNAL_H;
    private static final float JOURNAL_TITLE_Y = JOURNAL_Y + 3.5f;
    private static final float JOURNAL_TITLE_SCALE = 0.62f;
    private static final int JOURNAL_DIVIDER_Y = JOURNAL_Y + 11;
    private static final float JOURNAL_FIRST_LINE_Y = JOURNAL_Y + 14.2f;
    private static final float JOURNAL_LINE_STEP = 6.8f;
    private static final float JOURNAL_TEXT_SCALE = 0.55f;
    private static final int JOURNAL_PAD_X = 6;
    /** Owner nickname tab above the doll panel top edge (base units y). */
    private static final float TAB_TOP = -9.0f;

    private static final int BASE_W = PANEL_W + 4 + 156;
    private static final float BASE_H = JOURNAL_BOTTOM - TAB_TOP;
    private static final float SCREEN_MARGIN = 8.0f;
    private static final float MIN_SCALE = 0.25f;

    // ------------------------------------------------------------------ HUD-style paper doll geometry
    /** Base units per doll art pixel: 16x32 art -&gt; 36 x 72 units. */
    private static final float DOLL_ART = 2.25f;
    private static final float PANEL_CX = PANEL_W * 0.5f;
    private static final float DOLL_X0 = PANEL_CX - 8.0f * DOLL_ART;
    private static final float DOLL_Y0 = 5.0f;
    private static final int PLATE_X1 = 10;
    private static final int PLATE_X2 = PANEL_W - 10;
    private static final int PLATE_Y1 = 87;
    private static final int PLATE_Y2 = 99;
    private static final float PLATE_TEXT_SCALE = 0.72f;
    private static final float PLATE_HINT_Y = 100.0f;
    private static final float PLATE_HINT_SCALE = 0.58f;

    // ------------------------------------------------------------------ action popup geometry (base units, relative to its top-left)
    private static final int RIGHT = PANEL_W + 4;
    private static final int CONTENT = RIGHT + 7;
    private static final int WIDTH = BASE_W - CONTENT - 7;
    private static final int ROW_TOP = 28;
    private static final int ROW_STEP = 15;

    private static final int COLOR_SCREEN_DIM = 0x55000000;
    private static final int COLOR_PANEL_BG = 0xF0141517;
    private static final int COLOR_PANEL_BORDER = 0xFF41444B;
    private static final int COLOR_PANEL_BORDER_INNER = 0xFF24262B;
    private static final int COLOR_PANEL_LINE = 0xFF2A2C31;
    private static final int COLOR_NAME_TAB_BG = 0xFF0E0F11;
    private static final int COLOR_SECTION = 0xFFE8B24A;
    private static final int COLOR_TEXT = 0xFFF0F1F3;
    private static final int COLOR_TEXT_SOFT = 0xFFD3D6DB;
    private static final int COLOR_MUTED = 0xFF90949C;
    private static final int COLOR_MUTED_DIM = 0xFF7A7E87;
    private static final int COLOR_PLATE_BG = 0xFF131416;
    private static final int COLOR_PLATE_BORDER = 0xFF3A3D44;
    private static final int COLOR_SELECTED_OUTLINE = 0xFFFFDB89;
    private static final int COLOR_HOVER_OUTLINE = 0x99FFFFFF;
    private static final int DOLL_SELECTED_FILL = 0x38FFD486;
    private static final int DOLL_FRAME_COLOR = 0xE83030FF;
    private static final int COLOR_BUTTON_BG = 0xFF1F2023;
    private static final int COLOR_BUTTON_HOVER_BG = 0xFF2A2C31;
    private static final int COLOR_RED = 0xFFFF5A48;
    private static final int COLOR_ORANGE = 0xFFFF9A3C;
    private static final int COLOR_GREEN = 0xFF7BD86B;
    private static final int COLOR_LOG_TIME = 0xFF858992;
    private static final int COLOR_LOG_HIT = 0xFFFF9A86;
    private static final int COLOR_LOG_BAD = 0xFFFF6A5A;
    private static final int COLOR_LOG_GOOD = 0xFF8FD882;
    private static final int COLOR_LOG_AMBER = 0xFFFFB454;

    // HUD doll tints (same palette and thresholds as the HUD paper doll).
    private static final float[] DOLL_TINT_HEALTHY = {0.78f, 0.90f, 0.78f};
    private static final float[] DOLL_TINT_OK = {0.84f, 0.86f, 0.58f};
    private static final float[] DOLL_TINT_WOUNDED = {0.96f, 0.64f, 0.26f};
    private static final float[] DOLL_TINT_CRITICAL = {0.88f, 0.22f, 0.18f};
    private static final float[] DOLL_TINT_DISABLED = {0.24f, 0.06f, 0.06f};
    private static final int DOLL_HP_HEALTHY = 0xFFD8F2CC;
    private static final int DOLL_HP_WOUNDED = 0xFFFFD866;
    private static final int DOLL_HP_CRITICAL = 0xFFFF8478;
    private static final int DOLL_HP_DISABLED = 0xFFFF6E66;

    // ------------------------------------------------------------------ localisation keys
    private static final String KEY_TITLE = "menu.tarkovwounds.title";
    private static final String KEY_NONE_SELECTED = "menu.tarkovwounds.none_selected";
    private static final String KEY_SELECT_PART_HINT = "menu.tarkovwounds.select_part_hint";
    private static final String KEY_STATUS_NORMAL = "menu.tarkovwounds.status_normal";
    private static final String KEY_LOG_TITLE = "menu.tarkovwounds.log_title";
    @Nullable
    private BodyPart selectedPart;
    /** Clickable action buttons of the last rendered frame (base-unit rects + the item they use). */
    private final List<ActionHit> actionHits = new ArrayList<>();
    /** Pose transform of the last rendered frame, used to convert base-unit scissor rects to GUI space. */
    private float frameScale = 1.0f;
    private float frameOriginX = 0.0f;
    private float frameOriginY = 0.0f;

    /** A clickable action button: base-unit bounds and the medical item started on click. */
    private record ActionHit(Treatment kind, float x1, float y1, float x2, float y2) {
        boolean contains(float x, float y) {
            return x >= this.x1 && x < this.x2 && y >= this.y1 && y < this.y2;
        }
    }

    /** Target of another player's medical menu (null = the local player's own menu). */
    @Nullable
    private final UUID otherTarget;
    @Nullable
    private String otherName;
    private int refreshTicks;

    public HealthMenuScreen() {
        this(null, null);
    }

    public HealthMenuScreen(@Nullable UUID otherTarget, @Nullable String otherName) {
        super(Component.translatable(KEY_TITLE));
        this.otherTarget = otherTarget;
        this.otherName = otherName;
    }

    /** True when this menu currently shows the given player (used to refresh instead of reopening). */
    public boolean isViewing(UUID playerId) {
        return this.otherTarget != null && this.otherTarget.equals(playerId);
    }

    @Override
    public void tick() {
        super.tick();
        // While examining another player, ask the server for a fresh snapshot every 10 ticks.
        if (this.otherTarget != null && ++this.refreshTicks % 10 == 0) {
            if (minecraft == null || minecraft.level == null || minecraft.player == null) return;
            Player patient = minecraft.level.getPlayerByUUID(otherTarget);
            if (patient == null || !patient.isAlive() || minecraft.player.distanceToSqr(patient)>16
                    || !minecraft.player.hasLineOfSight(patient)) {
                onClose();
                return;
            }
            WoundsNetwork.sendRequestOtherHealth(this.otherTarget);
            String latest = ClientOtherHealth.name(this.otherTarget);
            if (latest != null) {
                this.otherName = latest;
            }
        }
    }

    /** Live state shown by the menu: the local player's synced snapshot or the examined player's snapshot. */
    @Nullable
    private PlayerWounds currentState() {
        if (this.otherTarget != null) {
            String latest = ClientOtherHealth.name(this.otherTarget);
            if (latest != null) {
                this.otherName = latest;
            }
            return ClientOtherHealth.state(this.otherTarget);
        }
        return this.minecraft != null && this.minecraft.player != null ? WoundAccess.get(this.minecraft.player) : null;
    }

    /** Nickname shown on the tab at the top of the panel (own or examined player). */
    private String ownerName() {
        if (this.otherTarget != null) {
            String latest = ClientOtherHealth.name(this.otherTarget);
            if (latest != null) {
                return latest;
            }
            return this.otherName != null ? this.otherName : "?";
        }
        return this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getScoreboardName() : "";
    }

    @Override protected void init() {
        super.init();
        TarkovWoundsClient.capturePose(minecraft.player);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ layout

    /** Fit both panels even on small windows. */
    static float computeScale(int guiWidth, int guiHeight) {
        float fit = Math.min((guiWidth - SCREEN_MARGIN) / BASE_W, (guiHeight - SCREEN_MARGIN) / BASE_H);
        float preferred = com.tarkovwounds.config.TarkovConfig.MENU_SCALE.get().floatValue();
        return Mth.clamp(Math.min(fit * 0.83f, preferred), MIN_SCALE, fit < MIN_SCALE ? MIN_SCALE : fit);
    }

    private float layoutOriginX(int guiWidth, float scale) {
        return (guiWidth - BASE_W * scale) * 0.5f;
    }

    private float layoutOriginY(int guiHeight, float scale) {
        return Math.max(2.0f, (guiHeight - BASE_H * scale) * 0.5f) - TAB_TOP * scale;
    }

    /** Art-pixel rectangle {x, y, w, h} of a body part on the 16x32 HUD doll grid. */
    private static int[] dollArtRect(BodyPart part) {
        return switch (part) {
            case HEAD -> new int[]{4, 0, 8, 8};
            case THORAX -> new int[]{4, 8, 8, 6};
            case STOMACH -> new int[]{4, 14, 8, 6};
            case RIGHT_ARM -> new int[]{0, 8, 4, 12};
            case LEFT_ARM -> new int[]{12, 8, 4, 12};
            case RIGHT_LEG -> new int[]{4, 20, 4, 12};
            case LEFT_LEG -> new int[]{8, 20, 4, 12};
        };
    }

    /** Part rectangle in base units: {x1, y1, x2, y2}, rounded to whole units for crisp blits. */
    private static int[] dollRect(BodyPart part) {
        int[] a = dollArtRect(part);
        int x1 = Math.round(DOLL_X0 + a[0] * DOLL_ART);
        int y1 = Math.round(DOLL_Y0 + a[1] * DOLL_ART);
        int x2 = Math.round(DOLL_X0 + (a[0] + a[2]) * DOLL_ART);
        int y2 = Math.round(DOLL_Y0 + (a[1] + a[3]) * DOLL_ART);
        return new int[]{x1, y1, x2, y2};
    }

    @Nullable
    private static BodyPart partAt(float x, float y) {
        if (x < 0 || x >= PANEL_W || y < 0 || y >= PANEL_H) {
            return null;
        }
        for (BodyPart part : BodyPart.values()) {
            int[] r = dollRect(part);
            if (x >= r[0] && x < r[2] && y >= r[1] && y < r[3]) {
                return part;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Close on the health-menu key (also when it was rebound) or the hard-coded default H;
        // ESC is handled by Screen.keyPressed -> onClose().
        if (keyCode == GLFW.GLFW_KEY_H || TarkovWoundsClient.HEALTH_MENU_KEY.matches(keyCode, scanCode)) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.font == null) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        float scale = computeScale(this.width, this.height);
        boolean popupOpen = this.selectedPart != null;
        float originX = layoutOriginX(this.width, scale);
        float originY = layoutOriginY(this.height, scale);
        float localX = (float) ((mouseX - originX) / scale);
        float localY = (float) ((mouseY - originY) / scale);

        // Right click anywhere clears the selection (closes the action popup).
        if (button == 1) {
            if (this.selectedPart != null) {
                this.actionHits.clear();
                this.selectedPart = null;
                playClick();
                return true;
            }
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }

        // Action popup: clickable treatment buttons, use the local player's items on the menu owner.
        if (popupOpen) {
            UUID target = this.otherTarget != null ? this.otherTarget
                    : (this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getUUID() : null);
            for (ActionHit action : this.actionHits) {
                if (action.contains(localX, localY)) {
                    if (target != null) {
                        WoundsNetwork.sendMenuTreatment(action.kind(), selectedPart, target);
                        playClick();
                        if (action.kind()==Treatment.BANDAGE || action.kind()==Treatment.TOURNIQUET) onClose();
                    }
                    return true;
                }
            }
        }

        if (!popupOpen && localX >= CONTENT && localX < CONTENT + WIDTH && localY >= ROW_TOP) {
            int index = (int) ((localY - ROW_TOP) / ROW_STEP);
            if (index < BodyPart.values().length) {
                selectedPart = BodyPart.values()[index];
                playClick();
                return true;
            }
        }
        // Body parts on the doll select themselves.
        BodyPart hit = partAt(localX, localY);
        if (hit != null) {
            if (this.selectedPart != hit) {
                this.actionHits.clear();
                this.selectedPart = hit;
                playClick();
            }
            return true;
        }
        // Left click on an empty spot of the doll panel clears the selection.
        if (localX >= 0 && localX < PANEL_W && localY >= 0 && localY < PANEL_H) {
            if (this.selectedPart != null) {
                this.actionHits.clear();
                this.selectedPart = null;
                playClick();
            }
            return true;
        }
        // Swallow clicks on the journal panel (it is not interactive).
        if (localX >= 0 && localX < PANEL_W && localY >= JOURNAL_Y && localY < JOURNAL_BOTTOM) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void playClick() {
        if (this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 0.7f));
        }
    }

    // ------------------------------------------------------------------ render

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        // Live data: the synced snapshot (own or examined player's) is read anew on every frame.
        PlayerWounds state = currentState();
        if (state == null) {
            return;
        }
        renderChart(graphics, mouseX, mouseY, state, WoundAccess.get(this.minecraft.player));
    }

    void renderChart(GuiGraphics graphics, int mouseX, int mouseY, PlayerWounds state, PlayerWounds medic) {
        Font font = this.font;
        int guiWidth = graphics.guiWidth();
        int guiHeight = graphics.guiHeight();
        float scale = computeScale(guiWidth, guiHeight);
        boolean popupOpen = this.selectedPart != null;
        float originX = layoutOriginX(guiWidth, scale);
        float originY = layoutOriginY(guiHeight, scale);
        float localMouseX = (mouseX - originX) / scale;
        float localMouseY = (mouseY - originY) / scale;

        // Light dim over the live world (this screen does not pause the game or blur the world).
        graphics.fill(0, 0, guiWidth, guiHeight, COLOR_SCREEN_DIM);

        this.frameScale = scale;
        this.frameOriginX = originX;
        this.frameOriginY = originY;
        this.actionHits.clear();

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0f);
        graphics.pose().scale(scale, scale, 1.0f);

        drawPanel(graphics, 0, 0, PANEL_W, PANEL_H);
        drawPanel(graphics, 0, JOURNAL_Y, PANEL_W, JOURNAL_BOTTOM);
        renderOwnerTab(graphics, font);
        renderDoll(graphics, font, state, localMouseX, localMouseY);
        if (medic.action() != null) renderProgress(graphics, font, medic);
        else if (otherTarget == null) renderJournal(graphics, font);
        else renderVitals(graphics, font, state);
        drawPanel(graphics, RIGHT, 0, BASE_W, JOURNAL_BOTTOM);
        if (popupOpen) renderArea(graphics, font, state, medic, localMouseX, localMouseY);
        else renderOverview(graphics, font, state, localMouseX, localMouseY);

        graphics.pose().popPose();
    }

    /** Dark graphite panel with the same thin grey frame as the old menu. */
    private static void drawPanel(GuiGraphics graphics, int x1, int y1, int x2, int y2) {
        graphics.fill(x1, y1, x2, y2, COLOR_PANEL_BG);
        drawFrame(graphics, x1, y1, x2, y2, 1, COLOR_PANEL_BORDER);
        drawFrame(graphics, x1 + 1, y1 + 1, x2 - 1, y2 - 1, 1, COLOR_PANEL_BORDER_INNER);
    }

    /** Owner nickname on the small dark tab attached to the top edge of the doll panel (gold text). */
    private void renderOwnerTab(GuiGraphics graphics, Font font) {
        String owner = ownerName();
        Component label = Component.literal(owner == null || owner.isEmpty() ? "?" : owner);
        float textScale = 0.74f;
        float textW = Math.max(1.0f, font.width(label)) * textScale;
        int tabW = Math.min(PANEL_W - 8, (int) Math.ceil(textW) + 12);
        int tabX = Math.round(PANEL_CX - tabW * 0.5f);
        int tabBottom = 1;
        graphics.fill(tabX, (int) TAB_TOP, tabX + tabW, tabBottom, COLOR_NAME_TAB_BG);
        drawFrame(graphics, tabX, (int) TAB_TOP, tabX + tabW, tabBottom, 1, COLOR_PANEL_BORDER);
        float shownScale = fitScale(font, label, textScale, tabW - 8.0f);
        float shownW = Math.max(1.0f, font.width(label)) * shownScale;
        float textY = TAB_TOP + ((tabBottom - TAB_TOP) - 9.0f * shownScale) * 0.5f;
        GuiRenderUtil.drawScaled(graphics, font, label, PANEL_CX - shownW * 0.5f, textY, shownScale, COLOR_SECTION);
    }

    // ------------------------------------------------------------------ doll panel

    private void renderDoll(GuiGraphics graphics, Font font, PlayerWounds state, float mouseX, float mouseY) {
        BodyPart hovered = partAt(mouseX, mouseY);
        if (hovered == this.selectedPart) {
            hovered = null;
        }
        float[] tint = new float[3];

        // Head.
        int[] head = dollRect(BodyPart.HEAD);
        fillDollTint(state.getLimb(BodyPart.HEAD), tint);
        GuiRenderUtil.blit(graphics, ClientAssets.DOLL_HEAD, head[0], head[1], head[2] - head[0], head[3] - head[1],
                8, 8, 8, 8, tint[0], tint[1], tint[2], 1.0f);
        // Torso: one 8x12 texture, clipped and tinted separately for the thorax and stomach halves.
        int[] torsoTop = dollRect(BodyPart.THORAX);
        int[] torsoBottom = dollRect(BodyPart.STOMACH);
        int[] torsoRect = {torsoTop[0], torsoTop[1], torsoTop[2], torsoBottom[3]};
        renderDollTorsoHalf(graphics, state, BodyPart.THORAX, torsoRect, tint);
        renderDollTorsoHalf(graphics, state, BodyPart.STOMACH, torsoRect, tint);
        // Arms and legs reuse one 4x12 texture each.
        for (BodyPart part : new BodyPart[]{BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM}) {
            int[] r = dollRect(part);
            fillDollTint(state.getLimb(part), tint);
            GuiRenderUtil.blit(graphics, ClientAssets.DOLL_ARM, r[0], r[1], r[2] - r[0], r[3] - r[1],
                    4, 12, 4, 12, tint[0], tint[1], tint[2], 1.0f);
        }
        for (BodyPart part : new BodyPart[]{BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG}) {
            int[] r = dollRect(part);
            fillDollTint(state.getLimb(part), tint);
            GuiRenderUtil.blit(graphics, ClientAssets.DOLL_LEG, r[0], r[1], r[2] - r[0], r[3] - r[1],
                    4, 12, 4, 12, tint[0], tint[1], tint[2], 1.0f);
        }

        // Wound decals: dominant wound of each part, 8x8 art px centred on the part and clipped to it.
        int decal = Math.round(8.0f * DOLL_ART);
        for (BodyPart part : BodyPart.values()) {
            Wound wound = state.getLimb(part).getDominantWound();
            if (wound == null) {
                continue;
            }
            int[] r = dollRect(part);
            int dx = (r[0] + r[2]) / 2 - decal / 2;
            int dy = (r[1] + r[3]) / 2 - decal / 2;
            ResourceLocation texture = ClientAssets.woundDecal(wound);
            withDollScissor(graphics, r, () -> GuiRenderUtil.blit(graphics, texture, dx, dy, decal, decal,
                    8, 8, 8, 8, 1.0f, 1.0f, 1.0f, 1.0f));
        }

        // Red frame around disabled ("blacked out") limbs, like the HUD.
        for (BodyPart part : BodyPart.values()) {
            if (state.getLimb(part).isDisabled()) {
                drawDollOutline(graphics, dollRect(part), 1, DOLL_FRAME_COLOR);
            }
        }
        // Hovered part: thin white outline.
        if (hovered != null) {
            drawDollOutline(graphics, dollRect(hovered), 1, COLOR_HOVER_OUTLINE);
        }
        // Transparent highlight keeps the wound decal visible.
        if (this.selectedPart != null) {
            int[] r = dollRect(this.selectedPart);
            graphics.fill(r[0], r[1], r[2], r[3], DOLL_SELECTED_FILL);
            drawDollOutline(graphics, r, 1, COLOR_SELECTED_OUTLINE);
        }

        // Dark plate under the figure with the selected part name (or "nothing selected").
        graphics.fill(PLATE_X1, PLATE_Y1, PLATE_X2, PLATE_Y2, COLOR_PLATE_BG);
        drawFrame(graphics, PLATE_X1, PLATE_Y1, PLATE_X2, PLATE_Y2, 1, COLOR_PLATE_BORDER);
        Component plateText = this.selectedPart != null
                ? Component.translatable(this.selectedPart.translationKey())
                : Component.translatable(KEY_NONE_SELECTED);
        float plateScale = fitScale(font, plateText, PLATE_TEXT_SCALE, PLATE_X2 - PLATE_X1 - 10.0f);
        float plateTextW = Math.max(1.0f, font.width(plateText)) * plateScale;
        GuiRenderUtil.drawScaled(graphics, font, plateText,
                PANEL_CX - plateTextW * 0.5f,
                PLATE_Y1 + ((PLATE_Y2 - PLATE_Y1) - 9.0f * plateScale) * 0.5f,
                plateScale, this.selectedPart != null ? COLOR_TEXT : COLOR_MUTED);

        // Hint right under the plate.
        Component hint = selectedPart == null ? Component.translatable(KEY_SELECT_PART_HINT) : label("back");
        float hintScale = fitScale(font, hint, PLATE_HINT_SCALE, PANEL_W - 16.0f);
        GuiRenderUtil.drawCenteredScaled(graphics, font, hint, PANEL_CX, PLATE_HINT_Y, hintScale, COLOR_MUTED_DIM);
    }

    private static void fillDollTint(LimbState limb, float[] out) {
        if (limb.isDisabled()) {
            System.arraycopy(DOLL_TINT_DISABLED, 0, out, 0, 3);
            return;
        }
        float fraction = Mth.clamp(limb.getHealthFraction(), 0.0f, 1.0f);
        if (fraction > 0.6f) {
            lerpTint(DOLL_TINT_HEALTHY, DOLL_TINT_OK, Mth.clamp((0.9f - fraction) / 0.3f, 0.0f, 1.0f), out);
        } else if (fraction > 0.3f) {
            lerpTint(DOLL_TINT_WOUNDED, DOLL_TINT_OK, (fraction - 0.3f) / 0.3f, out);
        } else {
            lerpTint(DOLL_TINT_CRITICAL, DOLL_TINT_WOUNDED, fraction / 0.3f, out);
        }
    }

    private static void lerpTint(float[] from, float[] to, float t, float[] out) {
        out[0] = Mth.lerp(t, from[0], to[0]);
        out[1] = Mth.lerp(t, from[1], to[1]);
        out[2] = Mth.lerp(t, from[2], to[2]);
    }

    /** Condition colour, identical to the HUD (green-yellow / gold / red / bright red for a disabled limb). */
    private static int dollHpColor(LimbState limb) {
        if (limb.isDisabled()) {
            return DOLL_HP_DISABLED;
        }
        float fraction = limb.getHealthFraction();
        if (fraction > 0.6f) {
            return DOLL_HP_HEALTHY;
        }
        if (fraction > 0.3f) {
            return DOLL_HP_WOUNDED;
        }
        return DOLL_HP_CRITICAL;
    }

    /** Enables a scissor rect given in base units (converted to GUI space with the current frame transform). */
    private void withDollScissor(GuiGraphics graphics, int[] rect, Runnable action) {
        int sx1 = Mth.clamp(Mth.floor(this.frameOriginX + rect[0] * this.frameScale), 0, graphics.guiWidth());
        int sy1 = Mth.clamp(Mth.floor(this.frameOriginY + rect[1] * this.frameScale), 0, graphics.guiHeight());
        int sx2 = Mth.clamp(Mth.ceil(this.frameOriginX + rect[2] * this.frameScale), 0, graphics.guiWidth());
        int sy2 = Mth.clamp(Mth.ceil(this.frameOriginY + rect[3] * this.frameScale), 0, graphics.guiHeight());
        graphics.enableScissor(sx1, sy1, sx2, sy2);
        try {
            action.run();
        } finally {
            graphics.disableScissor();
        }
    }

    private void renderDollTorsoHalf(GuiGraphics graphics, PlayerWounds state, BodyPart part, int[] torsoRect, float[] tint) {
        fillDollTint(state.getLimb(part), tint);
        int[] clip = dollRect(part);
        withDollScissor(graphics, clip, () -> GuiRenderUtil.blit(graphics, ClientAssets.DOLL_TORSO,
                torsoRect[0], torsoRect[1], torsoRect[2] - torsoRect[0], torsoRect[3] - torsoRect[1],
                8, 12, 8, 12, tint[0], tint[1], tint[2], 1.0f));
    }

    /** Outline frame {@code thickness} px thick around a base-unit rect {x1, y1, x2, y2}. */
    private static void drawDollOutline(GuiGraphics graphics, int[] r, int thickness, int color) {
        for (int i = 0; i < thickness; i++) {
            graphics.fill(r[0] - i, r[1] - i, r[2] + i, r[1] - i + 1, color);
            graphics.fill(r[0] - i, r[3] + i - 1, r[2] + i, r[3] + i, color);
            graphics.fill(r[0] - i, r[1] - i + 1, r[0] - i + 1, r[3] + i - 1, color);
            graphics.fill(r[2] + i - 1, r[1] - i + 1, r[2] + i, r[3] + i - 1, color);
        }
    }

    // ------------------------------------------------------------------ activity log panel

    private static void renderJournal(GuiGraphics graphics, Font font) {
        // Title: "ЖУРНАЛ СОБЫТИЙ" in the old gold section colour.
        Component title = Component.translatable(KEY_LOG_TITLE);
        float titleScale = fitScale(font, title, JOURNAL_TITLE_SCALE, PANEL_W - 2.0f * JOURNAL_PAD_X);
        GuiRenderUtil.drawScaled(graphics, font, title, JOURNAL_PAD_X, JOURNAL_TITLE_Y, titleScale, COLOR_SECTION);
        graphics.fill(JOURNAL_PAD_X, JOURNAL_DIVIDER_Y, PANEL_W - JOURNAL_PAD_X, JOURNAL_DIVIDER_Y + 1, COLOR_PANEL_LINE);

        List<MedicalActivityLog.Entry> entries = ClientVisualState.get().activityLog().recent(MedicalActivityLog.VISIBLE_ENTRIES);
        int maxWidth = PANEL_W - 2 * JOURNAL_PAD_X;
        for (int i = 0; i < entries.size() && i < MedicalActivityLog.VISIBLE_ENTRIES; i++) {
            MedicalActivityLog.Entry entry = entries.get(i);
            String time = entry.time();
            String message = entry.text().getString();
            float scale = fitScale(font, time, message, maxWidth);
            float y = JOURNAL_FIRST_LINE_Y + i * JOURNAL_LINE_STEP;
            GuiRenderUtil.drawScaled(graphics, font, time, JOURNAL_PAD_X, y, scale, COLOR_LOG_TIME);
            float textX = JOURNAL_PAD_X + (font.width(time) + 3) * scale;
            GuiRenderUtil.drawScaled(graphics, font, message, textX, y, scale, logColor(entry.kind()));
        }
    }

    /** Scale that makes "HH:mm message" fit {@code maxWidth} raw pixels, capped at {@link #JOURNAL_TEXT_SCALE}. */
    private static float fitScale(Font font, String time, String message, float maxWidth) {
        int rawWidth = Math.max(1, font.width(time) + 3 + font.width(message));
        return Math.min(JOURNAL_TEXT_SCALE, maxWidth / rawWidth);
    }

    private static int logColor(MedicalActivityLog.Kind kind) {
        return switch (kind) {
            case HIT -> COLOR_LOG_HIT;
            case DOWN -> COLOR_LOG_BAD;
            case ORGAN_HEALED -> COLOR_LOG_AMBER;
            case BLEED_STOPPED, FRACTURE_FIXED, LIMB_RESTORED, BLOOD_RESTORED, REVIVED -> COLOR_LOG_GOOD;
        };
    }

    private static Component label(String id, Object... args) {
        return Component.translatable("field.tarkovwounds." + id, args);
    }

    private static void line(GuiGraphics g, Font f, Component text, int x, int y, int width, int color) {
        GuiRenderUtil.drawScaled(g, f, text, x, y, fitScale(f, text, 0.78f, width), color);
    }

    private static void renderProgress(GuiGraphics g, Font f, PlayerWounds state) {
        Treatment kind = state.action();
        line(g, f, Component.translatable("item.tarkovwounds." + kind.id()), 7, JOURNAL_Y+5, PANEL_W-14, COLOR_SECTION);
        line(g, f, label("progress", Component.translatable(state.actionPart().translationKey()),
                seconds(state.actionTicks())), 7, JOURNAL_Y+16, PANEL_W-14, COLOR_TEXT);
        g.fill(7, JOURNAL_Y+28, PANEL_W-7, JOURNAL_Y+31, COLOR_PANEL_BORDER);
        g.fill(7, JOURNAL_Y+28, 7 + (PANEL_W-14)*(kind.useDurationTicks()-state.actionTicks())/kind.useDurationTicks(),
                JOURNAL_Y+31, COLOR_GREEN);
        line(g, f, label(kind==Treatment.BANDAGE || kind==Treatment.TOURNIQUET ? (state.actionPart().isLeg()?"walk":"mobile"):"stay"), 7, JOURNAL_Y+34, PANEL_W-14, COLOR_MUTED);
    }

    private static String seconds(int ticks) {
        return String.format(java.util.Locale.ROOT, "%.1f", ticks / 20f);
    }

    private static Component vitals(PlayerWounds state) {
        return label("stats", Math.round(state.getBlood()), Math.round(state.getPain()), Math.round(state.getShock()));
    }

    private static void renderVitals(GuiGraphics g, Font font, PlayerWounds state) {
        line(g, font, label("patient"), 7, JOURNAL_Y+5, PANEL_W-14, COLOR_SECTION);
        line(g, font, vitals(state), 7, JOURNAL_Y+17, PANEL_W-14, COLOR_TEXT);
        line(g, font, state.isUnconscious() ? label("revive") : label("reach"),
                7, JOURNAL_Y+29, PANEL_W-14, state.isUnconscious() ? COLOR_RED : COLOR_MUTED);
    }

    private static Component urgent(PlayerWounds state, BodyPart part) {
        LimbState limb = state.getLimb(part);
        if (limb.isBleeding()) return label(WoundTicker.isHeavyBleeding(limb) ? "heavy" : "light");
        if (limb.hasTourniquet()) return label("tq", limb.tourniquetTicks()/20);
        if (limb.infected()) return label("infected");
        if (limb.isDisabled()) return label("disabled");
        if (limb.hasFragment()) return label("fragment");
        if (state.hasFracture(part)) return Component.translatable(WoundType.FRACTURE.translationKey());
        for (Organ organ : Organ.values())
            if (organ.part() == part && state.isOrganDamaged(organ)) return Component.translatable(organ.translationKey());
        if (part==BodyPart.HEAD) {
            for (var condition : new com.tarkovwounds.core.EyeCondition[]{
                    com.tarkovwounds.core.EyeCondition.BLIND, com.tarkovwounds.core.EyeCondition.IRRITATED,
                    com.tarkovwounds.core.EyeCondition.SCARRED}) {
                if (state.getLeftEye()==condition || state.getRightEye()==condition)
                    return Component.translatable(condition.translationKey());
            }
        }
        if (limb.hasDressing()) return label("dressing", Math.round(limb.getDressing()*100));
        if (limb.getDominantWound() != null) return Component.translatable(limb.getDominantWound().type().translationKey());
        return condition(limb);
    }

    private static Component condition(LimbState limb) {
        return label(limb.isDisabled() ? "disabled" : limb.getHealthFraction() <= 0.3f ? "severe"
                : limb.getHealthFraction() < 0.9999f ? "injured" : "healthy");
    }

    private void renderOverview(GuiGraphics g, Font f, PlayerWounds state, float mx, float my) {
        line(g, f, label("overview"), CONTENT, 6, WIDTH, COLOR_SECTION);
        line(g, f, otherTarget == null ? vitals(state) : label("help"), CONTENT, 17, WIDTH, COLOR_TEXT_SOFT);
        int y = ROW_TOP;
        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            boolean over = mx >= CONTENT && mx < CONTENT+WIDTH && my >= y && my < y+ROW_STEP;
            int col = limb.isBleeding() || limb.infected() || limb.isDisabled() ? COLOR_RED
                    : limb.hasTourniquet() || limb.hasFragment() || state.hasFracture(part) ? COLOR_ORANGE : dollHpColor(limb);
            g.fill(CONTENT, y, CONTENT+WIDTH, y+13, over ? COLOR_BUTTON_HOVER_BG : COLOR_BUTTON_BG);
            g.fill(CONTENT, y, CONTENT+2, y+13, col);
            line(g, f, Component.translatable(part.translationKey()), CONTENT+6, y+3, 58, COLOR_TEXT);
            line(g, f, urgent(state, part), CONTENT+68, y+3, WIDTH-71, col);
            y += ROW_STEP;
        }
        line(g, f, state.isUnconscious() ? label("revive") : state.analgesic() ?
                label("relief", (state.analgesiaTicks()+19)/20) : label("status", state.countBleedingWounds()),
                CONTENT, 140, WIDTH, state.isUnconscious() ? COLOR_RED : COLOR_MUTED);
    }

    private void renderArea(GuiGraphics g, Font f, PlayerWounds state, PlayerWounds medic, float mx, float my) {
        BodyPart part = selectedPart;
        LimbState limb = state.getLimb(part);
        line(g, f, Component.translatable(part.translationKey()), CONTENT, 5, 76, COLOR_SECTION);
        line(g, f, condition(limb), CONTENT+80, 5, WIDTH-80, dollHpColor(limb));
        g.fill(CONTENT, 15, CONTENT+WIDTH, 17, COLOR_PANEL_BORDER);
        g.fill(CONTENT, 15, CONTENT+Math.round(WIDTH*limb.getHealthFraction()), 17, dollHpColor(limb));
        List<Component> issues = new ArrayList<>();
        if (part==BodyPart.HEAD) {
            for (var side:com.tarkovwounds.core.EyeSide.values()) {
                var eye=state.getEye(side);
                if(eye!=com.tarkovwounds.core.EyeCondition.HEALTHY)
                    issues.add(Component.translatable(side.translationKey()).append(" ").append(Component.translatable(eye.translationKey())));
            }
        }
        if (limb.isBleeding()) issues.add(label(WoundTicker.isHeavyBleeding(limb) ? "heavy" : "light"));
        if (limb.hasTourniquet()) issues.add(label("tq", limb.tourniquetTicks()/20));
        if (limb.isDisabled()) issues.add(label("disabled"));
        if (limb.hasFragment()) issues.add(label("fragment"));
        if (limb.infected()) issues.add(label("infected"));
        else if (limb.contamination()>0) issues.add(label("dirt", limb.contamination()));
        if (limb.hasDressing()) issues.add(label("dressing", Math.round(limb.getDressing()*100)));
        if (limb.recoveryTicks()>0) issues.add(label("recovery", (limb.recoveryTicks()+19)/20));
        List<Component> wounds = new ArrayList<>();
        for (Wound w : limb.getWounds()) wounds.add(Component.translatable(w.type().translationKey()).append(" "+w.stage()));
        List<Component> organs = new ArrayList<>();
        for (Organ organ : Organ.values()) if (organ.part() == part)
            organs.add(Component.translatable(organ.translationKey()).append(" ").append(
                    label(state.isOrganFailed(organ) ? "failed" : state.isOrganCritical(organ) ? "severe" :
                        state.getOrganHealth(organ) < Organ.MAX_HEALTH - 0.01f ? "injured" : "healthy")));
        line(g, f, wounds.isEmpty() ? label("clean") : join(wounds), CONTENT, 21, WIDTH, COLOR_TEXT);
        boolean split = issues.size() > 2 && organs.isEmpty();
        if (!issues.isEmpty()) line(g, f, join(split ? issues.subList(0, 2) : issues), CONTENT, 31, WIDTH, COLOR_ORANGE);
        if (split) line(g, f, join(issues.subList(2, issues.size())), CONTENT, 41, WIDTH, COLOR_ORANGE);
        if (!organs.isEmpty()) line(g, f, join(organs), CONTENT, 41, WIDTH, COLOR_TEXT_SOFT);
        else if (!split && state.analgesic()) line(g, f, label("relief", (state.analgesiaTicks()+19)/20), CONTENT, 41, WIDTH, COLOR_MUTED);

        boolean blocked = medic.isUnconscious() || medic.isBothArmsDisabled() || medic.action()!=null;
        Component prompt = medic.isUnconscious() || medic.isBothArmsDisabled() ? label("blocked")
                : state.isUnconscious() ? label("revive") : label("supply");
        line(g, f, prompt, CONTENT, 52, WIDTH, blocked ? COLOR_ORANGE : COLOR_SECTION);
        int y = 63;
        Treatment[] choices = Treatment.values();
        if (state.isUnconscious() && part == BodyPart.THORAX) {
            System.arraycopy(choices,0,choices,1,choices.length-1);
            choices[0] = Treatment.ADRENALINE;
        }
        for (Treatment kind : choices) {
            if (!kind.needed(state, part)) continue;
            boolean available = hasItem(minecraft.player, kind) || medic.action()==kind;
            boolean enabled = available && !blocked;
            boolean hover = enabled && mx >= CONTENT && mx < CONTENT+WIDTH && my >= y && my < y+10;
            if (enabled) actionHits.add(new ActionHit(kind, CONTENT, y, CONTENT+WIDTH, y+10));
            int color = medic.action()==kind ? COLOR_GREEN : !enabled ? COLOR_PANEL_BORDER : kind == Treatment.TOURNIQUET ? COLOR_RED :
                    kind == Treatment.BANDAGE || kind == Treatment.STERILE_DRESSING ? COLOR_ORANGE : COLOR_GREEN;
            g.fill(CONTENT, y, CONTENT+WIDTH, y+10, hover ? COLOR_BUTTON_HOVER_BG : COLOR_BUTTON_BG);
            g.fill(CONTENT, y, CONTENT+2, y+10, color);
            Component name = kind == Treatment.BANDAGE && limb.hasTourniquet() ? label("replace") :
                    Component.translatable("item.tarkovwounds." + kind.id());
            line(g, f, name, CONTENT+6, y+2, WIDTH-41, enabled || medic.action()==kind ? COLOR_TEXT : COLOR_MUTED);
            line(g, f, available ? label("duration", seconds(kind.useDurationTicks())) : label("missing"),
                    CONTENT+WIDTH-31, y+2, 29, enabled || medic.action()==kind ? COLOR_GREEN : COLOR_MUTED);
            y += 10;
        }
        if (y == 63) line(g, f, Component.translatable(KEY_STATUS_NORMAL), CONTENT, y+3, WIDTH, COLOR_MUTED);
    }

    private static Component join(List<Component> parts) {
        net.minecraft.network.chat.MutableComponent result = Component.empty();
        for (Component part : parts) {
            if (!result.getSiblings().isEmpty()) result.append("  /  ");
            result.append(part);
        }
        return result;
    }

    private static boolean hasItem(@Nullable Player player, Treatment kind) {
        return player != null && MedicalSupplies.find(player, kind) != null;
    }

    // ------------------------------------------------------------------ small drawing helpers

    /** 1..n px outline just inside the rectangle edges. */
    private static void drawFrame(GuiGraphics graphics, int x1, int y1, int x2, int y2, int thickness, int color) {
        graphics.fill(x1, y1, x2, y1 + thickness, color);
        graphics.fill(x1, y2 - thickness, x2, y2, color);
        graphics.fill(x1, y1 + thickness, x1 + thickness, y2 - thickness, color);
        graphics.fill(x2 - thickness, y1 + thickness, x2, y2 - thickness, color);
    }

    private static float fitScale(Font font, Component text, float desiredScale, float maxWidth) {
        int rawWidth = Math.max(1, font.width(text));
        return Math.min(desiredScale, maxWidth / rawWidth);
    }

}
