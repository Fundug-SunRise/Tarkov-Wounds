package com.tarkovwounds.item;

import com.tarkovwounds.core.Treatment;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** The health menu starts a server-side action without swapping inventory slots. */
public class MedicalItem extends Item {
    private final Treatment kind;

    public MedicalItem(Treatment kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    public Treatment getKind() { return kind; }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltipComponents,
                                TooltipFlag tooltipFlag) {
        tooltipComponents.add(Component.translatable(kind.tooltipKey()).withStyle(ChatFormatting.GRAY));
    }
}
