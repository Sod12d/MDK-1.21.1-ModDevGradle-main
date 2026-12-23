package com.starforge;

import java.util.List;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What is left of a Rift once the last Star Forge in its area has been broken. The Rift itself is drawn by the machines, so
 * without this it would vanish the moment the machine does. This invisible entity keeps drawing it (see RiftRemnantRenderer)
 * while it slowly closes: the cracks retract, the portal shrinks, and at the end the portal irises shut and collapses.
 * If a new machine is placed in the area while it is closing, the Rift is handed back to that machine from where it had got to.
 */
public class RiftRemnant extends Entity {
    private static final EntityDataAccessor<Float> G0 = SynchedEntityData.defineId(RiftRemnant.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> CLOSE = SynchedEntityData.defineId(RiftRemnant.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> TIER = SynchedEntityData.defineId(RiftRemnant.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> POWER = SynchedEntityData.defineId(RiftRemnant.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> CELL = SynchedEntityData.defineId(RiftRemnant.class, EntityDataSerializers.LONG);
    /** True for a Rift that was over half grown: it does not close; it stays, with all its dangers, until sealed. */
    private static final EntityDataAccessor<Boolean> PERSIST = SynchedEntityData.defineId(RiftRemnant.class, EntityDataSerializers.BOOLEAN);

    /** Exact closing progress on the server (the synced copy is only sent when it has moved a little). */
    private float closeServer = 0f, lastSent = -1f;
    private boolean collapseSounded = false;
    /** Client: the synced value, smoothed. */
    private float closeShown = 0f, closePrev = 0f;

    public RiftRemnant(EntityType<? extends RiftRemnant> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(G0, 0.5f);
        b.define(CLOSE, 0f);
        b.define(TIER, 0);
        b.define(POWER, 1);
        b.define(CELL, 0L);
        b.define(PERSIST, false);
    }

    public long cellKey() { return entityData.get(CELL); }
    public float g0() { return entityData.get(G0); }
    public int tierIndex() { return entityData.get(TIER); }
    public int power() { return entityData.get(POWER); }
    public boolean persistent() { return entityData.get(PERSIST); }
    public float closeShown(float partial) { return Mth.lerp(partial, closePrev, closeShown); }

    /** How grown the Rift still is. */
    public float growthNow() {
        float close = level().isClientSide ? closeShown : closeServer;
        return g0() * (1f - close);
    }

    // ------------------------------------------------------------------ creating, finding and reviving
    public static void spawn(ServerLevel sl, long cell, Vec3 center, float g0, int tier, int power, boolean persistent) {
        RiftRemnant e = StarForge.REMNANT.get().create(sl);
        if (e == null) return;
        e.moveTo(center.x, center.y, center.z, 0f, 0f);
        e.entityData.set(G0, g0);
        e.entityData.set(TIER, tier);
        e.entityData.set(POWER, power);
        e.entityData.set(CELL, cell);
        e.entityData.set(PERSIST, persistent);
        sl.addFreshEntity(e);
    }

    public static List<RiftRemnant> find(ServerLevel sl, long cell) {
        net.minecraft.world.level.ChunkPos cp = new net.minecraft.world.level.ChunkPos(cell);
        double x0 = cp.x * (double) RiftNetwork.CELL, z0 = cp.z * (double) RiftNetwork.CELL;
        AABB box = new AABB(x0 - 8, sl.getMinBuildHeight() - 8, z0 - 8, x0 + RiftNetwork.CELL + 8, sl.getMaxBuildHeight() + 260, z0 + RiftNetwork.CELL + 8);
        return sl.getEntitiesOfClass(RiftRemnant.class, box, r -> r.cellKey() == cell);
    }

    /** A machine appeared in the area: take the Rift back from the remnant, from wherever it had got to. */
    public static void revive(ServerLevel sl, long cell) {
        List<RiftRemnant> list = find(sl, cell);
        if (list.isEmpty()) return;
        RiftSavedData data = RiftSavedData.get(sl);
        RiftSavedData.State st = data.state(cell);
        for (RiftRemnant r : list) {
            st.growth = Math.max(st.growth, r.growthNow());
            r.discard();
        }
        st.sent = -1f;
        data.setDirty();
    }

    public static int clear(ServerLevel sl, long cell) {
        List<RiftRemnant> list = find(sl, cell);
        for (RiftRemnant r : list) r.discard();
        return list.size();
    }

    // ------------------------------------------------------------------ closing
    private float durationTicks() {
        double decayMul = Math.max(0.01, RiftNetwork.decayMul());
        return (float) Math.max(100.0, Config.RIFT_CLOSE_SECONDS.get() * 20.0 * Math.max(0.25f, g0()) / decayMul);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            closePrev = closeShown;
            closeShown += (entityData.get(CLOSE) - closeShown) * 0.25f;
            return;
        }
        if (entityData.get(PERSIST) && level() instanceof ServerLevel psl) {
            // held open: growth lives in the saved state, so commands and the seal work on it. The Rift goes on living.
            RiftSavedData data = RiftSavedData.get(psl);
            RiftSavedData.State st = data.state(cellKey());
            long now = psl.getGameTime();
            if (now < st.sealUntil) { RiftNetwork.sealStep(st, now); data.setDirty(); }
            float g = st.growth;
            if (g < RiftGeom.PERSIST - 0.001f) {                    // no longer held open (sealed, or set lower): it starts to close from here
                entityData.set(PERSIST, false);
                entityData.set(G0, Math.max(g, 0.02f));
                closeServer = 0f;
                lastSent = -1f;
                st.growth = 0f;
                data.setDirty();
                return;
            }
            st.persistentUntil = now + 5;
            if (Math.abs(g - entityData.get(G0)) >= 0.002f) entityData.set(G0, g);
            RiftNetwork.effects(psl, cellKey(), position());
            return;
        }
        closeServer += 1f / durationTicks();
        if (closeServer >= 1f) {
            discard();
            return;
        }
        if (Math.abs(closeServer - lastSent) >= 0.002f) {
            lastSent = closeServer;
            entityData.set(CLOSE, closeServer);
        }
        if (!collapseSounded && closeServer > 0.88f) {                 // the portal is about to shut: the collapse
            collapseSounded = true;
            level().playSound(null, getX(), getY() - RiftGeom.ALT + 40, getZ(), StarForge.SND_RIFT_COLLAPSE.get(), SoundSource.AMBIENT, 1.4f, 1.0f);
        }
    }

    // ------------------------------------------------------------------ it is just an effect: not solid, not hittable, always drawn
    @Override public boolean isPickable() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean isInvulnerable() { return true; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }

    @Override
    public AABB getBoundingBoxForCulling() {
        return new AABB(getX() - 700, getY() - 60, getZ() - 700, getX() + 700, getY() + 60, getZ() + 700);
    }

    @Override
    public boolean shouldRender(double x, double y, double z) {
        double dx = getX() - x, dz = getZ() - z;
        return dx * dx + dz * dz < 900.0 * 900.0;
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level().isClientSide) ClientRifts.addRemnant(this);
    }

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        if (level().isClientSide) ClientRifts.removeRemnant(this);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag t) {
        t.putFloat("G0", g0());
        t.putFloat("Close", closeServer);
        t.putInt("Tier", tierIndex());
        t.putInt("Power", power());
        t.putLong("Cell", cellKey());
        t.putBoolean("Sounded", collapseSounded);
        t.putBoolean("Persist", entityData.get(PERSIST));
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag t) {
        entityData.set(G0, t.getFloat("G0"));
        entityData.set(TIER, t.getInt("Tier"));
        entityData.set(POWER, Math.max(1, t.getInt("Power")));
        entityData.set(CELL, t.getLong("Cell"));
        closeServer = t.getFloat("Close");
        collapseSounded = t.getBoolean("Sounded");
        entityData.set(PERSIST, t.getBoolean("Persist"));
        entityData.set(CLOSE, closeServer);
        lastSent = closeServer;
        closeShown = closePrev = closeServer;
    }
}
