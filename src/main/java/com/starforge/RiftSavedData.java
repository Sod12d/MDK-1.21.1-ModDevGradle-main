package com.starforge;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Per-dimension, saved with the world: how far each Rift (one per 48x48 area) has grown. */
public final class RiftSavedData extends SavedData {
    private static final String NAME = "starforge_rifts";

    public static final class State {
        /** 0..1: how grown the Rift is (see RiftGeom.radius). */
        public float growth = 0f;
        /** Game time of the last tick this Rift was fed by running machines. */
        public long lastActive = Long.MIN_VALUE;
        /** Game time up to which growth has been applied (so only one machine per area grows it). */
        public long lastGrown = Long.MIN_VALUE;
        public long lastSpawnTry = 0L;
        /** Game time of the last decay step (so only one idle machine per area applies it). */
        public long lastDecay = Long.MIN_VALUE;
        /** Last growth value sent to the clients (not saved). */
        public float sent = -1f;
        /** Storm timing (not saved): game time of the next storm, when the current one ends, and of its next strike. */
        public long nextStorm = -1L, stormUntil = 0L, nextStrike = 0L;
        /** More timing (not saved): effects guard, next starfall / visitor, last scar growth, sealing, and "held open by a remnant". */
        public long lastEffect = Long.MIN_VALUE, nextMeteor = -1L, nextVisitor = -1L, lastScar = 0L, sealUntil = 0L, lastSeal = Long.MIN_VALUE, persistentUntil = 0L;
    }

    private final Map<Long, State> states = new HashMap<>();

    public static RiftSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(RiftSavedData::new, RiftSavedData::load, null), NAME);
    }

    /** The state of a Rift if it has one (never creates one). */
    public State peek(long key) {
        return states.get(key);
    }

    public java.util.Set<Long> keys() {
        return states.keySet();
    }

    public State state(long key) {
        return states.computeIfAbsent(key, k -> new State());
    }

    private static RiftSavedData load(CompoundTag tag, HolderLookup.Provider reg) {
        RiftSavedData d = new RiftSavedData();
        ListTag list = tag.getList("rifts", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            State s = new State();
            s.growth = c.getFloat("growth");
            s.lastActive = c.contains("lastActive") ? c.getLong("lastActive") : Long.MIN_VALUE;
            d.states.put(c.getLong("key"), s);
        }
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider reg) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, State> e : states.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("key", e.getKey());
            c.putFloat("growth", e.getValue().growth);
            if (e.getValue().lastActive != Long.MIN_VALUE) c.putLong("lastActive", e.getValue().lastActive);
            list.add(c);
        }
        tag.put("rifts", list);
        return tag;
    }
}
