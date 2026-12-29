package com.tarkovwounds.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.tarkovwounds.TarkovWounds;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import static com.tarkovwounds.config.TarkovConfig.*;

/** Read world depth before the GUI clears it. A single pass limits overlapping blur effects. */
final class Vision {
    private static PostChain chain;
    private static int w,h;
    private static boolean failed;

    static float darkness(float blood) {
        return Math.min(1,BloodVision.darkness(blood,TW_START.get(),TW_MODERATE.get(),TW_SEVERE.get(),TW_CRITICAL.get())
                * TW_INTENSITY.get().floatValue());
    }

    static void world(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        Minecraft mc=Minecraft.getInstance();
        if(mc.player==null || mc.getCameraEntity()!=mc.player || mc.player.isSpectator() || !mc.player.isAlive()) return;
        var s=WoundAccess.get(mc.player);
        var v=ClientVisualState.get();
        boolean scar=s.getLeftEye()==EyeCondition.SCARRED || s.getRightEye()==EyeCondition.SCARRED;
        float blood=v.smoothedBlood();
        float pulse=(float)(Math.clamp(1-blood/TW_CRITICAL.get(),0,1)*(.5-.5*Math.cos(v.animationSeconds()*2.2))*TW_INTENSITY.get());
        if (!scar && pulse<.01f) return;
        var projection=event.getProjectionMatrix();
        apply(mc,scar,pulse,projection.m22(),projection.m32(),event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    static void apply(Minecraft mc,boolean scar,float pulse,float a,float b,float pt) {
        if(failed) return;
        var main=mc.getMainRenderTarget();
        try {
            if(chain==null) {
                chain=new PostChain(mc.getTextureManager(),mc.getResourceManager(),main,
                        ResourceLocation.fromNamespaceAndPath("tarkovwounds","shaders/post/distance.json"));
                w=h=-1;
            }
            if(main.width!=w || main.height!=h) {w=main.width;h=main.height;chain.resize(w,h);}
            chain.setUniform("ProjectionA",a);
            chain.setUniform("ProjectionB",b);
            chain.setUniform("StartDistance",TW_BLURDISTANCE.get().floatValue());
            chain.setUniform("Scar",scar?1:0);
            chain.setUniform("Pulse",Math.min(1,pulse));
            chain.setUniform("Strength",TW_BLURRADIUS.get().floatValue());
            RenderSystem.disableDepthTest();
            chain.process(pt);
        } catch(Exception ex) {
            failed=true;
            TarkovWounds.LOGGER.warn("Distance blur disabled until resource reload",ex);
        } finally {
            main.bindWrite(false);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
        }
    }

    static void reset() {
        if(chain!=null) chain.close();
        chain=null; failed=false;
    }
}
