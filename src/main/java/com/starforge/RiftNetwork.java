package com.starforge;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server side: active Star Forges within the same 48x48 block area share one Rift.
 * The Rift's power is the sum of the machines' weights (Mk I = 1, Mk II = 2, Mk III = 4);
 * its level (0-4) gives every machine in the area a bonus to its output.
 *
 * The Rift also GROWS: while machines run, its growth (0..1, saved with the world) creeps up. Growth sets the portal's size,
 * how far the cracks have spread across the sky and how many Rift Tendrils reach down out of it.
 */
public final class RiftNetwork {
    public static final int CELL = 48;
    private static final int[] THRESHOLDS = {2, 5, 10, 18};
    /** Machines that are currently RUNNING, per area. */
    private static final Map<ResourceKey<Level>, Map<Long, Set<StarForgeBE>>> ACTIVE = new HashMap<>();
    /** Every machine that is loaded (running or not), per area. A Rift only exists while its area has a machine. */
    private static final Map<ResourceKey<Level>, Map<Long, Set<StarForgeBE>>> PRESENT = new HashMap<>();

    /** Dev override (see /starforge rift mode). */
    public enum Mode { AUTO, GROW, DECAY, HOLD }
    public static Mode mode = Mode.AUTO;
    /** Dev speed multipliers; negative = use the config value (see /starforge rift speed). */
    public static double devGrowth = -1, devDecay = -1;

    private RiftNetwork() {}

    public static long key(BlockPos p) {
        return ChunkPos.asLong(Math.floorDiv(p.getX(), CELL), Math.floorDiv(p.getZ(), CELL));
    }

    public static int levelOf(int power) {
        int level = 0;
        for (int t : THRESHOLDS) if (power >= t) level++;
        return level;
    }

    private static int weight(StarForgeBE be) {
        return 1 << be.tier().ordinal();
    }

    private static Set<StarForgeBE> set(Map<ResourceKey<Level>, Map<Long, Set<StarForgeBE>>> all, StarForgeBE be, boolean create) {
        Map<Long, Set<StarForgeBE>> cells = create
                ? all.computeIfAbsent(be.getLevel().dimension(), k -> new HashMap<>())
                : all.get(be.getLevel().dimension());
        if (cells == null) return null;
        return create ? cells.computeIfAbsent(key(be.getBlockPos()), k -> new HashSet<>())
                : cells.get(key(be.getBlockPos()));
    }

    private static Set<StarForgeBE> setOf(Map<ResourceKey<Level>, Map<Long, Set<StarForgeBE>>> all, ServerLevel level, long cellKey) {
        Map<Long, Set<StarForgeBE>> cells = all.get(level.dimension());
        if (cells == null) return Collections.emptySet();
        Set<StarForgeBE> s = cells.get(cellKey);
        return s == null ? Collections.emptySet() : s;
    }

    // ------------------------------------------------------------------ which machines exist
    /** A machine was loaded or placed (server). */
    public static void present(StarForgeBE be) {
        if (be.getLevel() == null || be.getLevel().isClientSide) return;
        set(PRESENT, be, true).add(be);
        if (be.getLevel() instanceof ServerLevel sl) RiftRemnant.revive(sl, key(be.getBlockPos()));   // a closing Rift is taken back
    }

    /** A machine was removed or its chunk unloaded (server). */
    public static void gone(StarForgeBE be) {
        if (be.getLevel() == null) return;
        Set<StarForgeBE> s = set(PRESENT, be, false);
        if (s != null) s.remove(be);
    }

    public static boolean hasMachines(ServerLevel level, long cellKey) {
        for (StarForgeBE m : setOf(PRESENT, level, cellKey)) if (!m.isRemoved()) return true;
        return false;
    }

    public static Set<StarForgeBE> loaded(ServerLevel level, long cellKey) {
        return setOf(PRESENT, level, cellKey);
    }

