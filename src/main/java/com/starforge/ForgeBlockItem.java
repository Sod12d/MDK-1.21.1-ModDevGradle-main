package com.starforge;

import java.util.List;
import java.util.Locale;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

public class ForgeBlockItem extends BlockItem {
    private final Tier tier;

    public ForgeBlockItem(Block block, Properties props, Tier tier) {
        super(block, props);
        this.tier = tier;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext ctx, List<Component> tips, TooltipFlag flag) {
        tips.add(Component.literal("Turns power into bulk items").withStyle(ChatFormatting.GRAY));
        tips.add(Component.literal("Recipe slots: " + tier.baseSlots + " (up to 9 with upgrades)")
                .withStyle(ChatFormatting.DARK_AQUA));
        tips.add(Component.literal("Upgrade limit: " + tier.maxUpgrades + " each").withStyle(ChatFormatting.DARK_AQUA));
        tips.add(Component.literal(String.format(Locale.ROOT, "Speed x%.1f  |  Output x%d  |  Power x%.1f",
                1.0 / tier.intervalMult, tier.amountMult, tier.energyMult)).withStyle(ChatFormatting.DARK_AQUA));
        tips.add(Component.literal("Running machines within 48 blocks open a shared Rift").withStyle(ChatFormatting.LIGHT_PURPLE));
        tips.add(Component.literal("Bigger Rift = bonus output for all of them (counts x" + (1 << tier.ordinal()) + ")")
                .withStyle(ChatFormatting.DARK_PURPLE));
    }
}
