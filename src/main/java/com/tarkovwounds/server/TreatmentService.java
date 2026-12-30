package com.tarkovwounds.server;

import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.api.FieldAction;
import com.tarkovwounds.config.TarkovConfig;
import com.tarkovwounds.core.*;
import com.tarkovwounds.item.MedicalSupplies;
import com.tarkovwounds.item.MedicalCaseMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Server-thread actions. Items stay in their original slots until the final validation. */
public final class TreatmentService {
    private TreatmentService() {}

    private static final class Task {
        final UUID receiver;
        final Vec3 origin;
        final Treatment kind;
        final BodyPart zone;
        Vec3 last;
        double progress;
        Task(UUID receiver, Vec3 origin, Treatment kind, BodyPart zone) {
            this.receiver=receiver; this.origin=origin; this.last=origin; this.kind=kind; this.zone=zone;
        }
    }

    private static boolean portable(Treatment kind) {
        return kind == Treatment.BANDAGE || kind == Treatment.TOURNIQUET;
    }
    private static final Map<UUID, Task> tasks = new HashMap<>();

    private static ServerPlayer patient(ServerPlayer user, UUID id) {
        if (id.equals(user.getUUID())) return user;
        ServerPlayer other = user.serverLevel().getServer().getPlayerList().getPlayer(id);
        return other != null && other.isAlive() && !other.isSpectator() && user.level() == other.level()
                && user.distanceToSqr(other) <= 16 && user.hasLineOfSight(other) ? other : null;
    }

    private static boolean canAct(ServerPlayer user, PlayerWounds medic) {
        return user.isAlive() && !(user.containerMenu instanceof MedicalCaseMenu) && !user.isSpectator() && !user.isUsingItem()
                && !medic.isUnconscious() && !medic.isBothArmsDisabled() && TarkovConfig.ENABLED.get();
    }

    public static void begin(ServerPlayer user, Treatment kind, BodyPart part, UUID id) {
        if (kind == null || part == null || id == null || tasks.containsKey(user.getUUID())) return;
        PlayerWounds medic = WoundAccess.get(user);
        if (!canAct(user, medic) || (user.isSprinting() && (!portable(kind) || part.isLeg()))) return;
        ServerPlayer other = patient(user, id);
        if (other == null || !kind.needed(WoundAccess.get(other), part) || MedicalSupplies.find(user,kind) == null) return;
        tasks.put(user.getUUID(), new Task(id, user.position(), kind, part));
        FieldAction.send(user,new FieldAction(kind.ordinal()+1,part.ordinal(),other.getId(),0));
        medic.setAction(kind, part, kind.useDurationTicks());
        medic.touch();
        ServerWoundHandler.sync(user);
    }

    public static void cancel(ServerPlayer user) {
        if (tasks.remove(user.getUUID()) == null) return;
        PlayerWounds medic = WoundAccess.get(user);
        FieldAction.send(user,FieldAction.NONE);
        medic.setAction(null, null, 0);
        medic.touch();
        ServerWoundHandler.sync(user);
    }

    public static void tick(ServerPlayer user) {
        Task task = tasks.get(user.getUUID());
        if (task == null) return;
        PlayerWounds medic = WoundAccess.get(user);
        ServerPlayer other = patient(user, task.receiver);
        if (other == null || !canAct(user, medic) || (!portable(task.kind) && (user.isSprinting() || user.position().distanceToSqr(task.origin) > 2.25))
                || medic.action() != task.kind || medic.actionPart() != task.zone) {
            cancel(user);
            return;
        }
        boolean moving = user.position().distanceToSqr(task.last) > 1.0e-6;
        task.last = user.position();
        boolean sprint = moving && user.isSprinting();
        if (portable(task.kind) && sprint && task.zone.isLeg()) {
            broadcast(user,other,task);
            return;
        }
        task.progress += !portable(task.kind) || !moving ? TarkovConfig.TW_STATIONARYSPEED.get()
                : sprint ? TarkovConfig.TW_SPRINTSPEED.get() : TarkovConfig.TW_WALKINGSPEED.get();
        int remaining = task.kind.useDurationTicks() - (int)Math.floor(task.progress + 1e-7);
        if (remaining > 0) {
            if (remaining<=8 || (user.tickCount & 1)==0) broadcast(user,other,task);
            medic.setAction(task.kind, task.zone, remaining);
            medic.touch();
            return;
        }
        cancel(user);
        MedicalSupplies.Supply supply = MedicalSupplies.find(user,task.kind);
        if (supply == null) return;
        PlayerWounds target = WoundAccess.get(other);
        boolean down = target.isUnconscious();
        if (!task.kind.apply(target, task.zone)) return;
        supply.consume(user);
        user.getInventory().setChanged();
        user.inventoryMenu.broadcastChanges();
        if (task.kind == Treatment.ADRENALINE)
            other.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 100, 1, false, false, false));
        other.playSound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.8f, 1.15f);
        if (down && !target.isUnconscious()) ServerWoundHandler.finishRevive(other, user);
        ServerWoundHandler.updateLegPenalty(other, target);
        ServerWoundHandler.sync(other);
        if (user != other) ServerWoundHandler.sendOtherHealth(user, task.receiver);
    }

    private static void broadcast(ServerPlayer user,ServerPlayer patient,Task task) {
        FieldAction.send(user,new FieldAction(task.kind.ordinal()+1,task.zone.ordinal(),patient.getId(),
                (float)(task.progress/task.kind.useDurationTicks())));
    }

    public static boolean reviveSelf(ServerPlayer player) {
        PlayerWounds state = WoundAccess.get(player);
        if (!state.isUnconscious()) return false;
        Treatment.stabilize(state);
        ServerWoundHandler.finishRevive(player, null);
        return true;
    }

    static Component joinParts(List<BodyPart> parts) {
        MutableComponent joined = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                joined.append(", ");
            }
            joined.append(Component.translatable(parts.get(i).translationKey()));
        }
        return joined;
    }
}
