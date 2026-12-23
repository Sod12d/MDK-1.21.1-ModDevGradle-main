package com.starforge;

import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A star falling out of a crack. The entity sits on the ground where it will land; the falling head is drawn by the renderer from a
 * start offset high in the sky. For a few seconds the landing spot glows on the ground and a whistle falls out of the sky, then it lands:
 * a blast that hurts what is close, a scatter of Rift Scars, and Star Shards to pick up from the crater.
 */
public class RiftMeteor extends Entity {
    public static final int FALL = 70;
    public static final int END = 92;
    private static final EntityDataAccessor<Float> SX = SynchedEntityData.defineId(RiftMeteor.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SY = SynchedEntityData.defineId(RiftMeteor.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SZ = SynchedEntityData.defineId(RiftMeteor.class, EntityDataSerializers.FLOAT);

    public RiftMeteor(EntityType<? extends RiftMeteor> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(SX, 0f);
        b.define(SY, 100f);
        b.define(SZ, 0f);
    }

    public float sx() { return entityData.get(SX); }
    public float sy() { return entityData.get(SY); }
    public float sz() { return entityData.get(SZ); }

    /** A star near a player under the Rift. With force it ignores the usual limits. */
    public static boolean spawnNear(ServerLevel sl, Vec3 c, float g, boolean force) {
        double reach = force ? 400 : Math.min(RiftGeom.skyReach(g) * 0.9, 200);
        List<ServerPlayer> ps = sl.getPlayers(p -> !p.isSpectator() && Math.hypot(p.getX() - c.x, p.getZ() - c.z) <= reach);
        if (ps.isEmpty()) return false;
        ServerPlayer p = ps.get(sl.random.nextInt(ps.size()));
        double ang = sl.random.nextDouble() * Math.PI * 2, dist = 18 + sl.random.nextDouble() * 27;
        double x = p.getX() + Math.cos(ang) * dist, z = p.getZ() + Math.sin(ang) * dist;
        if (!sl.hasChunk(Mth.floor(x) >> 4, Mth.floor(z) >> 4)) return false;
        int gy = sl.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
        double anchorY = force ? Math.max(c.y + RiftDome.heightAt((float) Math.hypot(x - c.x, z - c.z)), gy + 120)
                : c.y + RiftDome.heightAt((float) Math.hypot(x - c.x, z - c.z));
        if (anchorY - gy < 60) return false;
        RiftMeteor m = StarForge.METEOR.get().create(sl);
        if (m == null) return false;
        m.moveTo(x, gy, z, 0f, 0f);
        m.entityData.set(SX, (float) ((sl.random.nextDouble() - 0.5) * 70));
        m.entityData.set(SY, (float) (anchorY - gy));
        m.entityData.set(SZ, (float) ((sl.random.nextDouble() - 0.5) * 70));
        sl.addFreshEntity(m);
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (tickCount == FALL) {
                ClientRifts.stormPulse(level().getGameTime());
                ShakeState.add(0.45f * ShakeState.attenuation(level(), blockPosition(), 90.0));
            }
            return;
        }
        if (!(level() instanceof ServerLevel sl)) return;
        if (tickCount == 1) {
            sl.playSound(null, getX(), getY() + 25, getZ(), StarForge.SND_RIFT_METEOR_FALL.get(), SoundSource.AMBIENT, 1.4f, 1.0f);
        } else if (tickCount == FALL) {
            impact(sl);
        } else if (tickCount >= END) {
            discard();
        }
    }

    private void impact(ServerLevel sl) {
        double x = getX(), y = getY(), z = getZ();
        sl.playSound(null, x, y + 4, z, StarForge.SND_RIFT_THUNDER.get(), SoundSource.AMBIENT, 1.6f, 0.7f);
        sl.sendParticles(ParticleTypes.EXPLOSION, x, y + 1, z, 3, 1.0, 0.5, 1.0, 0.0);
        sl.sendParticles(ParticleTypes.END_ROD, x, y + 1.5, z, 70, 2.0, 1.0, 2.0, 0.25);
        sl.sendParticles(ParticleTypes.REVERSE_PORTAL, x, y + 1, z, 40, 1.5, 0.8, 1.5, 0.3);
        AABB box = new AABB(x - 4.5, y - 2, z - 4.5, x + 4.5, y + 5, z + 4.5);
        List<LivingEntity> hit = sl.getEntitiesOfClass(LivingEntity.class, box, e -> e.isAlive() && !(e instanceof RiftVisitor) && !(e instanceof RiftTendril));
        for (LivingEntity e : hit) e.hurt(sl.damageSources().explosion(null, null), (float) (double) Config.STARFALL_DAMAGE.get());
        // the crater: scars in a ring, and shards to collect
        if (Config.VOID_GROWTH.get()) {
            int cx = Mth.floor(x), cz = Mth.floor(z);
            RiftScarBlock.tryPlace(sl, cx, cz);
            int[][] ring = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
            for (int[] r : ring) if (sl.random.nextFloat() < 0.7f) RiftScarBlock.tryPlace(sl, cx + r[0], cz + r[1]);
        }
        int n = 1 + sl.random.nextInt(3);
        ItemEntity item = new ItemEntity(sl, x, y + 1.2, z, new ItemStack(StarForge.STAR_SHARD.get(), n));
        item.setDeltaMovement((sl.random.nextDouble() - 0.5) * 0.2, 0.3, (sl.random.nextDouble() - 0.5) * 0.2);
        sl.addFreshEntity(item);
    }

    @Override public boolean isPickable() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean isInvulnerable() { return true; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }

    @Override
    public AABB getBoundingBoxForCulling() {
        return new AABB(getX() - 90, getY() - 4, getZ() - 90, getX() + 90, getY() + sy() + 4, getZ() + 90);
    }

    @Override
    public boolean shouldRender(double x, double y, double z) {
        double dx = getX() - x, dz = getZ() - z;
        return dx * dx + dz * dz < 700.0 * 700.0;
    }

    @Override protected void addAdditionalSaveData(CompoundTag t) {}
    @Override protected void readAdditionalSaveData(CompoundTag t) {}
}
