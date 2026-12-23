package com.starforge;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * The eyes that open in the dark of the cracks: up to four at a time, each on its own slow cycle (opens, blinks once, closes).
 * Where each one is chosen once per cycle, so the renderer (drawing it) and the audio (the sound as it opens) always agree.
 */
public final class RiftEyes {
    public static final int SLOTS = 4;
    private static final float CYCLE = 640f;
    private static final float SPACING = 170f;

    public static final class Slot {
        public int ev = Integer.MIN_VALUE, bucket = -1, soundEv = Integer.MIN_VALUE;
        public boolean valid;
        /** Position relative to the rift's centre (on the dome). */
        public float x, y, z;
    }

    private static final Map<Long, Slot[]> STATE = new HashMap<>();

    private RiftEyes() {}

    public static Slot[] get(long seed) {
        return STATE.computeIfAbsent(seed, k -> {
            Slot[] s = new Slot[SLOTS];
            for (int i = 0; i < SLOTS; i++) s[i] = new Slot();
            return s;
        });
    }

    private static float ss(float a, float b, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return t * t * (3f - 2f * t);
    }

    public static int event(float time, int slot) {
        return (int) Math.floor((time + slot * SPACING) / CYCLE);
    }

    /** 0..1 position within the slot's current cycle. */
    public static float cyclePos(float time, int slot) {
        return (((time + slot * SPACING) % CYCLE) + CYCLE) % CYCLE / CYCLE;
    }

    /** How open the eye is: opens, blinks once at the middle, closes. */
    public static float open(float time, int slot) {
        float t = cyclePos(time, slot);
        return (float) Math.pow(Math.sin(Math.PI * t), 0.6) * (1f - ss(0.46f, 0.49f, t) * (1f - ss(0.51f, 0.54f, t)));
    }

    /** Keeps each slot's position up to date: a new spot on a crack every cycle (and when the Rift has grown a notch). */
    public static void update(long seed, float growth, float portalR, float time) {
        Slot[] slots = get(seed);
        SkyCracks.Net net = SkyCracks.get(seed);
        float reach = RiftGeom.skyReach(growth);
        float[] o = new float[3];
        int bucket = (int) (growth * 10f);
        for (int i = 0; i < SLOTS; i++) {
            int ev = event(time, i);
            Slot s = slots[i];
            if (s.ev == ev && s.bucket == bucket) continue;
            s.ev = ev;
            s.bucket = bucket;
            s.valid = false;
            Random r = new Random(seed * 31L + ev * 977L + i * 131L);
            for (int tries = 0; tries < 60; tries++) {
                int k = r.nextInt(net.count);
                if (net.minG[k] > growth) continue;
                float lim = reach * net.limit[k];
                if (net.dist[k] < 0.2f * reach || net.dist[k] > 0.9f * lim) continue;      // not right next to the hole, and not at the tips
                RiftDome.pattern((net.x0[k] + net.x1[k]) * 0.5f, (net.z0[k] + net.z1[k]) * 0.5f, portalR, 6f, o);
                if (o[1] < -420f) continue;                                                 // far below the horizon: nobody would see it
                s.x = o[0]; s.y = o[1]; s.z = o[2];
                s.valid = true;
                break;
            }
        }
    }
}
