package com.tarkovwounds.item;

import com.tarkovwounds.api.WoundAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/** Two rows, backed by the held item's container component. Only the server commits changes. */
public final class MedicalCaseMenu extends AbstractContainerMenu {
    public final int columns;
    private final Inventory inventory;
    private final ItemStack carrier;
    private final int carrierSlot;
    private final int capacity;
    private final SimpleContainer contents;

    public MedicalCaseMenu(int id, Inventory inventory, int columns, int carrierSlot) {
        super(ModItems.CASE_MENU.get(), id);
        if ((columns != 2 && columns != 6) ||
            (carrierSlot != Inventory.SLOT_OFFHAND && (carrierSlot < 0 || carrierSlot > 8)))
            throw new IllegalArgumentException("Invalid medical case");
        this.columns = columns;
        this.inventory = inventory;
        this.carrierSlot = carrierSlot;
        this.carrier = inventory.getItem(carrierSlot);
        capacity = columns * 2;
        contents = new SimpleContainer(capacity);
        ItemContainerContents initial = carrier.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        for (int i = 0; i < capacity; i++) {
            if (i < initial.getSlots()) contents.setItem(i, initial.getStackInSlot(i));
            addSlot(new Slot(contents, i, 89 - columns * 9 + 18 * (i % columns), 20 + 18 * (i / columns)) {
                @Override public boolean mayPlace(ItemStack stack) { return MedicalCaseItem.accepts(stack); }
            });
        }
        if (!inventory.player.level().isClientSide()) {
            contents.addListener(changed -> {
                if (inventory.getItem(carrierSlot) != carrier || carrier.getCount() != 1) return;
                carrier.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(contents.getItems()));
                inventory.setChanged();
            });
        }
        for (int i=0; i<27; i++) addInventory(i+9, 8+18*(i%9), 79+18*(i/9));
        for (int i=0; i<9; i++) addInventory(i, 8+18*i, 137);
    }

    private void addInventory(int index, int x, int y) {
        if (index != carrierSlot) addSlot(new Slot(inventory,index,x,y));
        else addSlot(new Slot(inventory,index,x,y) {
            @Override public boolean mayPickup(Player player) { return false; }
            @Override public boolean mayPlace(ItemStack stack) { return false; }
        });
    }

    @Override public boolean stillValid(Player user) {
        return user == inventory.player && user.isAlive() && !user.isSpectator() && !WoundAccess.get(user).isUnconscious()
                && inventory.getItem(carrierSlot) == carrier && carrier.getCount() == 1
                && carrier.getItem() instanceof MedicalCaseItem medicalCase && medicalCase.columns() == columns
                && (carrierSlot == Inventory.SLOT_OFFHAND || inventory.selected == carrierSlot);
    }

    @Override public void clicked(int slot, int button, ClickType type, Player user) {
        if (!user.level().isClientSide() && !stillValid(user)) return;
        if (type == ClickType.SWAP && button == carrierSlot) return;
        if (slot >= 0 && slot < slots.size() && slots.get(slot).container == inventory &&
                slots.get(slot).getContainerSlot() == carrierSlot) return;
        super.clicked(slot,button,type,user);
    }

    @Override public ItemStack quickMoveStack(Player user, int index) {
        if (index < 0 || index >= slots.size() || (!user.level().isClientSide() && !stillValid(user))) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem() || !slot.mayPickup(user)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack old = stack.copy();
        if (index < capacity) {
            if (!moveItemStackTo(stack,capacity,slots.size(),true)) return ItemStack.EMPTY;
        } else if (!MedicalCaseItem.accepts(stack) || !moveItemStackTo(stack,0,capacity,false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(user,stack);
        return old;
    }
}
