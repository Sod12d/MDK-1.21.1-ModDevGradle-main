package com.starforge;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Per-player (client side) settings. */
public class ClientConfig {
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();

    public static final ModConfigSpec.DoubleValue SHAKE = B
            .comment("Camera shake strength when machines charge, launch and strike the Rift (0 = off, 1 = normal, 2 = strong).")
            .defineInRange("cameraShake", 1.0, 0.0, 2.0);

    public static final ModConfigSpec.DoubleValue AMBIENT = B
            .comment("Volume of the machine hum and the Rift's roar (0 = silent, 1 = full). Plays near and, quieter and muffled, from far away.")
            .defineInRange("ambientVolume", 0.8, 0.0, 1.0);

    public static final ModConfigSpec.BooleanValue SKY_TINT = B
            .comment("Tint the fog and horizon purple while you stand under a large Rift.")
            .define("skyTint", true);

    public static final ModConfigSpec.BooleanValue RIFT_EYES = B
            .comment("Now and then a huge eye opens in the dark of a crack in a well-grown Rift and looks at you. Turn off if it is too much.")
            .define("riftEyes", true);

    public static final ModConfigSpec.BooleanValue INCURSION_FX = B
            .comment("The Rift leaking into the world: cosmic motes falling round you under a well-grown Rift, and a tremor with each heartbeat.")
            .define("incursionEffects", true);

    public static final ModConfigSpec SPEC = B.build();
}
