package com.tarkovwounds.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Complete persistent wound state of one player. In v2 the vanilla health bar is replaced by
 * a physiology model: blood volume, combat shock, four vital organs, pain, limb health, wounds,
 * eye trauma and unconsciousness/critical condition.
 *
 * <p>Ordinary loss of consciousness has a recovery timer that a teammate can shorten with adrenaline. A critical condition (severe blood loss, failed organ or maximum
 * shock) has its own death countdown during which the player can still be revived.</p>
 */
public final class PlayerWounds {
    public static final float MAX_PAIN = 100.0f;
    public static final float MAX_BLOOD = 100.0f;
    public static final float MAX_SHOCK = 100.0f;

    private static final Map<BodyPart, Float> DISABLED_PAIN = Map.of(
            BodyPart.HEAD, 10.0f,
            BodyPart.THORAX, 12.0f,
            BodyPart.STOMACH, 8.0f,
            BodyPart.RIGHT_ARM, 6.0f,
            BodyPart.LEFT_ARM, 6.0f,
            BodyPart.RIGHT_LEG, 8.0f,
            BodyPart.LEFT_LEG, 8.0f
    );

    private final EnumMap<BodyPart, LimbState> limbs = new EnumMap<>(BodyPart.class);
    private final EnumMap<Organ, Float> organs = new EnumMap<>(Organ.class);
    private EyeCondition leftEye = EyeCondition.HEALTHY;
    private EyeCondition rightEye = EyeCondition.HEALTHY;
    private float pain;
    private float blood = MAX_BLOOD;
    private float shock;
    private boolean unconscious;
    /** Recovery countdown for ordinary unconsciousness; 0 while critical or with a legacy indefinite faint. */
    private int unconsciousTicks;
    private int criticalTicks;
    private int unconsciousCooldown;
    private int ticksSinceDamage = 1000;
    private int analgesiaTicks;
    private Treatment action;
    private BodyPart actionPart;
    private int actionTicks;
    private long revision;

    public PlayerWounds() {
        for (BodyPart part : BodyPart.values()) {
            limbs.put(part, new LimbState(part.defaultMaxHealth()));
        }
        for (Organ organ : Organ.values()) {
            organs.put(organ, Organ.MAX_HEALTH);
        }
    }

    public PlayerWounds copy() {
        PlayerWounds copy = new PlayerWounds();
        for (BodyPart part : BodyPart.values()) {
            copy.limbs.put(part, limbs.get(part).copy());
        }
        for (Organ organ : Organ.values()) {
            copy.organs.put(organ, organs.get(organ));
        }
        copy.leftEye = leftEye;
        copy.rightEye = rightEye;
        copy.pain = pain;
        copy.blood = blood;
        copy.shock = shock;
        copy.unconscious = unconscious;
        copy.unconsciousTicks = unconsciousTicks;
        copy.criticalTicks = criticalTicks;
        copy.unconsciousCooldown = unconsciousCooldown;
        copy.ticksSinceDamage = ticksSinceDamage;
        copy.analgesiaTicks = analgesiaTicks;
        copy.setAction(action, actionPart, actionTicks);
        copy.revision = revision;
        return copy;
    }

    public int analgesiaTicks() { return analgesiaTicks; }
    public void setAnalgesiaTicks(int ticks) { analgesiaTicks = Math.clamp(ticks, 0, 1200); }
    public boolean analgesic() { return analgesiaTicks > 0; }
    public Treatment action() { return action; }
    public BodyPart actionPart() { return actionPart; }
    public int actionTicks() { return actionTicks; }
    public void setAction(Treatment kind, BodyPart part, int ticks) {
        action = kind;
        actionPart = part;
        actionTicks = kind == null ? 0 : Math.clamp(ticks, 0, kind.useDurationTicks());
    }

