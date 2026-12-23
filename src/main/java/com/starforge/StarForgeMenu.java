package com.starforge;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.SlotItemHandler;

public class StarForgeMenu extends AbstractContainerMenu {
    // slot index layout: 0-8 recipe, 9-12 upgrades, 13-21 output, 22-57 player
    public static final int UPG_START = 9, UPG_END = 13;
    public static final int OUT_START = 13, OUT_END = 22;
    public static final int PLAYER_START = 22, PLAYER_END = 58;

    private final StarForgeBE be;
    private final ContainerData data;

    // server side
    public StarForgeMenu(int id, Inventory inv, StarForgeBE be, ContainerData data) {
        super(StarForge.FORGE_MENU.get(), id);
        this.be = be;
        this.data = data;
        addDataSlots(data);

        for (int i = 0; i < 9; i++)  // ghost recipe slots
            addSlot(new SlotItemHandler(be.getFilter(), i, 8 + i * 18, 18) {
                @Override public boolean mayPlace(ItemStack s) { return false; }
                @Override public boolean mayPickup(Player p) { return false; }
            });
        for (int i = 0; i < 4; i++)  // upgrades
            addSlot(new SlotItemHandler(be.getUpgrades(), i, 8 + i * 18, 44));
        for (int i = 0; i < 9; i++)  // output buffer (take only)
            addSlot(new SlotItemHandler(be.getOutput(), i, 8 + i * 18, 88) {
                @Override public boolean mayPlace(ItemStack s) { return false; }
            });
        for (int r = 0; r < 3; r++)  // player inventory
            for (int c = 0; c < 9; c++)
                addSlot(new Slot(inv, 9 + r * 9 + c, 8 + c * 18, 130 + r * 18));
        for (int c = 0; c < 9; c++)  // hotbar
            addSlot(new Slot(inv, c, 8 + c * 18, 188));
    }

    // client side
    public StarForgeMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, (StarForgeBE) inv.player.level().getBlockEntity(buf.readBlockPos()),
                new SimpleContainerData(StarForgeBE.DATA_COUNT));
    }

    public int activeFilterSlots() { return be.activeFilterSlots(); }
    public int tierIndex() { return be.tier().ordinal(); }
    /** Boot progress 0..1 of the machine itself (same value the in-world animation uses). */
    public float bootProgress(float partial) { return be.getAnim(partial); }
    public float spin(float partial) { return be.getSpin(partial); }
    /** Shared Rift: level 0-4, combined power of the running machines nearby, and the output bonus (percent) it gives. */
    public int riftLevel() { return data.get(29); }
    public int riftPower() { return data.get(30); }
    public int riftBonusPercent() { return data.get(31); }
    public float energyFraction() { return data.get(0) / 1000f; }
    public int cycleTicks() { return Math.max(1, data.get(2)); }
    public float progressFraction() { return Math.min(1f, data.get(1) / (float) cycleTicks()); }
    public boolean isWorking() { return data.get(3) == 1; }

    private long pair(int i) { return ((long) (data.get(i + 1) & 0xFFFF) << 16) | (data.get(i) & 0xFFFF); }
    public long bufferCount(int slot) { return pair(4 + 2 * slot); }
    public long energyStored() { return pair(22); }
    public long energyCapacity() { return pair(24); }
    public long costPerCycle() { return pair(26); }
    /** 0 = no AE2, 1 = AE2 not connected, 2 = connected. */
    public int linkStatus() { return data.get(28); }

    @Override
    public void clicked(int slotId, int button, ClickType type, Player player) {
        if (slotId >= 0 && slotId < 9) {
            if (slotId >= be.activeFilterSlots()) return; // locked
            ItemStack carried = getCarried();
            be.getFilter().setStackInSlot(slotId,
                    carried.isEmpty() ? ItemStack.EMPTY : carried.copyWithCount(1));
            return;
        }
        super.clicked(slotId, button, type, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 9) return ItemStack.EMPTY;

        if (index >= OUT_START && index < OUT_END) {   // output buffer -> player
            int bi = index - OUT_START;
            ItemStack avail = be.getOutput().extractItem(bi, Integer.MAX_VALUE, true);
            if (avail.isEmpty()) return ItemStack.EMPTY;
            ItemStack probe = avail.copy();
            moveItemStackTo(probe, PLAYER_START, PLAYER_END, true);
            int moved = avail.getCount() - probe.getCount();
            if (moved <= 0) return ItemStack.EMPTY;
            be.getOutput().extractItem(bi, moved, false);
            return avail.copyWithCount(moved);
        }

        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < OUT_START) {                        // upgrades -> player
            if (!moveItemStackTo(stack, PLAYER_START, PLAYER_END, true)) return ItemStack.EMPTY;
        } else {                                        // player -> upgrade slots
            if (!moveItemStackTo(stack, UPG_START, UPG_END, false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(Vec3.atCenterOf(be.getBlockPos())) <= 64;
    }
}
