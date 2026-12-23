package com.starforge;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Client-side camera shake "trauma" (no client-only classes here, so machines can safely call it). */
public final class ShakeState {
    private static float trauma = 0f;   // short bursts (decays quickly)
    private static float rumble = 0f;   // held while something is charging (must be refreshed every tick)

    private ShakeState() {}

    public static void add(float amount) {
        if (amount > 0f) trauma = Math.min(1f, trauma + amount);
    }

    public static void rumble(float amount) {
        if (amount > 0f) rumble = Math.max(rumble, Math.min(1f, amount));
    }

    public static float level() {
        return Math.min(1f, trauma + rumble);
    }

    public static void tick() {
        trauma *= 0.94f;
        if (trauma < 0.002f) trauma = 0f;
        rumble *= 0.7f;
        if (rumble < 0.002f) rumble = 0f;
    }

    /** 1 when the player is right next to the position, fading to 0 at 'radius' blocks. */
    public static float attenuation(Level level, BlockPos pos, double radius) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        Player p = level.getNearestPlayer(x, y, z, radius, false);
        if (p == null) return 0f;
        float f = (float) Math.max(0.0, 1.0 - Math.sqrt(p.distanceToSqr(x, y, z)) / radius);
        return (float) Math.pow(f, 1.5);
    }
}