    /** Rescales every limb maximum to the configured multiplier and clamps all vital values. */
    public void applyBalance(DamageSettings settings) {
        for (BodyPart part : BodyPart.values()) {
            limbs.get(part).rescaleMaxHealth(part.defaultMaxHealth() * settings.limbHealthMultiplier());
        }
        for (Organ organ : Organ.values()) {
            organs.put(organ, clamp(organs.get(organ), 0f, Organ.MAX_HEALTH));
        }
        blood = clamp(blood, 0f, MAX_BLOOD);
        shock = clamp(shock, 0f, MAX_SHOCK);
        pain = clamp(pain, 0f, MAX_PAIN);
        ticksSinceDamage = Math.max(0, ticksSinceDamage);
        criticalTicks = Math.max(0, criticalTicks);
        unconsciousTicks = Math.max(0, unconsciousTicks);
        unconsciousCooldown = Math.max(0, unconsciousCooldown);
    }

    public void reset(DamageSettings settings) {
        for (BodyPart part : BodyPart.values()) {
            float max = part.defaultMaxHealth() * settings.limbHealthMultiplier();
            limbs.put(part, new LimbState(max));
        }
        for (Organ organ : Organ.values()) {
            organs.put(organ, Organ.MAX_HEALTH);
        }
        leftEye = EyeCondition.HEALTHY;
        rightEye = EyeCondition.HEALTHY;
        pain = 0f;
        blood = MAX_BLOOD;
        shock = 0f;
        unconscious = false;
        unconsciousTicks = 0;
        criticalTicks = 0;
        unconsciousCooldown = 0;
        ticksSinceDamage = 1000;
        analgesiaTicks = 0;
        setAction(null, null, 0);
        touch();
    }

    public LimbState getLimb(BodyPart part) {
        return limbs.get(part);
    }

    public Map<BodyPart, LimbState> getLimbs() {
        return Collections.unmodifiableMap(limbs);
    }

    // --------------------------------------------------------------------- eyes

    public EyeCondition getEye(EyeSide side) {
        return side == EyeSide.LEFT ? leftEye : rightEye;
    }

    public void setEye(EyeSide side, EyeCondition condition) {
        if (condition == null) {
            return;
        }
        if (side == EyeSide.LEFT) {
            leftEye = condition;
        } else {
            rightEye = condition;
        }
    }

    public EyeCondition getLeftEye() {
        return leftEye;
    }

    public EyeCondition getRightEye() {
        return rightEye;
    }

    public boolean hasLostBothEyes() {
        return lost(leftEye) && lost(rightEye);
    }

    private static boolean lost(EyeCondition eye) {
        return eye == EyeCondition.BLIND || eye == EyeCondition.SCARRED;
    }

    public boolean isBlind() {
        return leftEye == EyeCondition.BLIND && rightEye == EyeCondition.BLIND;
    }

    public boolean isOneEyeBlind() {
        return (leftEye == EyeCondition.BLIND) != (rightEye == EyeCondition.BLIND);
    }

    /** 0..1 fraction of the view obscured by the given eye. */
    public float getEyeObscuration(EyeSide side) {
        return getEye(side).obscuration();
    }

    // ------------------------------------------------------------------- organs

    public float getOrganHealth(Organ organ) {
        return organs.get(organ);
    }

    public float getOrganFraction(Organ organ) {
        return clamp(organs.get(organ) / Organ.MAX_HEALTH, 0f, 1f);
    }

    public void setOrganHealth(Organ organ, float value) {
        organs.put(organ, clamp(value, 0f, Organ.MAX_HEALTH));
    }

    /** @return actual organ health removed. */
    public float damageOrgan(Organ organ, float amount) {
        if (!(amount > 0f)) {
            return 0f;
        }
        float before = organs.get(organ);
        float after = Math.max(0f, before - amount);
        organs.put(organ, after);
        return before - after;
    }

    /** @return actual organ health restored. */
    public float healOrgan(Organ organ, float amount) {
        if (!(amount > 0f)) {
            return 0f;
        }
        float before = organs.get(organ);
        float after = Math.min(Organ.MAX_HEALTH, before + amount);
        organs.put(organ, after);
        return after - before;
    }

    public boolean isOrganFailed(Organ organ) {
        return organs.get(organ) <= 0.0001f;
    }

    /** Organ is alive but in the critical zone (above 0 and at or below 30%). */
    public boolean isOrganCritical(Organ organ) {
        float h = organs.get(organ);
        return h > 0.0001f && h <= Organ.CRITICAL_THRESHOLD;
    }

    /** Organ is at or below the damaged threshold (includes critical and failed organs). */
    public boolean isOrganDamaged(Organ organ) {
        return organs.get(organ) <= Organ.DAMAGED_THRESHOLD;
    }

