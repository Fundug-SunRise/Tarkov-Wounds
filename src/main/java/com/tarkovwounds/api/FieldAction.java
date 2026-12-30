package com.tarkovwounds.api;

import com.tarkovwounds.core.*;
import com.tarkovwounds.item.MedicalCaseMenu;
import com.tarkovwounds.registry.ModAttachments;
import net.minecraft.network.codec.*;
import io.netty.buffer.ByteBuf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Server-authored, transient public animation. No inventory or health data. */
public record FieldAction(int tool,int zone,int patient,float progress) {
    public static final int SMALL=10,LARGE=11,DUMMY=12;
    public static final FieldAction NONE=new FieldAction(0,0,0,0);
    public static final StreamCodec<ByteBuf,FieldAction> CODEC=StreamCodec.composite(
        ByteBufCodecs.VAR_INT,FieldAction::tool,ByteBufCodecs.VAR_INT,FieldAction::zone,
        ByteBufCodecs.VAR_INT,FieldAction::patient,ByteBufCodecs.FLOAT,FieldAction::progress,FieldAction::new);
    private static final Treatment[] TYPES=Treatment.values();
    private static final BodyPart[] PARTS=BodyPart.values();
    public Treatment treatment(){return tool>=1 && tool<=TYPES.length?TYPES[tool-1]:null;}
    public BodyPart part(){return zone>=0 && zone<PARTS.length?PARTS[zone]:BodyPart.THORAX;}
    public static FieldAction of(Player p){return p.getData(ModAttachments.ACTION.get());}
    public static void send(ServerPlayer p, FieldAction a){
        if(!a.equals(of(p))) p.setData(ModAttachments.ACTION.get(),a);
    }
    public static void startDummy(Player p){
        if(p instanceof ServerPlayer user && of(p).treatment()==null) send(user,new FieldAction(DUMMY,0,p.getId(),0));
    }
    public static void tick(PlayerTickEvent.Post e){
        if(!(e.getEntity() instanceof ServerPlayer p))return;
        FieldAction a=of(p);
        if(!p.isAlive() || WoundAccess.get(p).isUnconscious()){send(p,NONE);return;}
        if(p.containerMenu instanceof MedicalCaseMenu menu){
            int id=menu.columns==2?SMALL:LARGE;
            float t=a.tool==id?Math.min(1,a.progress+1f/13):0;
            send(p,new FieldAction(id,0,p.getId(),t));
        }else if(a.tool==DUMMY && a.progress<.94f){
            send(p,new FieldAction(DUMMY,0,p.getId(),a.progress+1f/16));
        }else if(a.tool!=0 && a.treatment()==null)send(p,NONE);
    }
}
