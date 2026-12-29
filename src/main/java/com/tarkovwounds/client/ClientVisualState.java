package com.tarkovwounds.client;

import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.network.WoundsNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Client-side smoothed view of the local player's synced v2 physiology snapshot. It eases pain,
 * shock and blood volume, maintains the short pain/shock-spike pulse envelope, drives the
 * unconsciousness fade and plays the low heartbeat while the player is out or in severe pain/shock.
 *
 * <p>Updated once per client tick from {@code ClientTickEvent.Post}; GUI layers and the camera hook
 * only read from it. All values are reset whenever the local player disappears (title screen,
 * disconnect), dies or changes (respawn, world change, dimension change).</p>
 *
 * <p>It also owns the {@link HitTracker} (per-limb hit flashes and the "last hit" record) and the
 * {@link MedicalActivityLog} (timestamped hits / treatment events shown in the health menu) and ticks
 * both right here, so they are reset together with every other value on death, respawn or a player
 * change.</p>
 *
 * <p>It also tracks the "hold Space to give up" gesture: while the local player is unconscious
 * (ordinary faint or critical condition) and keeps the jump key held with no screen open, a tick
 * counter fills toward {@link TarkovConfig#GIVE_UP_HOLD_TICKS}; once full, {@link WoundsNetwork#sendGiveUp()}
 * is sent exactly once. Releasing the key, opening a screen, waking up, dying or respawning resets the
 * progress.</p>
 */
public final class ClientVisualState {
    private static final ClientVisualState INSTANCE = new ClientVisualState();

    /** Pain or shock jump (within one tick) that triggers an extra overlay pulse. */
    public static final float PAIN_PULSE_THRESHOLD = 1.5f;
    /** Smoothed pain above which the heartbeat starts (and the camera starts to sway). Lowered from 55. */
    public static final float DISTRESS_START = 45.0f;
    /** Smoothed shock above which the heartbeat starts. Lowered from 55. */
    public static final float HEARTBEAT_SHOCK_THRESHOLD = 45.0f;
    /**
     * Distress above which the HUD panel is hidden behind the dense red pain/shock screen. Only applies to a
     * conscious, sighted player: downed (unconscious/critical) or blind players keep the panel visible.
     */
    public static final float DISTRESS_HIDE_HUD = 85.0f;

    /** Per-tick easing factor of the smoothed pain value (pain effects ramp up faster since v0.1.3). */
    private static final float PAIN_EASE = 0.22f;
    /** Per-tick easing factor of the smoothed shock value. */
    private static final float SHOCK_EASE = 0.15f;
    /** Per-tick easing factor of the smoothed blood volume. */
    private static final float BLOOD_EASE = 0.20f;
    /** Per-tick decay of the pain pulse envelope. */
    private static final float PULSE_DECAY = 0.96f;
    /** Per-tick step of the unconscious fade (0 -> 1 in ~9 ticks, roughly half a second). */
    private static final float FADE_STEP = 0.12f;
    /** Ticks between heartbeats while unconscious or critical. */
    private static final int HEARTBEAT_UNCONSCIOUS_MIN = 14;
    private static final int HEARTBEAT_UNCONSCIOUS_MAX = 18;
    /** Heartbeat interval range (ticks) at moderate and at extreme pain/shock (faster since v0.1.3). */
    private static final int HEARTBEAT_PAIN_MIN = 13;
    private static final int HEARTBEAT_PAIN_MAX = 22;

    private final long startNanos = System.nanoTime();
    /** Per-limb hit flashes and the last-hit record shown by the HUD and the downed overlays. */
    private final HitTracker hits = new HitTracker();
    /** Timestamped hits and treatment events shown in the ACTIVITY LOG strip of the health menu. */
    private final MedicalActivityLog activityLog = new MedicalActivityLog();

    private float smoothedPain;
    private float smoothedShock;
    private float smoothedBlood = PlayerWounds.MAX_BLOOD;
    private float lastRawPain;
    private float lastRawShock;
    private float painPulse;
    private float unconsciousFade;
    private int heartbeatCooldown;
    /** Consecutive ticks the downed player has held Space toward giving up. */
    private int giveUpHoldTicks;
    /** True once the give-up request has been sent for the current downed episode (prevents spamming the server). */
    private boolean giveUpSent;

    @Nullable
    private Player trackedPlayer;
    private int trackedEntityId = -1;
    @Nullable
    private UUID trackedUuid;

    private ClientVisualState() {
    }

    public static ClientVisualState get() {
        return INSTANCE;
    }

    /** Hit tracker: which limbs were just hit and what the most recent hit was. */
    public HitTracker hits() {
        return this.hits;
    }

    /** Medical activity log: recent hits, stopped bleedings, fixed fractures, healed organs and consciousness changes. */
    public MedicalActivityLog activityLog() {
        return this.activityLog;
    }

    /** Monotonic wall-clock time in seconds; only used for cosmetic pulsing, camera sway and wobble. */
    public float animationSeconds() {
        return (System.nanoTime() - this.startNanos) / 1_000_000_000.0f;
    }

    /** Eased pain value in 0..100. */
    public float smoothedPain() {
        return this.smoothedPain;
    }

    /** Eased combat shock value in 0..100. */
    public float smoothedShock() {
        return this.smoothedShock;
    }

    /** Eased blood volume in 0..100 (100 = full). */
    public float smoothedBlood() {
        return this.smoothedBlood;
    }

    /**
     * Combined pain/shock load in 0..100: {@code max(smoothedPain, smoothedShock * 0.85)}.
     * Drives the red screen, the camera sway, the heartbeat and hiding of the HUD panel.
     */
    public float distress() {
        return Math.max(this.smoothedPain, this.smoothedShock * 0.85f);
    }

    /** Pulse envelope in 0..1 that spikes on sudden pain/shock increases and decays over ~1 s. */
    public float painPulse() {
        return this.painPulse;
    }

    /** 0 = fully visible, 1 = fully blacked out by unconsciousness / critical condition. */
    public float unconsciousFade() {
        return this.unconsciousFade;
    }

    // ------------------------------------------------------------------ hold-Space-to-give-up

    /** Consecutive ticks Space has been held while downed (0 when not holding or after a reset). */
    public int giveUpHoldTicks() {
        return this.giveUpHoldTicks;
    }

    /** True once the give-up request has been sent; stays true until the player dies, wakes up or changes. */
    public boolean giveUpSent() {
        return this.giveUpSent;
    }

    /** Hold duration in ticks required by the server config (at least 1). */
    public int giveUpHoldRequiredTicks() {
        return Math.max(1, TarkovConfig.GIVE_UP_HOLD_TICKS.get());
    }

    /** Ticks still needed before the give-up request fires; 0 once it has been sent. */
    public int giveUpRemainingTicks() {
        if (this.giveUpSent) {
            return 0;
        }
        return Math.max(0, this.giveUpHoldRequiredTicks() - this.giveUpHoldTicks);
    }

    /** True while Space is being held and the give-up request has not been sent yet. */
    public boolean isHoldingGiveUp() {
        return this.giveUpHoldTicks > 0 && !this.giveUpSent;
    }

    /** Called from {@code ClientTickEvent.Post}. */
    public void tick(Minecraft mc) {
        Player player = mc.player;
        if (player == null || mc.level == null) {
            clearTracking();
            return;
        }
        if (player != this.trackedPlayer || player.getId() != this.trackedEntityId || !player.getUUID().equals(this.trackedUuid)) {
            beginTracking(player);
        }
        if (!player.isAlive() || player.isDeadOrDying()) {
            resetValues();
            return;
        }

        PlayerWounds state = WoundAccess.get(player);
        // Compare the synced snapshot with the previous tick: flashes limbs that just took damage.
        this.hits.tick(state);
        // Same idea for the health menu's activity log: hits, stopped bleedings, fixed fractures, healing...
        this.activityLog.tick(state);
        float rawPain = Mth.clamp(state.getPain(), 0.0f, PlayerWounds.MAX_PAIN);
        float rawShock = Mth.clamp(state.getShock(), 0.0f, PlayerWounds.MAX_SHOCK);
        float rawBlood = Mth.clamp(state.getBlood(), 0.0f, PlayerWounds.MAX_BLOOD);

        // Pulse envelope: always decaying, refilled by sudden pain or shock jumps.
        float jump = Math.max(rawPain - this.lastRawPain, rawShock - this.lastRawShock);
        this.lastRawPain = rawPain;
        this.lastRawShock = rawShock;
        this.painPulse *= PULSE_DECAY;
        if (jump > PAIN_PULSE_THRESHOLD) {
            // Stronger pain pulse since v0.1.3: smaller jumps trigger a bigger flare.
            float add = Mth.clamp(jump / 10.0f, 0.5f, 1.0f);
            this.painPulse = Math.min(1.0f, this.painPulse + add);
        }

        // Eased vital values.
        this.smoothedPain += (rawPain - this.smoothedPain) * PAIN_EASE;
        if (Math.abs(rawPain - this.smoothedPain) < 0.03f) {
            this.smoothedPain = rawPain;
        }
        this.smoothedPain = Mth.clamp(this.smoothedPain, 0.0f, PlayerWounds.MAX_PAIN);

        this.smoothedShock += (rawShock - this.smoothedShock) * SHOCK_EASE;
        if (Math.abs(rawShock - this.smoothedShock) < 0.03f) {
            this.smoothedShock = rawShock;
        }
        this.smoothedShock = Mth.clamp(this.smoothedShock, 0.0f, PlayerWounds.MAX_SHOCK);

        this.smoothedBlood += (rawBlood - this.smoothedBlood) * BLOOD_EASE;
        if (Math.abs(rawBlood - this.smoothedBlood) < 0.03f) {
            this.smoothedBlood = rawBlood;
        }
        this.smoothedBlood = Mth.clamp(this.smoothedBlood, 0.0f, PlayerWounds.MAX_BLOOD);

        // Unconsciousness fade: symmetric on passing out and on waking up after a revive.
        // isUnconscious() already covers the critical condition (criticalTicks > 0).
        boolean unconscious = state.isUnconscious();
        if (unconscious) {
            this.unconsciousFade = Math.min(1.0f, this.unconsciousFade + FADE_STEP);
        } else {
            this.unconsciousFade = Math.max(0.0f, this.unconsciousFade - FADE_STEP);
        }

        tickGiveUp(mc, player, state);
        tickHeartbeat(mc, player, unconscious);
    }

    /**
     * Hold-Space-to-give-up tracking. Only an unconscious player (ordinary faint or critical condition) can
     * give up, and only with the jump key held while no screen (chat, inventory, pause...) is open.
     * The request is sent once; releasing Space or opening a screen resets the progress.
     */
    private void tickGiveUp(Minecraft mc, Player player, PlayerWounds state) {
        if (!state.isUnconscious()) {
            // Conscious, revived or auto-woken: forget any hold progress or pending request.
            this.giveUpHoldTicks = 0;
            this.giveUpSent = false;
            return;
        }
        int need = this.giveUpHoldRequiredTicks();
        if (this.giveUpSent) {
            // Request already sent; keep the progress bar full and wait for the server to kill us (no spam).
            this.giveUpHoldTicks = need;
            return;
        }
        boolean holdingSpace = mc.screen == null && mc.options.keyJump.isDown();
        if (!holdingSpace) {
            this.giveUpHoldTicks = 0;
            return;
        }
        this.giveUpHoldTicks = Math.min(need, this.giveUpHoldTicks + 1);
        if (this.giveUpHoldTicks >= need) {
            this.giveUpSent = true;
            WoundsNetwork.sendGiveUp();
        }
    }

    private void tickHeartbeat(Minecraft mc, Player player, boolean unconscious) {
        if (this.heartbeatCooldown > 0) {
            this.heartbeatCooldown--;
        }
        if (mc.isPaused() || !TarkovConfig.HEARTBEAT_SOUNDS.get()) {
            return;
        }
        boolean wantsBeat = unconscious
                || this.smoothedPain > DISTRESS_START
                || this.smoothedShock > HEARTBEAT_SHOCK_THRESHOLD;
        if (!wantsBeat || this.heartbeatCooldown > 0) {
            return;
        }
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WARDEN_HEARTBEAT, 0.75f, 0.55f));
        if (unconscious) {
            this.heartbeatCooldown = HEARTBEAT_UNCONSCIOUS_MIN
                    + player.getRandom().nextInt(HEARTBEAT_UNCONSCIOUS_MAX - HEARTBEAT_UNCONSCIOUS_MIN + 1);
        } else {
            // 18..28 ticks depending on how far distress has climbed above 55, plus a little jitter.
            float amount = Mth.clamp((this.distress() - DISTRESS_START) / (PlayerWounds.MAX_PAIN - DISTRESS_START), 0.0f, 1.0f);
            int base = Math.round(HEARTBEAT_PAIN_MAX - (float) (HEARTBEAT_PAIN_MAX - HEARTBEAT_PAIN_MIN) * amount);
            this.heartbeatCooldown = base + player.getRandom().nextInt(2); // 18..29
        }
    }

    private void beginTracking(Player player) {
        resetValues();
        this.trackedPlayer = player;
        this.trackedEntityId = player.getId();
        this.trackedUuid = player.getUUID();
        // Start from the current snapshot instead of easing in from defaults on login/respawn/dimension change.
        PlayerWounds initial = WoundAccess.get(player);
        float rawPain = Mth.clamp(initial.getPain(), 0.0f, PlayerWounds.MAX_PAIN);
        float rawShock = Mth.clamp(initial.getShock(), 0.0f, PlayerWounds.MAX_SHOCK);
        float rawBlood = Mth.clamp(initial.getBlood(), 0.0f, PlayerWounds.MAX_BLOOD);
        this.smoothedPain = rawPain;
        this.smoothedShock = rawShock;
        this.smoothedBlood = rawBlood;
        this.lastRawPain = rawPain;
        this.lastRawShock = rawShock;
        this.unconsciousFade = initial.isUnconscious() ? 1.0f : 0.0f;
    }

    private void clearTracking() {
        ClientOtherHealth.clear();
        this.trackedPlayer = null;
        this.trackedEntityId = -1;
        this.trackedUuid = null;
        resetValues();
    }

    private void resetValues() {
        this.smoothedPain = 0.0f;
        this.smoothedShock = 0.0f;
        this.smoothedBlood = PlayerWounds.MAX_BLOOD;
        this.lastRawPain = 0.0f;
        this.lastRawShock = 0.0f;
        this.painPulse = 0.0f;
        this.unconsciousFade = 0.0f;
        this.heartbeatCooldown = 0;
        this.giveUpHoldTicks = 0;
        this.giveUpSent = false;
        // Death, respawn, disconnect or player change: drop hit flashes, the last-hit line and the snapshot.
        this.hits.reset();
        // ... and clear the menu's activity log together with its snapshot.
        this.activityLog.reset();
    }
}
