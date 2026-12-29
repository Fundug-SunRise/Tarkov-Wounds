package com.tarkovwounds.item;

import com.tarkovwounds.api.WoundAccess;
import com.tarkovwounds.server.TreatmentService;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;

public final class MedicalCaseItem extends Item {
    private final int columns;

    public MedicalCaseItem(int columns) {
        super(new Item.Properties().stacksTo(1).component(DataComponents.CONTAINER, ItemContainerContents.EMPTY));
        this.columns = columns;
    }

    public int columns() { return columns; }

    public static boolean accepts(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof MedicalItem
                && stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).getSlots() == 0;
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack bag = player.getItemInHand(hand);
        if (player instanceof ServerPlayer user) {
            if (user.isSpectator() || WoundAccess.get(user).isUnconscious()) return InteractionResultHolder.fail(bag);
            // Empty kits from older saves could stack. Separate them before the first use.
            if (bag.getCount() > 1) {
                if (bag.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).getSlots() != 0)
                    return InteractionResultHolder.fail(bag);
                if (user.getInventory().items.stream().filter(ItemStack::isEmpty).count() < bag.getCount() - 1) {
                    user.displayClientMessage(Component.translatable("case.tarkovwounds.space",bag.getCount()-1), true);
                    return InteractionResultHolder.fail(bag);
                }
                while (bag.getCount() > 1) {
                    int empty = user.getInventory().getFreeSlot();
                    user.getInventory().setItem(empty, bag.split(1));
                }
                user.inventoryMenu.broadcastChanges();
            }
            TreatmentService.cancel(user);
            int slot = hand == InteractionHand.OFF_HAND ? Inventory.SLOT_OFFHAND : user.getInventory().selected;
            user.openMenu(new SimpleMenuProvider(
                (id, inv, owner) -> new MedicalCaseMenu(id, inv, columns, slot), bag.getHoverName()),
                buf -> { buf.writeVarInt(columns); buf.writeVarInt(slot); });
        }
        return InteractionResultHolder.sidedSuccess(bag, level.isClientSide());
    }

    @Override public void appendHoverText(ItemStack bag, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        int used = 0;
        for (ItemStack ignored : bag.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).nonEmptyItems()) used++;
        lines.add(Component.translatable("case.tarkovwounds.slots", used, columns * 2).withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("case.tarkovwounds.open").withStyle(ChatFormatting.GRAY));
    }
}
