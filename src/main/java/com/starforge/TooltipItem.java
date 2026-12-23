package com.starforge;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Simple item that shows a description line (from the lang file) in its tooltip. */
public class TooltipItem extends Item {
    private final String key;

    public TooltipItem(Properties props, String key) {
        super(props);
        this.key = key;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext ctx, List<Component> tips, TooltipFlag flag) {
        tips.add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
        tips.add(Component.translatable("tooltip.starforge.upgrade_hint").withStyle(ChatFormatting.DARK_GRAY));
    }
}