    public static Set<StarForgeBE> running(ServerLevel level, long cellKey) {
        return setOf(ACTIVE, level, cellKey);
    }

    /**
     * A machine block was broken. If it was the last one in its area, the Rift does not vanish: a RiftRemnant takes it over and
     * slowly closes it (cracks retract, portal shrinks, then it irises shut), and the tendrils retract.
     */
    public static void destroyed(ServerLevel level, BlockPos pos) {
        long k = key(pos);
        Set<StarForgeBE> here = setOf(PRESENT, level, k);
        for (StarForgeBE m : here)
            if (!m.isRemoved() && !m.getBlockPos().equals(pos)) return;
        RiftSavedData data = RiftSavedData.get(level);
        RiftSavedData.State st = data.peek(k);
        if (st == null || st.growth < 0.01f) return;
        int tier = 0;
        for (StarForgeBE m : here) tier = Math.max(tier, m.tier().ordinal());
        boolean persistent = st.growth >= RiftGeom.PERSIST;        // over half grown: it stays open; under: it closes slowly
        RiftRemnant.spawn(level, k, center(here, level), st.growth, tier, Math.max(1, totalPower(setOf(ACTIVE, level, k))), persistent);
        if (!persistent) st.growth = 0f;
        st.sent = -1f;
        data.setDirty();
    }

    // ------------------------------------------------------------------ running machines
    /** Returns true if this machine is the first one running in its area and the Rift is brand new (it is about to rip open). */
    public static boolean add(StarForgeBE be) {
        Set<StarForgeBE> s = set(ACTIVE, be, true);
        boolean first = s.isEmpty();
        s.add(be);
        refresh(s);
        float g = 0f;
        if (be.getLevel() instanceof ServerLevel sl) {
            g = RiftSavedData.get(sl).state(key(be.getBlockPos())).growth;
            for (StarForgeBE m : s) m.setRiftGrowth(g);
        }
        return first && g < 0.004f;
    }

    public static void remove(StarForgeBE be) {
        if (be.getLevel() == null) return;
        Set<StarForgeBE> s = set(ACTIVE, be, false);
        be.setRiftPower(0);
        if (s == null) return;
        s.remove(be);
        refresh(s);
    }

    private static void refresh(Set<StarForgeBE> s) {
        int power = totalPower(s);
        for (StarForgeBE m : s) m.setRiftPower(power);
    }

    private static int totalPower(Set<StarForgeBE> s) {
        int power = 0;
        for (StarForgeBE m : s) power += weight(m);
        return power;
    }

    /** True while at least one machine in the area is running. */
    public static boolean alive(ServerLevel level, long cellKey) {
        return !setOf(ACTIVE, level, cellKey).isEmpty();
    }

    public static float growth(ServerLevel level, long cellKey) {
        return RiftSavedData.get(level).state(cellKey).growth;
    }

    /** A Rift stays "open" (tendrils keep hunting) while the area has a machine and it is running or still more than a sliver grown. */
    public static boolean open(ServerLevel level, long cellKey) {
        RiftSavedData.State held = RiftSavedData.get(level).peek(cellKey);
        if (held != null && held.persistentUntil >= level.getGameTime()) return true;        // held open by a remnant: no machine needed
        if (!hasMachines(level, cellKey)) return false;
        if (alive(level, cellKey)) return true;
        RiftSavedData.State st = RiftSavedData.get(level).peek(cellKey);
        return st != null && st.growth >= 0.05f;
    }

    public static int power(ServerLevel level, long cellKey) {
        return Math.max(1, totalPower(setOf(ACTIVE, level, cellKey)));
    }

    public static void clear() {
        ACTIVE.clear();
        PRESENT.clear();
        mode = Mode.AUTO;
        devGrowth = -1;
        devDecay = -1;
    }

    // ------------------------------------------------------------------ speeds
    public static double growthMul() { return devGrowth >= 0 ? devGrowth : Config.DEV_GROWTH.get(); }
    public static double decayMul() { return devDecay >= 0 ? devDecay : Config.DEV_DECAY.get(); }

