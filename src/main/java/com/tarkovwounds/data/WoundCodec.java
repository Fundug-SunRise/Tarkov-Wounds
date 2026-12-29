package com.tarkovwounds.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.tarkovwounds.core.BodyPart;
import com.tarkovwounds.core.Treatment;
import com.tarkovwounds.core.EyeCondition;
import com.tarkovwounds.core.EyeSide;
import com.tarkovwounds.core.LimbState;
import com.tarkovwounds.core.Organ;
import com.tarkovwounds.core.PlayerWounds;
import com.tarkovwounds.core.Wound;
import com.tarkovwounds.core.WoundType;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Persistence and network codecs for {@link PlayerWounds}. The same model is written to the
 * player attachment NBT and to the automatic NeoForge attachment sync packet.
 */
public final class WoundCodec {
    private WoundCodec() {
    }

    private static final Codec<BodyPart> BODY_PART = Codec.STRING.comapFlatMap(
            id -> BodyPart.fromId(id)
                    .<DataResult<BodyPart>>map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "Unknown body part: " + id)),
            BodyPart::id);

    private static final Codec<Organ> ORGAN = Codec.STRING.comapFlatMap(
            id -> Organ.fromId(id)
                    .<DataResult<Organ>>map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "Unknown organ: " + id)),
            Organ::id);

    private static final Codec<EyeCondition> EYE_CONDITION = Codec.STRING.comapFlatMap(
            id -> EyeCondition.fromId(id)
                    .<DataResult<EyeCondition>>map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "Unknown eye condition: " + id)),
            EyeCondition::id);

    private static final Codec<WoundType> WOUND_TYPE = Codec.STRING.comapFlatMap(
            id -> WoundType.fromId(id)
                    .<DataResult<WoundType>>map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "Unknown wound type: " + id)),
            WoundType::id);

    public static final Codec<Wound> WOUND = RecordCodecBuilder.create(instance -> instance.group(
            WOUND_TYPE.fieldOf("type").forGetter(Wound::type),
            Codec.intRange(1, WoundType.MAX_STAGE).fieldOf("stage").forGetter(Wound::stage),
            Codec.intRange(0, 2_000_000).optionalFieldOf("bleed_ticks", 0).forGetter(Wound::bleedTicks)
    ).apply(instance, Wound::new));

    public static final Codec<LimbState> LIMB = RecordCodecBuilder.create(instance -> instance.group(
            Codec.FLOAT.fieldOf("health").forGetter(LimbState::getHealth),
            Codec.FLOAT.fieldOf("max_health").forGetter(LimbState::getMaxHealth),
            WOUND.listOf().optionalFieldOf("wounds", List.of()).forGetter(LimbState::getWounds),
            Codec.floatRange(0.0f, 1.0f).optionalFieldOf("dressing", 0.0f).forGetter(LimbState::getDressing),
            Codec.intRange(0, LimbState.MAX_HIT_ESCALATION).optionalFieldOf("hits", 0).forGetter(LimbState::getHitCount),
            Codec.INT.optionalFieldOf("dirt", 0).forGetter(LimbState::contamination),
            Codec.BOOL.optionalFieldOf("fragment", false).forGetter(LimbState::hasFragment),
            Codec.INT.optionalFieldOf("tourniquet", 0).forGetter(LimbState::tourniquetTicks),
            Codec.INT.optionalFieldOf("recovery", 0).forGetter(LimbState::recoveryTicks)
    ).apply(instance, WoundCodec::makeLimb));

    public static final Codec<PlayerWounds> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.unboundedMap(BODY_PART, LIMB).optionalFieldOf("limbs", Map.of()).forGetter(WoundCodec::limbMap),
            Codec.unboundedMap(ORGAN, Codec.FLOAT).optionalFieldOf("organs", Map.of()).forGetter(WoundCodec::organMap),
            EYE_CONDITION.optionalFieldOf("left_eye", EyeCondition.HEALTHY).forGetter(PlayerWounds::getLeftEye),
            EYE_CONDITION.optionalFieldOf("right_eye", EyeCondition.HEALTHY).forGetter(PlayerWounds::getRightEye),
            Codec.FLOAT.optionalFieldOf("pain", 0.0f).forGetter(PlayerWounds::getPain),
            Codec.FLOAT.optionalFieldOf("blood", PlayerWounds.MAX_BLOOD).forGetter(PlayerWounds::getBlood),
            Codec.FLOAT.optionalFieldOf("shock", 0.0f).forGetter(PlayerWounds::getShock),
            Codec.BOOL.optionalFieldOf("unconscious", false).forGetter(PlayerWounds::hasUnconsciousFlag),
            Codec.intRange(0, 100_000).optionalFieldOf("unconscious_ticks", 0).forGetter(PlayerWounds::getUnconsciousTicks),
            Codec.intRange(0, 100_000).optionalFieldOf("critical_ticks", 0).forGetter(PlayerWounds::getCriticalTicks),
            Codec.intRange(0, 100_000).optionalFieldOf("unconscious_cooldown", 0).forGetter(PlayerWounds::getUnconsciousCooldown),
            Codec.intRange(0, 1_000_000).optionalFieldOf("ticks_since_damage", 1000).forGetter(PlayerWounds::getTicksSinceDamage),
            Codec.intRange(0, 200_000).optionalFieldOf("treatment_ticks", 0).forGetter(state -> 0),
            Codec.intRange(0, 200_000).optionalFieldOf("surgery_ticks", 0).forGetter(state -> 0),
            Codec.INT.optionalFieldOf("analgesia", 0).forGetter(PlayerWounds::analgesiaTicks)
    ).apply(instance, WoundCodec::makeState));

    /**
     * Binary codec used by NeoForge's automatic attachment sync. Full snapshots are small
     * (well under 200 bytes) and are only sent to the owning player.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, PlayerWounds> STREAM_CODEC = StreamCodec.of(
            WoundCodec::encode, WoundCodec::decode);

    private static Map<BodyPart, LimbState> limbMap(PlayerWounds state) {
        EnumMap<BodyPart, LimbState> map = new EnumMap<>(BodyPart.class);
        map.putAll(state.getLimbs());
        return map;
    }

    private static Map<Organ, Float> organMap(PlayerWounds state) {
        EnumMap<Organ, Float> map = new EnumMap<>(Organ.class);
        for (Organ organ : Organ.values()) {
            map.put(organ, state.getOrganHealth(organ));
        }
        return map;
    }

    private static LimbState makeLimb(float health, float maxHealth, List<Wound> wounds, float dressing, int hits,
                                    int dirt, boolean fragment, int tourniquet, int recovery) {
        LimbState limb = new LimbState(maxHealth);
        limb.setHealth(health);
        for (Wound wound : wounds) {
            limb.addWound(wound);
        }
        limb.setDressing(dressing);
        limb.setHitCount(hits);
        limb.setContamination(dirt);
        limb.setFragment(fragment);
        limb.setTourniquetTicks(tourniquet);
        limb.setRecoveryTicks(recovery);
        return limb;
    }

    private static PlayerWounds makeState(Map<BodyPart, LimbState> limbs, Map<Organ, Float> organs,
                                          EyeCondition leftEye, EyeCondition rightEye,
                                          float pain, float blood, float shock, boolean unconscious,
                                          int unconsciousTicks, int criticalTicks, int unconsciousCooldown,
                                          int ticksSinceDamage, int treatmentTicks, int surgeryTicks, int analgesia) {
        PlayerWounds state = new PlayerWounds();
        for (BodyPart part : BodyPart.values()) {
            LimbState source = limbs.get(part);
            if (source == null) {
                continue;
            }
            LimbState target = state.getLimb(part);
            target.rescaleMaxHealth(source.getMaxHealth());
            target.clearWounds();
            target.setHealth(source.getHealth());
            for (Wound wound : source.getWounds()) {
                target.addWound(wound);
            }
            target.setDressing(source.getDressing());
            target.setHitCount(source.getHitCount());
            target.copyCare(source);
            // Migrate an unfinished 0.2 global treatment once, only to previously injured zones.
            if (target.getHealthFraction() < 1 || target.hasSoftWound()) {
                if (surgeryTicks > 0 && target.isDisabled()) target.setHealth(1);
                int legacy = Math.max(treatmentTicks, surgeryTicks);
                target.setRecoveryTicks(Math.max(target.recoveryTicks(), legacy));
            }
        }
        for (Organ organ : Organ.values()) {
            Float value = organs.get(organ);
            state.setOrganHealth(organ, value == null ? Organ.MAX_HEALTH : value);
        }
        state.setEye(EyeSide.LEFT, leftEye);
        state.setEye(EyeSide.RIGHT, rightEye);
        state.setPain(pain);
        state.setBlood(blood);
        state.setShock(shock);
        state.setUnconscious(unconscious);
        state.setUnconsciousTicks(unconsciousTicks);
        state.setCriticalTicks(criticalTicks);
        state.setUnconsciousCooldown(unconsciousCooldown);
        state.setTicksSinceDamage(ticksSinceDamage);
        state.setAnalgesiaTicks(analgesia);
        return state;
    }

    public static void encode(RegistryFriendlyByteBuf buf, PlayerWounds state) {
        buf.writeFloat(state.getPain());
        buf.writeFloat(state.getBlood());
        buf.writeFloat(state.getShock());
        buf.writeEnum(state.getLeftEye());
        buf.writeEnum(state.getRightEye());
        buf.writeBoolean(state.hasUnconsciousFlag());
        buf.writeVarInt(state.getUnconsciousTicks());
        buf.writeVarInt(state.getCriticalTicks());
        buf.writeVarInt(state.getUnconsciousCooldown());
        buf.writeVarInt(state.getTicksSinceDamage());
        buf.writeVarInt(state.analgesiaTicks());
        buf.writeBoolean(state.action() != null);
        if (state.action() != null) {
            buf.writeEnum(state.action());
            buf.writeEnum(state.actionPart());
            buf.writeVarInt(state.actionTicks());
        }
        buf.writeLong(state.getRevision());

        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            buf.writeFloat(limb.getHealth());
            buf.writeFloat(limb.getMaxHealth());
            buf.writeFloat(limb.getDressing());
            buf.writeVarInt(limb.getHitCount());
            buf.writeVarInt(limb.contamination());
            buf.writeBoolean(limb.hasFragment());
            buf.writeVarInt(limb.tourniquetTicks());
            buf.writeVarInt(limb.recoveryTicks());
            List<Wound> wounds = limb.getWounds();
            buf.writeVarInt(wounds.size());
            for (Wound wound : wounds) {
                buf.writeEnum(wound.type());
                buf.writeByte(wound.stage());
                buf.writeVarInt(wound.bleedTicks());
            }
        }
        for (Organ organ : Organ.values()) {
            buf.writeFloat(state.getOrganHealth(organ));
        }
    }

    public static PlayerWounds decode(RegistryFriendlyByteBuf buf) {
        PlayerWounds state = new PlayerWounds();
        state.setPain(buf.readFloat());
        state.setBlood(buf.readFloat());
        state.setShock(buf.readFloat());
        state.setEye(EyeSide.LEFT, readEnum(buf, EyeCondition.values()));
        state.setEye(EyeSide.RIGHT, readEnum(buf, EyeCondition.values()));
        state.setUnconscious(buf.readBoolean());
        state.setUnconsciousTicks(buf.readVarInt());
        state.setCriticalTicks(buf.readVarInt());
        state.setUnconsciousCooldown(buf.readVarInt());
        state.setTicksSinceDamage(buf.readVarInt());
        state.setAnalgesiaTicks(buf.readVarInt());
        if (buf.readBoolean()) {
            state.setAction(readEnum(buf, Treatment.values()), readEnum(buf, BodyPart.values()), buf.readVarInt());
        }
        state.setRevision(buf.readLong());

        for (BodyPart part : BodyPart.values()) {
            LimbState limb = state.getLimb(part);
            float health = buf.readFloat();
            float maxHealth = buf.readFloat();
            float dressing = buf.readFloat();
            int hitCount = buf.readVarInt();
            limb.rescaleMaxHealth(clamp(maxHealth, 1.0f, 200.0f));
            limb.clearWounds();
            limb.setContamination(buf.readVarInt());
            limb.setFragment(buf.readBoolean());
            limb.setTourniquetTicks(buf.readVarInt());
            limb.setRecoveryTicks(buf.readVarInt());
            int count = Math.max(0, Math.min(32, buf.readVarInt()));
            for (int i = 0; i < count; i++) {
                WoundType type = readEnum(buf, WoundType.values());
                int stage = Byte.toUnsignedInt(buf.readByte());
                int bleedTicks = Math.max(0, buf.readVarInt());
                limb.addWound(new Wound(type, stage, bleedTicks));
            }
            limb.setHealth(clamp(health, 0.0f, limb.getMaxHealth()));
            limb.setDressing(dressing);
            limb.setHitCount(hitCount);
        }
        for (Organ organ : Organ.values()) {
            state.setOrganHealth(organ, clamp(buf.readFloat(), 0.0f, Organ.MAX_HEALTH));
        }
        return state;
    }

    private static <E extends Enum<E>> E readEnum(RegistryFriendlyByteBuf buf, E[] values) {
        int ordinal = buf.readVarInt();
        if (ordinal < 0 || ordinal >= values.length) {
            return values[0];
        }
        return values[ordinal];
    }

    private static float clamp(float value, float min, float max) {
        if (Float.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
