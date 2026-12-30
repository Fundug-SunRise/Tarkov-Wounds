package com.tarkovwounds.client;

import com.google.gson.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import java.io.Reader;
import java.util.*;
import net.minecraft.util.Mth;

/** Reads the textured cuboids and linear bone tracks used by the bundled Blockbench projects. */
final class FieldRig {
    private static final String[] FACE={"south","north","west","east","up","down"};
    // Corners use bit 0 for X, 1 for Y and 2 for Z. Counter-clockwise as seen from outside.
    private static final int[][] CORNERS={{4,5,7,6},{1,0,2,3},{0,4,6,2},{5,1,3,7},{6,7,3,2},{0,1,5,4}};
    private static final int[][] NORMAL={{0,0,1},{0,0,-1},{-1,0,0},{1,0,0},{0,1,0},{0,-1,0}};
    private record Point(float x,float y,float z) {
        static Point of(JsonArray a){return new Point(val(a,0),val(a,1),val(a,2));}
        void translate(PoseStack p,int sign){p.translate(sign*x,sign*y,sign*z);}
        void rotate(PoseStack p){
            if(z!=0) p.mulPose(Axis.ZP.rotationDegrees(z));
            if(y!=0) p.mulPose(Axis.YP.rotationDegrees(y));
            if(x!=0) p.mulPose(Axis.XP.rotationDegrees(x));
        }
    }
    private static float val(JsonArray a,int i){return a.get(i).getAsFloat();}
    private record Frame(float time,float x,float y,float z) {}
    private record Track(String channel,Frame[] frames){
        void apply(PoseStack p,float t) {
            int k=0;
            while(k<frames.length-1 && frames[k].time<t) k++;
            Frame a=frames[Math.max(0,k-1)],b=frames[k];
            float u=b.time==a.time?1:Mth.clamp((t-a.time)/(b.time-a.time),0,1);
            float x=Mth.lerp(u,a.x,b.x), y=Mth.lerp(u,a.y,b.y), z=Mth.lerp(u,a.z,b.z);
            switch(channel) {
                case "position" -> p.translate(x,y,z);
                case "rotation" -> new Point(x,y,z).rotate(p);
                case "scale" -> p.scale(x,y,z);
            }
        }
    }

