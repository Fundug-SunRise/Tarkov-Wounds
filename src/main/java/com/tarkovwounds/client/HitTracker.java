package com.tarkovwounds.client;

import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.LimbState;
import com.tarkovwounds.core.Organ;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.core.Wound;
import com.tarkovwounds.core.WoundType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;

/**
 * Client-side hit tracker for the HUD. Once per client tick it compares the synced
 * {@link PlayerWounds} snapshot with the one captured on the previous tick and turns every
 * health drop into a visible hit:
 * <ul>
 *     <li>a limb whose health fell (or that gained a new wound / a higher wound stage) starts a
 *     {@link #HIT_FLASH_TICKS} (2.5 s) flash with the health amount that was lost;</li>
 *     <li>organ health drops are watched as well: if an organ is damaged without its body zone
 *     losing limb health in the same tick (systemic damage), the owning limb zone is flagged with
 *     the organ health drop instead;</li>
 *     <li>the strongest hit of the tick (largest health drop) becomes the "last hit" record
 *     (part, amount, age). It feeds the hit line at the bottom of the HUD panel and the larger hit
 *     line in the unconscious / critical overlay, and is refreshed by every new hit (e.g. while
 *     the player is being finished off on the ground).</li>
 * </ul>
 * The previous-tick snapshot stores, per limb, the health and the wound list (type, stage, bleed
 * ticks); per organ only the health. Bleeding timers counting down, healing, natural regeneration
 * and wound softening never count as hits. The tracker is reset whenever the local player dies,
 * respawns or changes (the next tick then only captures a fresh baseline), so logging in with
 * existing injuries does not flash anything.
 *
 * <p>Owned and ticked by {@link ClientVisualState}; GUI layers only read from it.</p>
 */
public final class HitTracker {
    /** Ticks the struck limb stays brightly highlighted in the HUD panel (2.5 s). */
    public static final int HIT_FLASH_TICKS = 50;
    /** Ticks the "last hit" record stays visible in the panel and in the downed overlay (5 s). */
    public static final int LAST_HIT_TICKS = 100;
    /** The last-hit line fades out over this many ticks (0.5 s) before it disappears. */
    public static final int LAST_HIT_FADE_TICKS = 10;
    /** Minimum health drop that counts as a hit; ignores float noise and sync rounding. */
    private static final float HEALTH_DROP_EPSILON = 0.01f;

    /** One wound as captured from the previous tick (type, stage and remaining bleed time). */
    private record WoundSnap(WoundType type, int stage, int bleedTicks) {
    }

    /** Previous-tick state of one limb. */
    private static final class LimbSnap {
        float health;
        final List<WoundSnap> wounds = new ArrayList<>(LimbState.MAX_WOUNDS);
    }

    private final EnumMap<BodyPart, LimbSnap> limbs = new EnumMap<>(BodyPart.class);
    private final EnumMap<BodyPart, Integer> hitFlash = new EnumMap<>(BodyPart.class);
    private final EnumMap<BodyPart, Float> hitAmount = new EnumMap<>(BodyPart.class);
    private final EnumMap<Organ, Float> organs = new EnumMap<>(Organ.class);
    /** False until the first snapshot has been captured after a reset; that tick can never be a hit. */
    private boolean initialized;
    @Nullable
    private BodyPart lastHitPart;
    private float lastHitAmount;
    private int lastHitAge;

    public HitTracker() {
        for (BodyPart part : BodyPart.values()) {
            this.hitFlash.put(part, 0);
            this.hitAmount.put(part, 0.0f);
        }
        for (Organ organ : Organ.values()) {
            this.organs.put(organ, Organ.MAX_HEALTH);
        }
    }

    /** Forgets every active flash, the last-hit record and the previous-tick snapshot. */
    public void reset() {
        this.initialized = false;
        this.lastHitPart = null;
        this.lastHitAmount = 0.0f;
        this.lastHitAge = 0;
        for (BodyPart part : BodyPart.values()) {
            this.hitFlash.put(part, 0);
            this.hitAmount.put(part, 0.0f);
            LimbSnap snap = this.limbs.get(part);
            if (snap != null) {
                snap.wounds.clear();
            }
        }
        for (Organ organ : Organ.values()) {
            this.organs.put(organ, Organ.MAX_HEALTH);
        }
    }

