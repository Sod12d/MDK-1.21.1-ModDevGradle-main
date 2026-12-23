package com.starforge;

import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * A bolt of a Rift storm. The entity sits on the ground where it will strike. For about a second it only telegraphs (a ring of
 * light closing in on the spot, a rising whine), then the bolt strikes down from its crack (the anchor high above) for a moment.
 * The damage lands at the instant of the strike, so anyone who sees the ring and moves is safe.
 */
public class RiftBolt extends Entity {
    public static final int STRIKE_AT = 26;
    public static final int END_AT = 42;
    private static final EntityDataAccessor<Float> AY = SynchedEntityData.defineId(RiftBolt.class, EntityDataSerializers.FLOAT);

    public RiftBolt(EntityType<? extends RiftBolt> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(AY, 0f);
    }

    public double anchorY() { return entityData.get(AY); }

    public static void spawn(ServerLevel sl, double x, double groundY, double z, double anchorY) {
        RiftBolt b = StarForge.BOLT.get().create(sl);
        if (b == null) return;
        b.moveTo(x, groundY, z, 0f, 0f);
        b.entityData.set(AY, (float) anchorY);
        sl.addFreshEntity(b);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (tickCount == STRIKE_AT) {
                ClientRifts.stormPulse(level().getGameTime());                     // the cracks flash
                ShakeState.add(0.35f * ShakeState.attenuation(level(), blockPosition(), 60.0));
            }
            return;
        }
        if (!(level() instanceof ServerLevel sl)) return;
        if (tickCount == 1) {
            sl.playSound(null, getX(), getY(), getZ(), StarForge.SND_RIFT_BOLT_CHARGE.get(), SoundSource.AMBIENT, 1.3f, 1.0f);
        } else if (tickCount == STRIKE_AT) {
            sl.playSound(null, getX(), getY() + 6, getZ(), StarForge.SND_RIFT_THUNDER.get(), SoundSource.AMBIENT, 1.4f, 0.9f + random.nextFloat() * 0.2f);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.5, getZ(), 40, 1.2, 0.6, 1.2, 0.4);
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY() + 0.5, getZ(), 25, 1.0, 0.5, 1.0, 0.2);
            AABB box = new AABB(getX() - 3.5, getY() - 1.5, getZ() - 3.5, getX() + 3.5, getY() + 6, getZ() + 3.5);
            List<LivingEntity> hit = sl.getEntitiesOfClass(LivingEntity.class, box, e -> e.isAlive() && !(e instanceof RiftTendril));
            for (LivingEntity e : hit) {
                e.hurt(sl.damageSources().lightningBolt(), (float) (double) Config.STORM_DAMAGE.get());
                if (Config.STORM_FIRE.get()) e.setRemainingFireTicks(80);
            }
        } else if (tickCount >= END_AT) {
            discard();
        }
    }

    @Override public boolean isPickable() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean isInvulnerable() { return true; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }

    @Override
    public AABB getBoundingBoxForCulling() {
        double top = Math.max(anchorY(), getY() + 4);
        return new AABB(getX() - 60, getY() - 4, getZ() - 60, getX() + 60, top + 4, getZ() + 60);
    }

    @Override
    public boolean shouldRender(double x, double y, double z) {
        double dx = getX() - x, dz = getZ() - z;
        return dx * dx + dz * dz < 700.0 * 700.0;
    }

    @Override protected void addAdditionalSaveData(CompoundTag t) {}
    @Override protected void readAdditionalSaveData(CompoundTag t) {}
}
