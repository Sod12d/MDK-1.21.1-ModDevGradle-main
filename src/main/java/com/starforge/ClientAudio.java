package com.starforge;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Looping machine hum and Rift roar. Each has a close, full version and a muffled "distant" version that carries
 * much further, so you hear the forge and the Rift from far away as a low rumble that gets richer as you approach.
 */
@EventBusSubscriber(modid = StarForge.MODID, value = Dist.CLIENT)
public final class ClientAudio {
    private static final Map<StarForgeBE, Loop> MACHINE = new IdentityHashMap<>();
    private static final Map<Long, Loop> DRONE = new HashMap<>();
    private static final Map<Long, Loop> RIFT_NEAR = new HashMap<>();
    private static final Map<Long, Loop> RIFT_FAR = new HashMap<>();
    private static final Map<Long, Loop> RIFT_WHISPER = new HashMap<>();
    private static final Map<Long, Float> BEAT = new HashMap<>();

    private ClientAudio() {}

    /** The sound of a wave flying up the beam: it follows the orb (kept within earshot so it stays loud) and drops in pitch as it recedes. */
    private static final class WaveLoop extends AbstractSoundInstance implements TickableSoundInstance {
        private final StarForgeBE be;
        private final long start;
        private boolean done = false;

        WaveLoop(StarForgeBE be, long start) {
            super(StarForge.SND_RIFT_WAVE.get(), SoundSource.BLOCKS, RandomSource.create());
            this.be = be;
            this.start = start;
            this.looping = false;
            this.delay = 0;
            this.volume = 1.0f;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) { x = mc.player.getX(); y = mc.player.getY() + 6; z = mc.player.getZ(); }
        }

