package com.starforge;

/** The Rift's heartbeat. It is a pure function of time and growth, so the picture and the sound always agree. */
public final class RiftBeat {
    private RiftBeat() {}

    private static float ss(float a, float b, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return t * t * (3f - 2f * t);
    }

    /** Ticks per beat: slow when the Rift is young (4.5 s), racing when it is fully grown (1.5 s). */
    public static float period(float growth) {
        return 90f + (30f - 90f) * ss(0f, 1f, growth);
    }

    /** 0..1 position within the current beat. */
    public static float phase(float time, float growth) {
        float x = time / period(growth);
        return x - (float) Math.floor(x);
    }

    /** 0..1 strength of the pulse right now: a hard "lub" at phase 0 and a softer "dub" at 0.22. 0 while the Rift is still small. */
    public static float env(float time, float growth) {
        if (growth < 0.12f) return 0f;
        float ph = phase(time, growth);
        float lub = (float) (Math.exp(-Math.pow(ph / 0.05, 2)) + Math.exp(-Math.pow((ph - 1f) / 0.05, 2)));
        float dub = 0.65f * (float) Math.exp(-Math.pow((ph - 0.22f) / 0.05, 2));
        return Math.min(1f, lub + dub) * ss(0.12f, 0.4f, growth);
    }
}
