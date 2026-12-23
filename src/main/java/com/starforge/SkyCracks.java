package com.starforge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The fracture pattern that spreads across the whole sky as a Rift grows: like a shattered pane of glass. Straight, angular
 * cracks run outwards from the portal; side cracks split off them; and rings of short fractures join neighbouring cracks at
 * growing distances. It is generated once per Rift (from a seed, so it looks the same every time and for everyone). Each segment
 * knows how far from the portal it is, so the renderer can reveal the pattern outwards as the Rift's growth increases (and heal it
 * inwards as it falls).
 */
public final class SkyCracks {
    public static final class Net {
        public int count;
        public float[] x0, z0, x1, z1;
        public float[] dist;      // distance from the portal's edge: what growth reveals
        public float[] limit;     // the crack is only drawn up to growth-reach * limit
        public float[] minG;      // the crack only exists from this growth
        public float[] width;     // relative thickness (1 = a main crack)
        public float[] phase;     // for the light running along it
    }

    private static final int MAINS = 16;
    /** Where the cracks start (the renderer moves this to the portal's event horizon). */
    public static final float R0 = 30f;
    private static final float R_MAX = 1750f;
    private static final float[] RINGS = {140f, 280f, 500f, 800f};
    private static final Map<Long, Net> CACHE = new HashMap<>();

    private SkyCracks() {}

    public static Net get(long seed) {
        return CACHE.computeIfAbsent(seed, SkyCracks::generate);
    }

    private static void seg(List<float[]> out, float x0, float z0, float x1, float z1, float dist, float limit, float minG, float width, float phase) {
        out.add(new float[] {x0, z0, x1, z1, dist, limit, minG, width, phase});
    }

