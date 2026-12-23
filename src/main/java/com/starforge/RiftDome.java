package com.starforge;

/**
 * The sky dome the cracks lie on: a big sphere whose top is the rift. Shared by the renderer (drawing the cracks), the tendrils
 * (which hang from a crack) and the bolts (which strike from one), so they all agree where the cracks are.
 */
public final class RiftDome {
    public static final float R = 1500f;

    private RiftDome() {}

    /** Maps a point of the flat crack pattern onto the dome (distance from the centre along the pattern = distance along the sphere). */
    public static void toDome(float x, float z, float yOff, float[] o) {
        float s = (float) Math.sqrt(x * x + z * z);
        if (s < 1e-3f) { o[0] = x; o[1] = yOff; o[2] = z; return; }
        float th = Math.min(s / R, 2.4f);
        float k = (float) Math.sin(th) * R / s;
        o[0] = x * k;
        o[1] = yOff - R * (1f - (float) Math.cos(th));
        o[2] = z * k;
    }

    /** Same, for a point of the pattern AS GENERATED: first moves the pattern so it starts at the black hole's edge. */
    public static void pattern(float px, float pz, float portalR, float yOff, float[] o) {
        float rho = (float) Math.hypot(px, pz);
        float k = (rho - SkyCracks.R0 + 0.29f * portalR) / Math.max(rho, 1e-3f);
        toDome(px * k, pz * k, yOff, o);
    }

    /** Height of the dome relative to the rift's centre, at a horizontal distance from it (0 at the centre, falling away). */
    public static float heightAt(float horizontal) {
        float s = Math.min(horizontal / R, 0.999f);
        return -R * (1f - (float) Math.cos(Math.asin(s)));
    }
}