    /** Growth gained per tick by a Rift of this power. */
    public static float growStep(int power) {
        double hours = Config.RIFT_HOURS.get();
        if (hours <= 0) return 1f;
        return (float) (Math.sqrt(Math.max(1, power)) * growthMul() / (hours * 72000.0));
    }

    /** Growth lost per tick while shrinking. (With decay switched off in the config, the dev DECAY mode assumes 6 hours.) */
    public static float decayStep() {
        double h = Config.RIFT_DECAY_HOURS.get();
        if (h <= 0) h = 6.0;
        return (float) (decayMul() / (h * 72000.0));
    }

    // ------------------------------------------------------------------ growth + tendrils (running machines)
    /** Called every server tick by every running machine; only the area's "leader" machine does the work. */
    public static void tick(StarForgeBE be) {
        if (!(be.getLevel() instanceof ServerLevel sl)) return;
        Set<StarForgeBE> s = set(ACTIVE, be, false);
        if (s == null || s.isEmpty()) return;
        StarForgeBE lead = null;
        for (StarForgeBE m : s)
            if (!m.isRemoved() && (lead == null || m.getBlockPos().asLong() < lead.getBlockPos().asLong())) lead = m;
        if (lead != be) return;

        long now = sl.getGameTime();
        long key = key(be.getBlockPos());
        RiftSavedData data = RiftSavedData.get(sl);
        RiftSavedData.State st = data.state(key);
        int power = totalPower(s);

        // while nothing ran here (and the chunk was unloaded) the Rift slowly closed
        double decayHours = Config.RIFT_DECAY_HOURS.get();
        if (mode == Mode.AUTO && st.lastActive != Long.MIN_VALUE && now - st.lastActive > 40 && decayHours > 0 && st.growth < RiftGeom.PERSIST) {
            st.growth = Math.max(0f, st.growth - (float) ((now - st.lastActive) * decayMul() / (decayHours * 72000.0)));
        }
        st.lastActive = now;

        if (now < st.sealUntil) {
            sealStep(st, now);                                              // sealed: it closes, whatever the machines do
        } else {
            switch (mode) {
                case HOLD -> {}
                case DECAY -> st.growth = Math.max(0f, st.growth - decayStep());
                default -> st.growth = Math.min(1f, st.growth + growStep(power));      // one Mk I forge: riftHoursToFull hours; more power is faster
            }
        }
        data.setDirty();

        if (Math.abs(st.growth - st.sent) >= 0.002f || now % 200 == 0) {
            st.sent = st.growth;
            for (StarForgeBE m : s) m.setRiftGrowth(st.growth);
        }

        effects(sl, key, center(s, sl));
    }

    // ------------------------------------------------------------------ what a Rift does to the world
    /**
     * Everything a grown Rift does: tendrils, storms, falling stars, visitors and ground scars. Called by whatever is looking after the
     * Rift this tick (a running machine, a switched-off one, or the remnant of a Rift held open with no machine at all); the guard
     * makes sure it only runs once per tick.
     */
    public static void effects(ServerLevel sl, long key, Vec3 c) {
        RiftSavedData.State st = RiftSavedData.get(sl).peek(key);
        if (st == null) return;
        long now = sl.getGameTime();
        if (st.lastEffect == now) return;
        st.lastEffect = now;
        float g = st.growth;
        if (g < 0.25f) return;
        if (now - st.lastSpawnTry >= 400) {                          // a tendril comes at most every 20 seconds or so
            st.lastSpawnTry = now;
            spawnTendrils(sl, key, c, g);
        }
        if (Config.STORMS.get() && g >= 0.5f) tickStorm(sl, c, st, now);
        if (g >= 0.7f) tickStarfall(sl, c, st, now);
        if (g >= 0.75f) tickVisitors(sl, key, c, st, now);
        if (g >= 0.6f && Config.VOID_GROWTH.get() && now - st.lastScar >= 60) {
            st.lastScar = now;
            growScars(sl, key, c, g);
        }
    }