        @Override public boolean isStopped() { return done; }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null || be.isRemoved()) { done = true; return; }
            long t = mc.level.getGameTime() - start;
            if (t >= StarForgeBE.WAVE_TRAVEL) { done = true; return; }
            float u = t / (float) StarForgeBE.WAVE_TRAVEL;
            ClientRifts.Cell cell = ClientRifts.cell(be.getBlockPos(), mc.level.getGameTime());
            double bx = be.getBlockPos().getX() + 0.5, by = be.getBlockPos().getY() + 1.0, bz = be.getBlockPos().getZ() + 0.5;
            double tx = cell != null ? cell.cx : bx, tz = cell != null ? cell.cz : bz;
            double ty = RiftGeom.centerY(cell != null ? cell.cy : be.getBlockPos().getY(), mc.level);
            double ox = bx + (tx - bx) * u, oy = by + (ty - by) * u, oz = bz + (tz - bz) * u;
            double dx = ox - mc.player.getX(), dy = oy - mc.player.getEyeY(), dz = oz - mc.player.getZ();
            double len = Math.max(0.001, Math.sqrt(dx * dx + dy * dy + dz * dz)), k = Math.min(len, 26.0) / len;
            x = mc.player.getX() + dx * k;
            y = mc.player.getEyeY() + dy * k;
            z = mc.player.getZ() + dz * k;
            pitch = 1.15f - 0.35f * u;
            float master = 0.6f + 0.4f * (float) (double) ClientConfig.AMBIENT.get();
            volume = master * (1.0f - 0.35f * u * u);
        }
    }

    /** Called by the machine at the instant a wave is released. */
    public static void startWave(StarForgeBE be) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        mc.getSoundManager().play(new WaveLoop(be, mc.level.getGameTime()));
    }

    /** A looping sound we move and fade ourselves every tick. */
    private static final class Loop extends AbstractSoundInstance implements TickableSoundInstance {
        float target = 0f;
        int quiet = 0;
        private boolean halted = false;

        Loop(SoundEvent ev, SoundSource src) {
            super(ev, src, RandomSource.create());
            this.looping = true;
            this.delay = 0;
            this.volume = 0.01f;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
        }

        void place(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
        void pitch(float p) { this.pitch = p; }
        void halt() { halted = true; }
        float current() { return volume; }

        @Override public boolean isStopped() { return halted; }

        @Override
        public void tick() {
            volume += (target - volume) * 0.12f;
            if (volume < 0.0005f) volume = 0.0005f;
        }
    }

    private static Loop start(Minecraft mc, SoundEvent ev, SoundSource src) {
        Loop l = new Loop(ev, src);
        mc.getSoundManager().play(l);
        return l;
    }

    private static void stopAll() {
        for (Loop l : MACHINE.values()) l.halt();
        for (Loop l : DRONE.values()) l.halt();
        for (Loop l : RIFT_NEAR.values()) l.halt();
        for (Loop l : RIFT_FAR.values()) l.halt();
        for (Loop l : RIFT_WHISPER.values()) l.halt();
        MACHINE.clear(); DRONE.clear(); RIFT_NEAR.clear(); RIFT_FAR.clear(); RIFT_WHISPER.clear(); BEAT.clear();
    }

    /** Fade a loop to 'vol'; once it has been silent for two seconds it is stopped and dropped. */
    private static <K> void drive(Minecraft mc, Map<K, Loop> map, K key, SoundEvent ev, SoundSource src,
            float vol, double x, double y, double z, float pitch) {
        Loop l = map.get(key);
        if (l == null) {
            if (vol < 0.01f) return;
            l = start(mc, ev, src);
            l.place(x, y, z);
            map.put(key, l);
        }
        l.place(x, y, z);
        l.pitch(pitch);
        l.target = vol;
        l.quiet = vol < 0.01f ? l.quiet + 1 : 0;
    }

    private static <K> void prune(Map<K, Loop> map, java.util.Set<K> alive) {
        Iterator<Map.Entry<K, Loop>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<K, Loop> e = it.next();
            boolean gone = !alive.contains(e.getKey());
            if (gone) e.getValue().target = 0f;
            if (e.getValue().quiet > 40 || (gone && e.getValue().current() < 0.01f)) {
                e.getValue().halt();
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            if (!MACHINE.isEmpty() || !DRONE.isEmpty() || !RIFT_NEAR.isEmpty() || !RIFT_FAR.isEmpty()) stopAll();
            return;
        }
        float master = (float) (double) ClientConfig.AMBIENT.get();
        long now = mc.level.getGameTime();
        double px = mc.player.getX(), py = mc.player.getY(), pz = mc.player.getZ();

        java.util.Set<StarForgeBE> seenM = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        java.util.Set<Long> seenC = new java.util.HashSet<>();

        for (Map.Entry<Long, ClientRifts.Cell> en : ClientRifts.all().entrySet()) {
            ClientRifts.Cell c = en.getValue();
            if (c.machines.isEmpty()) continue;
            c.advance(now);
            Long key = en.getKey();
            seenC.add(key);

            // --- machines: close hum for the nearest ones (the loop's pitch winds up with the boot)
            double nearest = 1e9;
            for (StarForgeBE m : c.machines) {
                if (m.isRemoved()) continue;
                float a = m.getAnim(1f);
                double mx = m.getBlockPos().getX() + 0.5, my = m.getBlockPos().getY() + 0.5, mz = m.getBlockPos().getZ() + 0.5;
                double d = Math.sqrt((mx - px) * (mx - px) + (my - py) * (my - py) + (mz - pz) * (mz - pz));
                nearest = Math.min(nearest, d);
                if (a > 0.04f && d < 64 && (MACHINE.containsKey(m) || MACHINE.size() < 10)) {
                    float tier = 1.0f - 0.1f * m.tier().ordinal();
                    float vol = (float) Math.pow(a, 1.5) * 0.55f * master * (1f - FxDraw.ss(36f, 62f, (float) d));
                    drive(mc, MACHINE, m, StarForge.SND_HUM.get(), SoundSource.BLOCKS, vol, mx, my, mz, tier * (0.8f + 0.35f * a));
                    seenM.add(m);
                }
            }

            // --- the same machines heard from afar: one muffled drone per area
            float run = FxDraw.ss(0.05f, 0.5f, c.maxAnim);
            float farVol = master * Math.min(1f, 0.4f + 0.12f * c.machines.size()) * run
                    * (0.3f + 0.7f * FxDraw.ss(20f, 90f, (float) nearest));
            drive(mc, DRONE, key, StarForge.SND_HUM_FAR.get(), SoundSource.BLOCKS, farVol, c.cx, c.cy + 1, c.cz, 1.0f);
        }

        // --- the Rifts themselves (ones held open by machines, and closing ones): a roar from the direction of the Rift
        java.util.Set<Long> seenR = new java.util.HashSet<>();
        java.util.List<Long> awoke = ClientRifts.pollAwakened();
        for (ClientRifts.View v : ClientRifts.views(now, mc.level)) {
            seenR.add(v.key);
            double dx = v.cx - px, dz = v.cz - pz;
            double d = Math.hypot(dx, dz);
            double edge = Math.max(0.0, d - v.reach * 0.6);
            float inten = 0.35f + 0.65f * (float) Math.sqrt(Math.max(0f, v.shown));
            float boost = 1f + 0.5f * v.flash;
            float nearV = (1f - FxDraw.ss(25f, 150f, (float) edge)) * inten * v.open * master * boost;
            float farV = FxDraw.ss(15f, 120f, (float) edge) * (1f - FxDraw.ss(300f, 520f, (float) edge))
                    * (0.45f + 0.55f * inten) * v.open * master * boost;
            // the sound comes from the direction of the Rift, 22 blocks above you (straight above once you are under it)
            double off = Math.min(edge, 30.0);
            double ex = d > 0.001 ? px + dx / d * off : px, ez = d > 0.001 ? pz + dz / d * off : pz;
            drive(mc, RIFT_NEAR, v.key, StarForge.SND_RIFT_AMBIENT.get(), SoundSource.AMBIENT, Math.min(1f, nearV), ex, py + 22, ez, 1.0f);
            drive(mc, RIFT_FAR, v.key, StarForge.SND_RIFT_AMBIENT_FAR.get(), SoundSource.AMBIENT, Math.min(1f, farV), ex, py + 22, ez, 1.0f);

            float g = v.shown;
            // --- the eye begins to wake: a vast groan from the Rift and a tremor
            if (awoke.contains(v.seed)) {
                float av = (1f - FxDraw.ss(150f, 500f, (float) edge)) * master;
                if (av > 0.02f) mc.level.playLocalSound(ex, py + 22, ez, StarForge.SND_RIFT_AWAKEN.get(), SoundSource.AMBIENT, Math.min(1f, av), 1f, false);
                if (ClientConfig.INCURSION_FX.get() && edge <= 200) ShakeState.add(0.35f);
            }
            // --- whispers, only when you stand under a well-grown Rift
            float wv = FxDraw.ss(0.4f, 0.9f, g) * (1f - FxDraw.ss(0f, 80f, (float) edge)) * v.open * master * 0.9f;
            drive(mc, RIFT_WHISPER, v.key, StarForge.SND_RIFT_WHISPERS.get(), SoundSource.AMBIENT, Math.min(1f, wv), ex, py + 8, ez, 1.0f);

            // --- the heartbeat: a thump on each beat, heard from afar, and felt as a tremor underfoot when you are beneath it
            if (g >= 0.15f) {
                float ph = RiftBeat.phase(now, g);
                Float pv = BEAT.put(v.key, ph);
                float prev = pv == null ? ph : pv;
                boolean lub = ph < prev - 0.5f, dub = prev < 0.22f && ph >= 0.22f && ph - prev < 0.3f;
                if (lub || dub) {
                    float hv = FxDraw.ss(0.15f, 0.8f, g) * (1f - FxDraw.ss(40f, 320f, (float) edge)) * v.open * master * (lub ? 1f : 0.65f);
                    if (hv > 0.02f) mc.level.playLocalSound(ex, py + 22, ez, StarForge.SND_RIFT_HEART.get(), SoundSource.AMBIENT, Math.min(1f, hv), lub ? 1f : 0.9f, false);
                    if (lub && edge <= 0 && g >= 0.6f && ClientConfig.INCURSION_FX.get()) ShakeState.add(0.04f + 0.10f * g);
                }
            }

            // --- the eyes: a low swelling drone from the direction of each one as it opens
            if (g > 0.35f && ClientConfig.RIFT_EYES.get()) {
                RiftEyes.update(v.seed, g, v.radius, now);
                RiftEyes.Slot[] slots = RiftEyes.get(v.seed);
                for (int i = 0; i < RiftEyes.SLOTS; i++) {
                    RiftEyes.Slot s0 = slots[i];
                    int ev = RiftEyes.event(now, i);
                    if (!s0.valid || s0.soundEv == ev || RiftEyes.cyclePos(now, i) > 0.12f) continue;
                    s0.soundEv = ev;
                    double ox = v.cx + s0.x - px, oy = v.cy + s0.y - py, oz = v.cz + s0.z - pz;
                    double dist = Math.sqrt(ox * ox + oy * oy + oz * oz);
                    if (dist > 520) continue;
                    double k = Math.min(dist, 30.0) / Math.max(dist, 1e-3);
                    float vol = (1f - FxDraw.ss(150f, 520f, (float) dist)) * master * FxDraw.ss(0.35f, 0.6f, g);
                    if (vol > 0.02f) mc.level.playLocalSound(px + ox * k, py + oy * k, pz + oz * k, StarForge.SND_RIFT_EYE.get(), SoundSource.AMBIENT, Math.min(1f, vol), 1f, false);
                }
            }
        }
        prune(MACHINE, seenM);
        prune(DRONE, seenC);
        prune(RIFT_NEAR, seenR);
        prune(RIFT_FAR, seenR);
        prune(RIFT_WHISPER, seenR);
        BEAT.keySet().retainAll(seenR);
    }
}
