package com.starforge;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Dev tools (operators only). Every command acts on the Rift nearest to you (or the one over the 48x48 area you stand in).
 *
 *   /starforge rift info                          full readout: growth, size, reach, machines, tendrils, speeds, time to full/empty
 *   /starforge rift set <0-1>                     set the growth (0 = nothing, 1 = the whole sky cracked)
 *   /starforge rift add <-1..1>                   add (or subtract) growth
 *   /starforge rift mode auto|grow|decay|hold     force it to GROW (even with the machines off), DECAY (even with them running),
 *                                                 or HOLD still. AUTO = normal: grows while machines run, shrinks when they stop
 *   /starforge rift speed <grow> <decay>          speed multipliers (until restart), e.g. 200 200. "speed reset" undoes it
 *   /starforge rift wave                          make the running machines fire a wave right now
 *   /starforge rift storm                         start a Rift storm now (needs a running machine; storms strike near players under a big Rift)
 *   /starforge rift meteor                        a falling star near you (needs a Rift; the landing spot shows on the ground first)
 *   /starforge rift visitors <count>              Rift Visitors come through a crack near you
 *   /starforge rift seal                          seal the nearest Rift (like the Rift Seal item, without the item)
 *   /starforge rift tendrils <count>              spawn tendrils right now near you (ignores the limits)
 *   /starforge rift clear                         remove the Rift's tendrils
 *   /starforge rift reset                         growth 0, mode auto, normal speeds, no tendrils, no closing rift
 *   /starforge sound <name>                       play one of the mod's sounds at your position (tab-complete the names)
 */