    /**
     * Advances all timers by one tick and compares {@code state} with the previous tick's snapshot.
     * Must be called exactly once per client tick for the living local player.
     */
    public void tick(PlayerWounds state) {
        // 1. Age the running flashes and the last-hit record.
        for (BodyPart part : BodyPart.values()) {
            int flash = this.hitFlash.get(part);
            if (flash > 0) {
                int next = flash - 1;
                this.hitFlash.put(part, next);
                if (next == 0) {
                    this.hitAmount.put(part, 0.0f);
                }
            }
        }
        if (this.lastHitPart != null && this.lastHitAge < LAST_HIT_TICKS) {
            this.lastHitAge++;
        }
        if (!this.initialized) {
            // First tick after login / respawn / player change: only remember the baseline.
            capture(state);
            this.initialized = true;
            return;
        }

        // 2. Limbs: health drop, new wound or a wound whose stage grew.
        BodyPart bestPart = null;
        float bestAmount = -1.0f;
        EnumSet<BodyPart> limbHitThisTick = EnumSet.noneOf(BodyPart.class);
        for (BodyPart part : BodyPart.values()) {
            LimbSnap previous = this.limbs.get(part);
            LimbState limb = state.getLimb(part);
            float drop = previous.health - limb.getHealth();
            boolean woundChanged = false;
            for (Wound wound : limb.getWounds()) {
                WoundSnap before = findWound(previous.wounds, wound.type());
                if (before == null || wound.stage() > before.stage()) {
                    woundChanged = true;
                    break;
                }
            }
            if (drop > HEALTH_DROP_EPSILON || woundChanged) {
                float amount = Math.max(0.0f, drop);
                registerHit(part, amount);
                limbHitThisTick.add(part);
                if (amount > bestAmount) {
                    bestPart = part;
                    bestAmount = amount;
                }
            }
        }

        // 3. Organs: a drop without a matching limb drop (e.g. systemic poison / internal damage) is
        //    attributed to the body zone that houses the organ.
        for (Organ organ : Organ.values()) {
            float previous = this.organs.get(organ);
            float drop = previous - state.getOrganHealth(organ);
            if (drop > HEALTH_DROP_EPSILON) {
                BodyPart part = organ.part();
                if (!limbHitThisTick.contains(part)) {
                    limbHitThisTick.add(part);
                    registerHit(part, drop);
                    if (drop > bestAmount) {
                        bestPart = part;
                        bestAmount = drop;
                    }
                }
            }
        }

        // 4. Remember the strongest hit of this tick as the "last hit" (age 0 = fresh hit).
        if (bestPart != null) {
            this.lastHitPart = bestPart;
            this.lastHitAmount = bestAmount;
            this.lastHitAge = 0;
        }
        capture(state);
    }

    private void registerHit(BodyPart part, float amount) {
        this.hitFlash.put(part, HIT_FLASH_TICKS);
        this.hitAmount.put(part, amount);
    }

    private void capture(PlayerWounds state) {
        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            LimbSnap snap = this.limbs.computeIfAbsent(part, ignored -> new LimbSnap());
            snap.health = limb.getHealth();
            snap.wounds.clear();
            for (Wound wound : limb.getWounds()) {
                snap.wounds.add(new WoundSnap(wound.type(), wound.stage(), wound.bleedTicks()));
            }
        }
        for (Organ organ : Organ.values()) {
            this.organs.put(organ, state.getOrganHealth(organ));
        }
    }

    @Nullable
    private static WoundSnap findWound(List<WoundSnap> wounds, WoundType type) {
        for (WoundSnap snap : wounds) {
            if (snap.type() == type) {
                return snap;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ read accessors (GUI)

    /** Remaining flash ticks of a limb; 0 when it is not flashing. Stays in 1..{@link #HIT_FLASH_TICKS} while active. */
    public int flashTicks(BodyPart part) {
        return this.hitFlash.getOrDefault(part, 0);
    }

    /** Health amount lost in the hit that started the current flash (0 when not flashing). */
    public float flashAmount(BodyPart part) {
        return this.hitAmount.getOrDefault(part, 0.0f);
    }

    /** True while the limb's hit flash is running. */
    public boolean isFlashing(BodyPart part) {
        return flashTicks(part) > 0;
    }

    /** True while a last-hit record is still visible (age below {@link #LAST_HIT_TICKS}). */
    public boolean hasLastHit() {
        return this.lastHitPart != null && this.lastHitAge < LAST_HIT_TICKS;
    }

    /** Body part of the most recent hit, or null if none happened since the last reset. */
    @Nullable
    public BodyPart lastHitPart() {
        return this.lastHitPart;
    }

    /** Health amount lost in the most recent hit. */
    public float lastHitAmount() {
        return this.lastHitAmount;
    }

    /** Ticks elapsed since the most recent hit (0 on the tick of the hit, capped at {@link #LAST_HIT_TICKS}). */
    public int lastHitAge() {
        return this.lastHitAge;
    }

    /**
     * Display opacity of the last-hit line in 0..1: 1 for most of its lifetime, then a linear fade
     * over the final {@link #LAST_HIT_FADE_TICKS} ticks; 0 once it has expired.
     */
    public float lastHitFade() {
        if (this.lastHitPart == null) {
            return 0.0f;
        }
        int left = LAST_HIT_TICKS - this.lastHitAge;
        if (left <= 0) {
            return 0.0f;
        }
        return Math.min(1.0f, left / (float) LAST_HIT_FADE_TICKS);
    }
}
