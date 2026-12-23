package com.starforge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;

/**
 * Client side: tracks which machines are running in each 48x48 area so the renderer can draw ONE shared rift
 * above them. How grown the rift is comes from the server (it is saved with the world); this class just eases
 * towards it so the rift swells smoothly, and remembers when the last wave struck it.
 */
public final class ClientRifts {
    public static final int CELL = RiftNetwork.CELL;
    private static final Map<Long, Cell> CELLS = new HashMap<>();

    private ClientRifts() {}

    public static Map<Long, Cell> all() {
        return CELLS;
    }

    // ------------------------------------------------------------------ closing rifts (see RiftRemnant)
    private static final List<RiftRemnant> REMNANTS = new ArrayList<>();

    /** Client game time of the last Rift bolt strike: the cracks flash and a pulse runs along them. */
    public static long lastStorm = -100000L;

    public static void stormPulse(long now) {
        lastStorm = now;
    }

    // ------------------------------------------------------------------ the eye awakens
    private static final Map<Long, Long> AWAKE_AT = new HashMap<>();
    private static final Map<Long, Float> LAST_G = new HashMap<>();
    private static final List<Long> JUST_AWOKE = new ArrayList<>();
    /** The growth at which the eye wakes. */
    public static final float WAKE_AT = 0.45f;

    /**
     * 0..1: how far the Rift's eye has woken. Until the Rift is grown to 45% it is a shut, glowing slit that only stirs; when it gets
     * there the lids part over about eight seconds (an event: see pollAwakened). A Rift already past 45% when you first see it
     * (you loaded into the world) is simply awake.
     */
    public static float awake(long key, float g, float time) {
        Float last = LAST_G.put(key, g);
        Long at = AWAKE_AT.get(key);
        if (at == null) {
            if (g < WAKE_AT) return 0f;
            if (last == null) AWAKE_AT.put(key, -1_000_000_000L);
            else { AWAKE_AT.put(key, (long) time); JUST_AWOKE.add(key); }
            at = AWAKE_AT.get(key);
        } else if (g < 0.30f) {
            AWAKE_AT.remove(key);
            return 0f;
        }
        float t = Math.max(0f, Math.min(1f, (time - at) / 160f));
        return t * t * (3f - 2f * t);
    }

    /** The Rifts whose eye started to wake since the last call (once each). */
    public static List<Long> pollAwakened() {
        if (JUST_AWOKE.isEmpty()) return java.util.Collections.emptyList();
        List<Long> out = new ArrayList<>(JUST_AWOKE);
        JUST_AWOKE.clear();
        return out;
    }

    public static void addRemnant(RiftRemnant r) {
        if (!REMNANTS.contains(r)) REMNANTS.add(r);
    }

    public static void removeRemnant(RiftRemnant r) {
        REMNANTS.remove(r);
    }

    /** Everything that is currently a Rift in the sky: one that machines hold open, or one that is closing. */
    public static final class View {
        public final long key;
        public double cx, cy, cz;                       // centre of the Rift in the world
        public long seed;                               // the crack pattern's seed (the area's key)
        public float reach = 80f, radius = 40f, shown = 0f, open = 0f, flash = 0f, maxAnim = 0f;
        View(long key) { this.key = key; }
    }

    public static List<View> views(long now, net.minecraft.world.level.Level level) {
        List<View> out = new ArrayList<>();
        for (Map.Entry<Long, Cell> en : CELLS.entrySet()) {
            Cell c = en.getValue();
            if (c.machines.isEmpty()) continue;
            c.advance(now);
            View v = new View(en.getKey());
            v.cx = c.cx; v.cz = c.cz; v.cy = RiftGeom.centerY(c.cy, level) + (en.getKey() & 7) * 0.7; v.seed = en.getKey();
            v.reach = c.reach; v.radius = c.radius; v.shown = c.shown;
            v.open = c.open(); v.flash = c.flash; v.maxAnim = c.maxAnim;
            out.add(v);
        }
        for (RiftRemnant r : REMNANTS) {
            if (r.isRemoved()) continue;
            float close = r.closeShown(1f);
            float g = r.g0() * (1f - close);
            View v = new View(-(long) r.getId() - 1L);
            v.cx = r.getX(); v.cy = r.getY(); v.cz = r.getZ(); v.seed = r.cellKey();
            v.shown = g; v.reach = RiftGeom.skyReach(g); v.radius = RiftGeom.radius(g, r.power());
            float t = Mth.clamp((close - 0.90f) / 0.10f, 0f, 1f);
            v.open = 1f - t * t * (3f - 2f * t);
            out.add(v);
        }
        return out;
    }

