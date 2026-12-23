package com.starforge.compat.jei;

import com.starforge.StarForge;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

/** Adds "what does this do" info pages to JEI (EMI shows them through its JEI compatibility). */
@JeiPlugin
public class StarForgeJei implements IModPlugin {
    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(StarForge.MODID, "jei");
    }

    @Override
    public void registerRecipes(IRecipeRegistration reg) {
        info(reg, StarForge.FORGE_ITEM.get(), "jei.starforge.forge");
        info(reg, StarForge.FORGE2_ITEM.get(), "jei.starforge.forge_mk2");
        info(reg, StarForge.FORGE3_ITEM.get(), "jei.starforge.forge_mk3");
        info(reg, StarForge.EFFICIENCY_UPGRADE.get(), "jei.starforge.efficiency_upgrade");
        info(reg, StarForge.CAPACITY_UPGRADE.get(), "jei.starforge.capacity_upgrade");
        info(reg, StarForge.MULTI_UPGRADE.get(), "jei.starforge.multi_upgrade");
        info(reg, StarForge.SPEED_UPGRADE.get(), "jei.starforge.speed_upgrade");
    }

    private static void info(IRecipeRegistration reg, ItemLike item, String key) {
        reg.addIngredientInfo(new ItemStack(item), VanillaTypes.ITEM_STACK, Component.translatable(key));
    }
}