    /** Once a Rift is over half grown it has storms: a spell of a few seconds in which bolts strike near the players beneath it. */
    private static void tickStorm(ServerLevel sl, Vec3 c, RiftSavedData.State st, long now) {
        if (st.nextStorm < 0) st.nextStorm = now + 600 + sl.random.nextInt(600);                 // the first one comes 30 to 60 seconds in
        if (now >= st.stormUntil && now >= st.nextStorm) {
            st.stormUntil = now + 140 + sl.random.nextInt(120);                                  // it lasts 7 to 13 seconds
            st.nextStrike = now + 20;
            st.nextStorm = st.stormUntil + (long) ((1200 + sl.random.nextInt(1200)) * (1.5f - st.growth));   // then 1 to 2 minutes of calm (less when bigger)
        }
        if (now < st.stormUntil && now >= st.nextStrike) {
            st.nextStrike = now + 24 + sl.random.nextInt(24);
            strike(sl, c, st.growth);
        }
    }

    /** One bolt: near a player under the Rift (sometimes close, usually 10 to 30 blocks away), from the crack above the spot. */
    private static boolean strike(ServerLevel sl, Vec3 c, float g) {
        double reach = Math.min(RiftGeom.skyReach(g) * 0.9, 200);
        List<ServerPlayer> ps = sl.getPlayers(p -> !p.isSpectator() && Math.hypot(p.getX() - c.x, p.getZ() - c.z) <= reach);
        if (ps.isEmpty()) return false;
        ServerPlayer p = ps.get(sl.random.nextInt(ps.size()));
        double ang = sl.random.nextDouble() * Math.PI * 2, dist = sl.random.nextFloat() < 0.4f ? 2 + sl.random.nextDouble() * 6 : 10 + sl.random.nextDouble() * 20;
        double x = p.getX() + Math.cos(ang) * dist, z = p.getZ() + Math.sin(ang) * dist;
        if (!sl.hasChunk(Mth.floor(x) >> 4, Mth.floor(z) >> 4)) return false;
        int gy = sl.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
        double anchorY = c.y + RiftDome.heightAt((float) Math.hypot(x - c.x, z - c.z));
        if (anchorY - gy < 40) return false;                       // too near the horizon: the crack is not above it
        RiftBolt.spawn(sl, x, gy, z, anchorY);
        return true;
    }

    /** Over 70%: now and then a star falls out of a crack near a player. */
    private static void tickStarfall(ServerLevel sl, Vec3 c, RiftSavedData.State st, long now) {
        if (st.nextMeteor < 0) st.nextMeteor = now + 1200 + sl.random.nextInt(1200);
        if (now < st.nextMeteor) return;
        st.nextMeteor = now + (long) ((1400 + sl.random.nextInt(1400)) * (1.6f - st.growth));       // every 1 to 3 minutes
        RiftMeteor.spawnNear(sl, c, st.growth, false);
    }

    /** Over 75%: creatures from the other world slip through. */
    private static void tickVisitors(ServerLevel sl, long key, Vec3 c, RiftSavedData.State st, long now) {
        if (st.nextVisitor < 0) st.nextVisitor = now + 1800 + sl.random.nextInt(1200);
        if (now < st.nextVisitor || Config.MAX_VISITORS.get() <= 0) return;
        st.nextVisitor = now + 900 + sl.random.nextInt(900);
        if (visitorsOf(sl, key, c, st.growth).size() >= Config.MAX_VISITORS.get()) return;
        RiftVisitor.trySpawn(sl, key, c, st.growth, false);
    }