@EventBusSubscriber(modid = StarForge.MODID)
public final class RiftCommands {
    private RiftCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> rift = Commands.literal("rift")
                .then(Commands.literal("info").executes(ctx -> info(ctx.getSource())))
                .then(Commands.literal("set").then(Commands.argument("growth", FloatArgumentType.floatArg(0f, 1f))
                        .executes(ctx -> set(ctx.getSource(), FloatArgumentType.getFloat(ctx, "growth"), false))))
                .then(Commands.literal("add").then(Commands.argument("amount", FloatArgumentType.floatArg(-1f, 1f))
                        .executes(ctx -> set(ctx.getSource(), FloatArgumentType.getFloat(ctx, "amount"), true))))
                .then(modeCommands())
                .then(speedCommands())
                .then(Commands.literal("wave").executes(ctx -> wave(ctx.getSource())))
                .then(Commands.literal("storm").executes(ctx -> storm(ctx.getSource())))
                .then(Commands.literal("meteor").executes(ctx -> meteor(ctx.getSource())))
                .then(Commands.literal("visitors").then(Commands.argument("count", IntegerArgumentType.integer(1, 8))
                        .executes(ctx -> visitors(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("seal").executes(ctx -> seal(ctx.getSource())))
                .then(Commands.literal("tendrils").then(Commands.argument("count", IntegerArgumentType.integer(1, 32))
                        .executes(ctx -> tendrils(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("clear").executes(ctx -> clear(ctx.getSource())))
                .then(Commands.literal("reset").executes(ctx -> reset(ctx.getSource())));
        LiteralArgumentBuilder<CommandSourceStack> sound = Commands.literal("sound").then(
                Commands.argument("name", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                StarForge.SOUNDS.getEntries().stream().map(h -> h.getId().getPath()), builder))
                        .executes(ctx -> sound(ctx.getSource(), StringArgumentType.getString(ctx, "name"))));
        event.getDispatcher().register(Commands.literal("starforge").requires(src -> src.hasPermission(2)).then(rift).then(sound));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> modeCommands() {
        LiteralArgumentBuilder<CommandSourceStack> mode = Commands.literal("mode");
        for (RiftNetwork.Mode m : RiftNetwork.Mode.values()) {
            mode.then(Commands.literal(m.name().toLowerCase()).executes(ctx -> mode(ctx.getSource(), m)));
        }
        return mode;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> speedCommands() {
        var decayArg = Commands.argument("decay", DoubleArgumentType.doubleArg(0, 1000000))
                .executes(ctx -> speed(ctx.getSource(),
                        DoubleArgumentType.getDouble(ctx, "grow"), DoubleArgumentType.getDouble(ctx, "decay")));
        var growArg = Commands.argument("grow", DoubleArgumentType.doubleArg(0, 1000000)).then(decayArg);
        return Commands.literal("speed")
                .then(Commands.literal("reset").executes(ctx -> speed(ctx.getSource(), -1, -1)))
                .then(growArg);
    }

    // ------------------------------------------------------------------ helpers
    private static int say(CommandSourceStack src, String msg) {
        src.sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    private static int fail(CommandSourceStack src, String msg) {
        src.sendFailure(Component.literal(msg));
        return 0;
    }

    private static long area(CommandSourceStack src) {
        return RiftNetwork.nearest(src.getLevel(), src.getPosition());
    }

    private static String eta(float g, boolean running, int power) {
        RiftNetwork.Mode m = RiftNetwork.mode;
        if (m == RiftNetwork.Mode.HOLD) return "frozen (mode hold)";
        boolean growing = m == RiftNetwork.Mode.GROW || (m == RiftNetwork.Mode.AUTO && running);
        if (growing) {
            float step = RiftNetwork.growStep(running ? power : 1);
            if (step <= 0f) return "not growing (speed 0)";
            return String.format("growing, full in about %.0f s", (1f - g) / step / 20f);
        }
        float step = RiftNetwork.decayStep();
        if (m == RiftNetwork.Mode.AUTO && Config.RIFT_DECAY_HOURS.get() <= 0) return "machines off, but decay is disabled in the config";
        if (step <= 0f) return "not shrinking (speed 0)";
        return String.format("shrinking, gone in about %.0f s", g / step / 20f);
    }

    // ------------------------------------------------------------------ commands
    private static int info(CommandSourceStack src) {
        ServerLevel sl = src.getLevel();
        long key = area(src);
        RiftSavedData.State st = RiftSavedData.get(sl).state(key);
        ChunkPos cp = new ChunkPos(key);
        int running = RiftNetwork.running(sl, key).size(), loaded = RiftNetwork.loaded(sl, key).size();
        int power = RiftNetwork.power(sl, key);
        Vec3 c = RiftNetwork.centerOfArea(sl, key, src.getPosition().y);
        int tendrils = RiftNetwork.tendrilsOf(sl, key, c, st.growth).size();
        say(src, String.format("Rift over area (%d, %d), blocks %d..%d / %d..%d", cp.x, cp.z, cp.x * RiftNetwork.CELL, cp.x * RiftNetwork.CELL + RiftNetwork.CELL - 1,
                cp.z * RiftNetwork.CELL, cp.z * RiftNetwork.CELL + RiftNetwork.CELL - 1));
        say(src, String.format("  growth %.1f%% | mode %s | portal radius ~%d | sky cracks reach ~%d blocks",
                st.growth * 100f, RiftNetwork.mode, (int) RiftGeom.radius(st.growth, power), (int) RiftGeom.skyReach(st.growth)));
        say(src, String.format("  machines %d running / %d loaded | power %d | tendrils %d (wants %d)",
                running, loaded, power, tendrils, RiftNetwork.desiredTendrils(st.growth)));
        say(src, String.format("  speed x%s grow, x%s decay | %s", RiftNetwork.growthMul(), RiftNetwork.decayMul(), eta(st.growth, running > 0, power)));
        if (st.growth >= RiftGeom.PERSIST)
            say(src, "  over 50%: it stays open for good, with or without a machine, and only a Rift Seal closes it.");
        for (RiftRemnant r : RiftRemnant.find(sl, key))
            if (r.persistent()) say(src, "  held open by itself (no machine needed): seal it to close it.");
            else say(src, String.format("  a closing Rift is here: %.0f%% shut, %.1f%% grown (it closes by itself; place a machine here to take it back)",
                    (1f - r.growthNow() / Math.max(0.001f, r.g0())) * 100f, r.growthNow() * 100f));
        if (loaded == 0 && RiftRemnant.find(sl, key).isEmpty()) say(src, "  (no Star Forge is loaded in this area, so there is nothing to see here)");
        return 1;
    }

    private static int set(CommandSourceStack src, float value, boolean relative) {
        ServerLevel sl = src.getLevel();
        long key = area(src);
        RiftSavedData data = RiftSavedData.get(sl);
        RiftSavedData.State st = data.state(key);
        st.growth = Math.max(0f, Math.min(1f, relative ? st.growth + value : value));
        st.sent = -1f;
        data.setDirty();
        say(src, String.format("Rift growth is now %.1f%% (portal ~%d, sky cracks reach ~%d blocks)", st.growth * 100f,
                (int) RiftGeom.radius(st.growth, 1), (int) RiftGeom.skyReach(st.growth)));
        if (!RiftNetwork.hasMachines(sl, key)) say(src, "  (no Star Forge is loaded in this area: place one here to see it)");
        return 1;
    }

    private static int mode(CommandSourceStack src, RiftNetwork.Mode m) {
        RiftNetwork.mode = m;
        return say(src, switch (m) {
            case AUTO -> "Mode AUTO: the Rift grows while machines run and shrinks when they are off.";
            case GROW -> "Mode GROW: the Rift grows all the time, even with every machine switched off.";
            case DECAY -> "Mode DECAY: the Rift shrinks all the time, even while machines run.";
            case HOLD -> "Mode HOLD: the Rift is frozen where it is.";
        });
    }

    private static int speed(CommandSourceStack src, double grow, double decay) {
        RiftNetwork.devGrowth = grow;
        RiftNetwork.devDecay = decay;
        return say(src, grow < 0 ? "Rift speeds are back to the config values."
                : "Rift growth x" + grow + ", decay x" + decay + " (until the server restarts). Try /starforge rift info for the time left.");
    }

    private static int wave(CommandSourceStack src) {
        int n = RiftNetwork.forceWave(src.getLevel(), area(src));
        return n > 0 ? say(src, "Firing a wave from " + n + " running machine(s): charge, release, then the strike about 8 seconds later.")
                : fail(src, "No running Star Forge in this area (switch one on first).");
    }

    private static int storm(CommandSourceStack src) {
        return RiftNetwork.forceStorm(src.getLevel(), area(src))
                ? say(src, "A storm is starting: watch for the rings of light on the ground, bolts follow about a second later. (It strikes near players under a Rift that is over half grown.)")
                : fail(src, "Needs a running Star Forge in this area.");
    }

    private static int meteor(CommandSourceStack src) {
        return RiftNetwork.forceMeteor(src.getLevel(), area(src), src.getPosition())
                ? say(src, "A star is coming down near you: look for the ring of light on the ground.")
                : fail(src, "Could not place one (needs a player near, with loaded ground, and sky above).");
    }

    private static int visitors(CommandSourceStack src, int count) {
        int n = RiftNetwork.forceVisitors(src.getLevel(), area(src), count);
        return n > 0 ? say(src, n + " visitor(s) slipped out of a crack near you.") : fail(src, "Could not place a visitor (needs a player near, with loaded ground).");
    }

    private static int seal(CommandSourceStack src) {
        return RiftNetwork.seal(src.getLevel(), area(src))
                ? say(src, "Sealed: the Rift will close over the next minute or so (whatever its machines do for three minutes).")
                : fail(src, "No Rift to seal here.");
    }

    private static int tendrils(CommandSourceStack src, int count) {
        int n = RiftNetwork.spawnNow(src.getLevel(), area(src), count);
        return n > 0 ? say(src, "Spawned " + n + " tendril(s) near you; they take a while to come down out of the sky.")
                : fail(src, "Could not place a tendril (no loaded ground near a player?).");
    }

    private static int clear(CommandSourceStack src) {
        return say(src, "Removed " + RiftNetwork.clearTendrils(src.getLevel(), area(src)) + " tendril(s).");
    }

    private static int sound(CommandSourceStack src, String name) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(StarForge.MODID, name);
        SoundEvent ev = BuiltInRegistries.SOUND_EVENT.get(id);
        if (ev == null) return fail(src, "No sound called " + id + " (press Tab after /starforge sound to list them).");
        Vec3 p = src.getPosition();
        src.getLevel().playSound(null, p.x, p.y, p.z, ev, SoundSource.BLOCKS, 1.0f, 1.0f);
        return say(src, "Playing " + id + " at your position.");
    }

    private static int reset(CommandSourceStack src) {
        ServerLevel sl = src.getLevel();
        long key = area(src);
        RiftSavedData data = RiftSavedData.get(sl);
        RiftSavedData.State st = data.state(key);
        st.growth = 0f;
        st.sent = -1f;
        data.setDirty();
        RiftNetwork.mode = RiftNetwork.Mode.AUTO;
        RiftNetwork.devGrowth = -1;
        RiftNetwork.devDecay = -1;
        int n = RiftNetwork.clearTendrils(sl, key);
        int r = RiftNetwork.clearRemnants(sl, key);
        return say(src, "Rift reset: growth 0, mode auto, normal speeds, " + n + " tendril(s) and " + r + " closing rift(s) removed.");
    }
}