    public static final class Cell {
        public final Set<StarForgeBE> machines = new HashSet<>();
        /** 0..1 growth as last sent by the server. */
        public float target = 0f;
        /** The growth as drawn: eases slowly towards 'target'. */
        public float shown = 0f;
        /** 1 right after a wave hits, fading to 0. */
        public float flash = 0f;
        /** Client game time of the last wave strike. */
        public long lastImpact = -100000L;
        // geometry, refreshed once per tick
        public double cx, cy, cz;       // average machine position (cy = average block Y)
        public float radius = 30f;
        /** How far the cracks have spread across the sky (blocks from the centre). */
        public float reach = 80f;
        public int power = 1;
        public float maxAnim = 0f;
        public StarForgeBE leader;
        private boolean init = false;
        private long last = Long.MIN_VALUE;

        void advance(long now) {
            if (last == Long.MIN_VALUE || now < last) { last = now; refresh(); return; }
            long dt = Math.min(now - last, 4000);
            if (dt > 0) {
                refresh();
                shown += (target - shown) * (1f - (float) Math.pow(0.985, dt));
                flash = (float) (flash * Math.pow(0.94, dt));
                radius = RiftGeom.radius(shown, power);
                reach = RiftGeom.skyReach(shown);
                last = now;
            }
        }

        private void refresh() {
            double sx = 0, sy = 0, sz = 0;
            int n = 0, pw = 0;
            float tg = 0f, ma = 0f;
            StarForgeBE lead = null;
            for (StarForgeBE m : machines) {
                if (m.isRemoved() || m.getLevel() == null) continue;
                sx += m.getBlockPos().getX() + 0.5; sy += m.getBlockPos().getY(); sz += m.getBlockPos().getZ() + 0.5;
                n++;
                tg = Math.max(tg, m.getRiftGrowth());
                pw = Math.max(pw, m.getRiftPower());
                ma = Math.max(ma, m.getAnim(1f));
                if (lead == null || m.getBlockPos().asLong() < lead.getBlockPos().asLong()) lead = m;
            }
            if (n == 0) return;
            cx = sx / n; cy = sy / n; cz = sz / n;
            target = tg;
            power = Math.max(1, pw);
            maxAnim = ma;
            leader = lead;
            if (!init) { init = true; shown = target; radius = RiftGeom.radius(shown, power); reach = RiftGeom.skyReach(shown); }
        }

        /** 0..1: how far the Rift has opened (it rips open at the end of the machine's boot). */
        public float open() {
            float o = Mth.clamp((maxAnim - 0.78f) / 0.22f, 0f, 1f);
            // a Rift that has grown stays open after the machines stop, shrinking away as it decays
            float l = Mth.clamp((shown - 0.004f) / 0.016f, 0f, 1f);
            return Math.max(o, l * l * (3f - 2f * l));
        }

        /** A wave reached the rift: boom, and it flashes. */
        public void impact(long now) {
            lastImpact = now;
            flash = 1f;
        }
    }

    public static long key(BlockPos p) {
        return ChunkPos.asLong(Math.floorDiv(p.getX(), CELL), Math.floorDiv(p.getZ(), CELL));
    }

    public static Cell cell(BlockPos p, long now) {
        Cell c = CELLS.get(key(p));
        if (c != null) c.advance(now);
        return c;
    }

    public static void set(StarForgeBE be, boolean on) {
        long k = key(be.getBlockPos());
        if (on) {
            Cell c = CELLS.computeIfAbsent(k, x -> new Cell());
            c.machines.removeIf(m -> m.getLevel() != be.getLevel() || m.isRemoved());   // drop leftovers from an old world
            c.machines.add(be);
        } else {
            Cell c = CELLS.get(k);
            if (c == null) return;
            c.machines.remove(be);
            if (c.machines.isEmpty()) CELLS.remove(k);
        }
    }
}
