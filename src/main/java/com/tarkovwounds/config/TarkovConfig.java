package com.tarkovwounds.config;

import com.tarkovwounds.core.DamageSettings;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * COMMON config holds server-authoritative physiology balance plus shared switches; CLIENT
 * config holds purely visual HUD preferences. Server balance is read through {@link #settings()}.
 */
public final class TarkovConfig {
    public static final ModConfigSpec COMMON_SPEC;
    public static final ModConfigSpec CLIENT_SPEC;
    public static final ModConfigSpec.BooleanValue INFECTION;
    public static final ModConfigSpec.DoubleValue CAMERA_MOTION;

    // --- common: general & limbs ---
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.DoubleValue LIMB_HEALTH_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue LIMB_DAMAGE_MULTIPLIER;

    // --- common: pain & shock ---
    public static final ModConfigSpec.DoubleValue PAIN_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue PAIN_DECAY_PER_TICK;
    public static final ModConfigSpec.DoubleValue FAINT_THRESHOLD;
    public static final ModConfigSpec.DoubleValue FAINT_CHANCE_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue SHOCK_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue SHOCK_DECAY_PER_TICK;
    public static final ModConfigSpec.DoubleValue CRITICAL_SHOCK_THRESHOLD;
    public static final ModConfigSpec.BooleanValue UNCONSCIOUSNESS_ENABLED;

    // --- common: eyes ---
    public static final ModConfigSpec.BooleanValue EYE_DAMAGE_ENABLED;
    public static final ModConfigSpec.DoubleValue EYE_DAMAGE_MULTIPLIER;

    // --- common: blood ---
    public static final ModConfigSpec.BooleanValue BLEEDING_ENABLED;
    public static final ModConfigSpec.DoubleValue BLOOD_LOSS_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue NATURAL_BLOOD_REGEN_ENABLED;
    public static final ModConfigSpec.DoubleValue NATURAL_BLOOD_REGEN_PER_TICK;
    public static final ModConfigSpec.DoubleValue CRITICAL_BLOOD_THRESHOLD;
    public static final ModConfigSpec.IntValue CRITICAL_BLEEDOUT_TICKS;

    // --- common: organs ---
    public static final ModConfigSpec.BooleanValue ORGAN_DAMAGE_ENABLED;
    public static final ModConfigSpec.DoubleValue ORGAN_DAMAGE_MULTIPLIER;

    // --- common: limb regeneration & integration ---
    public static final ModConfigSpec.BooleanValue NATURAL_REGEN_ENABLED;
    public static final ModConfigSpec.DoubleValue NATURAL_REGEN_PER_TICK;
    public static final ModConfigSpec.IntValue REGEN_DELAY_TICKS;
    public static final ModConfigSpec.BooleanValue VANILLA_INTEGRATION_ENABLED;
    public static final ModConfigSpec.BooleanValue TACZ_INTEGRATION_ENABLED;
    public static final ModConfigSpec.DoubleValue TACZ_DAMAGE_MULTIPLIER;

    // --- common: finishing off downed players ---
    public static final ModConfigSpec.BooleanValue FINISHER_ENABLED;
    public static final ModConfigSpec.DoubleValue FINISHER_DAMAGE_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue FINISHER_BLOOD_LOSS_PER_DAMAGE;
    public static final ModConfigSpec.IntValue FINISHER_CRITICAL_TICKS;
    public static final ModConfigSpec.IntValue FINISHER_CRITICAL_CUT_TICKS;
    public static final ModConfigSpec.IntValue GIVE_UP_HOLD_TICKS;

    // --- common: critical countdown severity (applies to direct hits, TACZ and vanilla) ---
    public static final ModConfigSpec.IntValue CRITICAL_ORGAN_FAILURE_TICKS;
    public static final ModConfigSpec.IntValue CRITICAL_HIGH_CALIBER_TICKS;
    public static final ModConfigSpec.DoubleValue CRITICAL_HIGH_CALIBER_DAMAGE;

    // --- common: body armor tiers (iron / diamond / netherite) ---
    public static final ModConfigSpec.BooleanValue ARMOR_ENABLED;
    public static final ModConfigSpec.DoubleValue ARMOR_IRON_REDUCTION;
    public static final ModConfigSpec.DoubleValue ARMOR_DIAMOND_REDUCTION;
    public static final ModConfigSpec.DoubleValue ARMOR_NETHERITE_REDUCTION;

    // --- common: pain groans (v0.1.3) ---
    public static final ModConfigSpec.BooleanValue PAIN_GROANS;

    // --- client: HUD & overlays ---
    public static final ModConfigSpec.BooleanValue HUD_ENABLED;
    public static final ModConfigSpec.DoubleValue MENU_SCALE;
    public static final ModConfigSpec.DoubleValue HUD_SCALE;
    public static final ModConfigSpec.IntValue HUD_X_OFFSET;
    public static final ModConfigSpec.IntValue HUD_Y_OFFSET;
    public static final ModConfigSpec.DoubleValue PAIN_OVERLAY_STRENGTH;
    public static final ModConfigSpec.BooleanValue HEARTBEAT_SOUNDS;

    public static final ModConfigSpec.DoubleValue TW_STATIONARYSPEED;
    public static final ModConfigSpec.DoubleValue TW_WALKINGSPEED;
    public static final ModConfigSpec.DoubleValue TW_SPRINTSPEED;
    public static final ModConfigSpec.DoubleValue TW_STEPHEIGHT;
    public static final ModConfigSpec.DoubleValue TW_MINIMUMFALLDAMAGE;
    public static final ModConfigSpec.DoubleValue TW_MINIMUMCOLLISIONDAMAGE;
    public static final ModConfigSpec.DoubleValue TW_CLASSI;
    public static final ModConfigSpec.DoubleValue TW_CLASSII;
    public static final ModConfigSpec.DoubleValue TW_CLASSIII;
    public static final ModConfigSpec.DoubleValue TW_CLASSIV;
    public static final ModConfigSpec.DoubleValue TW_CLASSV;
    public static final ModConfigSpec.DoubleValue TW_CLASSVI;
    public static final ModConfigSpec.DoubleValue TW_PISTOL;
    public static final ModConfigSpec.DoubleValue TW_BUCKSHOT;
    public static final ModConfigSpec.DoubleValue TW_RIFLE;
    public static final ModConfigSpec.DoubleValue TW_PIERCING;
    public static final ModConfigSpec.DoubleValue TW_ARROW;
    public static final ModConfigSpec.DoubleValue TW_BLUNTFRACTION;
    public static final ModConfigSpec.DoubleValue TW_WORNPROTECTION;
    public static final ModConfigSpec.DoubleValue TW_PENETRATIONLOSS;
    public static final ModConfigSpec.DoubleValue TW_DEFAULTCLASS;
    public static final ModConfigSpec.ConfigValue<String> ARMOR_TABLE, AMMO_TABLE;
    public static final ModConfigSpec.DoubleValue TW_START;
    public static final ModConfigSpec.DoubleValue TW_MODERATE;
    public static final ModConfigSpec.DoubleValue TW_SEVERE;
    public static final ModConfigSpec.DoubleValue TW_CRITICAL;
    public static final ModConfigSpec.DoubleValue TW_INTENSITY;
    public static final ModConfigSpec.DoubleValue TW_BLURDISTANCE;
    public static final ModConfigSpec.DoubleValue TW_BLURRADIUS;

    static {
        ModConfigSpec.Builder common = new ModConfigSpec.Builder();

        common.push("general");
        ENABLED = common
                .comment("Master switch for the whole injury system. When false, wounds and physiology pause and vanilla health is used.")
                .define("enabled", true);
        common.pop();

        common.push("limbs");
        LIMB_HEALTH_MULTIPLIER = common
                .comment("Scales maximum health of every body part (1.0 = head 12, thorax 32, stomach 24, arms 18, legs 22).")
                .defineInRange("healthMultiplier", 1.0, 0.25, 5.0);
        LIMB_DAMAGE_MULTIPLIER = common
                .comment("Scales incoming damage before it is applied to the hit limb and its organs.")
                .defineInRange("damageMultiplier", 1.0, 0.0, 5.0);
        common.pop();

        common.push("pain");
        PAIN_MULTIPLIER = common
                .comment("Scales pain gained from wounds. High pain turns the screen red and disorients the player.")
                .defineInRange("painMultiplier", 1.0, 0.0, 5.0);
        PAIN_DECAY_PER_TICK = common
                .comment("How much pain decays per tick toward its chronic floor (0.07 = 1.4 pain per second).")
                .defineInRange("painDecayPerTick", 0.07, 0.001, 2.0);
        FAINT_THRESHOLD = common
                .comment("Pain must exceed this value for a hit to knock the player unconscious.")
                .defineInRange("faintThreshold", 55.0, 10.0, 110.0);
        FAINT_CHANCE_MULTIPLIER = common
                .comment("Multiplier for the unconsciousness roll. 0 disables random fainting.")
                .defineInRange("faintChanceMultiplier", 1.0, 0.0, 5.0);
        common.pop();

        common.push("shock");
        SHOCK_MULTIPLIER = common
                .comment("Scales combat shock gained from hits. Shock also rises from blood loss and organ damage.")
                .defineInRange("shockMultiplier", 1.0, 0.0, 5.0);
        SHOCK_DECAY_PER_TICK = common
                .comment("How fast combat shock decays per tick toward its physiological floor when out of danger.")
                .defineInRange("shockDecayPerTick", 0.08, 0.001, 2.0);
        CRITICAL_SHOCK_THRESHOLD = common
                .comment("Shock at or above this value triggers the critical condition (death countdown unless revived).")
                .defineInRange("criticalThreshold", 100.0, 20.0, 100.0);
        common.pop();

        common.push("unconsciousness");
        UNCONSCIOUSNESS_ENABLED = common
                .comment("Allow hits, pain and shock to knock the player out. Ordinary blackouts are timed. Critical condition requires help before the death countdown expires.")
                .define("enabled", true);
        common.pop();

        common.push("eyes");
        EYE_DAMAGE_ENABLED = common
                .comment("Direct eye hits can wound or destroy an eye. Losing both eyes is lethal, even after surgery.")
                .define("damageEnabled", true);
        EYE_DAMAGE_MULTIPLIER = common
                .comment("Scales severity on direct eye hits. Zero disables eye injuries.")
                .defineInRange("damageMultiplier", 1.0, 0.0, 5.0);
        common.pop();

        common.push("blood");
        BLEEDING_ENABLED = common
                .comment("Bleeding wounds and damaged organs drain blood volume. At 0% blood the player dies from blood loss.")
                .define("enabled", true);
        BLOOD_LOSS_MULTIPLIER = common
                .comment("Scales external blood loss from bleeding wounds. 1.0 = 0.30%/s for a stage-1 gunshot, 0.84%/s at stage 3.")
                .defineInRange("lossMultiplier", 1.0, 0.0, 5.0);
        NATURAL_BLOOD_REGEN_ENABLED = common
                .comment("Blood slowly regenerates naturally out of combat, but only up to 75%. Saline and blood bags restore more.")
                .define("naturalRegenEnabled", true);
        NATURAL_BLOOD_REGEN_PER_TICK = common
                .comment("Percent of total blood volume restored per tick by natural regeneration (0.01 = 0.2% per second).")
                .defineInRange("naturalRegenPerTick", 0.01, 0.0, 1.0);
        CRITICAL_BLOOD_THRESHOLD = common
                .comment("At or below this blood percentage the critical condition starts (unconscious + death countdown unless revived).")
                .defineInRange("criticalThreshold", 18.0, 1.0, 50.0);
        CRITICAL_BLEEDOUT_TICKS = common
                .comment("Ticks the critical-condition countdown lasts before death if the player is not revived with adrenaline (600 = 30 seconds).")
                .defineInRange("criticalBleedoutTicks", 600, 40, 12000);
        common.pop();

        common.push("organs");
        ORGAN_DAMAGE_ENABLED = common
                .comment("Hits to the head, thorax and stomach damage the brain, heart, lungs and liver. Failed organs trigger the critical condition.")
                .define("damageEnabled", true);
        ORGAN_DAMAGE_MULTIPLIER = common
                .comment("Scales organ damage. 1.0 is balanced around multiple direct vital-zone hits.")
                .defineInRange("damageMultiplier", 1.0, 0.0, 5.0);
        common.pop();

        common.push("regeneration");
        NATURAL_REGEN_ENABLED = common
                .comment("Non-disabled limbs slowly regenerate out of combat. Disabled limbs never regenerate on their own: use a surgical kit or /tarkovwounds heal.")
                .define("enabled", true);
        NATURAL_REGEN_PER_TICK = common
                .comment("Health restored per tick to each injured non-disabled limb after the out-of-combat delay.")
                .defineInRange("healthPerTick", 0.012, 0.0, 1.0);
        REGEN_DELAY_TICKS = common
                .comment("Ticks without taking damage before natural regeneration starts (100 = 5 seconds).")
                .defineInRange("delayTicks", 100, 0, 12000);
        common.pop();

        common.push("finishers");
        FINISHER_ENABLED = common
                .comment("Hits against an unconscious (downed) player become finisher hits: wound/organ damage is multiplied, blood is lost immediately and the critical countdown is shortened.")
                .define("enabled", true);
        FINISHER_DAMAGE_MULTIPLIER = common
                .comment("Limb, organ, pain and shock damage multiplier for hits on an unconscious player.")
                .defineInRange("damageMultiplier", 2.0, 1.0, 5.0);
        FINISHER_BLOOD_LOSS_PER_DAMAGE = common
                .comment("Immediate blood loss in percent per point of base hit damage against an unconscious player (2.0 = a 10-damage bullet removes 20% blood).")
                .defineInRange("bloodLossPerDamage", 2.0, 0.0, 10.0);
        FINISHER_CRITICAL_TICKS = common
                .comment("Critical-condition death countdown in ticks applied when a finisher hit first triggers the critical state (120 = 6 seconds instead of the normal 30).")
                .defineInRange("criticalTicks", 120, 20, 600);
        FINISHER_CRITICAL_CUT_TICKS = common
                .comment("Ticks removed from an already running critical countdown by every further finisher hit (80 = 4 seconds per hit).")
                .defineInRange("criticalCutTicks", 80, 0, 600);
        GIVE_UP_HOLD_TICKS = common
                .comment("How many ticks a downed player must hold the jump key (Space) to give up and die (40 = 2 seconds). The client reads this value for the hold progress UI.")
                .defineInRange("giveUpHoldTicks", 40, 10, 200);
        common.pop();

        common.push("critical");
        CRITICAL_ORGAN_FAILURE_TICKS = common
                .comment("Critical death countdown in ticks when a direct hit newly fails an organ (brain, heart, lungs or liver). 300 = 15 seconds instead of the normal 30; further hits while downed shorten it as finisher hits.")
                .defineInRange("organFailureTicks", 300, 20, 600);
        CRITICAL_HIGH_CALIBER_TICKS = common
                .comment("Critical death countdown in ticks when the hit that triggers the critical state deals at least highCaliberDamage in one hit (e.g. .338/.50 BMG, heavy sniper body shots or sniper headshots). 120 = 6 seconds.")
                .defineInRange("highCaliberTicks", 120, 20, 600);
        CRITICAL_HIGH_CALIBER_DAMAGE = common
                .comment("Single-hit damage (after the TACZ damage multiplier and body armor, before limb multipliers) at or above which a newly triggered critical state uses highCaliberTicks. Tuned against TACZ: .338/.50 BMG body shots, 12.7mm revolvers and sniper headshots (.30-06, .338) cross it; normal rifle body hits do not.")
                .defineInRange("highCaliberDamage", 30.0, 10.0, 200.0);
        common.pop();

        common.push("armor");
        ARMOR_ENABLED = common
                .comment("Iron, diamond and netherite armor pieces covering the hit zone absorb part of the wound damage. Helmet covers the head, chestplate the thorax/stomach/arms, leggings the legs. Other armor gives no protection.")
                .define("enabled", true);
        ARMOR_IRON_REDUCTION = common
                .comment("Damage reduction (0..0.9) for iron armor pieces (tier 1). 0.30 = 30% of the hit is absorbed before wounds, organs, pain and shock are calculated.")
                .defineInRange("ironReduction", 0.30, 0.0, 0.9);
        ARMOR_DIAMOND_REDUCTION = common
                .comment("Damage reduction (0..0.9) for diamond armor pieces (tier 2). 0.45 = 45% absorbed. A .308 headshot in a diamond helmet is grave but survivable.")
                .defineInRange("diamondReduction", 0.45, 0.0, 0.9);
        ARMOR_NETHERITE_REDUCTION = common
                .comment("Damage reduction (0..0.9) for netherite armor pieces (tier 3). 0.60 = 60% absorbed. A .308 headshot in a netherite helmet is survivable.")
                .defineInRange("netheriteReduction", 0.60, 0.0, 0.9);
        common.pop();

        common.push("sounds");
        PAIN_GROANS = common
                .comment("Pain groans (v0.1.3): quiet periodic groans while in pain, a sharp groan on heavy hits and weak moans while unconscious. Played as 3D sounds so nearby players hear them too.")
                .define("painGroans", true);
        common.pop();

        common.push("integration");
        VANILLA_INTEGRATION_ENABLED = common
                .comment("Replace vanilla health loss with the blood/organ system for melee, projectiles, explosions, fire, falls and other damage.")
                .define("vanillaEnabled", true);
        TACZ_INTEGRATION_ENABLED = common
                .comment("Process TACZ bullet hits using real hit location, bullet damage, headshot data and ammo/gun type. TACZ stays optional.")
                .define("taczEnabled", true);
        TACZ_DAMAGE_MULTIPLIER = common
                .comment("Extra multiplier applied only to bullet damage passed from TACZ into the wound engine.")
                .defineInRange("taczDamageMultiplier", 1.0, 0.0, 5.0);
        common.pop();

        INFECTION = common.comment("Untreated wounds can become infected.").define("woundInfection", true);
        common.push("fieldCare");
        TW_STATIONARYSPEED = common.defineInRange("stationarySpeed", 1.0, 0.05, 3.0);
        TW_WALKINGSPEED = common.defineInRange("walkingSpeed", 0.7, 0.05, 3.0);
        TW_SPRINTSPEED = common.defineInRange("sprintSpeed", 0.4, 0.05, 3.0);
        TW_STEPHEIGHT = common.defineInRange("stepHeight", 1.0, 0.6, 1.25);
        TW_MINIMUMFALLDAMAGE = common.defineInRange("minimumFallDamage", 1.5, 0.0, 6.0);
        TW_MINIMUMCOLLISIONDAMAGE = common.defineInRange("minimumCollisionDamage", 2.0, 0.0, 8.0);
        common.pop();
        common.push("ballistics");
        TW_CLASSI = common.defineInRange("classI", 1.0, 0.1, 20.0);
        TW_CLASSII = common.defineInRange("classII", 2.0, 0.1, 20.0);
        TW_CLASSIII = common.defineInRange("classIII", 3.0, 0.1, 20.0);
        TW_CLASSIV = common.defineInRange("classIV", 4.0, 0.1, 20.0);
        TW_CLASSV = common.defineInRange("classV", 5.0, 0.1, 20.0);
        TW_CLASSVI = common.defineInRange("classVI", 6.0, 0.1, 20.0);
        TW_PISTOL = common.defineInRange("pistol", 1.6, 0.0, 20.0);
        TW_BUCKSHOT = common.defineInRange("buckshot", 0.85, 0.0, 20.0);
        TW_RIFLE = common.defineInRange("rifle", 3.8, 0.0, 20.0);
        TW_PIERCING = common.defineInRange("piercing", 5.6, 0.0, 20.0);
        TW_ARROW = common.defineInRange("arrow", 1.2, 0.0, 20.0);
        TW_BLUNTFRACTION = common.defineInRange("bluntFraction", 0.08, 0.0, 1.0);
        TW_WORNPROTECTION = common.defineInRange("wornProtection", 0.25, 0.0, 1.0);
        TW_PENETRATIONLOSS = common.defineInRange("penetrationLoss", 0.35, 0.0, 1.0);
        TW_DEFAULTCLASS = common.defineInRange("defaultClass", 3.0, 1.0, 6.0);
        ARMOR_TABLE = common.comment("Entries item_id=class/coverage, separated by commas. Coverage uses head,face,chest,stomach,arms,legs,feet joined by +.")
                .define("armorTable","minecraft:iron_chestplate=3/chest+stomach+arms,minecraft:diamond_helmet=5/head");
        AMMO_TABLE = common.comment("Entries namespace:ammo=penetration, comma separated. Exact IDs override families.")
                .define("ammoTable","tacz:9mm=1.6,tacz:45acp=1.5,tacz:12g=0.85,tacz:556x45=3.8,tacz:762x39=4.1,tacz:762x51=4.8");
        common.pop();
        COMMON_SPEC = common.build();

        ModConfigSpec.Builder client = new ModConfigSpec.Builder();

        client.push("hud");
        HUD_ENABLED = client
                .comment("Show the compact, background-free body status overlay in the top-right corner.")
                .define("enabled", true);
        MENU_SCALE = client
                .comment("Health menu scale independent from the HUD. Default 1.0, previously 1.5.")
                .defineInRange("menuScale", 1.0, 0.65, 1.5);
        HUD_SCALE = client
                .comment("Scale of the compact, background-free HUD. 1.0 is the default; the overlay auto-shrinks on very small GUI heights.")
                .defineInRange("scale", 1.0, 0.5, 2.0);
        HUD_X_OFFSET = client
                .comment("Distance in GUI pixels from the right screen edge.")
                .defineInRange("xOffset", 4, 0, 300);
        HUD_Y_OFFSET = client
                .comment("Distance in GUI pixels from the top screen edge.")
                .defineInRange("yOffset", 4, 0, 300);
        client.pop();

        client.push("effects");
        CAMERA_MOTION = client.comment("Wound-related camera motion. 0 disables sway, tremor and roll.")
                .defineInRange("cameraMotion", 0.55, 0.0, 1.0);
        PAIN_OVERLAY_STRENGTH = client
                .comment("Scale of red pain screen, vignettes, blood-loss darkening and eye overlays. 1.0 = default, 0 = hide cosmetic overlays (blindness and critical state still work).")
                .defineInRange("painOverlayStrength", 1.0, 0.0, 2.0);
        HEARTBEAT_SOUNDS = client
                .comment("Play a low heartbeat sound while in severe pain/shock or unconscious.")
                .define("heartbeatSounds", true);
        client.pop();

        client.push("bloodVision");
        TW_START = client.defineInRange("start", 75.0, 1.0, 100.0);
        TW_MODERATE = client.defineInRange("moderate", 50.0, 1.0, 99.0);
        TW_SEVERE = client.defineInRange("severe", 30.0, 1.0, 98.0);
        TW_CRITICAL = client.defineInRange("critical", 15.0, 1.0, 97.0);
        TW_INTENSITY = client.defineInRange("intensity", 1.0, 0.0, 2.0);
        TW_BLURDISTANCE = client.defineInRange("blurDistance", 18.0, 2.0, 128.0);
        TW_BLURRADIUS = client.defineInRange("blurRadius", 2.5, 0.0, 8.0);
        client.pop();
        CLIENT_SPEC = client.build();
    }

    private TarkovConfig() {
    }

    public static DamageSettings settings() {
        return new DamageSettings(
                ENABLED.get(),
                LIMB_HEALTH_MULTIPLIER.get().floatValue(),
                LIMB_DAMAGE_MULTIPLIER.get().floatValue(),
                PAIN_MULTIPLIER.get().floatValue(),
                PAIN_DECAY_PER_TICK.get().floatValue(),
                FAINT_THRESHOLD.get().floatValue(),
                FAINT_CHANCE_MULTIPLIER.get().floatValue(),
                SHOCK_MULTIPLIER.get().floatValue(),
                SHOCK_DECAY_PER_TICK.get().floatValue(),
                CRITICAL_SHOCK_THRESHOLD.get().floatValue(),
                UNCONSCIOUSNESS_ENABLED.get(),
                EYE_DAMAGE_ENABLED.get(),
                EYE_DAMAGE_MULTIPLIER.get().floatValue(),
                BLEEDING_ENABLED.get(),
                BLOOD_LOSS_MULTIPLIER.get().floatValue(),
                NATURAL_BLOOD_REGEN_ENABLED.get(),
                NATURAL_BLOOD_REGEN_PER_TICK.get().floatValue(),
                CRITICAL_BLOOD_THRESHOLD.get().floatValue(),
                CRITICAL_BLEEDOUT_TICKS.get(),
                ORGAN_DAMAGE_ENABLED.get(),
                ORGAN_DAMAGE_MULTIPLIER.get().floatValue(),
                NATURAL_REGEN_ENABLED.get(),
                NATURAL_REGEN_PER_TICK.get().floatValue(),
                REGEN_DELAY_TICKS.get(),
                TACZ_INTEGRATION_ENABLED.get(),
                TACZ_DAMAGE_MULTIPLIER.get().floatValue(),
                VANILLA_INTEGRATION_ENABLED.get()
        );
    }
}
