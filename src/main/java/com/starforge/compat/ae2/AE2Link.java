package com.starforge.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;

import java.util.EnumSet;

import com.starforge.IStorageLink;
import com.starforge.StarForge;
import com.starforge.StarForgeBE;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Makes a Star Forge a real node on an AE2 network (touch it with a cable / any network block). */
public class AE2Link implements IStorageLink, IInWorldGridNodeHost, IActionHost, IGridNodeListener<AE2Link> {
    private final StarForgeBE be;
    private final IManagedGridNode node;

    public AE2Link(StarForgeBE be) {
        this.be = be;
        this.node = GridHelper.createManagedNode(this, this)
                .setVisualRepresentation(StarForge.FORGE_ITEM.get())
                .setTagName("ae_node")
                .setInWorldNode(true)                              // lets cables / network blocks connect to it
                .setExposedOnSides(EnumSet.allOf(Direction.class))  // every side can connect
                .setIdlePowerUsage(1.0);
    }

    // ---- IStorageLink
    @Override
    public void onLoad() {
        if (be.getLevel() != null && !be.getLevel().isClientSide) {
            GridHelper.onFirstTick(be, b -> node.create(b.getLevel(), b.getBlockPos()));
        }
    }

    @Override public void onRemoved() { node.destroy(); }
    @Override public void load(CompoundTag tag) { node.loadFromNBT(tag); }
    @Override public void save(CompoundTag tag) { node.saveToNBT(tag); }
    @Override public void setOwner(Player player) { node.setOwningPlayer(player); }

    @Override
    public int status() {
        if (!node.isReady()) return 1;          // node not created yet
        return node.isOnline() ? 2 : 3;         // 2 = on a powered network, 3 = created but not on a powered network
    }

    @Override
    public long insert(ItemStack template, long amount) {
        if (!node.isReady() || !node.isOnline()) return 0;
        IGrid grid = node.getGrid();
        AEItemKey key = AEItemKey.of(template);
        if (grid == null || key == null) return 0;
        return grid.getStorageService().getInventory()
                .insert(key, amount, Actionable.MODULATE, IActionSource.ofMachine(this));
    }

    // ---- IInWorldGridNodeHost
    @Override
    public IGridNode getGridNode(Direction dir) {
        return node.getNode();
    }

    // ---- IActionHost
    @Override
    public IGridNode getActionableNode() {
        return node.getNode();
    }

    // ---- IGridNodeListener
    @Override
    public void onSaveChanges(AE2Link owner, IGridNode node) {
        owner.be.setChanged();
    }
}
