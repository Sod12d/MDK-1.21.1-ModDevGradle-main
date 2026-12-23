package com.starforge;

import java.util.List;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A Rift Tendril: a huge thing that unspools out of a grown Rift, slowly reaches down to the ground and hunts
 * players. The entity is the TIP; the rest is drawn as a long writhing rope up to its anchor in the Rift.
 */
public class RiftTendril extends Mob {
    private static final EntityDataAccessor<Float> AX = SynchedEntityData.defineId(RiftTendril.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> AY = SynchedEntityData.defineId(RiftTendril.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> AZ = SynchedEntityData.defineId(RiftTendril.class, EntityDataSerializers.FLOAT);
    /** Counts down from 14 after a strike so the client can flare the tip. */
    private static final EntityDataAccessor<Integer> STRIKE = SynchedEntityData.defineId(RiftTendril.class, EntityDataSerializers.INT);
    /** How thick it is (grows with the Rift). */
    private static final EntityDataAccessor<Float> GIRTH = SynchedEntityData.defineId(RiftTendril.class, EntityDataSerializers.FLOAT);

    private long cellKey = 0L;
    private boolean retracting = false;
    private int retractTicks = 0;
    /** How long it stays before pulling itself back (90 to 150 seconds). */
    private int lifeTicks = 1800 + (int) (Math.random() * 1200);
    private int attackCd = 40;

    public RiftTendril(EntityType<? extends RiftTendril> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
        this.xpReward = 20;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 60.0)
                .add(Attributes.FOLLOW_RANGE, 64.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.MOVEMENT_SPEED, 0.2)
                .add(Attributes.ATTACK_DAMAGE, 6.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(AX, 0f);
        b.define(AY, 0f);
        b.define(AZ, 0f);
        b.define(STRIKE, 0);
        b.define(GIRTH, 1f);
    }

    public long cellKey() { return cellKey; }

    /** Pull back up into the sky and disappear. */
    public void retract() { retracting = true; }
    public double anchorX() { return entityData.get(AX); }
    public double anchorY() { return entityData.get(AY); }
    public double anchorZ() { return entityData.get(AZ); }
    public int strike() { return entityData.get(STRIKE); }
    public float girth() { return entityData.get(GIRTH); }

    private void init(long cell, double ax, double ay, double az, float girth) {
        cellKey = cell;
        entityData.set(AX, (float) ax);
        entityData.set(AY, (float) ay);
        entityData.set(AZ, (float) az);
        entityData.set(GIRTH, girth);
    }

    // ------------------------------------------------------------------ spawning (called by RiftNetwork)
    /** Picks a player under the Rift and lets a tendril start unspooling above a spot near them. */
    public static boolean trySpawn(ServerLevel sl, long cell, Vec3 center, float skyReach, float growth,
            List<RiftTendril> existing, boolean force) {
        double reach = Math.min(skyReach * 0.95, 220.0);
        List<ServerPlayer> near = sl.getPlayers(p -> !p.isSpectator()
                && (force || Math.hypot(p.getX() - center.x, p.getZ() - center.z) <= reach));
        if (near.isEmpty()) return false;
        Player p = near.get(sl.random.nextInt(near.size()));
        int close = 0;
        for (RiftTendril t : existing) if (t.distanceToSqr(p) < 56 * 56) close++;
        if (!force && close >= 1) return false;

        // a spot on the cracks whose place on the ground is 18 to 55 blocks from the player: the tendril comes down out of it
        double[] spot = RiftSpots.crackSpot(sl, cell, center, growth, p, force, 18, 55);
        if (spot == null) return false;
        double bx = spot[0], by = spot[1], bz = spot[2];

        RiftTendril t = StarForge.TENDRIL.get().create(sl);
        if (t == null) return false;
        t.moveTo(bx, by, bz, sl.random.nextFloat() * 360f, 0f);
        t.init(cell, bx, by, bz, 0.8f + 1.4f * growth);
        sl.addFreshEntity(t);
        sl.playSound(null, bx, p.getY() + 20, bz, StarForge.SND_TENDRIL_AMBIENT.get(), SoundSource.HOSTILE, 2.0f, 0.6f);
        return true;
    }

    // ------------------------------------------------------------------ behaviour
    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            clientTick();
        } else if (level() instanceof ServerLevel sl) {
            serverTick(sl);
        }
    }

    private void serverTick(ServerLevel sl) {
        // they come and go: when the Rift closes, loses its machines, shrinks too small, or after their time is up, they retract
        if (!retracting && (!RiftNetwork.open(sl, cellKey) || tickCount > lifeTicks)) retracting = true;
        if (retracting) {
            retractTicks++;
            setPos(getX(), getY() + Math.min(1.2, 0.2 + retractTicks * 0.02), getZ());      // drawn back up into the sky
            if (getY() >= anchorY() - 6 || retractTicks > 900) {
                sl.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY(), getZ(), 24, 0.6, 1.0, 0.6, 0.1);
                discard();
            }
            return;
        }

        Player target = sl.getNearestPlayer(getX(), getY(), getZ(), 28, EntitySelector.NO_SPECTATORS);
        int gx = Mth.floor(getX()), gz = Mth.floor(getZ());
        double ground = sl.hasChunk(gx >> 4, gz >> 4) ? sl.getHeight(Heightmap.Types.MOTION_BLOCKING, gx, gz) : getY();
        double wantY = ground + 2.2 + Math.sin(tickCount * 0.05) * 0.8;
        double dy = wantY - getY();
        double vy = dy < 0 ? Mth.clamp(dy * 0.03, -0.9, -0.12) : Mth.clamp(dy * 0.08, 0.0, 0.5);

