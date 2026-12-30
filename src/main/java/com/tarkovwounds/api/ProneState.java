package com.tarkovwounds.api;

import com.tarkovwounds.registry.ModAttachments;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Medical posture is independent of the forced pose owned by TaCZ or another movement mod. */
public final class ProneState {
    public static final byte NORMAL = 0, DOWN = 1, CRAWLING = 2;
    private static final Map<Player, Byte> CLIENT_SHAPES = new WeakHashMap<>();
    private ProneState() {}

    public static byte get(Player player) {
        if (!player.hasData(ModAttachments.POSTURE.get())) return NORMAL;
        return player.getData(ModAttachments.POSTURE.get());
    }

    public record Rest(float cheek,float leftArm,float rightArm,float leftLeg,float rightLeg) {}
    private static final Rest[] POSES = {
        new Rest(1.37f,-.42f,2.12f,-.23f,.13f),
        new Rest(-1.37f,-2.25f,.34f,-.13f,.36f),
        new Rest(1.28f,-.68f,.29f,-.4f,.09f),
        new Rest(-1.31f,-1.79f,2.39f,-.17f,.25f)
    };
    public static Rest rest(Player p){
        return variant((int)(long)p.getData(ModAttachments.COLLAPSE.get()));
    }
    public static Rest variant(int id){
        return POSES[id & 3];
    }
    public static void collapse(ServerPlayer p){
        if(get(p)==DOWN)return;
        long start=p.level().getGameTime();
        if(HitGeometry.isLying(p) || p.isSwimming())start-=18;
        int prev=(int)(p.getData(ModAttachments.COLLAPSE.get())&3);
        int variant=(prev+1+p.getRandom().nextInt(3))&3;
        p.setData(ModAttachments.COLLAPSE.get(),(start<<3)|4L|variant);
        set(p,DOWN);
    }
    public static float fall(Player p,float partial){
        if(get(p)!=DOWN)return 1;
        long data=p.getData(ModAttachments.COLLAPSE.get());
        if((data&4)==0)return 1;
        float t=net.minecraft.util.Mth.clamp((p.level().getGameTime()-(data>>3)+partial)/16f,0,1);
        // Accelerate under gravity, then settle onto the forearms.
        float u=t*t;
        return u*(2-u);
    }

    public static void set(ServerPlayer player, byte posture) {
        if (get(player) == posture) return;
        player.setData(ModAttachments.POSTURE.get(), posture);
        player.refreshDimensions();
    }

    public static void onSize(EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Player p) || get(p) == NORMAL) return;
        float scale = p.getScale();
        event.setNewSize(EntityDimensions.scalable(0.6f, 0.56f).withEyeHeight(0.29f).scale(scale));
    }

    public static void clientTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (!player.level().isClientSide()) return;
        byte posture = get(player);
        if (CLIENT_SHAPES.getOrDefault(player, NORMAL) == posture) return;
        if (posture == NORMAL) CLIENT_SHAPES.remove(player);
        else CLIENT_SHAPES.put(player, posture);
        player.refreshDimensions();
    }
}
