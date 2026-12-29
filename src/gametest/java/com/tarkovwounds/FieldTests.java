package com.tarkovwounds;

import com.mojang.authlib.GameProfile;
import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.core.*;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.GameType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.*;
import java.util.UUID;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.MoverType;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import static com.tarkovwounds.core.BodyPart.*;
import com.tarkovwounds.item.ModItems;
import com.tarkovwounds.item.MedicalCaseMenu;
import com.tarkovwounds.item.MedicalSupplies;
import com.tarkovwounds.api.ProneState;
import com.tarkovwounds.api.BodyTrace;
import com.tarkovwounds.server.Ballistics;
import net.minecraft.world.phys.Vec3;
import com.tarkovwounds.server.ServerWoundHandler;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import com.tarkovwounds.server.TreatmentService;
import com.tarkovwounds.data.WoundCodec;
import com.tarkovwounds.network.MenuTreatmentPayload;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import io.netty.buffer.Unpooled;

@GameTestHolder(TarkovWounds.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FieldTests {
    static FakePlayer actor(GameTestHelper h) {
        FakePlayer p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "WoundTester"));
        p.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        p.setPos(h.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1)).getCenter());
        p.setOldPosAndRot();
        return p;
    }

    static float damage(FakePlayer p, DamageSource source, float amount) {
        return NeoForge.EVENT_BUS.post(new LivingDamageEvent.Pre(p, new DamageContainer(source, amount))).getNewDamage();
    }

    @GameTest(template="field")
    public static void fall(GameTestHelper h) {
        FakePlayer p = actor(h);
        h.assertTrue(ModList.get().isLoaded("tacz") == Boolean.getBoolean("tw.test.tacz"), "Wrong test mod set");
        h.assertTrue(damage(p,p.damageSources().fall(),6) == 0, "Vanilla HP also affected");
        h.assertTrue(WoundAccess.get(p).hasLegFracture(), "Missing fracture");
        h.succeed();
    }

    @GameTest(template="field")
    public static void care(GameTestHelper h) {
        FakePlayer p = actor(h);
        PlayerWounds state = WoundAccess.get(p);
        LimbState arm = state.getLimb(BodyPart.RIGHT_ARM);
        LimbState leg = state.getLimb(BodyPart.RIGHT_LEG);
        arm.addWound(new Wound(WoundType.LACERATION,2,200));
        leg.addWound(new Wound(WoundType.LACERATION,2,200));
        ItemStack stack = new ItemStack(ModItems.BANDAGE.get(), 2);
        p.getInventory().setItem(12, stack);
        TreatmentService.begin(p,Treatment.BANDAGE,BodyPart.RIGHT_ARM,p.getUUID());
        h.assertTrue(state.action()==Treatment.BANDAGE,"Menu action not started");
        for (int i=0;i<47;i++) TreatmentService.tick(p);
        h.assertTrue(arm.isBleeding() && stack.getCount()==2,"Too early");
        TreatmentService.tick(p);
        h.assertTrue(!arm.isBleeding() && leg.isBleeding(),"Incorrect treatment target");
        h.assertTrue(stack.getCount()==1 && p.getInventory().getItem(12)==stack,"Slot changed or wrong cost");
        TreatmentService.begin(p,Treatment.BANDAGE,BodyPart.RIGHT_LEG,p.getUUID());
        damage(p,p.damageSources().fall(),4);
        h.assertTrue(state.action()==null && stack.getCount()==1,"Hit did not interrupt");
        h.succeed();
    }

    @GameTest(template="field")
    public static void armorAndAbsorption(GameTestHelper h) {
        FakePlayer p = actor(h);
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.LEGS,
                new ItemStack(net.minecraft.world.item.Items.NETHERITE_LEGGINGS));
        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.ABSORPTION, 100, 0));
        p.setAbsorptionAmount(4);
        damage(p,p.damageSources().fall(),3);
        h.assertTrue(p.getAbsorptionAmount()==1 && WoundAccess.get(p).getTotalHealthFraction()==1,
                "Absorbed hit wounded the player");
        damage(p,p.damageSources().fall(),7);
        var s = WoundAccess.get(p);
        h.assertTrue(Math.abs(s.getLimb(LEFT_LEG).getHealth()+s.getLimb(RIGHT_LEG).getHealth()-38)<0.001,
                "Armor processed twice");
        h.succeed();
    }

    @GameTest(template="field")
    public static void wire(GameTestHelper h) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            var original = new PlayerWounds();
            original.setAction(Treatment.STERILE_DRESSING,BodyPart.STOMACH,31);
            original.getLimb(BodyPart.HEAD).setFragment(true);
            original.getLimb(BodyPart.HEAD).setContamination(58);
            original.getLimb(BodyPart.LEFT_LEG).setTourniquetTicks(80);
            original.setAnalgesiaTicks(93);
            var packet = new MenuTreatmentPayload(Treatment.SPLINT.ordinal(),BodyPart.RIGHT_ARM.ordinal(),UUID.randomUUID());
            MenuTreatmentPayload.STREAM_CODEC.encode(buf,packet);
            WoundCodec.STREAM_CODEC.encode(buf,original);
            h.assertTrue(packet.equals(MenuTreatmentPayload.STREAM_CODEC.decode(buf)),"Menu payload mismatch");
            var copy = WoundCodec.STREAM_CODEC.decode(buf);
            h.assertTrue(copy.action()==Treatment.STERILE_DRESSING && copy.actionPart()==BodyPart.STOMACH && copy.actionTicks()==31,
                "Progress not synchronized");
            h.assertTrue(copy.getLimb(BodyPart.HEAD).hasFragment() && copy.getLimb(BodyPart.HEAD).contamination()==58,
                "Foreign body not synchronized");
            h.assertTrue(copy.getLimb(BodyPart.LEFT_LEG).tourniquetTicks()==80 && copy.analgesiaTicks()==93 && !buf.isReadable(),
                "Timer mismatch");
        } finally { buf.release(); }
        h.succeed();
    }

    @GameTest(template="field")
    public static void damageRouting(GameTestHelper h) {
        FakePlayer p = actor(h);
        damage(p,p.damageSources().fall(),12);
        PlayerWounds state = WoundAccess.get(p);
        h.assertTrue(state.hasFracture(BodyPart.LEFT_LEG) && state.hasFracture(BodyPart.RIGHT_LEG),"Fall split failed");
        h.assertTrue(Math.abs(state.getLimb(BodyPart.LEFT_LEG).getHealth()+state.getLimb(BodyPart.RIGHT_LEG).getHealth()-32)<0.001,
                "Fall duplicated or lost damage");
        if (ModList.get().isLoaded("tacz")) GunTest.run(h);
        h.succeed();
    }

    private static final class GunTest {
        // Exercise the real TaCZ impact code with a deterministic damage value.
        private static final class Probe extends com.tacz.guns.entity.EntityKineticBullet {
            Probe(GameTestHelper h) { super(com.tacz.guns.init.ModEntities.BULLET.get(), h.getLevel()); }
            @Override public float getDamage(net.minecraft.world.phys.Vec3 at) { return 4; }
            void impact(FakePlayer p) {
                var hit = p.position().add(0.33, 1.1, 0.30);
                setPos(hit.add(0, 0, 2));
                setDeltaMovement(0, 0, -4);
                onHitEntity(new com.tacz.guns.util.TacHitResult(new EntityResult(p,hit,false)),
                        position(), position().add(getDeltaMovement()));
            }
        }

        static void testProjectile(GameTestHelper h) {
            FakePlayer target = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(),"BallisticTest")) {
                @Override public boolean isInvulnerableTo(DamageSource source) { return false; }
            };
            target.setPos(h.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1)).getCenter());
            target.setYRot(0);
            target.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            try {
                var timer = net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
                timer.setAccessible(true);
                timer.setInt(target,0);
            } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
            Probe bullet = new Probe(h);
            bullet.setOwner(h.spawn(net.minecraft.world.entity.EntityType.ZOMBIE, 1, 1, 0));
            float hp = target.getHealth();
            bullet.impact(target);
            var wounds = WoundAccess.get(target);
            h.assertTrue(target.getHealth()==hp, "TaCZ also damaged hearts");
            var arm = wounds.getLimb(LEFT_ARM);
            h.assertTrue(arm.getHitCount()==1 && arm.getHealth()==14, "Live bullet misrouted. Left arm " + arm.getHealth());
        }

        static void testCrawl(GameTestHelper h) {
            FakePlayer p = actor(h);
            p.setOnGround(true);
            var data = new com.tacz.guns.entity.shooter.ShooterDataHolder();
            var crawl = new com.tacz.guns.entity.shooter.LivingEntityCrawl(p,data);
            crawl.crawl(true);
            h.assertTrue(data.isCrawling,"Test profile must allow TaCZ crawl without a gun");
            for (int i=0;i<5;i++) {
                NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
                crawl.tickCrawling();
            }
            h.assertTrue(data.isCrawling && p.getForcedPose()==Pose.SWIMMING,"TaCZ crawl interrupted by wound tick");
            ServerWoundHandler.knockOut(p,100);
            crawl.tickCrawling();
            h.assertTrue(ProneState.get(p)==ProneState.DOWN && data.isCrawling,"Medical pose overwrote TaCZ crawl");
            TreatmentService.reviveSelf(p);
            crawl.tickCrawling();
            h.assertTrue(data.isCrawling && ProneState.get(p)==ProneState.NORMAL,"Revive canceled TaCZ crawl");
            crawl.crawl(false);
            h.assertTrue(p.getForcedPose()==null && !data.isCrawling,"TaCZ could not stand up");
        }

        // Synthetic null-bullet fixtures exercise our listener only. The projectile above uses the complete bus.
        static class TaczEvents {
            static void post(com.tacz.guns.api.event.common.EntityHurtByGunEvent.Pre e) {
                com.tarkovwounds.compat.tacz.TaczCompat.onEntityHurtPre(e);
            }
            static void post(com.tacz.guns.api.event.common.EntityHurtByGunEvent.Post e) {
                com.tarkovwounds.compat.tacz.TaczCompat.onEntityHurtPost(e);
            }
        }
        static void run(GameTestHelper h) {
            testProjectile(h);
            FakePlayer t=actor(h);
            t.setYRot(0);
            t.yBodyRot=0;
            var b=new Probe(h);
            var origin=t.position().add(.38,1.1,2);
            b.setPos(origin);
            b.setDeltaMovement(0,0,-4);
            try {
                var method=com.tacz.guns.util.EntityUtil.class.getDeclaredMethod("getHitResult",
                        net.minecraft.world.entity.projectile.Projectile.class,net.minecraft.world.entity.Entity.class,
                        Vec3.class,Vec3.class);
                method.setAccessible(true);
                h.assertTrue(method.invoke(null,b,t,origin,origin.add(0,0,-4))!=null
                        && BodyTrace.impact(t,b).part()==LEFT_ARM,"TaCZ outer arm missed "+BodyTrace.impact(t,b)+" base "+com.tacz.guns.util.HitboxHelper.getFixedBoundingBox(t,null));
                if (ModList.get().isLoaded("zerocontact")) {
                    var type=Class.forName("net.zerocontact.events.ResolveHitBodyPartEvent$Pre");
                    var ctor=type.getConstructors()[0];
                    var source=t.damageSources().thrown(b,null);
                    var partClass=ctor.getParameterTypes()[3];
                    var region=Class.forName("net.zerocontact.events.ResolveHitBodyPartEvent$HitPartEnum");
                    Object previous=partClass.getConstructor(region,float.class)
                            .newInstance(region.getField("TORSO").get(null),.85f);
                    Object event=ctor.newInstance(t,source,BodyTrace.impact(t,b).point(),previous);
                    NeoForge.EVENT_BUS.post((net.neoforged.bus.api.Event)event);
                    var result=type.getMethod("getHitPart").invoke(event);
                    h.assertTrue(result!=null && partClass.getMethod("hitPart").invoke(result)==region.getField("ARM").get(null)
                            && (float)partClass.getMethod("damageFactor").invoke(result)==.85f,"ZeroContact arm mapping");
                }
            } catch (ReflectiveOperationException ex) {throw new AssertionError(ex);}
            testCrawl(h);
            FakePlayer p = actor(h);
            var ds = p.damageSources();
            var sources = org.apache.commons.lang3.tuple.Pair.of(ds.generic(),ds.magic());
            var gun = net.minecraft.resources.ResourceLocation.parse("tacz:m870");
            var side = net.neoforged.fml.LogicalSide.SERVER;
            var pre = new com.tacz.guns.api.event.common.EntityHurtByGunEvent.Pre(null,p,null,gun,gun,5,sources,false,2,side);
            TaczEvents.post(pre);
            PlayerWounds state = WoundAccess.get(p);
            LimbState chest = state.getLimb(BodyPart.THORAX);
            h.assertTrue(chest.getHitCount()==0,"Unconfirmed TaCZ hit");
            damage(p,ds.fall(),4);
            h.assertTrue(state.hasLegFracture(),"Unrelated damage in same tick was swallowed");
            h.assertTrue(damage(p,sources.getLeft(),3)==0 && damage(p,sources.getRight(),2)==0,"Heart damage leaked");
            h.assertTrue(chest.getHitCount()==1 && chest.getHealth()==27,"Shot multiplied or counted twice");
            h.assertTrue(chest.getDominantWound().type()==WoundType.BUCKSHOT,"Wrong TaCZ wound");
            TaczEvents.post(new com.tacz.guns.api.event.common.EntityHurtByGunEvent.Post(null,p,null,gun,gun,5,sources,false,2,side));
            var rifle = net.minecraft.resources.ResourceLocation.parse("tacz:ak47");
            TaczEvents.post(new com.tacz.guns.api.event.common.EntityHurtByGunEvent.Pre(null,p,null,rifle,rifle,3,sources,true,2,side));
            damage(p,sources.getLeft(),6);
            var head = state.getLimb(BodyPart.HEAD);
            h.assertTrue(head.getHealth()==6 && head.getDominantWound().type()==WoundType.GUNSHOT,"Headshot or mixed ammo error");
            TaczEvents.post(new com.tacz.guns.api.event.common.EntityHurtByGunEvent.Post(null,p,null,rifle,rifle,3,sources,true,2,side));
        }
    }
    @GameTest(template="field")
    public static void previousSaveAndRoundTrip(GameTestHelper h) {
        String legacy = """
        {"limbs":{"left_arm":{"max_health":18,"health":8,"wounds":[{"type":"gunshot","stage":2,"bleed_ticks":30}]}},
        "blood":52,"treatment_ticks":55}
        """;
        PlayerWounds old = WoundCodec.CODEC.parse(JsonOps.INSTANCE,JsonParser.parseString(legacy)).getOrThrow();
        h.assertTrue(old.getBlood()==52,"Migration mismatch");
        h.assertTrue(old.getLimb(LEFT_ARM).isBleeding(),"Save mismatch");
        h.assertTrue(old.getLimb(LEFT_ARM).recoveryTicks()==55,"Migration mismatch");
        h.assertTrue(old.getLimb(HEAD).recoveryTicks()==0,"Migration mismatch");
        old.getLimb(LEFT_ARM).setFragment(true);
        old.getLimb(LEFT_ARM).setContamination(72);
        old.getLimb(RIGHT_LEG).setTourniquetTicks(315);
        old.setAnalgesiaTicks(41);
        old.setAction(Treatment.BANDAGE,LEFT_ARM,12);
        var encoded = WoundCodec.CODEC.encodeStart(JsonOps.INSTANCE,old).getOrThrow();
        var restored = WoundCodec.CODEC.parse(JsonOps.INSTANCE,encoded).getOrThrow();
        h.assertTrue(restored.getLimb(RIGHT_LEG).tourniquetTicks()==315,"Migration mismatch");
        h.assertTrue(restored.analgesiaTicks()==41,"Migration mismatch");
        h.assertTrue(restored.getLimb(LEFT_ARM).contamination()==72,"Migration mismatch");
        h.assertTrue(restored.getLimb(LEFT_ARM).hasFragment(),"Save mismatch");
        h.assertTrue(restored.action()==null,"Transient treatment was persisted");
        h.assertTrue(restored.copy().getLimb(LEFT_ARM).hasFragment(),"Save mismatch");
        h.succeed();
    }

    @GameTest(template="field")
    public static void medicalCases(GameTestHelper h) {
        for (var item : java.util.List.of(ModItems.SMALL_CASE.get(),ModItems.LARGE_CASE.get())) {
            FakePlayer p = actor(h);
            Inventory inv = p.getInventory();
            int columns = item == ModItems.SMALL_CASE.get() ? 2 : 6;
            int size = 2*columns;
            int held = columns == 2 ? 0 : Inventory.SLOT_OFFHAND;
            inv.selected = 0;
            ItemStack bag = new ItemStack(item);
            inv.setItem(held,bag);
            MedicalCaseMenu menu = new MedicalCaseMenu(3,inv,columns,held);
            h.assertTrue(menu.stillValid(p) && menu.slots.size()==size+36,"Wrong size or carrier");
            h.assertTrue(menu.getSlot(columns).y-menu.getSlot(0).y==18,"Rows misaligned");
            h.assertTrue(!menu.getSlot(0).mayPlace(new ItemStack(Items.STONE)) &&
                    !menu.getSlot(0).mayPlace(new ItemStack(ModItems.LARGE_CASE.get())) &&
                    !menu.getSlot(0).mayPlace(new ItemStack(ModItems.SMALL_CASE.get())),"Invalid contents allowed");
            inv.setItem(9,new ItemStack(Items.STONE));
            h.assertTrue(menu.quickMoveStack(p,size).isEmpty(),"Shift-click bypassed filter");
            inv.setItem(9,new ItemStack(ModItems.BANDAGE.get(),2));
            h.assertTrue(menu.quickMoveStack(p,size).getCount()==2 && inv.getItem(9).isEmpty(),"Shift in failed");
            menu.getSlot(size-1).set(new ItemStack(ModItems.DRESSING.get()));
            menu.clicked(0,held,ClickType.SWAP,p);
            if (held==0) menu.clicked(size+27,0,ClickType.PICKUP,p);
            h.assertTrue(menu.getCarried().isEmpty() && inv.getItem(held)==bag,"Moved open bag");
            var ops=h.getLevel().registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            var saved=ItemStack.CODEC.encodeStart(ops,bag).getOrThrow();
            inv.setItem(held,ItemStack.CODEC.parse(ops,saved).getOrThrow());
            h.assertTrue(!menu.stillValid(p) && menu.quickMoveStack(p,0).isEmpty(),"Old menu still active");
            menu = new MedicalCaseMenu(4,inv,columns,held);
            h.assertTrue(menu.getSlot(0).getItem().getCount()==2 &&
                    menu.getSlot(size-1).getItem().is(ModItems.DRESSING.get()),"Lost contents after save");
            h.assertTrue(menu.quickMoveStack(p,0).getCount()==2 && menu.getSlot(0).getItem().isEmpty(),"Shift out failed");
            h.assertTrue(inv.getItem(held).get(DataComponents.CONTAINER).getStackInSlot(0).isEmpty(),"Removal lost");
        }
        h.succeed();
    }

    @GameTest(template="field")
    public static void useFromCase(GameTestHelper h) {
        FakePlayer p=actor(h);
        ItemStack bag=new ItemStack(ModItems.LARGE_CASE.get());
        p.getInventory().setItem(0,bag);
        var menu=new MedicalCaseMenu(3,p.getInventory(),6,0);
        menu.getSlot(11).set(new ItemStack(ModItems.BANDAGE.get(),2));
        var state=WoundAccess.get(p);
        var arm=state.getLimb(LEFT_ARM);
        arm.addWound(new Wound(WoundType.LACERATION,2,200));
        h.assertTrue(MedicalSupplies.find(p,Treatment.BANDAGE).slot()==11,"Supply missing");
        TreatmentService.begin(p,Treatment.BANDAGE,LEFT_ARM,p.getUUID());
        h.assertTrue(state.action()==Treatment.BANDAGE,"Treatment failed to start");
        TreatmentService.tick(p);
        TreatmentService.cancel(p);
        h.assertTrue(bag.get(DataComponents.CONTAINER).getStackInSlot(11).getCount()==2,"Canceled treatment spent supplies");
        TreatmentService.begin(p,Treatment.BANDAGE,LEFT_ARM,p.getUUID());
        for(int t=0;t<48;t++) TreatmentService.tick(p);
        h.assertTrue(!arm.isBleeding() && bag.getCount()==1 &&
            bag.get(DataComponents.CONTAINER).getStackInSlot(11).getCount()==1,"Incorrect expense from bag");
        h.succeed();
    }

    @GameTest(template="field")
    public static void medicalPosture(GameTestHelper h) {
        FakePlayer p=actor(h);
        float standing=p.getBbHeight();
        p.setForcedPose(Pose.SWIMMING);
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
        h.assertTrue(p.getForcedPose()==Pose.SWIMMING && ProneState.get(p)==ProneState.NORMAL,"Canceled foreign crawl");
        ServerWoundHandler.knockOut(p,100);
        h.assertTrue(ProneState.get(p)==ProneState.DOWN && p.getBbHeight()<=0.6f && p.getEyeHeight()<0.4f,"Not prone");
        ServerWoundHandler.clearKnockout(p);
        h.assertTrue(p.getForcedPose()==Pose.SWIMMING,"Wake-up canceled foreign crawl");
        p.setForcedPose(null);
        ServerWoundHandler.knockOut(p,100);
        h.assertTrue(p.getForcedPose()==null && p.getPose()!=Pose.SWIMMING && p.getBbHeight()<=0.6f,"Swim pose during blackout");
        TreatmentService.reviveSelf(p);
        h.assertTrue(ProneState.get(p)==ProneState.NORMAL && p.getBbHeight()==standing,"Did not stand up");
        h.succeed();
    }

    @GameTest(template="field")
    public static void legacyBags(GameTestHelper h) {
        FakePlayer p=actor(h);
        Inventory inv=p.getInventory();
        var small=ModItems.SMALL_CASE.get();
        inv.setItem(0,new ItemStack(small,3));
        for (int i=1;i<36;i++) inv.setItem(i,new ItemStack(Items.STONE,64));
        inv.selected=0;
        small.use(p.level(),p,net.minecraft.world.InteractionHand.MAIN_HAND);
        h.assertTrue(inv.getItem(0).getCount()==3,"Lost a stacked legacy bag in a full inventory");
        inv.setItem(10,ItemStack.EMPTY);
        inv.setItem(11,ItemStack.EMPTY);
        small.use(p.level(),p,net.minecraft.world.InteractionHand.MAIN_HAND);
        h.assertTrue(inv.getItem(0).getCount()==1 && inv.getItem(10).is(small) && inv.getItem(11).is(small),
                "Legacy bags were not split safely");
        h.succeed();
    }

    @GameTest(template="field")
    public static void legCrawl(GameTestHelper h) {
        FakePlayer p=actor(h);
        var state=WoundAccess.get(p);
        float speed=(float)p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        state.getLimb(LEFT_LEG).setHealth(0);
        state.getLimb(RIGHT_LEG).setHealth(0);
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
        double slow=p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        h.assertTrue(ProneState.get(p)==ProneState.CRAWLING && p.getForcedPose()==null && slow>0 && slow<speed,
                "Injured leg crawl should be slow and independent of vanilla swimming");
        state.getLimb(LEFT_LEG).setHealth(8);
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
        h.assertTrue(ProneState.get(p)==ProneState.NORMAL && p.getBbHeight()>1f,"Crawling after leg recovery");
        h.succeed();
    }

    private static BodyTrace.Hit front(FakePlayer p,double x,double y) {
        return BodyTrace.cast(p,p.position().add(x,y,2),p.position().add(x,y,-2));
    }

    @GameTest(template="field")
    public static void zonesAndEyes(GameTestHelper h) {
        var p=actor(h);
        p.setYRot(0);
        p.setYHeadRot(0);
        p.yBodyRot=0;
        h.assertTrue(front(p,.38,1.1).part()==LEFT_ARM && front(p,-.38,1.1).part()==RIGHT_ARM,"Arm reversal");
        h.assertTrue(front(p,.20,1.1).part()==THORAX && front(p,0,1.1).exit()==null,"Chest transferred to limb");
        h.assertTrue(front(p,.116,1.61).eye()==EyeSide.LEFT && front(p,-.116,1.61).eye()==EyeSide.RIGHT,"Wrong eye");
        h.assertTrue(front(p,0,1.61).eye()==null && front(p,.116,1.73).eye()==null,"Face outside eyes counted");
        p.setYHeadRot(90);
        h.assertTrue(front(p,.116,1.61).eye()==null,"Turned head ignored");
        p.setYHeadRot(0);
        p.setPose(Pose.CROUCHING);
        h.assertTrue(front(p,.35,.85).part()==LEFT_ARM,"Crouching arm missed");
        p.setPose(Pose.STANDING);
        p.walkAnimation.update(1,1);
        h.assertTrue(front(p,.37,1.2).part()==LEFT_ARM,"Moving shoulder missed");
        ProneState.set(p,ProneState.DOWN);
        Vec3 a=p.position().add(0,2,.72);
        h.assertTrue(BodyTrace.cast(p,a,a.add(0,-3,0)).part()==HEAD,"Lying head missed");
        Vec3 foot=p.position().add(.19,2,-.68);
        h.assertTrue(BodyTrace.cast(p,foot,foot.add(0,-3,0)).part()==LEFT_LEG,"Lying foot missed");
        h.succeed();
    }

    @GameTest(template="field")
    public static void armorCoverage(GameTestHelper h) {
        var p=actor(h);
        p.yBodyRot=0;
        p.setYHeadRot(0);
        ItemStack armor=new ItemStack(Items.NETHERITE_CHESTPLATE);
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST,armor);
        p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
        h.assertTrue(Ballistics.grade(armor)==6 && Ballistics.grade(new ItemStack(Items.LEATHER_HELMET))==1,"Grade");
        var first=Ballistics.resolve(p,THORAX,front(p,0,1.1),2);
        h.assertTrue(first.stopped() && first.factor()>0 && first.factor()<.1,"Pistol passed full armor");
        h.assertTrue(!Ballistics.resolve(p,HEAD,front(p,.116,1.61),1).stopped(),"Exposed face protected");
        h.assertTrue(Ballistics.resolve(p,HEAD,front(p,0,1.82),1).stopped(),"Helmet missing");
        h.assertTrue(!Ballistics.resolve(p,LEFT_ARM,front(p,.35,.82),1).stopped(),"Bare forearm protected");
        h.assertTrue(Ballistics.resolve(p,LEFT_ARM,front(p,.35,1.21),1).stopped(),"Shoulder not covered");
        armor.setDamageValue(armor.getMaxDamage()-1);
        h.assertTrue(!Ballistics.resolve(p,THORAX,front(p,0,1.1),2).stopped(),"Wear ignored");
        h.succeed();
    }

    @GameTest(template="field")
    public static void moveCare(GameTestHelper h) {
        var p=actor(h);
        var s=WoundAccess.get(p);
        p.getInventory().setItem(2,new ItemStack(ModItems.BANDAGE.get(),3));
        s.getLimb(LEFT_ARM).addWound(new Wound(WoundType.LACERATION,2,200));
        s.getLimb(RIGHT_LEG).addWound(new Wound(WoundType.LACERATION,2,200));
        p.setForcedPose(Pose.SWIMMING);
        TreatmentService.begin(p,Treatment.BANDAGE,LEFT_ARM,p.getUUID());
        for (int i=0;i<10;i++) {p.setPos(p.position().add(.1,0,0));TreatmentService.tick(p);}
        h.assertTrue(s.actionTicks()==41,"Walk speed");
        p.setSprinting(true);
        for (int i=0;i<10;i++) {p.setPos(p.position().add(.2,0,0));TreatmentService.tick(p);}
        h.assertTrue(s.actionTicks()==37,"Sprint speed");
        p.setSprinting(false);
        for(int i=0;i<37;i++) TreatmentService.tick(p);
        h.assertTrue(!s.getLimb(LEFT_ARM).isBleeding() && p.getForcedPose()==Pose.SWIMMING,"Pose or completion");
        TreatmentService.begin(p,Treatment.BANDAGE,RIGHT_LEG,p.getUUID());
        p.setSprinting(true);
        p.setPos(p.position().add(.22,0,0));
        TreatmentService.tick(p);
        h.assertTrue(s.actionTicks()==48,"Leg care progressed during sprint");
        p.setSprinting(false);
        for(int i=0;i<48;i++) TreatmentService.tick(p);
        h.assertTrue(!s.getLimb(RIGHT_LEG).isBleeding(),"Leg care did not resume");
        h.succeed();
    }

    @GameTest(template="field")
    public static void stepAndJump(GameTestHelper h) {
        var p=actor(h);
        var s=WoundAccess.get(p);
        damage(p,p.damageSources().fall(),1);
        damage(p,p.damageSources().flyIntoWall(),1);
        h.assertTrue(s.getTotalHealthFraction()==1,"Minor collision injured player");
        var attr=net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT;
        double initial=p.getAttributeValue(attr);
        s.getLimb(RIGHT_LEG).addWound(Wound.of(WoundType.FRACTURE,2));
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
        h.assertTrue(p.getAttributeValue(attr)>=1 && LegRules.jumpMultiplier(s)==0 && p.getForcedPose()==null,"Step assist missing");
        Treatment.SPLINT.apply(s,RIGHT_LEG);
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
        h.assertTrue(p.getAttributeValue(attr)==initial && LegRules.jumpMultiplier(s)==1,"Step assist stuck");
        h.succeed();
    }

    @GameTest(template="field")
    public static void eyePersistence(GameTestHelper h) {
        var s=new PlayerWounds();
        s.setEye(EyeSide.LEFT,EyeCondition.SCARRED);
        s.setEye(EyeSide.RIGHT,EyeCondition.IRRITATED);
        var saved=WoundCodec.CODEC.encodeStart(JsonOps.INSTANCE,s).getOrThrow();
        var restored=WoundCodec.CODEC.parse(JsonOps.INSTANCE,saved).getOrThrow();
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),h.getLevel().registryAccess());
        try {
            WoundCodec.STREAM_CODEC.encode(buf,restored);
            var synced=WoundCodec.STREAM_CODEC.decode(buf);
            h.assertTrue(synced.getLeftEye()==EyeCondition.SCARRED && synced.getRightEye()==EyeCondition.IRRITATED,"Lost eye state");
        } finally {buf.release();}
        h.succeed();
    }

    @GameTest(template="field")
    public static void fatalWounds(GameTestHelper h) {
        for(int i=0;i<2;i++) {
            FakePlayer p=new FakePlayer(h.getLevel(),new GameProfile(UUID.randomUUID(),"FatalTest")) {
                @Override public boolean isInvulnerableTo(DamageSource source) { return false; }
            };
            p.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            try {
                var field=net.minecraft.server.level.ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
                field.setAccessible(true);
                field.setInt(p,0);
            } catch (ReflectiveOperationException ex) {throw new AssertionError(ex);}
            var s=WoundAccess.get(p);
            if(i==0) s.setBlood(0);
            else {s.setEye(EyeSide.LEFT,EyeCondition.BLIND);s.setEye(EyeSide.RIGHT,EyeCondition.SCARRED);}
            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
            h.assertTrue(!p.isAlive(),"Survived fatal wounds "+i);
        }
        h.succeed();
    }

    @GameTest(template="terrain")
    public static void terrain(GameTestHelper h) {
        var p=actor(h);
        var base=h.absolutePos(new BlockPos(1,1,1));
        var start=Vec3.atBottomCenterOf(base);
        h.setBlock(1,0,1,Blocks.STONE);
        h.setBlock(2,0,1,Blocks.STONE);
        var s=WoundAccess.get(p);
        s.getLimb(LEFT_LEG).addWound(Wound.of(WoundType.FRACTURE,2));
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
        for (var block:new net.minecraft.world.level.block.Block[]{Blocks.STONE_SLAB,Blocks.STONE_STAIRS,Blocks.STONE}) {
            var state=block.defaultBlockState();
            if (block==Blocks.STONE_STAIRS) state=state.setValue(HorizontalDirectionalBlock.FACING,Direction.EAST);
            h.setBlock(2,1,1,state);
            p.setPos(start);
            p.setOnGround(true);
            p.move(MoverType.SELF,new Vec3(.5,-.08,0));
            h.assertTrue(p.getX()>start.x+.4 && p.getY()>=start.y+.49,"Blocked at "+block+" "+p.position().subtract(start));
            p.move(MoverType.SELF,new Vec3(.51,-.08,0));
            h.assertTrue(p.getY()>=start.y+(block==Blocks.STONE_SLAB?.49:.99),"Could not finish step "+block+" "+p.position().subtract(start));
        }
        h.setBlock(1,1,2,Blocks.STONE);
        h.setBlock(1,1,1,Blocks.LADDER);
        p.setPos(start);
        p.setOnGround(true);
        p.setDeltaMovement(Vec3.ZERO);
        p.jumpFromGround();
        h.assertTrue(p.onClimbable() && p.getDeltaMovement().y>0,"Ladder locked");
        h.assertTrue(s.getTotalHealthFraction()==1,"Steps caused new damage");
        h.succeed();
    }

    @GameTest(template="field")
    public static void seatedAndPiercing(GameTestHelper h) {
        var p=actor(h);
        var other=actor(h);
        // NeoForge FakePlayer overrides startRiding to always return false.
        var rider=h.makeMockPlayer(GameType.SURVIVAL);
        rider.setPos(p.position());
        var boat=net.minecraft.world.entity.EntityType.BOAT.create(p.level());
        boat.setPos(p.position());
        h.assertTrue(rider.startRiding(boat,true),"Mount failed");
        rider.yBodyRot=0;
        var knee=rider.position().add(.22,1.3,.45);
        var seated=BodyTrace.cast(rider,knee,knee.add(0,-1.2,0));
        h.assertTrue(seated!=null && seated.part()==LEFT_LEG,"Seated leg not forward "+seated+" mounted "+rider.isPassenger());
        rider.stopRiding();
        p.yBodyRot=other.yBodyRot=0;
        var bullet=net.minecraft.world.entity.EntityType.ARROW.create(p.level());
        BodyTrace.remember(bullet,p,front(p,.38,1.1));
        BodyTrace.remember(bullet,other,front(other,-.38,1.1));
        h.assertTrue(BodyTrace.impact(p,bullet).part()==LEFT_ARM && BodyTrace.impact(other,bullet).part()==RIGHT_ARM,"Piercing contacts overwritten");
        h.succeed();
    }
}