        double vx = 0, vz = 0;
        boolean low = dy > -25;                            // only hunt once it has come down close to the ground
        if (low && target != null) {
            double ddx = target.getX() - getX(), ddz = target.getZ() - getZ();
            double len = Math.max(0.001, Math.hypot(ddx, ddz));
            double sp = 0.06 + 0.04 * Math.min(1.0, entityData.get(GIRTH) / 2.0);
            if (attackCd <= 6 && len < 8) sp *= 1.8;       // a short lunge
            if (len > 1.2) { vx = ddx / len * sp; vz = ddz / len * sp; }
        } else if (low) {
            vx = Math.cos(tickCount * 0.011 + cellKey) * 0.03;
            vz = Math.sin(tickCount * 0.013 + cellKey) * 0.03;
        }
        double ox = getX() - anchorX(), oz = getZ() - anchorZ(), od = Math.hypot(ox, oz);   // tethered to its anchor
        if (od > 45) { vx -= ox / od * 0.12; vz -= oz / od * 0.12; }
        setPos(getX() + vx, getY() + vy, getZ() + vz);
        setYRot(getYRot() + 2f);

        if (entityData.get(STRIKE) > 0) entityData.set(STRIKE, entityData.get(STRIKE) - 1);
        if (attackCd > 0) {
            attackCd--;
        } else {
            for (Player p : sl.getEntitiesOfClass(Player.class, getBoundingBox().inflate(1.3), EntitySelector.NO_SPECTATORS)) {
                p.hurt(damageSources().mobAttack(this), (float) (double) Config.TENDRIL_DAMAGE.get());
                p.knockback(1.1, getX() - p.getX(), getZ() - p.getZ());
                if (!p.isCreative()) {
                    p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 1));
                    p.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 60, 0));
                }
                entityData.set(STRIKE, 14);
                attackCd = 50;
                sl.playSound(null, getX(), getY(), getZ(), StarForge.SND_TENDRIL_ATTACK.get(), SoundSource.HOSTILE, 1.4f, 0.9f + random.nextFloat() * 0.2f);
                sl.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY(), getZ(), 20, 0.5, 0.5, 0.5, 0.2);
            }
        }
    }

    private void clientTick() {
        if (random.nextInt(2) == 0)
            level().addParticle(ParticleTypes.REVERSE_PORTAL, getX() + (random.nextDouble() - 0.5), getY() + (random.nextDouble() - 0.5),
                    getZ() + (random.nextDouble() - 0.5), 0, 0.06, 0);
        if (random.nextInt(6) == 0)
            level().addParticle(ParticleTypes.WITCH, getX() + (random.nextDouble() - 0.5) * 2, getY() - random.nextDouble() * 2,
                    getZ() + (random.nextDouble() - 0.5) * 2, 0, -0.02, 0);
        ShakeState.rumble(0.05f * ShakeState.attenuation(level(), blockPosition(), 24.0));
    }

    // ------------------------------------------------------------------ it is huge, floaty and ignores physics
    @Override public void travel(Vec3 v) {}
    @Override public boolean isPushable() { return false; }
    @Override public void push(Entity e) {}
    @Override public void push(double x, double y, double z) {}
    @Override public void checkDespawn() {}
    @Override public boolean removeWhenFarAway(double d) { return false; }
    @Override public boolean isPersistenceRequired() { return true; }

    @Override
    public boolean isInvulnerableTo(DamageSource s) {
        return super.isInvulnerableTo(s) || s.is(DamageTypeTags.IS_FIRE) || s.is(DamageTypes.IN_WALL)
                || s.is(DamageTypes.FALL) || s.is(DamageTypes.DROWN) || s.is(DamageTypes.CRAMMING) || s.is(DamageTypes.FLY_INTO_WALL);
    }

    /** The drawn rope reaches far above the tip: widen the culling box so it never blinks out. */
    @Override
    public AABB getBoundingBoxForCulling() {
        double ay = anchorY();
        if (ay < getY() + 4) return super.getBoundingBoxForCulling();
        double ax = anchorX(), az = anchorZ();
        return new AABB(Math.min(getX(), ax) - 8, getY() - 4, Math.min(getZ(), az) - 8,
                Math.max(getX(), ax) + 8, ay + 4, Math.max(getZ(), az) + 8);
    }

    @Override
    public boolean shouldRender(double x, double y, double z) {
        double dx = getX() - x, dz = getZ() - z;
        return dx * dx + dz * dz < 600.0 * 600.0;
    }

    @Override protected SoundEvent getAmbientSound() { return StarForge.SND_TENDRIL_AMBIENT.get(); }
    @Override protected SoundEvent getHurtSound(DamageSource s) { return StarForge.SND_TENDRIL_HURT.get(); }
    @Override protected SoundEvent getDeathSound() { return StarForge.SND_TENDRIL_DEATH.get(); }
    @Override protected float getSoundVolume() { return 2.0f; }
    @Override public int getAmbientSoundInterval() { return 120; }

    @Override
    public void addAdditionalSaveData(CompoundTag t) {
        super.addAdditionalSaveData(t);
        t.putLong("Cell", cellKey);
        t.putFloat("AX", entityData.get(AX));
        t.putFloat("AY", entityData.get(AY));
        t.putFloat("AZ", entityData.get(AZ));
        t.putFloat("Girth", entityData.get(GIRTH));
        t.putBoolean("Retracting", retracting);
        t.putInt("Life", lifeTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag t) {
        super.readAdditionalSaveData(t);
        init(t.getLong("Cell"), t.getFloat("AX"), t.getFloat("AY"), t.getFloat("AZ"), t.contains("Girth") ? t.getFloat("Girth") : 1f);
        retracting = t.getBoolean("Retracting");
        if (t.contains("Life")) lifeTicks = t.getInt("Life");
    }
}
