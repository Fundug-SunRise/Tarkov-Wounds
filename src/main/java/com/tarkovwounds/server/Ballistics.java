package com.tarkovwounds.server;

import com.tarkovwounds.api.BodyTrace;
import com.tarkovwounds.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import static com.tarkovwounds.config.TarkovConfig.*;

/** Equipment is sampled only for the actual contact point. No client-provided armor values. */
public final class Ballistics {
    private Ballistics() {}
    public record Result(float factor,boolean stopped) {}
    private static final Result CLEAR = new Result(1,false);
    private record Table(String raw, Map<String,String> entries) {
        static Table parse(String raw) {
            Map<String,String> values=new HashMap<>();
            for(String pair:raw.split(",")) {
                String[] kv=pair.trim().split("=",2);
                if(kv.length==2) values.put(kv[0].trim(),kv[1].trim());
            }
            return new Table(raw,Map.copyOf(values));
        }
    }
    private static volatile Table armor=Table.parse(""), ammo=Table.parse("");

    public static double penetration(String id,WoundType type) {
        String spec=AMMO_TABLE.get();
        if (!ammo.raw.equals(spec)) ammo=Table.parse(spec);
        String value=ammo.entries.get(id);
        if (value!=null) try {
            double v=Double.parseDouble(value);
            if (Double.isFinite(v) && v>=0) return v;
        } catch(NumberFormatException ignored) {}
        if (id.equals("minecraft:arrow")) return TW_ARROW.get();
        if (id.contains("_ap") || id.contains("armor_piercing") || id.contains("ap_")) return TW_PIERCING.get();
        if (type==WoundType.BUCKSHOT || id.contains("12g") || id.contains("buckshot")) return TW_BUCKSHOT.get();
        if (id.contains("9mm") || id.contains("9x") || id.contains("45acp") || id.contains("pistol")
                || id.contains("380") || id.contains("glock") || id.contains("p320")) return TW_PISTOL.get();
        return TW_RIFLE.get();
    }

    public static int grade(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        String id=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String rule=rule(id);
        if(rule!=null) try {
            return Math.clamp(Integer.parseInt(rule.split("/")[0]),0,6);
        } catch(NumberFormatException ignored) {}
        if (id.startsWith("zerocontact:")) return 0; // Zero Contact's plate pipeline already ran.
        if (id.contains("leather_")) return 1;
        if (id.contains("golden_") || id.contains("chainmail_")) return 2;
        if (id.contains("iron_")) return 3;
        if (id.contains("turtle_")) return 4;
        if (id.contains("diamond_")) return 5;
        if (id.contains("netherite_")) return 6;
        return stack.getItem() instanceof net.minecraft.world.item.ArmorItem ? TW_DEFAULTCLASS.get().intValue() : 0;
    }

    private static String rule(String id) {
        String spec=ARMOR_TABLE.get();
        if(!armor.raw.equals(spec)) armor=Table.parse(spec);
        return armor.entries.get(id);
    }

    public static Result resolve(LivingEntity wearer, BodyPart part, BodyTrace.Hit hit, double pen) {
        if(!ARMOR_ENABLED.get()) return CLEAR;
        boolean feet=part.isLeg() && hit!=null && hit.rest().y<5;
        var stack=wearer.getItemBySlot(feet?EquipmentSlot.FEET:ArmorProtection.slotFor(part));
        int grade=grade(stack);
        if(grade==0) return CLEAR;
        String id=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String rule=rule(id);
        String zone=switch(part) {
            case HEAD -> hit!=null && hit.face()?"face":"head";
            case THORAX -> "chest";
            case STOMACH -> "stomach";
            case LEFT_ARM,RIGHT_ARM -> "arms";
            default -> feet?"feet":"legs";
        };
        var coverage=rule!=null && rule.contains("/") ? Arrays.asList(rule.substring(rule.indexOf('/')+1).split("[+]")) : null;
        if (coverage!=null) {
            if (!coverage.contains(zone)) return CLEAR;
        } else if(zone.equals("face") || (part.isArm() && !id.startsWith("minecraft:"))) return CLEAR;
        if(part.isArm() && (hit==null || hit.rest().y<18) && (coverage==null || !coverage.contains("sleeves"))) return CLEAR;
        double remaining=stack.isDamageableItem()?Math.clamp(1.-(double)stack.getDamageValue()/stack.getMaxDamage(),0,1):1;
        double resistance=switch(grade) {
            case 1 -> TW_CLASSI.get(); case 2 -> TW_CLASSII.get(); case 3 -> TW_CLASSIII.get();
            case 4 -> TW_CLASSIV.get(); case 5 -> TW_CLASSV.get(); default -> TW_CLASSVI.get();
        };
        double rating=resistance*(TW_WORNPROTECTION.get()+(1-TW_WORNPROTECTION.get())*remaining);
        if(pen<rating) return new Result((float)(TW_BLUNTFRACTION.get()*(.5+.5*pen/rating)),true);
        return new Result((float)(1-TW_PENETRATIONLOSS.get()*rating/Math.max(.01,pen)),false);
    }
}
