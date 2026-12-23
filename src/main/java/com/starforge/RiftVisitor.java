package com.starforge;

import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A Rift Visitor: a creature from the other world, come through a Rift that has opened wide. A drifting black-hole eye trailing
 * tentacles. It slips out of a crack near you, hunts the nearest player, touches to hurt and darken, and goes back after a while (or
 * when the Rift closes). It cannot pass through walls. Drops Star Shards.
 */
public class RiftVisitor extends Mob {
    private long cellKey = 0L;
    private boolean retracting = false;
    private int retractTicks = 0, attackCd = 60;
    private int lifeTicks = 2400 + (int) (Math.random() * 1800);

    public RiftVisitor(EntityType<? extends RiftVisitor> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.xpReward = 15;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 24.0)
                .add(Attributes.FOLLOW_RANGE, 48.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.3)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 5.0);
    }

    public long cellKey() { return cellKey; }


    /** One visitor comes out of a crack near a player under the Rift. */
    public static boolean trySpawn(ServerLevel sl, long cell, Vec3 center, float growth, boolean force) {
        double reach = force ? 400 : Math.min(RiftGeom.skyReach(growth) * 0.9, 200);
        List<ServerPlayer> near = sl.getPlayers(p -> !p.isSpectator() && Math.hypot(p.getX() - center.x, p.getZ() - center.z) <= reach);
        if (near.isEmpty()) return false;
        Player p = near.get(sl.random.nextInt(near.size()));
        double[] spot = RiftSpots.crackSpot(sl, cell, center, growth, p, force, 20, 50);
        if (spot == null) return false;
        RiftVisitor v = StarForge.VISITOR.get().create(sl);
        if (v == null) return false;
        v.moveTo(spot[0], spot[1], spot[2], sl.random.nextFloat() * 360f, 0f);
        v.cellKey = cell;
        sl.addFreshEntity(v);
        sl.playSound(null, spot[0], p.getY() + 20, spot[2], StarForge.SND_TENDRIL_AMBIENT.get(), SoundSource.HOSTILE, 2.0f, 1.5f);
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && level() instanceof ServerLevel sl) serverTick(sl);
        else if (level().isClientSide && random.nextInt(4) == 0)
            level().addParticle(ParticleTypes.REVERSE_PORTAL, getX() + (random.nextDouble() - 0.5), getY() + 0.6 + (random.nextDouble() - 0.5), getZ() + (random.nextDouble() - 0.5), 0, 0.02, 0);
    }

    private void serverTick(ServerLevel sl) {
        if (!retracting && (!RiftNetwork.open(sl, cellKey) || tickCount > lifeTicks)) retracting = true;
        if (retracting) {                                   // back up into the crack
            retractTicks++;
            move(MoverType.SELF, new Vec3(0, Math.min(0.9, 0.15 + retractTicks * 0.02), 0));
            if (retractTicks % 10 == 0) sl.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY() + 0.5, getZ(), 6, 0.4, 0.4, 0.4, 0.05);
            if (retractTicks > 160) {
                sl.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY() + 0.5, getZ(), 30, 0.6, 0.6, 0.6, 0.2);
                discard();
            }
            return;
        }
        Player target = sl.getNearestPlayer(getX(), getY(), getZ(), 40, EntitySelector.NO_SPECTATORS);
        Vec3 vel;
        if (target != null) {
            Vec3 d = target.position().add(0, 2.4, 0).subtract(position());
            double dist = d.length(), sp = dist > 12 ? 0.20 : 0.13;
            if (attackCd <= 8 && dist < 7) sp = 0.26;       // a quick lunge
            vel = dist > 0.5 ? d.scale(Math.min(sp, dist) / dist) : Vec3.ZERO;
            setYRot((float) (Mth.atan2(d.z, d.x) * 57.2958 - 90.0));
        } else {
            vel = new Vec3(Math.cos(tickCount * 0.02 + cellKey) * 0.03, 0, Math.sin(tickCount * 0.017 + cellKey) * 0.03);
        }
        move(MoverType.SELF, vel.add(0, Math.sin(tickCount * 0.15) * 0.02, 0));
        if (attackCd > 0) {
            attackCd--;
        } else if (target != null && target.distanceToSqr(this) < 4.5) {
            target.hurt(damageSources().mobAttack(this), (float) (double) Config.VISITOR_DAMAGE.get());
            target.knockback(0.8, getX() - target.getX(), getZ() - target.getZ());
            if (!target.isCreative()) target.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 80, 0));
            sl.playSound(null, getX(), getY(), getZ(), StarForge.SND_TENDRIL_ATTACK.get(), SoundSource.HOSTILE, 1.2f, 1.6f);
            attackCd = 40;
        }
    }

    @Override public void travel(Vec3 v) {}
    @Override public void checkDespawn() {}
    @Override public boolean removeWhenFarAway(double d) { return false; }
    @Override public boolean isPersistenceRequired() { return true; }

    @Override
    public boolean isInvulnerableTo(DamageSource s) {
        return super.isInvulnerableTo(s) || s.is(DamageTypeTags.IS_FIRE) || s.is(DamageTypes.IN_WALL) || s.is(DamageTypes.FALL) || s.is(DamageTypes.DROWN);
    }

    @Override
    public boolean shouldRender(double x, double y, double z) {
        double dx = getX() - x, dz = getZ() - z;
        return dx * dx + dz * dz < 400.0 * 400.0;
    }

    @Override protected SoundEvent getAmbientSound() { return StarForge.SND_TENDRIL_AMBIENT.get(); }
    @Override protected SoundEvent getHurtSound(DamageSource s) { return StarForge.SND_TENDRIL_HURT.get(); }
    @Override protected SoundEvent getDeathSound() { return StarForge.SND_TENDRIL_DEATH.get(); }
    @Override public float getVoicePitch() { return 1.6f; }
    @Override protected float getSoundVolume() { return 1.4f; }
    @Override public int getAmbientSoundInterval() { return 140; }

    @Override
    public void addAdditionalSaveData(CompoundTag t) {
        super.addAdditionalSaveData(t);
        t.putLong("Cell", cellKey);
        t.putBoolean("Retracting", retracting);
        t.putInt("Life", lifeTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag t) {
        super.readAdditionalSaveData(t);
        cellKey = t.getLong("Cell");
        retracting = t.getBoolean("Retracting");
        if (t.contains("Life")) lifeTicks = t.getInt("Life");
    }
}