    public boolean hasFailedOrgan() {
        for (Organ organ : Organ.values()) {
            if (isOrganFailed(organ)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasCriticalOrgan() {
        for (Organ organ : Organ.values()) {
            if (isOrganFailed(organ) || isOrganCritical(organ)) {
                return true;
            }
        }
        return false;
    }

    public List<Organ> getFailedOrgans() {
        List<Organ> list = new ArrayList<>();
        for (Organ organ : Organ.values()) {
            if (isOrganFailed(organ)) {
                list.add(organ);
            }
        }
        return list;
    }

    /** Organs that are alive but in the critical zone (above 0 and at or below 30%). */
    public List<Organ> getCriticalOrgans() {
        List<Organ> list = new ArrayList<>();
        for (Organ organ : Organ.values()) {
            if (isOrganCritical(organ)) {
                list.add(organ);
            }
        }
        return list;
    }

    // -------------------------------------------------------------------- blood

    public float getBlood() {
        return blood;
    }

    /** Blood volume as a 0..1 fraction. */
    public float getBloodFraction() {
        return clamp(blood / MAX_BLOOD, 0f, 1f);
    }

    public void setBlood(float value) {
        blood = clamp(value, 0f, MAX_BLOOD);
    }

    public void addBlood(float delta) {
        setBlood(blood + delta);
    }

    public float removeBlood(float amount) {
        if (!(amount > 0f)) {
            return 0f;
        }
        float before = blood;
        setBlood(blood - amount);
        return before - blood;
    }

    // -------------------------------------------------------------------- shock

    public float getShock() {
        return shock;
    }

    public float getShockFraction() {
        return clamp(shock / MAX_SHOCK, 0f, 1f);
    }

    public void setShock(float value) {
        shock = clamp(value, 0f, MAX_SHOCK);
    }

    public void addShock(float delta) {
        setShock(shock + delta);
    }

    // --------------------------------------------------------------------- pain

    public float getPain() {
        return pain;
    }

    public void setPain(float value) {
        pain = clamp(value, 0f, MAX_PAIN);
    }

    public void addPain(float delta) {
        pain = clamp(pain + delta, 0f, MAX_PAIN);
    }

    /**
     * Chronic pain floor produced by current wounds, disabled limbs, damaged/failed organs,
     * eye damage and low blood volume. Combat shock adds its own contribution in
     * {@link WoundTicker#updatePain}.
     */
    public float getBaselinePain() {
        float baseline = 0f;
        for (BodyPart part : BodyPart.values()) {
            LimbState limb = limbs.get(part);
            baseline += limb.woundPain();
            if (limb.isDisabled()) {
                baseline += DISABLED_PAIN.getOrDefault(part, 6f);
            }
            if (limb.infected()) baseline += 16;
            if (limb.hasFragment()) baseline += 6;
            if (limb.hasTourniquet()) baseline += limb.tourniquetTicks() >= 900 ? 14 : 4;
        }
        baseline += leftEye.painContribution() + rightEye.painContribution();
        for (Organ organ : Organ.values()) {
            float h = organs.get(organ);
            if (h <= 0.0001f) {
                baseline += 10.0f;
            } else if (h <= Organ.CRITICAL_THRESHOLD) {
                baseline += 5.0f;
            } else if (h <= Organ.DAMAGED_THRESHOLD) {
                baseline += 2.0f;
            }
        }
        if (blood < 50.0f) {
            baseline += (50.0f - blood) * 0.30f;
        }
        return clamp(baseline, 0f, MAX_PAIN);
    }

    // ------------------------------------------------------------ consciousness

    /** True while unconscious for any reason: shock faint or critical condition. */
    public boolean isUnconscious() {
        return unconscious || criticalTicks > 0;
    }

    /** The plain "knocked out, waiting for a revive" flag. */
    public boolean hasUnconsciousFlag() {
        return unconscious;
    }

    public void setUnconscious(boolean value) {
        unconscious = value;
        if (!value) {
            unconsciousTicks = 0;
        }
    }

    /**
     * Remaining recovery time of an ordinary faint before the player wakes up on their own.
     * 0 means no automatic recovery is scheduled (critical state or a legacy indefinite faint).
     */
    public int getUnconsciousTicks() {
        return unconsciousTicks;
    }

    public void setUnconsciousTicks(int ticks) {
        unconsciousTicks = Math.max(0, ticks);
    }

    /** Critical condition with an active death countdown. Implies unconsciousness. */
    public boolean isCritical() {
        return criticalTicks > 0;
    }

    public int getCriticalTicks() {
        return criticalTicks;
    }

    public void setCriticalTicks(int ticks) {
        criticalTicks = Math.max(0, ticks);
    }

    /**
     * Physiological critical condition independent of the unconsciousness flag:
     * critically low blood, any failed organ, or maximum combat shock.
     */
    public boolean isPhysiologicallyCritical(DamageSettings settings) {
        return blood <= settings.criticalBloodThreshold()
                || hasFailedOrgan()
                || shock >= settings.criticalShockThreshold();
    }

    /**
     * Clears unconsciousness and the critical countdown (used when revived). The caller is
     * responsible for restoring vitals and setting the post-revive grace cooldown.
     */
    public void clearUnconsciousAndCritical() {
        unconscious = false;
        unconsciousTicks = 0;
        criticalTicks = 0;
    }

    public int getUnconsciousCooldown() {
        return unconsciousCooldown;
    }

    public void setUnconsciousCooldown(int ticks) {
        unconsciousCooldown = Math.max(0, ticks);
    }

    // ------------------------------------------------------------------- combat

    public int getTicksSinceDamage() {
        return ticksSinceDamage;
    }

    public void setTicksSinceDamage(int ticks) {
        ticksSinceDamage = Math.clamp(ticks, 0, 1_000_000);
    }

    public void markDamaged() {
        ticksSinceDamage = 0;
    }

    // --------------------------------------------------------------- limb queries

    public boolean isLimbDisabled(BodyPart part) {
        return limbs.get(part).isDisabled();
    }

    public boolean isRightArmDisabled() {
        return limbs.get(BodyPart.RIGHT_ARM).isDisabled();
    }

    public boolean isLeftArmDisabled() {
        return limbs.get(BodyPart.LEFT_ARM).isDisabled();
    }

    public boolean isAnyArmDisabled() {
        return isRightArmDisabled() || isLeftArmDisabled();
    }

    public boolean isBothArmsDisabled() {
        return isRightArmDisabled() && isLeftArmDisabled();
    }

    public boolean isAnyLegDisabled() {
        return limbs.get(BodyPart.LEFT_LEG).isDisabled() || limbs.get(BodyPart.RIGHT_LEG).isDisabled();
    }

    public int getDisabledLegCount() {
        int count = 0;
        if (limbs.get(BodyPart.LEFT_LEG).isDisabled()) {
            count++;
        }
        if (limbs.get(BodyPart.RIGHT_LEG).isDisabled()) {
            count++;
        }
        return count;
    }

    public boolean isBothLegsDisabled() {
        return getDisabledLegCount() == 2;
    }

    /** True if any leg still has an untreated fracture wound (slows movement and needs a splint). */
    public boolean hasLegFracture() {
        return hasFracture(BodyPart.LEFT_LEG) || hasFracture(BodyPart.RIGHT_LEG);
    }

    public boolean hasFracture(BodyPart part) {
        for (Wound wound : limbs.get(part).getWounds()) {
            if (wound.type() == WoundType.FRACTURE) {
                return true;
            }
        }
        return false;
    }

    public float getTotalHealthFraction() {
        float health = 0f;
        float max = 0f;
        for (LimbState limb : limbs.values()) {
            health += limb.getHealth();
            max += limb.getMaxHealth();
        }
        return max <= 0f ? 0f : clamp(health / max, 0f, 1f);
    }

    public int countBleedingWounds() {
        int count = 0;
        for (LimbState limb : limbs.values()) {
            count += limb.bleedingWoundCount();
        }
        return count;
    }

    public boolean isBleedingAny() {
        return countBleedingWounds() > 0;
    }

    // ------------------------------------------------------------------ revision

    public long getRevision() {
        return revision;
    }

    public void touch() {
        revision++;
    }

    public void setRevision(long revision) {
        this.revision = Math.max(0, revision);
    }

    private static float clamp(float value, float min, float max) {
        if (Float.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
