package com.tarkovwounds.core;

import java.util.Locale;

/** Shared by the inspection screen, the server and the item registry. Durations in game ticks. */
public enum Treatment {
    TOURNIQUET(20), BANDAGE(48), SPLINT(40), STERILE_DRESSING(64), SURGICAL_KIT(100),
    BLOOD_BAG(100), SALINE(80), PAINKILLER(30), ADRENALINE(20);

    private final int duration;
    Treatment(int duration) { this.duration = duration; }
    public String id() { return name().toLowerCase(Locale.ROOT); }
    public String tooltipKey() { return "item.tarkovwounds." + id() + ".tooltip"; }
    public int useDurationTicks() { return duration; }

    public boolean needed(PlayerWounds state, BodyPart part) {
        if (part == null) return false;
        LimbState limb = state.getLimb(part);
        return switch (this) {
            case TOURNIQUET -> (part.isLeg() || part.isArm()) && WoundTicker.isHeavyBleeding(limb)
                    && !limb.hasTourniquet();
            case BANDAGE -> limb.hasTourniquet() || WoundTicker.needsRedressing(limb)
                    || (limb.isBleeding() && !WoundTicker.isHeavyBleeding(limb))
                    || (!limb.isBleeding() && !limb.hasDressing() && limb.hasOpenWound());
            case SPLINT -> state.hasFracture(part);
            case STERILE_DRESSING -> limb.isBleeding() || limb.hasTourniquet() || limb.infected() || (limb.contamination() > 0 && !limb.hasDressing())
                    || (!limb.isDisabled() && limb.recoveryTicks() == 0
                        && (limb.getHealthFraction() < 0.9999f || limb.hasSoftWound()))
                    || (limb.recoveryTicks() == 0 && (part == BodyPart.THORAX && needsCare(state, Organ.LUNGS)
                        || part == BodyPart.STOMACH && needsCare(state, Organ.LIVER)));
            case SURGICAL_KIT -> limb.isDisabled() || limb.hasFragment()
                    || (part == BodyPart.HEAD && (state.isOneEyeBlind() || state.isBlind()
                        || state.getLeftEye()==EyeCondition.IRRITATED || state.getRightEye()==EyeCondition.IRRITATED))
                    || needsSurgery(state, part);
            case SALINE, BLOOD_BAG -> state.getBlood() < 95f;
            case PAINKILLER -> state.analgesiaTicks() <= 0 && (state.getPain() >= 10 || state.getBaselinePain() >= 10);
            case ADRENALINE -> !state.isUnconscious() || part == BodyPart.THORAX;
        };
    }

    private static boolean needsCare(PlayerWounds state, Organ organ) {
        return !state.isOrganFailed(organ) && state.getOrganHealth(organ) < Organ.MAX_HEALTH - 0.01f;
    }

    private static boolean needsSurgery(PlayerWounds state, BodyPart part) {
        for (Organ organ : Organ.values()) {
            if (part == organ.part() && (state.isOrganFailed(organ) || state.isOrganCritical(organ)
                    || ((organ == Organ.HEART || organ == Organ.BRAIN) && needsCare(state, organ)))) return true;
        }
        return false;
    }

    /** Only the selected zone is changed. Chest adrenaline stabilizes a downed teammate. */
    public boolean apply(PlayerWounds state, BodyPart part) {
        if (!needed(state, part)) return false;
        LimbState limb = state.getLimb(part);
        switch (this) {
            case TOURNIQUET -> {
                limb.stopBleeding();
                limb.setTourniquetTicks(1);
                limb.setDressing(0);
                state.addPain(3);
                state.addShock(-8);
            }
            case BANDAGE -> {
                dress(limb);
                state.addPain(-5);
                state.addShock(-3);
            }
            case SPLINT -> {
                limb.removeWound(WoundType.FRACTURE);
                if (!limb.isDisabled()) limb.heal(4);
                state.addPain(-10);
                state.addShock(-6);
            }
            case STERILE_DRESSING, SURGICAL_KIT -> {
                boolean surgery = this == SURGICAL_KIT;
                dress(limb);
                limb.setContamination(0);
                if (surgery) {
                    limb.setFragment(false);
                    if (limb.isDisabled()) limb.setHealth(limb.getMaxHealth() * 0.18f);
                    limb.setHitCount(0);
                    for (Organ organ : Organ.values()) {
                        if (organ.part() == part) state.healOrgan(organ, 55);
                    }
                }
                if (surgery && part == BodyPart.HEAD) {
                    for (EyeSide side : EyeSide.values()) {
                        EyeCondition condition = state.getEye(side);
                        if (condition == EyeCondition.BLIND) state.setEye(side, EyeCondition.SCARRED);
                        if (condition == EyeCondition.IRRITATED) state.setEye(side, EyeCondition.HEALTHY);
                    }
                }
                limb.setRecoveryTicks(Math.max(limb.recoveryTicks(), surgery ? 900 : 600));
                state.addPain(surgery ? -22 : -14);
                state.addShock(-15);
            }
            case SALINE -> { state.addBlood(20); state.addShock(-15); }
            case BLOOD_BAG -> { state.addBlood(45); state.addShock(-25); }
            case PAINKILLER -> { state.setAnalgesiaTicks(1200); state.addPain(-42); }
            case ADRENALINE -> {
                state.addPain(-16);
                state.addShock(-40);
                if (state.isUnconscious() && part == BodyPart.THORAX) stabilize(state);
            }
        }
        state.touch();
        return true;
    }

    private static void dress(LimbState limb) {
        limb.stopBleeding();
        limb.setTourniquetTicks(0);
        if (limb.hasOpenWound()) limb.setDressing(1);
    }

    public static void stabilize(PlayerWounds state) {
        state.setBlood(Math.max(state.getBlood(), 35));
        state.setShock(Math.min(state.getShock(), 30));
        for (Organ organ : Organ.values()) {
            if (state.isOrganFailed(organ)) state.setOrganHealth(organ, 10);
        }
        state.clearUnconsciousAndCritical();
        state.setUnconsciousCooldown(160);
        state.touch();
    }
}
