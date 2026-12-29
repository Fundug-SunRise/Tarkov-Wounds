package com.tarkovwounds.item;

import com.tarkovwounds.core.Treatment;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.items.ComponentItemHandler;
import org.jetbrains.annotations.Nullable;

/** Shared lookup for the health screen and authoritative treatment. Loose supplies go first. */
public final class MedicalSupplies {
    private MedicalSupplies() {}

    public record Supply(ItemStack stack, int slot) {
        public void consume(Player user) {
            if (user.getAbilities().instabuild) return;
            if (slot == -1) stack.shrink(1);
            else if (stack.getItem() instanceof MedicalCaseItem bag)
                new ComponentItemHandler(stack, DataComponents.CONTAINER, 2 * bag.columns()).extractItem(slot,1,false);
        }
    }

    public static boolean matches(ItemStack stack, Treatment kind) {
        return !stack.isEmpty() && stack.getItem() instanceof MedicalItem item && item.getKind() == kind;
    }

    public static @Nullable Supply find(Player user, Treatment kind) {
        ItemStack offhand = user.getOffhandItem();
        if (matches(offhand,kind)) return new Supply(offhand,-1);
        for (ItemStack stack : user.getInventory().items) if (matches(stack,kind)) return new Supply(stack,-1);
        Supply found = inside(offhand,kind);
        if (found != null) return found;
        for (ItemStack stack : user.getInventory().items) {
            found = inside(stack,kind);
            if (found != null) return found;
        }
        return null;
    }

    private static @Nullable Supply inside(ItemStack stack, Treatment kind) {
        if (!(stack.getItem() instanceof MedicalCaseItem bag) || stack.getCount() != 1) return null;
        ItemContainerContents contents = stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        for (int slot=0; slot<Math.min(contents.getSlots(), bag.columns()*2); slot++) {
            if (matches(contents.getStackInSlot(slot),kind)) return new Supply(stack,slot);
        }
        return null;
    }
}