    private static Net generate(long seed) {
        Random rnd = new Random(seed * 0x9E3779B97F4A7C15L + 777L);
        List<float[]> segs = new ArrayList<>();
        float[][] mx = new float[MAINS][], mz = new float[MAINS][];
        float[] mMinG = new float[MAINS], mLimit = new float[MAINS];

        // --- the main cracks: nearly straight, with the occasional sharp kink
        for (int k = 0; k < MAINS; k++) {
            float ang0 = (float) (k * 2 * Math.PI / MAINS + (rnd.nextFloat() - 0.5f) * 0.22f);
            mMinG[k] = k % 4 == 0 ? 0f : 0.05f + 0.5f * (((k * 7) % MAINS) / (float) MAINS);       // four exist at the start, the rest appear as it grows
            mLimit[k] = 0.8f + 0.2f * rnd.nextFloat();
            float phase = rnd.nextFloat() * 6.2832f;
            List<float[]> pts = new ArrayList<>();
            float x = (float) Math.cos(ang0) * R0, z = (float) Math.sin(ang0) * R0, dir = ang0, r = R0;
            pts.add(new float[] {x, z, r});
            while (r < R_MAX) {
                float step = 22f + rnd.nextFloat() * 16f + 0.015f * r;
                dir += (rnd.nextFloat() - 0.5f) * 0.5f;
                if (rnd.nextFloat() < 0.28f) dir += (rnd.nextBoolean() ? 1f : -1f) * (0.4f + 0.5f * rnd.nextFloat());   // a sharp kink
                dir += (ang0 - dir) * 0.11f;
                float nx = x + (float) Math.cos(dir) * step, nz = z + (float) Math.sin(dir) * step;
                float nr = (float) Math.hypot(nx, nz);
                seg(segs, x, z, nx, nz, r - R0, mLimit[k], mMinG[k], 1f, phase);
                // side cracks splitting off
                if (pts.size() >= 2 && rnd.nextFloat() < 0.30f) {
                    float bd = dir + (rnd.nextBoolean() ? 1f : -1f) * (0.55f + 0.4f * rnd.nextFloat());
                    float bx = nx, bz = nz, bdist = nr - R0, bg = Math.max(mMinG[k], rnd.nextFloat() * 1.0f);
                    int bsteps = 3 + rnd.nextInt(4);
                    for (int s = 0; s < bsteps; s++) {
                        float bs = 18f + rnd.nextFloat() * 12f;
                        bd += (rnd.nextFloat() - 0.5f) * 0.3f;
                        float cx = bx + (float) Math.cos(bd) * bs, cz = bz + (float) Math.sin(bd) * bs;
                        seg(segs, bx, bz, cx, cz, bdist, mLimit[k], bg, 0.5f, phase + 1.7f);
                        bx = cx; bz = cz; bdist += bs;
                    }
                }
                x = nx; z = nz; r = nr;
                pts.add(new float[] {x, z, r});
            }
            mx[k] = new float[pts.size()];
            mz[k] = new float[pts.size()];
            for (int j = 0; j < pts.size(); j++) { mx[k][j] = pts.get(j)[0]; mz[k][j] = pts.get(j)[1]; }
        }

        // --- rings of short fractures joining neighbouring cracks (this is what makes it look like shattered glass)
        for (float rq : RINGS) {
            for (int k = 0; k < MAINS; k++) {
                int k2 = (k + 1) % MAINS;
                if (rnd.nextFloat() < 0.35f) continue;                          // gaps, so it is not a regular ladder
                float[] a = pointAtRadius(mx[k], mz[k], rq), b = pointAtRadius(mx[k2], mz[k2], rq);
                if (a == null || b == null) continue;
                float chord = (float) Math.hypot(b[0] - a[0], b[1] - a[1]);
                int parts = Math.max(3, Math.round(chord / 30f));        // many short jagged pieces, never one long straight chord
                float px = a[0], pz = a[1];
                float nxn = -(b[1] - a[1]) / chord, nzn = (b[0] - a[0]) / chord;          // perpendicular to the chord
                float minG = Math.max(mMinG[k], mMinG[k2]), lim = Math.min(mLimit[k], mLimit[k2]);
                for (int s = 1; s <= parts; s++) {
                    float f = s / (float) parts;
                    float jit = s < parts ? (rnd.nextFloat() - 0.5f) * (chord / parts) * 0.5f : 0f;
                    float qx = a[0] + (b[0] - a[0]) * f + nxn * jit, qz = a[1] + (b[1] - a[1]) * f + nzn * jit;
                    seg(segs, px, pz, qx, qz, rq - R0, lim, minG, 0.62f, k * 0.9f);
                    px = qx; pz = qz;
                }
            }
        }

        int n = segs.size();
        Net net = new Net();
        net.count = n;
        net.x0 = new float[n]; net.z0 = new float[n]; net.x1 = new float[n]; net.z1 = new float[n];
        net.dist = new float[n]; net.limit = new float[n]; net.minG = new float[n]; net.width = new float[n]; net.phase = new float[n];
        for (int i = 0; i < n; i++) {
            float[] s = segs.get(i);
            net.x0[i] = s[0]; net.z0[i] = s[1]; net.x1[i] = s[2]; net.z1[i] = s[3];
            net.dist[i] = s[4]; net.limit[i] = s[5]; net.minG[i] = s[6]; net.width[i] = s[7]; net.phase[i] = s[8];
        }
        return net;
    }

    /** The point where a main crack passes distance rq from the centre. */
    private static float[] pointAtRadius(float[] xs, float[] zs, float rq) {
        for (int j = 0; j + 1 < xs.length; j++) {
            float r0 = (float) Math.hypot(xs[j], zs[j]), r1 = (float) Math.hypot(xs[j + 1], zs[j + 1]);
            if ((r0 <= rq && r1 >= rq) && r1 > r0) {
                float f = (rq - r0) / (r1 - r0);
                return new float[] {xs[j] + (xs[j + 1] - xs[j]) * f, zs[j] + (zs[j + 1] - zs[j]) * f};
            }
        }
        return null;
    }
}