    public static List<RiftVisitor> visitorsOf(ServerLevel sl, long key, Vec3 c, float g) {
        double reach = Math.min(RiftGeom.skyReach(g), 250) + 96;
        AABB box = new AABB(c.x - reach, sl.getMinBuildHeight() - 8, c.z - reach, c.x + reach, sl.getMaxBuildHeight() + 220, c.z + reach);
        return sl.getEntitiesOfClass(RiftVisitor.class, box, v -> v.cellKey() == key);
    }

    /** Over 60%: the ground beneath the cracks starts to scar, along the same lines. */
    private static void growScars(ServerLevel sl, long key, Vec3 c, float g) {
        double reach = Math.min(RiftGeom.skyReach(g) * 0.9, 200);
        List<ServerPlayer> ps = sl.getPlayers(p -> !p.isSpectator() && Math.hypot(p.getX() - c.x, p.getZ() - c.z) <= reach);
        if (ps.isEmpty()) return;
        ServerPlayer p = ps.get(sl.random.nextInt(ps.size()));
        double[] line = RiftSpots.groundLine(sl, key, c, g, p, 8, 70);
        if (line == null) return;
        int n = 3 + (g > 0.8f ? 2 : 0);
        for (int i = 0; i < n; i++) {
            double t = (i + sl.random.nextDouble() * 0.6) / n;
            RiftScarBlock.tryPlace(sl, Mth.floor(line[0] + (line[2] - line[0]) * t), Mth.floor(line[1] + (line[3] - line[1]) * t));
        }
    }

