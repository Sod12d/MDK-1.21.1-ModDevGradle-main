package com.starforge;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Finds places on a Rift's cracks: where tendrils and visitors come down out of the sky, and which lines of ground get scarred. */
public final class RiftSpots {
    private RiftSpots() {}

    /**
     * A point on a crack (world coordinates {x, y, z}) whose position on the ground is minD to maxD blocks from the player, and that is
     * well above the ground. With force it takes whatever is nearest to the middle of that range. Null if there is none.
     */
    public static double[] crackSpot(ServerLevel sl, long cell, Vec3 center, float growth, Player p, boolean force, double minD, double maxD) {
        SkyCracks.Net net = SkyCracks.get(cell);
        float portalR = RiftGeom.radius(growth, 1), reach = RiftGeom.skyReach(growth);
        float[] o = new float[3];
        double bx = 0, by = 0, bz = 0, best = Double.MAX_VALUE, target = (minD + maxD) / 2;
        boolean found = false;
        for (int tries = 0; tries < 80; tries++) {
            int k = sl.random.nextInt(net.count);
            if (net.minG[k] > growth || net.dist[k] > reach * net.limit[k]) continue;
            RiftDome.pattern((net.x0[k] + net.x1[k]) * 0.5f, (net.z0[k] + net.z1[k]) * 0.5f, portalR, 0f, o);
            double ax = center.x + o[0], az = center.z + o[2], ay = center.y + o[1];
            double d = Math.hypot(ax - p.getX(), az - p.getZ());
            if (!force && (d < minD || d > maxD)) continue;
            if (!sl.hasChunk(Mth.floor(ax) >> 4, Mth.floor(az) >> 4)) continue;
            int gy = sl.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(ax), Mth.floor(az));
            if (ay - gy < 30) continue;
            double score = Math.abs(d - target);
            if (score < best) { best = score; bx = ax; by = ay; bz = az; found = true; }
        }
        return found ? new double[] {bx, by, bz} : null;
    }

    /** The ground position of both ends of one crack segment near the player: {x0, z0, x1, z1}. The ground below a crack is what gets scarred. */
    public static double[] groundLine(ServerLevel sl, long cell, Vec3 center, float growth, Player p, double minD, double maxD) {
        SkyCracks.Net net = SkyCracks.get(cell);
        float portalR = RiftGeom.radius(growth, 1), reach = RiftGeom.skyReach(growth);
        float[] a = new float[3], b = new float[3];
        for (int tries = 0; tries < 80; tries++) {
            int k = sl.random.nextInt(net.count);
            if (net.minG[k] > growth || net.dist[k] > reach * net.limit[k]) continue;
            RiftDome.pattern(net.x0[k], net.z0[k], portalR, 0f, a);
            RiftDome.pattern(net.x1[k], net.z1[k], portalR, 0f, b);
            double mx = center.x + (a[0] + b[0]) * 0.5, mz = center.z + (a[2] + b[2]) * 0.5;
            double d = Math.hypot(mx - p.getX(), mz - p.getZ());
            if (d < minD || d > maxD) continue;
            if (!sl.hasChunk(Mth.floor(mx) >> 4, Mth.floor(mz) >> 4)) continue;
            return new double[] {center.x + a[0], center.z + a[2], center.x + b[0], center.z + b[2]};
        }
        return null;
    }
}
