package com.starforge;

import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/** Shared (client + server) maths for where the Rift hangs, how big the portal is and how far its cracks reach. */
public final class RiftGeom {
    /** A Rift this grown (50%) stays open for good: it no longer shrinks when its machine stops or is broken. Only a Rift Seal closes it. */
    public static final float PERSIST = 0.5f;

    /** How far above the machines the Rift opens. */
    public static final float ALT = 210f;

    private RiftGeom() {}

    /** World Y of the Rift's centre for machines whose average Y is avgMachineY. */
    public static double centerY(double avgMachineY, Level level) {
        return Math.min(avgMachineY + 1 + ALT, level.getMaxBuildHeight() + 80);
    }

    /** Radius of the portal itself in blocks: it only grows a bit (about two and a half times), growth is 0..1. */
    public static float radius(float growth, int power) {
        float g = Mth.clamp(growth, 0f, 1f);
        float base = 34f + 6f * (float) Math.sqrt(Math.max(1, power));
        return base * (1f + 1.5f * g);
    }

    /**
     * How far the cracks have spread across the sky, measured along the sky dome from the portal. They start just outside the
     * portal, reach the horizon at about 80% growth and, at full growth, run on 1000 blocks round the dome (past the horizon, behind the
     * land). Tendrils can come down anywhere under this.
     */
    public static float skyReach(float growth) {
        float g = Mth.clamp(growth, 0f, 1f);
        return 80f + 920f * (float) Math.pow(g, 0.9);
    }
}
