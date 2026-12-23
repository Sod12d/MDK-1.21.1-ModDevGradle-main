package com.starforge;

import java.util.Arrays;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * Output storage: 9 slots, each holds ONE item type with a huge count (stored as a long).
 * Other blocks see normal item stacks and can extract them; nothing can be inserted from outside.
 */
public class ItemBuffer implements IItemHandlerModifiable {
    public static final int SLOTS = 9;

    private final ItemStack[] templates = new ItemStack[SLOTS];
    private final long[] counts = new long[SLOTS];
    private final Runnable onChange;
    private final BooleanSupplier isClient;

    public ItemBuffer(Runnable onChange, BooleanSupplier isClient) {
        this.onChange = onChange;
        this.isClient = isClient;
        Arrays.fill(templates, ItemStack.EMPTY);
    }

    public long getCount(int slot) {
        return templates[slot].isEmpty() ? 0 : counts[slot];
    }

    /** A one-item copy of what this slot holds (empty if nothing). */
    public ItemStack getTemplate(int slot) {
        return templates[slot].isEmpty() ? ItemStack.EMPTY : templates[slot].copyWithCount(1);
    }

    /** Removes up to n items from a slot (used when items are sent to an ME network). */
    public void remove(int slot, long n) {
        if (templates[slot].isEmpty() || n <= 0) return;
        counts[slot] -= Math.min(n, counts[slot]);
        if (counts[slot] <= 0) { counts[slot] = 0; templates[slot] = ItemStack.EMPTY; }
        onChange.run();
    }

    /** Adds up to 'amount' of the item. Returns how many were actually stored. */
    public long add(ItemStack wanted, long amount) {
        if (wanted.isEmpty() || amount <= 0) return 0;
        int target = -1;
        for (int i = 0; i < SLOTS; i++)
            if (!templates[i].isEmpty() && ItemStack.isSameItemSameComponents(templates[i], wanted)) { target = i; break; }
        if (target < 0)
            for (int i = 0; i < SLOTS; i++)
                if (templates[i].isEmpty()) { target = i; break; }
        if (target < 0) return 0;

        long added = Math.min(Config.BUFFER_CAP.get() - counts[target], amount);
        if (added <= 0) return 0;
        if (templates[target].isEmpty()) templates[target] = wanted.copyWithCount(1);
        counts[target] += added;
        onChange.run();
        return added;
    }

    @Override public int getSlots() { return SLOTS; }

    @Override
    public net.minecraft.world.item.ItemStack getStackInSlot(int slot) {
        if (slot < 0 || slot >= SLOTS || templates[slot].isEmpty() || counts[slot] <= 0) return ItemStack.EMPTY;
        return templates[slot].copyWithCount((int) Math.min(counts[slot], templates[slot].getMaxStackSize()));
    }

    @Override
    public void setStackInSlot(int slot, ItemStack stack) {
        // The client uses this to mirror what the server sends. The server ignores it.
        if (!isClient.getAsBoolean() || slot < 0 || slot >= SLOTS) return;
        if (stack.isEmpty()) { templates[slot] = ItemStack.EMPTY; counts[slot] = 0; }
        else { templates[slot] = stack.copyWithCount(1); counts[slot] = stack.getCount(); }
    }

    @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return stack; }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (slot < 0 || slot >= SLOTS || amount <= 0 || templates[slot].isEmpty() || counts[slot] <= 0)
            return ItemStack.EMPTY;
        int n = (int) Math.min(Math.min((long) amount, templates[slot].getMaxStackSize()), counts[slot]);
        ItemStack out = templates[slot].copyWithCount(n);
        if (!simulate) {
            counts[slot] -= n;
            if (counts[slot] <= 0) { counts[slot] = 0; templates[slot] = ItemStack.EMPTY; }
            onChange.run();
        }
        return out;
    }

    @Override public int getSlotLimit(int slot) { return 64; }
    @Override public boolean isItemValid(int slot, ItemStack stack) { return false; }

    public ListTag save(HolderLookup.Provider reg) {
        ListTag list = new ListTag();
        for (int i = 0; i < SLOTS; i++) {
            CompoundTag e = new CompoundTag();
            if (!templates[i].isEmpty() && counts[i] > 0) {
                e.put("item", templates[i].save(reg));
                e.putLong("count", counts[i]);
            }
            list.add(e);
        }
        return list;
    }

    public void load(HolderLookup.Provider reg, ListTag list) {
        Arrays.fill(templates, ItemStack.EMPTY);
        Arrays.fill(counts, 0);
        for (int i = 0; i < list.size() && i < SLOTS; i++) {
            CompoundTag e = list.getCompound(i);
            if (!e.contains("item")) continue;
            Optional<ItemStack> st = ItemStack.parse(reg, e.get("item"));
            if (st.isPresent() && !st.get().isEmpty()) {
                templates[i] = st.get().copyWithCount(1);
                counts[i] = e.getLong("count");
            }
        }
    }
}
