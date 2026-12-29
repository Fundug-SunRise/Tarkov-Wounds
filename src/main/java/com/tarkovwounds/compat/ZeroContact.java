package com.tarkovwounds.compat;

import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.api.BodyTrace;
import com.tarkovwounds.config.TarkovConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.*;
import java.util.Map;
import java.util.HashMap;

/** ZeroContact 1.1.7's optional body part resolution event. Keep its ammo and plate calculation. */
public final class ZeroContact {
    private ZeroContact() {}
    public static void register(IEventBus bus) {
        try {
            String base="net.zerocontact.events.ResolveHitBodyPartEvent";
            var pre=Class.forName(base+"$Pre").asSubclass(Event.class);
            var type=Class.forName(base+"$HitPartEnum");
            var part=Class.forName(base+"$HitPart");
            var victim=pre.getMethod("getHurtEntity");
            var bullet=pre.getMethod("getBulletEntity");
            var get=pre.getMethod("getHitPart");
            var set=pre.getMethod("setHitPart",part);
            var factor=part.getMethod("damageFactor");
            var make=part.getConstructor(type,float.class);
            Map<String,Object> names=new HashMap<>();
            for (Object key:type.getEnumConstants()) names.put(((Enum<?>)key).name(),key);
            bus.addListener(EventPriority.LOWEST,pre,event -> {
                if (!TarkovConfig.ENABLED.get() || !TarkovConfig.TACZ_INTEGRATION_ENABLED.get()) return;
                try {
                    if (!(victim.invoke(event) instanceof ServerPlayer p)) return;
                    var hit=BodyTrace.impact(p,(Entity)bullet.invoke(event));
                    if (hit==null) return;
                    String key=switch(hit.part()) {
                        case HEAD -> "HEAD";
                        case LEFT_ARM,RIGHT_ARM -> "ARM";
                        case LEFT_LEG,RIGHT_LEG -> "LEG";
                        default -> "TORSO";
                    };
                    var previous=get.invoke(event);
                    set.invoke(event,make.newInstance(names.get(key),previous==null?1f:factor.invoke(previous)));
                } catch (ReflectiveOperationException ex) {
                    TarkovWounds.LOGGER.warn("Unable to pass anatomical hit to ZeroContact",ex);
                }
            });
            TarkovWounds.LOGGER.info("ZeroContact body part bridge active");
        } catch (ReflectiveOperationException | LinkageError ex) {
            TarkovWounds.LOGGER.warn("Unknown ZeroContact API. Using standard TaCZ events",ex);
        }
    }
}