    private static final class Cube {
        final Point from,to,origin,rotation;
        final float[][] uv=new float[6][];
        Cube(JsonObject o,float w,float h){
            from=Point.of(o.getAsJsonArray("from"));
            to=Point.of(o.getAsJsonArray("to"));
            origin=Point.of(o.getAsJsonArray("origin"));
            rotation=o.has("rotation")?Point.of(o.getAsJsonArray("rotation")):null;
            JsonObject faces=o.getAsJsonObject("faces");
            for(int f=0;f<6;f++){
                JsonObject face=faces.getAsJsonObject(FACE[f]);
                if(face==null || face.get("texture") instanceof JsonNull) continue;
                JsonArray a=face.getAsJsonArray("uv");
                uv[f]=new float[]{val(a,0)/w,val(a,1)/h,val(a,2)/w,val(a,3)/h};
            }
        }
        void draw(PoseStack p,VertexConsumer out,int light,int overlay){
            if(rotation!=null){
                p.pushPose();
                origin.translate(p,1);
                rotation.rotate(p);
                origin.translate(p,-1);
            }
            PoseStack.Pose pose=p.last();
            for(int f=0;f<6;f++){
                float[] tex=uv[f];
                if(tex==null) continue;
                int[] n=NORMAL[f];
                for(int i=0;i<4;i++){
                    int bits=CORNERS[f][i];
                    out.addVertex(pose,(bits&1)==0?from.x:to.x,(bits&2)==0?from.y:to.y,(bits&4)==0?from.z:to.z)
                       .setColor(-1).setUv(tex[i==0||i==3?0:2],tex[i<2?3:1])
                       .setOverlay(overlay).setLight(light).setNormal(pose,n[0],n[1],n[2]);
                }
            }
            if(rotation!=null)p.popPose();
        }
    }
    private static final class Bone {
        final Point pivot;
        final List<Bone> children=new ArrayList<>();
        final List<Cube> parts=new ArrayList<>();
        final Track[][] clips=new Track[2][];
        Bone(JsonObject node,Map<String,JsonObject> groups,Map<String,Cube> cubes,JsonObject[] anim){
            String id=node.get("uuid").getAsString();
            JsonObject meta=groups.getOrDefault(id,node);
            pivot=Point.of(meta.getAsJsonArray("origin"));
            for(JsonElement child:node.getAsJsonArray("children")){
                if(child.isJsonObject())children.add(new Bone(child.getAsJsonObject(),groups,cubes,anim));
                else if(cubes.containsKey(child.getAsString()))parts.add(cubes.get(child.getAsString()));
            }
            for(int c=0;c<2;c++){
                JsonObject bone=anim[c].getAsJsonObject("animators").getAsJsonObject(id);
                Map<String,List<Frame>> tracks=new TreeMap<>();
                if(bone!=null)for(JsonElement v:bone.getAsJsonArray("keyframes")){
                    JsonObject frame=v.getAsJsonObject(), point=frame.getAsJsonArray("data_points").get(0).getAsJsonObject();
                    String channel=frame.get("channel").getAsString();
                    tracks.computeIfAbsent(channel,k->new ArrayList<>()).add(new Frame(
                        frame.get("time").getAsFloat()/anim[c].get("length").getAsFloat(),
                        point.get("x").getAsFloat(),point.get("y").getAsFloat(),point.get("z").getAsFloat()));
                }
                clips[c]=tracks.entrySet().stream().map(e->new Track(e.getKey(),
                    e.getValue().stream().sorted(Comparator.comparingDouble(Frame::time)).toArray(Frame[]::new))).toArray(Track[]::new);
            }
        }
        void draw(PoseStack p,VertexConsumer out,int light,int overlay,int clip,float time){
            p.pushPose();
            pivot.translate(p,1);
            for(Track track:clips[clip])track.apply(p,time);
            pivot.translate(p,-1);
            for(Cube part:parts)part.draw(p,out,light,overlay);
            for(Bone bone:children)bone.draw(p,out,light,overlay,clip,time);
            p.popPose();
        }
    }
    private final Bone root;
    FieldRig(Reader file){
        JsonObject data=JsonParser.parseReader(file).getAsJsonObject();
        Map<String,Cube> cubes=new HashMap<>();
        JsonObject size=data.getAsJsonObject("resolution");
        for(JsonElement e:data.getAsJsonArray("elements")){
            JsonObject o=e.getAsJsonObject();
            cubes.put(o.get("uuid").getAsString(),new Cube(o,size.get("width").getAsFloat(),size.get("height").getAsFloat()));
        }
        Map<String,JsonObject> groups=new HashMap<>();
        if(data.has("groups"))for(JsonElement g:data.getAsJsonArray("groups")){
            JsonObject o=g.getAsJsonObject();
            groups.put(o.get("uuid").getAsString(),o);
        }
        JsonObject[] anim=new JsonObject[2];
        for(JsonElement a:data.getAsJsonArray("animations")){
            JsonObject clip=a.getAsJsonObject();
            anim[clip.get("name").getAsString().equals("idle")?0:1]=clip;
        }
        root=new Bone(data.getAsJsonArray("outliner").get(0).getAsJsonObject(),groups,cubes,anim);
    }
    void draw(PoseStack p,VertexConsumer out,int light,int overlay,int clip,float time){
        p.pushPose();
        p.translate(.5,0,.5);
        p.scale(1/16f,1/16f,1/16f);
        root.draw(p,out,light,overlay,clip,time);
        p.popPose();
    }
}
