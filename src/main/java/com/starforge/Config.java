package com.starforge;

import net.neoforged.neoforge.common.ModConfigSpec;

public class Config {
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();

    public static final ModConfigSpec.IntValue AMOUNT = B
            .comment("Items made per recipe slot each cycle (before Capacity upgrades, which double it each).")
            .defineInRange("amountPerCycle", 1024, 1, 1_000_000);
    public static final ModConfigSpec.IntValue INTERVAL = B.defineInRange("ticksPerCycle", 20, 1, 12000);
    public static final ModConfigSpec.IntValue ENERGY_PER_CYCLE =
            B.defineInRange("energyPerCycle", 50000, 0, Integer.MAX_VALUE);
    public static final ModConfigSpec.IntValue BUFFER_CAP = B
            .comment("Max number of each item the machine can store internally.")
            .defineInRange("bufferPerItem", 2_000_000_000, 1, Integer.MAX_VALUE);
    public static final ModConfigSpec.DoubleValue SOUND_VOLUME = B
            .comment("Machine sound volume multiplier (0 = silent, 1 = full).")
            .defineInRange("soundVolume", 0.7, 0.0, 1.0);
    public static final ModConfigSpec.BooleanValue RIFT_ENABLED = B
            .comment("Machines in the same 48-block area share a Rift that boosts their output.")
            .define("riftEnabled", true);
    public static final ModConfigSpec.DoubleValue RIFT_BONUS = B
            .comment("Output bonus per Rift level (0.2 = +20% per level, 4 levels max).")
            .defineInRange("riftBonusPerLevel", 0.2, 0.0, 5.0);
    public static final ModConfigSpec.DoubleValue RIFT_HOURS = B
            .comment("Hours a single running Mk I forge needs to grow a Rift from a small tear to covering the whole sky",
                    "(default 0.5 = 30 minutes). More machines grow it faster (by the square root of the Rift power: 4 power",
                    "= twice as fast). Growth is saved with the world. 0 = instantly full.")
            .defineInRange("riftHoursToFull", 0.5, 0.0, 10000.0);
    public static final ModConfigSpec.DoubleValue RIFT_DECAY_HOURS = B
            .comment("Hours it takes a Rift whose machines are switched off to shrink from full size to nothing (it stays",
                    "visible while it shrinks). 0 = it never shrinks.")
            .defineInRange("riftDecayHours", 6.0, 0.0, 10000.0);
    public static final ModConfigSpec.DoubleValue DEV_GROWTH = B
            .comment("DEV: multiplies how fast Rifts grow. 1 = normal, 100 = a hundred times faster. (Also see /starforge rift.)")
            .defineInRange("devGrowthSpeed", 1.0, 0.0, 1000000.0);
    public static final ModConfigSpec.DoubleValue DEV_DECAY = B
            .comment("DEV: multiplies how fast Rifts shrink while their machines are off. 1 = normal.")
            .defineInRange("devDecaySpeed", 1.0, 0.0, 1000000.0);
    public static final ModConfigSpec.BooleanValue TENDRILS_ENABLED = B
            .comment("Rift Tendrils: the bigger a Rift gets, the more of them reach down out of it and hurt players.")
            .define("tendrilsEnabled", true);
    public static final ModConfigSpec.IntValue TENDRIL_MAX = B
            .comment("Most tendrils a single fully grown Rift will have out at once (they only start once the Rift is a quarter grown).")
            .defineInRange("maxTendrils", 3, 0, 64);
    public static final ModConfigSpec.DoubleValue TENDRIL_DAMAGE = B
            .comment("Damage of one tendril touch in half hearts (before difficulty scaling).")
            .defineInRange("tendrilTouchDamage", 4.0, 0.0, 1000.0);
    public static final ModConfigSpec.DoubleValue RIFT_CLOSE_SECONDS = B
            .comment("When the last Star Forge in an area is broken, its Rift does not vanish: it stays and slowly closes. This is how many",
                    "seconds a FULLY grown Rift takes to close (a smaller one closes faster). The dev decay speed makes it faster.")
            .defineInRange("riftCloseSeconds", 180.0, 5.0, 100000.0);
    public static final ModConfigSpec.BooleanValue STORMS = B
            .comment("Rift storms: a well-grown Rift (over half grown) now and then flashes and strikes the ground below it with a bolt",
                    "from a crack. Every strike is telegraphed by a glowing ring on the ground for about a second, so it can be dodged.")
            .define("riftStorms", true);
    public static final ModConfigSpec.DoubleValue STORM_DAMAGE = B
            .comment("Damage of a Rift bolt in half hearts (before armour).")
            .defineInRange("stormDamage", 6.0, 0.0, 1000.0);
    public static final ModConfigSpec.BooleanValue STORM_FIRE = B
            .comment("Rift bolts set what they hit on fire.")
            .define("stormFire", false);
    public static final ModConfigSpec.BooleanValue VOID_GROWTH = B
            .comment("Void growth: a Rift over 60% grown scars the ground below its cracks with Rift Scar blocks (windows onto the other world that",
                    "hurt and slow whatever stands on them). They turn back into dirt once the Rift closes. Turn off to leave the ground alone.")
            .define("voidGrowth", true);
    public static final ModConfigSpec.DoubleValue STARFALL_DAMAGE = B
            .comment("Damage of a falling star landing next to you, in half hearts. The landing spot is shown on the ground for a few seconds first.")
            .defineInRange("starfallDamage", 8.0, 0.0, 1000.0);
    public static final ModConfigSpec.IntValue MAX_VISITORS = B
            .comment("Most Rift Visitors (creatures from the other world, which come through a Rift over 75% grown) out at once round a Rift.")
            .defineInRange("maxVisitors", 2, 0, 16);
    public static final ModConfigSpec.DoubleValue VISITOR_DAMAGE = B
            .comment("Damage of a Rift Visitor's touch in half hearts (before difficulty scaling).")
            .defineInRange("visitorDamage", 5.0, 0.0, 1000.0);
    public static final ModConfigSpec.BooleanValue FREE_POWER = B
            .comment("TESTING ONLY: if true the machine needs no power.")
            .define("freePower", false);

    public static final ModConfigSpec SPEC = B.build();
}
