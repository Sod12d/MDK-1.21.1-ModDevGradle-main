package com.starforge;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** A connection to an external storage network (AE2). Implemented in com.starforge.compat.ae2. */
public interface IStorageLink {
    /** Called when the block entity is added to the world. */
    void onLoad();
    /** Called when the block entity is removed or its chunk unloads. */
    void onRemoved();
    void load(CompoundTag tag);
    void save(CompoundTag tag);
    void setOwner(Player player);
    /** 0 = not available, 1 = starting up, 2 = online, 3 = not on a powered network. */
    int status();
    /** Tries to store items in the network. Returns how many were accepted. */
    long insert(ItemStack template, long amount);
}