    /** Is any Rift still big enough to hold a Rift Scar at this spot? If not, the scar turns back into dirt. */
    public static boolean scarSupported(ServerLevel level, BlockPos pos) {
        RiftSavedData data = RiftSavedData.get(level);
        for (long k : data.keys()) {
            RiftSavedData.State st = data.peek(k);
            if (st == null || st.growth < 0.3f) continue;
            ChunkPos cp = new ChunkPos(k);
            double cx = cp.x * (double) CELL + CELL / 2.0, cz = cp.z * (double) CELL + CELL / 2.0;
            if (Math.hypot(cx - pos.getX(), cz - pos.getZ()) <= RiftGeom.skyReach(st.growth) + 80) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ sealing (the Rift Seal item)
    /** The Rift whose cracks are over this point, or Long.MIN_VALUE if none. */
    public static long riftAbove(ServerLevel level, Vec3 p) {
        long k = nearest(level, p);
        RiftSavedData.State st = RiftSavedData.get(level).peek(k);
        if (st == null || st.growth <= 0f) return Long.MIN_VALUE;
        ChunkPos cp = new ChunkPos(k);
        double cx = cp.x * (double) CELL + CELL / 2.0, cz = cp.z * (double) CELL + CELL / 2.0;
        return Math.hypot(cx - p.x, cz - p.z) <= RiftGeom.skyReach(st.growth) * 0.95 + CELL ? k : Long.MIN_VALUE;
    }

    /** Seals the Rift: for the next three minutes it closes (about a minute from full), whatever its machines do. */
    public static boolean seal(ServerLevel level, long key) {
        RiftSavedData data = RiftSavedData.get(level);
        RiftSavedData.State st = data.peek(key);
        if (st == null || st.growth <= 0f) return false;
        st.sealUntil = level.getGameTime() + 3600;
        st.sent = -1f;
        data.setDirty();
        return true;
    }

    /** One tick of a Rift closing under a seal (once per tick per Rift). */
    public static void sealStep(RiftSavedData.State st, long now) {
        if (now < st.sealUntil && st.lastSeal != now) {
            st.lastSeal = now;
            st.growth = Math.max(0f, st.growth - 1f / (60f * 20f));
        }
    }

    /** Dev: start a storm right now (the Rift must be over half grown and have somebody under it). */
    public static boolean forceStorm(ServerLevel level, long key) {
        RiftSavedData.State st = RiftSavedData.get(level).peek(key);
        if (st == null) return false;
        long now = level.getGameTime();
        st.stormUntil = now + 200;
        st.nextStrike = now;
        st.nextStorm = st.stormUntil + 1200;
        return true;
    }

    public static boolean forceMeteor(ServerLevel level, long key, Vec3 near) {
        RiftSavedData.State st = RiftSavedData.get(level).peek(key);
        return RiftMeteor.spawnNear(level, centerOfArea(level, key, near.y), st == null ? 0.8f : Math.max(st.growth, 0.7f), true);
    }

    public static int forceVisitors(ServerLevel level, long key, int count) {
        RiftSavedData.State st = RiftSavedData.get(level).peek(key);
        Vec3 c = centerOfArea(level, key, level.getSeaLevel());
        int made = 0;
        for (int i = 0; i < count; i++) if (RiftVisitor.trySpawn(level, key, c, st == null ? 0.8f : Math.max(st.growth, 0.8f), true)) made++;
        return made;
    }

    /**
     * A switched-off machine: while no machine in its area runs, a Rift under half grown slowly shrinks (unless a dev mode says
     * otherwise). A Rift over half grown does not: it stays, and keeps doing everything a Rift does.
     */
    public static void idle(StarForgeBE be) {
        if (!(be.getLevel() instanceof ServerLevel sl)) return;
        long key = key(be.getBlockPos());
        RiftSavedData data = RiftSavedData.get(sl);
        RiftSavedData.State st = mode == Mode.GROW ? data.state(key) : data.peek(key);
        if (st == null) return;
        if (st.growth <= 0f && mode != Mode.GROW) return;
        long now = sl.getGameTime();
        boolean running = alive(sl, key);
        if (!running && st.lastDecay != now) {
            st.lastDecay = now;
            if (now < st.sealUntil) {
                sealStep(st, now);
                data.setDirty();
            } else {
                switch (mode) {
                    case HOLD -> {}
                    case GROW -> { st.growth = Math.min(1f, st.growth + growStep(1)); data.setDirty(); }
                    default -> {
                        boolean persists = st.growth >= RiftGeom.PERSIST && mode != Mode.DECAY;
                        if (!persists && (mode == Mode.DECAY || Config.RIFT_DECAY_HOURS.get() > 0)) {
                            st.growth = Math.max(0f, st.growth - decayStep());
                            data.setDirty();
                        }
                    }
                }
            }
            st.lastActive = now;
        }
        be.setRiftGrowth(st.growth);
        if (!running && st.growth >= 0.25f) effects(sl, key, center(setOf(PRESENT, sl, key), sl));
    }

    /** The point on the Rift the beams aim at: above the average of the machines. */
    public static Vec3 center(Set<StarForgeBE> s, Level level) {
        double sx = 0, sy = 0, sz = 0;
        int n = 0;
        for (StarForgeBE m : s) {
            if (m.isRemoved()) continue;
            sx += m.getBlockPos().getX() + 0.5;
            sy += m.getBlockPos().getY();
            sz += m.getBlockPos().getZ() + 0.5;
            n++;
        }
        if (n == 0) return Vec3.ZERO;
        return new Vec3(sx / n, RiftGeom.centerY(sy / n, level), sz / n);
    }

    /** Tendrils only start once the Rift is a quarter grown, and a full one has at most 'maxTendrils' (default 3). */
    public static int desiredTendrils(float g) {
        if (g < 0.25f || Config.TENDRIL_MAX.get() <= 0) return 0;
        return Math.max(1, (int) Math.ceil(Mth.clamp((g - 0.2f) / 0.8f, 0f, 1f) * Config.TENDRIL_MAX.get()));
    }

    public static List<RiftTendril> tendrilsOf(ServerLevel sl, long key, Vec3 c, float g) {
        double reach = Math.min(RiftGeom.skyReach(g), 250) + 96;
        AABB box = new AABB(c.x - reach, sl.getMinBuildHeight() - 8, c.z - reach,
                c.x + reach, sl.getMaxBuildHeight() + 220, c.z + reach);
        return sl.getEntitiesOfClass(RiftTendril.class, box, t -> t.cellKey() == key);
    }

    private static void spawnTendrils(ServerLevel sl, long key, Vec3 c, float g) {
        if (!Config.TENDRILS_ENABLED.get() || Config.TENDRIL_MAX.get() <= 0) return;
        int want = desiredTendrils(g);
        List<RiftTendril> have = tendrilsOf(sl, key, c, g);
        for (int i = want; i < have.size(); i++) have.get(i).retract();       // too many for this size of Rift: pull the extras back
        if (want <= 0 || have.size() >= want || sl.random.nextFloat() > 0.6f) return;
        RiftTendril.trySpawn(sl, key, c, RiftGeom.skyReach(g), g, have, false);
    }

    // ------------------------------------------------------------------ helpers for the /starforge commands
    /** The Rift area nearest to a point: one with machines or saved growth, else the area the point is in. */
    public static long nearest(ServerLevel level, Vec3 p) {
        long best = key(BlockPos.containing(p));
        double bd = Double.MAX_VALUE;
        Set<Long> keys = new HashSet<>(RiftSavedData.get(level).keys());
        Map<Long, Set<StarForgeBE>> cells = PRESENT.get(level.dimension());
        if (cells != null) keys.addAll(cells.keySet());
        for (long k : keys) {
            RiftSavedData.State st = RiftSavedData.get(level).peek(k);
            boolean interesting = hasMachines(level, k) || (st != null && st.growth > 0f);
            if (!interesting) continue;
            ChunkPos cp = new ChunkPos(k);
            double cx = cp.x * (double) CELL + CELL / 2.0, cz = cp.z * (double) CELL + CELL / 2.0;
            double d = (cx - p.x) * (cx - p.x) + (cz - p.z) * (cz - p.z);
            if (d < bd) { bd = d; best = k; }
        }
        return best;
    }

    /** Centre of the Rift of an area (above its machines, or above the area's middle if it has none loaded). */
    public static Vec3 centerOfArea(ServerLevel level, long key, double fallbackY) {
        Set<StarForgeBE> s = setOf(PRESENT, level, key);
        if (!s.isEmpty()) return center(s, level);
        ChunkPos cp = new ChunkPos(key);
        return new Vec3(cp.x * (double) CELL + CELL / 2.0, RiftGeom.centerY(fallbackY, level), cp.z * (double) CELL + CELL / 2.0);
    }

    /** Make every running machine in the area fire a wave right now. Returns how many were told to. */
    public static int forceWave(ServerLevel level, long key) {
        int n = 0;
        for (StarForgeBE m : setOf(ACTIVE, level, key)) {
            if (!m.isRemoved()) { m.forceWave(); n++; }
        }
        return n;
    }

    /** Spawn up to 'count' tendrils immediately (ignores the usual limits). Returns how many appeared. */
    public static int spawnNow(ServerLevel level, long key, int count) {
        RiftSavedData.State st = RiftSavedData.get(level).state(key);
        Vec3 c = centerOfArea(level, key, level.getSeaLevel());
        int made = 0;
        for (int i = 0; i < count; i++) {
            List<RiftTendril> have = tendrilsOf(level, key, c, st.growth);
            if (RiftTendril.trySpawn(level, key, c, Math.max(RiftGeom.skyReach(st.growth), 200f), Math.max(st.growth, 0.3f), have, true)) made++;
        }
        return made;
    }

    public static int clearRemnants(ServerLevel level, long key) {
        return RiftRemnant.clear(level, key);
    }

    public static int clearTendrils(ServerLevel level, long key) {
        Vec3 c = centerOfArea(level, key, level.getSeaLevel());
        int n = 0;
        for (RiftTendril t : tendrilsOf(level, key, c, 1f)) {
            t.discard();
            n++;
        }
        return n;
    }
}
