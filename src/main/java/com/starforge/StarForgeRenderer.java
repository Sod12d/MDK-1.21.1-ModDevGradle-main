package com.starforge;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import static com.starforge.FxDraw.argb;
import static com.starforge.FxDraw.bigBolt;
import static com.starforge.FxDraw.billboard;
import static com.starforge.FxDraw.bolt;
import static com.starforge.FxDraw.camDist;
import static com.starforge.FxDraw.crystal;
import static com.starforge.FxDraw.diamond;
import static com.starforge.FxDraw.disc;
import static com.starforge.FxDraw.layer;
import static com.starforge.FxDraw.line;
import static com.starforge.FxDraw.quad;
import static com.starforge.FxDraw.ribbon;
import static com.starforge.FxDraw.ring;
import static com.starforge.FxDraw.ringArc;
import static com.starforge.FxDraw.ss;
import static com.starforge.FxDraw.texSquare;
import static com.starforge.FxDraw.texSquareAt;
import static com.starforge.FxDraw.texSquareZ;
import static com.starforge.FxDraw.vert;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The animated show around a working machine, drawn as real glowing geometry.
 *
 * Boot sequence (about 8 s): sigil on the ground, gyroscope rings, inner core ignition,
 * the Nether Star, then a beam that climbs to the shared RIFT in the sky.
 *
 * The Rift: all running machines in the same 48-block area aim their beams at one rift. Every 5-10 seconds a machine
 * charges up and sends a bright wave up its beam; when it arrives the rift flashes, sends out a shockwave and GROWS.
 */
public class StarForgeRenderer implements BlockEntityRenderer<StarForgeBE> {
    private static final ResourceLocation BEAM = FxDraw.WHITE;                       // plain white (rings, lines)
    private static final ResourceLocation BEAM_FX = FxDraw.BEAM;
    private static final ResourceLocation RIFT_TEX = FxDraw.RIFT;
    private static final float[] WHITE_C = {1f, 1f, 1f};
    /** Glow colour per tier: cyan, gold, magenta. */
    private static final float[][] COL = {{0.35f, 0.85f, 1.0f}, {1.0f, 0.72f, 0.25f}, {0.85f, 0.35f, 1.0f}};

    static float[] tierColor(int tier) {
        return COL[Mth.clamp(tier, 0, COL.length - 1)];
    }

    private static final float[][] STARS = new float[44][4];
    static {
        Random r = new Random(1234);
        for (float[] s : STARS) {
            s[0] = (float) Math.sqrt(r.nextFloat()) * 0.9f;     // distance from centre
            s[1] = r.nextFloat() * 6.2832f;                      // angle
            s[2] = 0.5f + r.nextFloat();                         // size
            s[3] = r.nextFloat() * 6.2832f;                      // twinkle phase
        }
    }

    /** Fixed direction the long axis of the rift points (it never turns to face anyone and is never tilted). */
    static final float RIFT_YAW = 25f;

    /**
     * Branching cracks that spread out from the rift across the sky.
     * Each entry: {startAngle, delay, x0, y0, x1, y1, ...} with points in units of the rift radius.
     */
    private static final List<float[]> CRACKS = new ArrayList<>();
    static {
        Random r = new Random(77);
        int mains = 12;
        for (int i = 0; i < mains; i++) {
            float ang = (i + r.nextFloat() * 0.6f) * (6.2832f / mains);
            float phi = ang;
            int n = 15;
            float[] px = new float[n + 1], py = new float[n + 1], ph = new float[n + 1];
            ph[0] = phi;
            for (int j = 1; j <= n; j++) {
                phi += (r.nextFloat() - 0.5f) * 0.9f;
                ph[j] = phi;
                float step = 0.17f * (0.8f + r.nextFloat() * 0.5f);
                px[j] = px[j - 1] + (float) Math.cos(phi) * step;
                py[j] = py[j - 1] + (float) Math.sin(phi) * step;
            }
            CRACKS.add(toCrack(ang, 0f, px, py, n));
            for (int b : new int[]{4, 8, 11}) {
                if (r.nextFloat() < 0.35f) continue;
                int bn = 5;
                float[] bx = new float[bn + 1], by = new float[bn + 1];
                bx[0] = px[b]; by[0] = py[b];
                float bp = ph[b] + (r.nextBoolean() ? 0.8f : -0.8f);
                for (int j = 1; j <= bn; j++) {
                    bp += (r.nextFloat() - 0.5f) * 0.8f;
                    float step = 0.14f * (0.8f + r.nextFloat() * 0.5f);
                    bx[j] = bx[j - 1] + (float) Math.cos(bp) * step;
                    by[j] = by[j - 1] + (float) Math.sin(bp) * step;
                }
                CRACKS.add(toCrack(ang, 0.25f + 0.04f * b, bx, by, bn));
            }
        }
    }

    private static float[] toCrack(float ang, float delay, float[] x, float[] y, int last) {
        float[] out = new float[2 + (last + 1) * 2];
        out[0] = ang;
        out[1] = delay;
        for (int i = 0; i <= last; i++) { out[2 + i * 2] = x[i]; out[3 + i * 2] = y[i]; }
        return out;
    }

    private final ItemRenderer itemRenderer;

    public StarForgeRenderer(BlockEntityRendererProvider.Context ctx) {
        this.itemRenderer = ctx.getItemRenderer();
    }

    @Override
    public boolean shouldRenderOffScreen(StarForgeBE be) {
        return true;
    }

    /** The visibility box reaches from the block up to the sky (and sideways to the rift), so looking up never hides it. */
    @Override
    public AABB getRenderBoundingBox(StarForgeBE be) {
        BlockPos p = be.getBlockPos();
        Level lvl = be.getLevel();
        double top = lvl != null ? RiftGeom.centerY(p.getY(), lvl) + 80 : p.getY() + 400;
        ClientRifts.Cell c = ClientRifts.all().get(ClientRifts.key(p));
        double r = Math.max(80.0, c != null ? Math.min(c.radius, 700f) : 80.0);
        return new AABB(p.getX() - r, p.getY() - 1, p.getZ() - r, p.getX() + r + 1, top, p.getZ() + r + 1);
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    // ------------------------------------------------------------------ helpers
    private static VertexConsumer fx(MultiBufferSource buf) {
        return FxDraw.plain(buf);
    }

    /** Ease-out with a small overshoot (the star "pops" into place). */
    private static float back(float x) {
        float t = x - 1f;
        return 1f + 2.70158f * t * t * t + 1.70158f * t * t;
    }

    // ---- rift shape helpers
    /** Slightly ragged, slowly writhing edge of the rift (1 = nominal radius). It is round: the ragged part is small. */
    private static float riftR(float th, float time) {
        return 1f + 0.030f * (float) Math.sin(3 * th + 0.8f + time * 0.012f)
                + 0.022f * (float) Math.sin(5 * th + 2.1f - time * 0.018f)
                + 0.016f * (float) Math.sin(9 * th + 4.0f + time * 0.025f)
                + 0.010f * (float) Math.sin(14 * th + 1.0f - time * 0.03f);
    }

    /** (kept so the shape code stays general) the outline is a plain circle now. */
    private static float pointed(float th) {
        return 1f;
    }

    /** The rift's body: a fan from the centre to the jagged edge, textured with the swirling nebula. */
    private static void voidFan(PoseStack.Pose p, VertexConsumer vc, int cCenter, int cEdge,
            float W, float H, float time, float uvRot) {
        int n = 120;
        float cr = (float) Math.cos(uvRot), sr = (float) Math.sin(uvRot);
        for (int i = 0; i < n; i++) {
            float t0 = (float) (Math.PI * 2 * i / n), t1 = (float) (Math.PI * 2 * (i + 1) / n);
            float r0 = riftR(t0, time), r1 = riftR(t1, time);
            float f0 = pointed(t0), f1 = pointed(t1);
            float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0);
            float c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
            float x0 = c0 * W * r0, y0 = s0 * H * r0 * f0, x1 = c1 * W * r1, y1 = s1 * H * r1 * f1;
            float a0 = c0 * r0 * 0.5f, b0 = s0 * r0 * 0.5f * f0, a1 = c1 * r1 * 0.5f, b1 = s1 * r1 * 0.5f * f1;
            float u0 = 0.5f + cr * a0 - sr * b0, v0 = 0.5f + sr * a0 + cr * b0;
            float u1 = 0.5f + cr * a1 - sr * b1, v1 = 0.5f + sr * a1 + cr * b1;
            vert(p, vc, cCenter, 0, 0, 0, 0.5f, 0.5f);
            vert(p, vc, cCenter, 0, 0, 0, 0.5f, 0.5f);
            vert(p, vc, cEdge, x1, y1, 0, u1, v1);
            vert(p, vc, cEdge, x0, y0, 0, u0, v0);
            vert(p, vc, cEdge, x0, y0, 0, u0, v0);
            vert(p, vc, cEdge, x1, y1, 0, u1, v1);
            vert(p, vc, cCenter, 0, 0, 0, 0.5f, 0.5f);
            vert(p, vc, cCenter, 0, 0, 0, 0.5f, 0.5f);
        }
    }

    /** A band following the tear's outline between scale f0 (colour cIn) and f1 (colour cOut): glowing edges. */
    private static void rim(PoseStack.Pose p, VertexConsumer vc, int cIn, int cOut,
            float W, float H, float time, float f0, float f1) {
        int n = 120;
        for (int i = 0; i < n; i++) {
            float t0 = (float) (Math.PI * 2 * i / n), t1 = (float) (Math.PI * 2 * (i + 1) / n);
            float r0 = riftR(t0, time), r1 = riftR(t1, time);
            float ax = (float) Math.cos(t0) * W * r0, ay = (float) Math.sin(t0) * H * r0 * pointed(t0);
            float bx = (float) Math.cos(t1) * W * r1, by = (float) Math.sin(t1) * H * r1 * pointed(t1);
            quad(p, vc, cIn, cOut, 0f, 1f, ax * f0, ay * f0, 0, bx * f0, by * f0, 0, bx * f1, by * f1, 0, ax * f1, ay * f1, 0);
        }
    }

    /** Cracks spreading out across the sky from the rift. spread (0..1) is how far they have grown. */
    private static void cracks(PoseStack.Pose p, VertexConsumer vc, float[] c, float W, float H, float R,
            float spread, float alpha, float time) {
        for (float[] cr : CRACKS) {
            float ang = cr[0], delay = cr[1];
            float g = Mth.clamp((spread - delay) / (1f - delay), 0f, 1f);
            if (g <= 0f) continue;
            int pts = (cr.length - 2) / 2;
            float reveal = g * (pts - 1);
            float ox = (float) Math.cos(ang) * W, oy = (float) Math.sin(ang) * H * pointed(ang);
            float prevx = ox + cr[2] * R, prevy = oy + cr[3] * R;
            for (int j = 1; j < pts; j++) {
                if (j - 1 >= reveal) break;
                float f = Math.min(1f, reveal - (j - 1));
                float nx = ox + cr[2 + j * 2] * R, ny = oy + cr[3 + j * 2] * R;
                float ex = prevx + (nx - prevx) * f, ey = prevy + (ny - prevy) * f;
                float u = j / (float) pts;
                float w = R * 0.018f * (1f - 0.75f * u);
                float a = alpha * (1f - 0.6f * u) * (0.75f + 0.25f * (float) Math.sin(time * 0.08f + ang * 5 + j));
                line(p, vc, argb(a, c, 1.8f), prevx, prevy, 0, ex, ey, 0, w);
                line(p, vc, argb(a * 0.28f, c, 1.4f), prevx, prevy, 0, ex, ey, 0, w * 3.2f);
                prevx = nx; prevy = ny;
            }
        }
    }

    /** Slow tendrils of energy hanging down out of the rift and swaying (local -z is down). */
    private static void tendrils(PoseStack.Pose p, VertexConsumer vc, float[] c, float W, float H, float size,
            float spread, float alpha, float time) {
        int n = 4 + (int) (8 * spread);
        for (int k = 0; k < n; k++) {
            float a0 = k * 2.39996f;
            float x0 = (float) Math.cos(a0) * W * 0.75f, y0 = (float) Math.sin(a0) * H * 0.75f;
            float len = size * (0.35f + 0.9f * ((k * 0.37f) % 1f)) * (0.3f + 0.7f * spread);
            float px = x0, py = y0, pz = 0f;
            for (int j = 1; j <= 16; j++) {
                float u = j / 16f;
                float nx = x0 + (float) Math.sin(time * 0.03f + u * 3.2f + k) * size * 0.07f * u;
                float ny = y0 + (float) Math.cos(time * 0.025f + u * 2.6f + k * 1.7f) * size * 0.07f * u;
                float nz = -u * len;
                float w = size * 0.014f * (1f - 0.8f * u) + 0.03f;
                line(p, vc, argb(alpha * 0.85f * (1f - 0.8f * u), c, 1.6f), px, py, pz, nx, ny, nz, w);
                line(p, vc, argb(alpha * 0.25f * (1f - u), c, 1.3f), px, py, pz, nx, ny, nz, w * 3f);
                px = nx; py = ny; pz = nz;
            }
            crystal(p, vc, argb(alpha, c, 2.2f), px, py, pz, size * 0.012f + 0.1f, time * 0.05f + k);   // glowing tip
        }
    }

    /** Crystal shards drifting slowly down out of the rift (about 40 seconds per fall). */
    private static void debris(PoseStack.Pose p, VertexConsumer vc, float[] c, float W, float H, float size,
            float spread, float alpha, float time) {
        int n = 8 + (int) (16 * spread);
        float cyc = 800f;
        for (int k = 0; k < n; k++) {
            float t0 = time + k * cyc / n;
            long cycle = (long) Math.floor(t0 / cyc);
            float ph = (t0 % cyc) / cyc;
            Random rnd = new Random(cycle * 7919L + k * 104729L);
            float ang = rnd.nextFloat() * 6.2832f, sr2 = (float) Math.sqrt(rnd.nextFloat()) * 0.85f;
            float x = (float) Math.cos(ang) * W * sr2 + (rnd.nextFloat() - 0.5f) * size * 0.5f * ph;
            float y = (float) Math.sin(ang) * H * sr2 + (rnd.nextFloat() - 0.5f) * size * 0.5f * ph;
            float d = ph * size * 1.5f;
            float fade = ss(0f, 0.08f, ph) * (1f - ss(0.75f, 1f, ph));
            float s = size * 0.016f * (0.6f + rnd.nextFloat());
            crystal(p, vc, argb(alpha * fade * 0.9f, c, 1.9f), x, y, -d, s, time * 0.03f + k);
            line(p, vc, argb(alpha * fade * 0.3f, c, 1.4f), x, y, -d, x, y, -d + s * 9f, s * 0.15f);
        }
    }

    /** 1 = eye open, about 0.04 = shut: a blink every 13 seconds or so, now and then a double blink. */
    private static float blink(float time) {
        float t = ((time % 260f) + 260f) % 260f, b = 0f;
        if (t < 8f) b = (float) Math.sin(Math.PI * t / 8f);
        else if (t > 22f && t < 28f && ((int) Math.floor(time / 260f)) % 3 == 0) b = (float) Math.sin(Math.PI * (t - 22f) / 6f);
        return 1f - 0.96f * b;
    }

    /** 0..1: the shut eye stirring in its sleep: twice every twelve seconds or so the slit half-opens for a moment. */
    private static float stir(float time) {
        float t = ((time % 700f) + 700f) % 700f;
        if (t < 90f) return (float) Math.pow(Math.sin(Math.PI * t / 90f), 2);
        if (t > 300f && t < 340f) return 0.6f * (float) Math.pow(Math.sin(Math.PI * (t - 300f) / 40f), 2);
        return 0f;
    }

    /** Seconds... in ticks since the last bolt of a Rift storm struck (large when none did lately). */
    static float stormAge(float time) {
        float a = time - ClientRifts.lastStorm;
        return a >= 0f && a < 200f ? a : 1000f;
    }

    /**
     * The portal is an EYE. The lids part to open it (they close again when the Rift dies, and it blinks now and then), the black
     * hole and its glowing ring are the pupil and iris, and the iris turns to follow you. It beats with the Rift's heartbeat.
     * Drawn in the XY plane (the caller lays it flat); (wx, wy, wz) is the centre in world coordinates, for the gaze. The whole eye
     * (eyeball, iris, pupil, lids) is squashed vertically as the lids close, so it is an almond that narrows to a glowing slit.
     * R is the radius of the iris in blocks. open: 0 = shut, 1 = wide open. hitAge: ticks since a wave struck it.
     */
    static void drawRift(PoseStack pose, MultiBufferSource buf, float[] c,
            float R, float open, float growth, float spin, float time, float flash, float hitAge, float reach,
            double wx, double wy, double wz, long seed) {
        PoseStack.Pose p0 = pose.last();
        float alpha = ss(0f, 0.08f, open);
        float lo = ss(0.02f, 0.98f, open);
        float wake = ClientRifts.awake(seed, growth, time);                // 0 = asleep (a shut slit), 1 = awake
        float eased = lo * lo * (3f - 2f * lo);
        float peek = ss(0.10f, 0.38f, growth) * stir(time) * 0.12f;        // asleep, the slit stirs and now and then half-opens
        float sy = Math.max(0.035f + peek * (1f - wake), eased * wake * (1f - wake * (1f - blink(time))));
        float beat = RiftBeat.env(time, growth);
        float Rd = R * (1f + 0.035f * beat);
        float S = Math.min(Rd, 150f);
        float bright = 1.7f + flash * 0.9f + beat * 0.5f;
        float pin = 1f - ss(0.2f, 0.8f, open);
        float hit = (hitAge >= 0f && hitAge < 90f) ? hitAge : 1000f;
        float hf = hit < 1000f ? (float) Math.exp(-hit / 7f) : 0f;       // 1 at the moment of impact, gone in about a second
        float Rs = Math.max(Rd, Math.min(reach, 700f));

        // where it is looking: the iris turns towards you (the plane's axes are the world's, turned by the fixed yaw and laid flat)
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double dxw = cam.x - wx, dzw = cam.z - wz, ya = Math.toRadians(RIFT_YAW);
        float gxl = (float) (dxw * Math.cos(ya) - dzw * Math.sin(ya)), gyl = (float) (-dxw * Math.sin(ya) - dzw * Math.cos(ya));
        float gd = (float) Math.hypot(gxl, gyl), look = ss(0f, 160f, gd) * 0.16f * Rd * wake;
        float gx = gd > 1e-3f ? gxl / gd * look : 0f, gy = gd > 1e-3f ? gyl / gd * look : 0f;
        gx += (float) Math.sin(time * 0.013f) * 0.02f * Rd;
        gy += (float) Math.cos(time * 0.011f) * 0.015f * Rd;

        // (1) the glow of the slit while the lids are only just parting
        VertexConsumer g = layer(buf, FxDraw.GLOW);
        texSquare(p0, g, argb(0.9f * pin * alpha, c, 2.4f), S * 0.7f);

        pose.pushPose();
        pose.scale(1f, sy, 1f);
        PoseStack.Pose q = pose.last();
        float E = Rd * 2.4f;                                                      // half-size of the eyeball and the lids

        // (2) the eyeball: dark, with glowing threads running in towards the pupil
        VertexConsumer scl = layer(buf, FxDraw.SCLERA);
        texSquareZ(q, scl, argb(alpha, c, 0.55f + beat * 0.3f), E, 0.2f);
        texSquareZ(q, scl, argb(0.6f * alpha, WHITE_C, 1f), E, 0.1f);            // a pale, glowing eyeball (so the dark pupil and the iris read)

        // (3) the iris: a swirling accretion disk, a dark rich base with the hot colour in front of it
        VertexConsumer sw = layer(buf, FxDraw.RIFT_SWIRL);
        pose.pushPose();
        pose.translate(gx, gy, 0f);
        pose.mulPose(Axis.ZP.rotation(time * 0.004f));
        texSquareZ(pose.last(), sw, argb(0.85f * alpha, c, 0.14f), Rd, 0f);
        texSquareZ(pose.last(), sw, argb(0.80f * alpha, c, bright), Rd, -0.1f);
        pose.popPose();

        // (4) the pupil: the black hole and its white-hot ring
        VertexConsumer co = layer(buf, FxDraw.RIFT_CORE);
        pose.pushPose();
        pose.translate(gx, gy, 0f);
        texSquareZ(pose.last(), co, argb(alpha, c, 1.9f + flash + beat * 0.4f), Rd, 0f);
        texSquareZ(pose.last(), co, argb(0.55f * alpha, WHITE_C, 1f), Rd, -0.1f);
        pose.popPose();

        // (5) a few sparks drifting round the iris, and the flare of a strike
        VertexConsumer fl = layer(buf, FxDraw.FLARE);
        for (int k = 0; k < 14; k++) {
            float rr = 0.34f + 0.16f * ((k * 0.6180339f) % 1f);
            float ang = k * 2.39996f + time * (0.010f + 0.02f * (0.55f - rr)) * ((k % 3 == 0) ? -1f : 1f);
            float tw = 0.45f + 0.55f * (float) Math.pow(Math.sin(time * 0.11f + k * 1.9f), 2);
            float sz = (Math.min(Rd * 0.012f, 5f) + 0.4f) * (0.6f + 0.8f * ((k * 0.37f) % 1f));
            texSquareAt(q, fl, argb(tw * 0.8f * alpha, c, 1.9f), gx + (float) Math.cos(ang) * Rd * rr, gy + (float) Math.sin(ang) * Rd * rr, 0f, sz);
        }

        // (6) the lids, with their glowing lash line, over everything
        texSquareZ(q, layer(buf, FxDraw.EYELIDS), argb(alpha, c, 1.8f + beat * 0.6f), E, -0.3f);
        pose.popPose();

        // (7) the flare, shockwave rings and streaks of a wave striking it
        if (hf > 0.01f) {
            VertexConsumer hfl = layer(buf, FxDraw.FLARE);
            float fs = (S * 0.45f + 6f) * (0.6f + 1.4f * hf);
            texSquare(p0, hfl, argb(Math.min(1f, hf * 1.4f), c, 2.6f), fs);
            texSquare(p0, hfl, argb(Math.min(1f, hf * 1.2f), WHITE_C, 1f), fs * 0.45f);
        }
        if (hit < 90f) {
            VertexConsumer sr = layer(buf, FxDraw.RING);
            for (int k = 0; k < 2; k++) {
                float t = (hit - k * 6f) / 55f;
                if (t <= 0f || t >= 1f) continue;
                texSquare(p0, sr, argb((1f - t) * (1f - t) * alpha, c, 2.2f), Rs * (0.1f + 1.45f * (float) Math.pow(t, 0.55f)) / 0.82f);
            }
        }
        if (hit < 70f) {
            VertexConsumer st = fx(buf);
            float t = Math.min(hit / 60f, 1f);
            for (int k = 0; k < 14; k++) {
                Random rnd = new Random(k * 977L + 5);
                float ang = rnd.nextFloat() * 6.2832f, spd = 0.5f + rnd.nextFloat() * 0.9f;
                float r1 = Rs * spd * (float) Math.pow(t, 0.6f) * 1.3f;
                float r0 = Math.max(0f, r1 - Rs * 0.25f * spd * (1f - t));
                line(p0, st, argb((1f - t) * alpha, c, 2.4f), (float) Math.cos(ang) * r0, (float) Math.sin(ang) * r0, 0f,
                        (float) Math.cos(ang) * r1, (float) Math.sin(ang) * r1, 0f, (S * 0.010f + 0.12f) * (1f - t));
            }
        }
    }

    private static float hash01(int i) {
        float s = (float) Math.sin(i * 12.9898 + 78.233) * 43758.5453f;
        return s - (float) Math.floor(s);
    }

    private static int[] visIdx = new int[8192];
    private static float[] visW0 = new float[8192], visW1 = new float[8192], visA = new float[8192];
    private static float[] visX0 = new float[8192], visZ0 = new float[8192], visX1 = new float[8192], visZ1 = new float[8192];

    /** The cracks lie on a big sphere (the sky dome) whose top is the rift, so they sweep down over the sky, reach the horizon and carry on behind the land. */
    private static final float RDOME = 1500f;
    private static final float[] T0 = new float[3], T1 = new float[3], T2 = new float[3], T3 = new float[3];
    private static final float[] NX = new float[8], NZ = new float[8], NW = new float[8], NPX = new float[8], NPZ = new float[8];

    /**
     * Maps a point of the flat crack pattern onto the sky dome: the distance from the centre along the pattern becomes the distance
     * along the sphere. yOff lifts the point (positive = deeper into the sky, away from the viewer below).
     */
    private static void sph(float x, float z, float yOff, float[] o) {
        float s = (float) Math.sqrt(x * x + z * z);
        if (s < 1e-3f) { o[0] = x; o[1] = yOff; o[2] = z; return; }
        float th = Math.min(s / RDOME, 2.4f);
        float k = (float) Math.sin(th) * RDOME / s;
        o[0] = x * k;
        o[1] = yOff - RDOME * (1f - (float) Math.cos(th));
        o[2] = z * k;
    }

    /**
     * Breaks one straight crack segment into short jagged pieces that pinch and bulge, so a crack looks torn and not like a
     * wire. Fills NX/NZ (node positions), NW (half-width) and NPX/NPZ (the side direction at each node). Returns the number of pieces.
     */
    private static int nodes(int i, float x0, float z0, float x1, float z1, float wA, float wB) {
        float dx = x1 - x0, dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dz * dz), px = -dz / len, pz = dx / len;
        int m = Mth.clamp((int) Math.ceil(len / 14f), 2, 6);
        for (int k = 0; k <= m; k++) {
            float t = k / (float) m, w = wA + (wB - wA) * t, jit = 0f, f = 1f;
            if (k > 0 && k < m) {
                jit = (hash01(i * 13 + k) - 0.5f) * 1.1f * w;
                f = 0.55f + 0.95f * hash01(i * 7 + k * 31);
            }
            NX[k] = x0 + dx * t + px * jit;
            NZ[k] = z0 + dz * t + pz * jit;
            NW[k] = w * f;
        }
        for (int k = 0; k <= m; k++) {
            int a = Math.max(0, k - 1), b = Math.min(m, k + 1);
            float ddx = NX[b] - NX[a], ddz = NZ[b] - NZ[a], l = (float) Math.sqrt(ddx * ddx + ddz * ddz);
            if (l < 1e-4f) { NPX[k] = px; NPZ[k] = pz; } else { NPX[k] = -ddz / l; NPZ[k] = ddx / l; }
        }
        return m;
    }

    /** One strip along the nodes of the current segment. scale = width multiplier, yOff = depth below/above the lips. */
    private static final float[] U0 = new float[2], U1 = new float[2], U2 = new float[2], U3 = new float[2];

    /**
     * Texture coordinates of a point seen through a crack, taken from the DIRECTION it is seen in (like a sky box), so the other
     * world behind the crack stays put while the crack moves across it as you walk: a window, not a painting.
     */
    private static void cosmosUV(float[] t, float cdx, float cdy, float cdz, float time, float[] out) {
        float dx = t[0] - cdx, dy = t[1] - cdy, dz = t[2] - cdz;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float den = Math.max(dy / len + 0.25f, 0.12f);
        out[0] = 0.9f * (dx / len) / den + time * 0.0004f;
        out[1] = 0.9f * (dz / len) / den;
    }

    private static void stripCosmos(PoseStack.Pose p, VertexConsumer vc, int m, float scale, int col, float cdx, float cdy, float cdz, float time) {
        for (int k = 0; k < m; k++) {
            float wa = NW[k] * scale, wb = NW[k + 1] * scale;
            sph(NX[k] - NPX[k] * wa, NZ[k] - NPZ[k] * wa, 4f, T0);
            sph(NX[k] + NPX[k] * wa, NZ[k] + NPZ[k] * wa, 4f, T1);
            sph(NX[k + 1] + NPX[k + 1] * wb, NZ[k + 1] + NPZ[k + 1] * wb, 4f, T2);
            sph(NX[k + 1] - NPX[k + 1] * wb, NZ[k + 1] - NPZ[k + 1] * wb, 4f, T3);
            cosmosUV(T0, cdx, cdy, cdz, time, U0); cosmosUV(T1, cdx, cdy, cdz, time, U1);
            cosmosUV(T2, cdx, cdy, cdz, time, U2); cosmosUV(T3, cdx, cdy, cdz, time, U3);
            FxDraw.quadUV(p, vc, col,
                    T0[0], T0[1], T0[2], U0[0], U0[1], T1[0], T1[1], T1[2], U1[0], U1[1],
                    T2[0], T2[1], T2[2], U2[0], U2[1], T3[0], T3[1], T3[2], U3[0], U3[1]);
        }
    }

    private static void strip(PoseStack.Pose p, VertexConsumer vc, int m, float scale, float yOff, int col, float v0, float vLen) {
        for (int k = 0; k < m; k++) {
            float wa = NW[k] * scale, wb = NW[k + 1] * scale;
            float va = v0 + vLen * k / m, vb = v0 + vLen * (k + 1) / m;
            sph(NX[k] - NPX[k] * wa, NZ[k] - NPZ[k] * wa, yOff, T0);
            sph(NX[k] + NPX[k] * wa, NZ[k] + NPZ[k] * wa, yOff, T1);
            sph(NX[k + 1] + NPX[k + 1] * wb, NZ[k + 1] + NPZ[k + 1] * wb, yOff, T2);
            sph(NX[k + 1] - NPX[k + 1] * wb, NZ[k + 1] - NPZ[k + 1] * wb, yOff, T3);
            FxDraw.quad1(p, vc, col, col, va, vb, T0[0], T0[1], T0[2], T1[0], T1[1], T1[2], T2[0], T2[1], T2[2], T3[0], T3[1], T3[2]);
        }
    }

    /**
     * The sky torn open: a fracture pattern across the WHOLE sky, drawn flat (bending gently down towards the horizon) at the
     * rift's height. The pose must be at the rift's centre; cx/cy/cz is that centre in world coordinates. growth (0..1) decides how
     * far it has spread (and it heals inwards as growth falls).
     *
     * The cracks are rooted in the black hole's edge (the photon ring) and thin steadily to a hairline at their growing tips. Each
     * is a tear into somewhere else: ragged glowing lips that pinch and bulge and a deep violet void inside with a glow from within.
     * Light runs slowly along the cracks; when a wave strikes a bright pulse races out along them.
     */
    static void drawSkyCracks(PoseStack pose, MultiBufferSource buf, double cx, double cy, double cz, float[] c,
            long seed, float growth, float portalR, float alpha, float flash, float hitAge, float time) {
        if (growth <= 0f || alpha <= 0.01f) return;
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        float cdx = (float) (cam.x - cx), cdy = (float) (cam.y - cy), cdz = (float) (cam.z - cz);
        float reach = RiftGeom.skyReach(growth);
        float front = hitAge >= 0f && hitAge < 140f ? hitAge * 16f : -1000f;
        PoseStack.Pose p = pose.last();
        float widen = 0.45f + 2.2f * (float) Math.pow(ss(0f, 1f, growth), 1.2);           // the cracks open wider as the Rift grows: more and more of the other world shows
        float beat = RiftBeat.env(time, growth);                 // and throb with its heartbeat
        float rs = 0.29f * portalR;                           // the cracks are rooted in the black hole's edge (the photon ring)

        SkyCracks.Net net = SkyCracks.get(seed);
        if (visIdx.length < net.count) {
            visIdx = new int[net.count]; visW0 = new float[net.count]; visW1 = new float[net.count]; visA = new float[net.count];
            visX0 = new float[net.count]; visZ0 = new float[net.count]; visX1 = new float[net.count]; visZ1 = new float[net.count];
        }
        int n = 0;
        for (int i = 0; i < net.count; i++) {
            if (net.minG[i] > growth) continue;
            float lim = reach * net.limit[i], dist = net.dist[i];
            if (dist > lim) continue;
            // move the whole pattern so that it starts at the black hole's edge instead of out in the sky
            float ra = (float) Math.hypot(net.x0[i], net.z0[i]), rb = (float) Math.hypot(net.x1[i], net.z1[i]);
            float ka = (ra - SkyCracks.R0 + rs) / Math.max(ra, 1e-3f), kb = (rb - SkyCracks.R0 + rs) / Math.max(rb, 1e-3f);
            float x0 = net.x0[i] * ka, z0 = net.z0[i] * ka, x1 = net.x1[i] * kb, z1 = net.z1[i] * kb;
            sph((x0 + x1) * 0.5f, (z0 + z1) * 0.5f, 0f, T0);
            if (T0[1] < -650f) continue;                                         // far below the horizon: never seen
            float mx = T0[0] - cdx, my = T0[1] - cdy, mz = T0[2] - cdz;
            float camD = (float) Math.sqrt(mx * mx + my * my + mz * mz);
            if (camD > 1100f) continue;
            float len = (float) Math.sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0));
            if (len < 1e-3f) continue;
            float edge = Mth.clamp((lim - dist) / 80f, 0f, 1f);
            float pulse = 0.65f + 0.35f * (float) Math.sin(dist * 0.02f - time * 0.10f + net.phase[i]);
            float boost = front >= 0f ? (float) Math.exp(-Math.pow((dist - front) / 70f, 2)) : 0f;
            float a = alpha * edge * (0.8f + 0.2f * pulse + 0.9f * boost + 0.5f * flash);
            float base = (0.7f + 0.0070f * camD) * net.width[i] * widen * (1f + 0.12f * beat);
            float rough = 1f + 0.08f * (float) Math.sin(time * 0.04f + net.phase[i]);               // the lips breathe
            float dEnd = dist + len;
            // wide where it leaves the hole, thinning steadily to a hairline at the growing tip
            float fa = Mth.clamp(dist / Math.max(lim, 1f), 0f, 1f), fb = Mth.clamp(dEnd / Math.max(lim, 1f), 0f, 1f);
            float wA = base * rough * (1f + 1.2f * (float) Math.exp(-dist / (0.6f * portalR))) * (0.12f + 0.88f * (float) Math.pow(1f - fa, 1.3f)) * (1f + boost);
            float wB = base * rough * (1f + 1.2f * (float) Math.exp(-dEnd / (0.6f * portalR))) * (0.12f + 0.88f * (float) Math.pow(1f - fb, 1.3f)) * (1f + boost);
            visIdx[n] = i; visW0[n] = wA; visW1[n] = wB; visA[n] = a;
            visX0[n] = x0; visZ0[n] = z0; visX1[n] = x1; visZ1[n] = z1;
            n++;
        }
        if (n == 0) return;

        float[] ct = {0.7f + 0.3f * c[0], 0.7f + 0.3f * c[1], 0.7f + 0.3f * c[2]};      // the other world's own light, tinted a little by the Rift
        float bleed = 0.06f + 0.22f * ss(0.5f, 1f, growth);

        // 1) light bleeding out of the tears into our sky (more the further it has opened), and a soft dark halo
        VertexConsumer halo = layer(buf, FxDraw.BEAM);
        for (int k = 0; k < n; k++) {
            int i = visIdx[k];
            int m = nodes(i, visX0[k], visZ0[k], visX1[k], visZ1[k], visW0[k], visW1[k]);
            strip(p, halo, m, 3.0f, 0f, argb(visA[k] * bleed, c, 1.5f), net.dist[i] * 0.01f, 0.01f * 30f);
            strip(p, halo, m, 2.2f, 0f, argb(visA[k] * 0.10f, c, 0.12f), net.dist[i] * 0.01f, 0.01f * 30f);
        }
        // 2) the other world, seen through the gap: stars, nebulae, a galaxy, a ringed planet
        VertexConsumer cosmos = layer(buf, FxDraw.COSMOS);
        for (int k = 0; k < n; k++) {
            int i = visIdx[k];
            int m = nodes(i, visX0[k], visZ0[k], visX1[k], visZ1[k], visW0[k], visW1[k]);
            stripCosmos(p, cosmos, m, 0.80f, argb(visA[k] * 0.97f, ct, 1f), cdx, cdy, cdz, time);
        }
        // 3) a glow from within, lying deeper than the lips (it shifts as you move: that is the depth)
        VertexConsumer glow = layer(buf, FxDraw.BEAM);
        for (int k = 0; k < n; k++) {
            int i = visIdx[k];
            int m = nodes(i, visX0[k], visZ0[k], visX1[k], visZ1[k], visW0[k], visW1[k]);
            float flick = 0.7f + 0.3f * (float) Math.sin(net.dist[i] * 0.05f - time * 0.2f + net.phase[i] * 2f);
            strip(p, glow, m, 0.55f, 10f, argb(visA[k] * 0.35f * flick, c, 1.8f), net.dist[i] * 0.01f - time * 0.008f, 0.01f * 30f);
        }
        // 4) the lips: ragged glowing edges with a hot core, light flowing slowly along them
        VertexConsumer lips = layer(buf, FxDraw.CRACK);
        for (int k = 0; k < n; k++) {
            int i = visIdx[k];
            int m = nodes(i, visX0[k], visZ0[k], visX1[k], visZ1[k], visW0[k], visW1[k]);
            strip(p, lips, m, 1.3f, 0f, argb(visA[k], c, 2.2f + 0.5f * beat), net.dist[i] * 0.010f - time * 0.008f + net.phase[i], 0.01f * 30f);
        }
        // 5) eyes: now and then a huge one opens in the dark of a crack, blinks once, looks straight at you and closes again
        if (ClientConfig.RIFT_EYES.get() && growth > 0.35f) {
            RiftEyes.update(seed, growth, portalR, time);
            RiftEyes.Slot[] slots = RiftEyes.get(seed);
            VertexConsumer eyes = layer(buf, FxDraw.EYE);
            for (int slot = 0; slot < RiftEyes.SLOTS; slot++) {
                RiftEyes.Slot sl = slots[slot];
                float open = RiftEyes.open(time, slot);
                if (!sl.valid || open < 0.03f) continue;
                float ex = sl.x - cdx, ey = sl.y - cdy, ez = sl.z - cdz;
                float camD = (float) Math.sqrt(ex * ex + ey * ey + ez * ez);
                if (camD > 800f || camD < 60f) continue;
                pose.pushPose();
                pose.translate(sl.x, sl.y, sl.z);
                billboard(pose, eyes, argb(open * alpha * ss(0.35f, 0.6f, growth), c, 2.2f), 3f + 0.03f * camD);
                pose.popPose();
            }
        }
    }

    /**
     * THE RIFT: a round tear in the sky directly overhead, plus the beam carrying on through it, the sky lightning and the
     * offerings drifting down. Drawn once per area by the machine that "leads" it; it is also drawn while the machine is
     * switched off if the rift is still lingering (shrinking away).
     */
    private void drawSharedRift(StarForgeBE be, Level level, PoseStack pose, MultiBufferSource buf, float[] c,
            float lx, float ly, float lz, float riftSize, float riftRad, float open, float charge,
            float rflash, float hitAge, float spin, float time) {
        final float sx0 = 0.5f, sy0 = 1.0f, sz0 = 0.5f;          // where the beam leaves the machine
        VertexConsumer vc;
            float spread = 0.2f + 0.8f * charge;

            // the beam doesn't stop at the rift: it keeps going up through it into the sky
            VertexConsumer vcUp = layer(buf, BEAM_FX);
            float upLen = riftSize * 1.4f * ss(0.3f, 1f, open);
            float upScroll = -time * 0.025f;
            ribbon(pose.last(), vcUp, argb((0.75f + 0.25f * rflash) * open, c, 1.5f), argb(0f, c, 1f), upScroll, upScroll + upLen * 0.1f,
                    lx, ly, lz, lx, ly + upLen, lz, 0.5f + riftSize * 0.02f, 0.12f);
            ribbon(pose.last(), vcUp, argb(0.3f * open, c, 1.2f), argb(0f, c, 1f), upScroll * 0.6f, upScroll * 0.6f + upLen * 0.06f,
                    lx, ly, lz, lx, ly + upLen * 0.8f, lz, 1.4f + riftSize * 0.04f, 0.3f);

            // sky lightning: when a wave strikes, bolts crash down from the rift towards the machine
            vc = fx(buf);
            if (rflash > 0.2f) {
                long bs = (long) (time * 0.9f);
                for (int k = 0; k < 3; k++) {
                    Random rnd = new Random(bs * 29 + k * 131L);
                    float ox = (rnd.nextFloat() - 0.5f) * riftSize * 0.5f, oz = (rnd.nextFloat() - 0.5f) * riftSize * 0.5f;
                    bigBolt(pose.last(), vc, c, Math.min(1f, (rflash - 0.1f) * 1.2f), lx + ox, ly, lz + oz,
                            sx0 + (rnd.nextFloat() - 0.5f) * 2f, sy0 + 1.5f, sz0 + (rnd.nextFloat() - 0.5f) * 2f,
                            rnd, 16, 3.0f, 0.10f + riftSize * 0.002f);
                }
            }

            pose.pushPose();                                      // the cracks across the whole sky (horizontal plane at the rift's height)
            pose.translate(lx, ly, lz);
            float sAge = stormAge(time);
            drawSkyCracks(pose, buf, be.getBlockPos().getX() + lx, be.getBlockPos().getY() + ly, be.getBlockPos().getZ() + lz, c,
                    ClientRifts.key(be.getBlockPos()), charge, riftRad, open,
                    Math.max(rflash, sAge < 60f ? (float) Math.exp(-sAge / 10f) : 0f), Math.min(hitAge, sAge), time);
            pose.popPose();

            pose.pushPose();
            pose.translate(lx, ly, lz);
            pose.mulPose(Axis.YP.rotationDegrees(RIFT_YAW));     // fixed direction
            pose.mulPose(Axis.XP.rotationDegrees(-90f));         // lay it flat: no tilt
            drawRift(pose, buf, c, riftRad, open, charge, spin, time, rflash, hitAge, RiftGeom.skyReach(charge),
                    be.getBlockPos().getX() + lx, be.getBlockPos().getY() + ly, be.getBlockPos().getZ() + lz, ClientRifts.key(be.getBlockPos()));
            pose.popPose();

            // the strike itself: a flare and rings that face you and grow with distance, so they can be seen from the ground
            if (hitAge >= 0f && hitAge < 70f) {
                BlockPos hp = be.getBlockPos();
                float hfl = (float) Math.exp(-hitAge / 9f);
                float big = Mth.clamp(6f + 0.09f * (float) camDist(hp.getX() + lx, hp.getY() + ly, hp.getZ() + lz), 6f, 70f);
                VertexConsumer hgl = layer(buf, FxDraw.GLOW);
                pose.pushPose();
                pose.translate(lx, ly, lz);
                billboard(pose, hgl, argb(0.75f * hfl, c, 1.8f), big * 2.6f * (0.5f + hfl));
                pose.popPose();
                VertexConsumer hrg = layer(buf, FxDraw.RING);
                pose.pushPose();
                pose.translate(lx, ly, lz);
                billboard(pose, hrg, argb(Math.min(1f, hfl * 1.5f), c, 2.2f), big * (0.5f + 3.5f * (1f - hfl)) / 0.82f);
                pose.popPose();
                VertexConsumer hfl2 = layer(buf, FxDraw.FLARE);
                pose.pushPose();
                pose.translate(lx, ly, lz);
                billboard(pose, hfl2, argb(Math.min(1f, hfl * 1.6f), c, 2.6f), big * (1.2f + hfl));
                billboard(pose, hfl2, argb(Math.min(1f, hfl * 1.4f), WHITE_C, 1f), big * 0.55f);
                pose.popPose();
            }

            // slowly, things come in from the rift: the items this machine makes drift down like offerings
            if (open > 0.6f) {
                List<ItemStack> offer = new ArrayList<>();
                for (int i = 0; i < be.activeFilterSlots(); i++) {
                    ItemStack st = be.getFilter().getStackInSlot(i);
                    if (!st.isEmpty()) offer.add(st);
                }
                int cnt = Math.min(offer.size(), 3);
                float cyc = 1000f;                                 // 50 seconds per fall
                double yawR = Math.toRadians(RIFT_YAW);
                for (int j = 0; j < cnt; j++) {
                    float t0 = time + j * cyc / cnt;
                    long cycle = (long) Math.floor(t0 / cyc);
                    float ph = (t0 % cyc) / cyc;
                    Random rnd = new Random(cycle * 7919L + j * 104729L);
                    float ang = rnd.nextFloat() * 6.2832f, rr = (0.15f + 0.6f * rnd.nextFloat()) * riftSize * 0.8f;
                    float lxo = (float) Math.cos(ang) * rr, lyo = (float) Math.sin(ang) * rr;
                    float wx = (float) (lxo * Math.cos(yawR) - lyo * Math.sin(yawR));
                    float wz = (float) (-lxo * Math.sin(yawR) - lyo * Math.cos(yawR));
                    float sway = (float) Math.sin(time * 0.02 + j * 2) * 2.0f;
                    float sc = 1.8f * ss(0f, 0.1f, ph) * (1f - ss(0.82f, 1f, ph)) * open;
                    if (sc < 0.02f) continue;
                    pose.pushPose();
                    pose.translate(lx + wx + sway, ly - ph * Math.max(70f, ly - 24f), lz + wz);
                    pose.mulPose(Axis.YP.rotationDegrees(spin * 0.8f + j * 90f));
                    pose.scale(sc, sc, sc);
                    itemRenderer.renderStatic(offer.get(j), ItemDisplayContext.GROUND,
                            LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pose, buf, level, j);
                    pose.popPose();
                }
            }
    }

    // ------------------------------------------------------------------ render
    @Override
    public void render(StarForgeBE be, float partial, PoseStack pose, MultiBufferSource buf,
            int light, int overlay) {
        Level level = be.getLevel();
        if (level == null) return;
        float a = be.getAnim(partial);

        BlockPos pos = be.getBlockPos();
        long now = level.getGameTime();
        float time = now + partial;
        float spin = be.getSpin(partial);
        int tier = be.tier().ordinal();
        float[] c = COL[tier];
        float bob = (float) Math.sin(time * 0.1) * 0.08f;
        float pulse = 0.85f + 0.15f * (float) Math.sin(time * 0.3);

        // boot timeline
        float sigil = ss(0.00f, 0.28f, a);
        float rings = ss(0.12f, 0.45f, a);
        float core = ss(0.22f, 0.52f, a);
        float star = ss(0.38f, 0.68f, a);
        float beamP = ss(0.50f, 0.82f, a);
        float flash = (float) Math.exp(-Math.pow((a - 0.42f) / 0.045f, 2));
        float launch = (float) Math.exp(-Math.pow((a - 0.52f) / 0.04f, 2));
        float rev = 0.75f + 0.25f * (float) Math.sin(spin * 0.2f);

        // ---- the shared rift: where it is, how big, whether this machine draws it
        ClientRifts.Cell cell = ClientRifts.cell(pos, now);
        double tx = pos.getX() + 0.5, tz = pos.getZ() + 0.5;
        double ty = RiftGeom.centerY(pos.getY(), level);
        float charge = 0f, rflash = 0f, riftRad = 40f, hitAge = 1000f;
        boolean leader = true;
        float open = ss(0.78f, 1.0f, a);
        if (cell != null && cell.leader != null) {
            tx = cell.cx; tz = cell.cz;
            ty = RiftGeom.centerY(cell.cy, level) + (ClientRifts.key(pos) & 7) * 0.7;   // small offset so overlapping rifts don't z-fight
            leader = cell.leader == be;
            charge = cell.shown;
            rflash = cell.flash;
            riftRad = cell.radius * (1f + 0.05f * cell.flash);
            hitAge = (now + partial) - cell.lastImpact;
            open = cell.open();
        }
        float lx = (float) (tx - pos.getX()), ly = (float) (ty - pos.getY()), lz = (float) (tz - pos.getZ());
        float riftSize = 30f + Math.min(riftRad, 300f) * 0.12f;      // scale for the beam's widths and the rings along it

        if (a < 0.01f) {                                // machine switched off: only its lingering, shrinking rift is drawn
            if (cell != null && leader && open > 0.01f)
                drawSharedRift(be, level, pose, buf, c, lx, ly, lz, riftSize, riftRad, open, charge, rflash, hitAge, spin, time);
            return;
        }

        // ---- this machine's wave: 0..30 ticks charging, 30..100 flying up the beam
        float waveT = be.getWaveStart() < 0 ? -1f : (now + partial) - be.getWaveStart();
        float wc = (waveT >= 0f && waveT < StarForgeBE.WAVE_CHARGE) ? waveT / StarForgeBE.WAVE_CHARGE : 0f;
        float relT = waveT - StarForgeBE.WAVE_CHARGE;                                       // ticks since the release
        float rel = (waveT >= StarForgeBE.WAVE_CHARGE) ? (float) Math.exp(-Math.pow(relT / 5f, 2)) : 0f;
        float wu = (waveT >= StarForgeBE.WAVE_CHARGE && waveT <= StarForgeBE.WAVE_CHARGE + StarForgeBE.WAVE_TRAVEL)
                ? (waveT - StarForgeBE.WAVE_CHARGE) / StarForgeBE.WAVE_TRAVEL : -1f;

        VertexConsumer vc = fx(buf);     // plain layer for the ground effects and the inside of the machine

        // ---- 0) ignition shockwave rolling out across the ground, and power conduits feeding the machine
        float shock = ss(0.00f, 0.22f, a);
        pose.pushPose();
        pose.translate(0.5, 0.03, 0.5);
        ring(pose.last(), vc, argb((1f - shock) * 0.85f, c, 1.5f), 0.55f + shock * 3.4f, 0.05f + 0.1f * shock, 56);
        float feed = ss(0.0f, 0.35f, a);
        for (int j = 0; j < 8; j++) {
            float ang = (float) Math.toRadians(j * 45f + spin * 0.05f);
            float cx = (float) Math.cos(ang), cz = (float) Math.sin(ang);
            line(pose.last(), vc, argb(0.22f * feed, c, 1f), cx * 1.7f, 0, cz * 1.7f, cx * 0.6f, 0, cz * 0.6f, 0.012f);
            for (int d = 0; d < 3; d++) {
                float u = (time * 0.018f * (1f + a * 3f) + d / 3f + j * 0.13f) % 1f;
                float r0 = 1.7f - u * 1.1f;
                line(pose.last(), vc, argb(0.9f * feed, c, 1.4f), cx * r0, 0, cz * r0, cx * (r0 + 0.2f), 0, cz * (r0 + 0.2f), 0.02f);
            }
        }
        pose.popPose();

        // ---- 1) ground sigil + ripples
        pose.pushPose();
        pose.translate(0.5, 0.025, 0.5);
        for (int d = 0; d < 24; d++) {
            if (d / 24f > sigil) break;
            float a0 = (float) Math.toRadians(spin * 0.25f + d * 15f);
            ringArc(pose.last(), vc, argb(0.7f * sigil * rev, c, 1f), 1.15f, 0.03f, a0, a0 + (float) Math.toRadians(9f), 3);
        }
        ring(pose.last(), vc, argb(0.5f * sigil, c, 1f), 0.8f * sigil, 0.012f, 48);
        float hex = ss(0.3f, 1f, sigil);
        if (hex > 0f) {
            for (int tri = 0; tri < 2; tri++) {
                float base = (tri == 0 ? 1f : -1f) * spin * 0.12f + tri * 60f;
                for (int i = 0; i < 3; i++) {
                    float a0 = (float) Math.toRadians(base + i * 120f), a1 = (float) Math.toRadians(base + (i + 1) * 120f);
                    float rr = 0.95f * hex;
                    float x0 = (float) Math.cos(a0) * rr, z0 = (float) Math.sin(a0) * rr;
                    float x1 = x0 + ((float) Math.cos(a1) * rr - x0) * hex;
                    float z1 = z0 + ((float) Math.sin(a1) * rr - z0) * hex;
                    line(pose.last(), vc, argb(0.65f * hex, c, 1f), x0, 0, z0, x1, 0, z1, 0.014f);
                }
            }
        }
        pose.popPose();
        for (int k = 0; k < 3; k++) {
            float ph = (time * 0.022f + k / 3f) % 1f;
            pose.pushPose();
            pose.translate(0.5, 0.02, 0.5);
            ring(pose.last(), vc, argb((1f - ph) * 0.5f * sigil, c, 1f), 0.62f + ph * 1.5f, 0.035f, 48);
            pose.popPose();
        }

        // ---- 2) inside the machine: plasma column, spinning rings, lightning
        if (core > 0f) {
            pose.pushPose();
            pose.translate(0.5, 0.53, 0.5);
            float flick = 0.8f + 0.2f * (float) Math.sin(time * 0.9);
            column(pose.last(), vc, argb((0.45f + 0.4f * flash) * core * flick, c, 1f + flash * 2f),
                    0.07f * core, -0.34f, 0.28f, -time * 0.05f);
            for (int i = 0; i < 2; i++) {
                pose.pushPose();
                pose.mulPose(Axis.YP.rotationDegrees(spin * (i == 0 ? 1.6f : -2.1f) + i * 70f));
                pose.mulPose(Axis.XP.rotationDegrees(i == 0 ? 70f : 35f));
                ring(pose.last(), vc, argb(0.7f * core, c, 1f + flash * 2f), (0.21f + 0.06f * i) * core, 0.012f + 0.02f * flash, 32);
                pose.popPose();
            }
            long seed = (long) (time * 0.35f);
            float[][] corner = {{-0.31f, -0.31f}, {0.31f, -0.31f}, {-0.31f, 0.31f}, {0.31f, 0.31f}};
            for (int k = 0; k < 4; k++) {
                Random rnd = new Random(seed * 31 + k * 17L);
                if (rnd.nextFloat() > 0.2f + 0.5f * core) continue;
                bolt(pose.last(), vc, c, 0.85f * core, corner[k][0], (rnd.nextFloat() - 0.5f) * 0.18f, corner[k][1], rnd, 1f);
            }
            pose.popPose();
        }

        // ---- 3a) THE RIFT: drawn BEFORE the beam, because it is see-through but does not write depth: anything drawn before it
        //          (like the wave orb) would be painted over by it.
        if (leader && open > 0.01f && (beamP > 0.9f || charge > 0.004f))
            drawSharedRift(be, level, pose, buf, c, lx, ly, lz, riftSize, riftRad, open, charge, rflash, hitAge, spin, time);

        // ---- 3) the beam to the rift (slanted if the machines are spread out), widening as it nears the rift
        float sx0 = 0.5f, sy0 = 1.0f, sz0 = 0.5f;
        float dx = lx - sx0, dy = ly - sy0, dz = lz - sz0;
        float fullLen = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float ex = sx0 + dx * beamP, ey = sy0 + dy * beamP, ez = sz0 + dz * beamP;
        float curLen = fullLen * beamP;
        if (curLen > 0.1f) {
            float scroll = -time * 0.025f;
            float v1 = scroll + curLen * 0.12f;
            float wTip = 0.02f * riftSize * beamP;
            float coreA = Math.min(1f, 0.85f * pulse + 0.3f * launch + 0.4f * wc);
            float bb = 1.3f + launch * 1.5f + wc * 1.6f + rel * 2f;
            PoseStack.Pose bp = pose.last();

            boolean waving = wu >= 0f && wu <= beamP;                       // is this machine's wave on its way up?
            float wxA = 0, wyA = 0, wzA = 0, wxB = 0, wyB = 0, wzB = 0, ww = 0;
            if (waving) {
                float u0 = Math.max(0f, wu - 0.06f);
                wxA = sx0 + dx * u0; wyA = sy0 + dy * u0; wzA = sz0 + dz * u0;
                wxB = sx0 + dx * wu; wyB = sy0 + dy * wu; wzB = sz0 + dz * wu;
                ww = 0.7f + 0.03f * riftSize * wu;
            }

            // (a) the beam itself + the wave: these use the streaked beam texture
            VertexConsumer vcBeam = layer(buf, BEAM_FX);
            ribbon(bp, vcBeam, argb(coreA, c, bb), argb(coreA, c, bb), scroll, v1, sx0, sy0, sz0, ex, ey, ez, 0.20f * (1f + 2.5f * wc + 2f * rel), 0.30f + wTip);
            ribbon(bp, vcBeam, argb(0.55f + 0.2f * wc, c, 1.2f), argb(0.55f + 0.2f * wc, c, 1.2f), scroll * 0.6f, v1 * 0.6f,
                    sx0, sy0, sz0, ex, ey, ez, 0.60f, 0.9f + wTip * 3f);
            ribbon(bp, vcBeam, argb(0.24f, c, 1f), argb(0.24f, c, 1f), scroll * 0.3f, v1 * 0.3f,
                    sx0, sy0, sz0, ex, ey, ez, 1.0f + 0.15f * tier, 1.8f + wTip * 6f);
            if (waving) {
                ribbon(bp, vcBeam, argb(0.15f, c, 2f), argb(1f, c, 2.2f), scroll, v1, wxA, wyA, wzA, wxB, wyB, wzB, ww, ww * 1.4f);
                float u1 = Math.max(0f, wu - 0.2f);
                ribbon(bp, vcBeam, argb(0f, c, 1.5f), argb(0.55f, c, 1.5f), scroll, v1,
                        sx0 + dx * u1, sy0 + dy * u1, sz0 + dz * u1, wxA, wyA, wzA, ww * 0.6f, ww);
            }

            // (b) rings and flares along the beam: back to the plain layer
            vc = fx(buf);

            // (b0) two bright strands spiralling up the beam
            {
                float ux = dx / fullLen, uy = dy / fullLen, uz = dz / fullLen;
                float p1x = uz, p1z = -ux;                                   // perpendicular to the beam (and to up)
                float pl = (float) Math.sqrt(p1x * p1x + p1z * p1z);
                if (pl < 1e-3f) { p1x = 1f; p1z = 0f; } else { p1x /= pl; p1z /= pl; }
                float p2x = uy * p1z, p2y = uz * p1x - ux * p1z, p2z = -uy * p1x;
                int segs = Math.min(110, (int) (curLen / 2.2f) + 8);
                for (int sd = 0; sd < 2; sd++) {
                    float lastX = 0, lastY = 0, lastZ = 0;
                    for (int i = 0; i <= segs; i++) {
                        float t = curLen * i / segs, f = t / Math.max(curLen, 1f);
                        float ang = t * 0.33f - time * 0.14f + sd * 3.1416f;
                        float rad = 0.55f + 0.012f * riftSize * f + 0.15f * wc;
                        float cs = (float) Math.cos(ang) * rad, sn = (float) Math.sin(ang) * rad;
                        float sxp = sx0 + ux * t + p1x * cs + p2x * sn;
                        float syp = sy0 + uy * t + p2y * sn;
                        float szp = sz0 + uz * t + p1z * cs + p2z * sn;
                        if (i > 0) {
                            float al = (0.45f + 0.5f * (float) Math.sin(t * 0.18f - time * 0.35f + sd * 2f)) * (0.55f + 0.45f * pulse);
                            line(bp, vc, argb(Math.max(0f, al), c, 2.0f), lastX, lastY, lastZ, sxp, syp, szp, 0.045f + 0.0012f * riftSize * f);
                        }
                        lastX = sxp; lastY = syp; lastZ = szp;
                    }
                }
            }

            // (b1) glowing flares: at the foot while a wave charges and launches, and the bright orb that IS the wave
            if (wc > 0.02f || launch > 0.02f || rel > 0.02f || waving) {
                boolean foot = wc > 0.02f || launch > 0.02f || rel > 0.02f;
                float footS = 0.5f + 3.2f * wc + 2.5f * rel + 1.5f * launch;
                float orb = 0f;
                if (waving) orb = Mth.clamp(1.5f + 0.03f * (float) camDist(pos.getX() + wxB, pos.getY() + wyB, pos.getZ() + wzB), 1.5f, 18f);
                VertexConsumer gl = layer(buf, FxDraw.GLOW);
                if (foot) {
                    pose.pushPose();
                    pose.translate(0.5, 1.0, 0.5);
                    billboard(pose, gl, argb(Math.min(0.8f, 0.2f + wc + rel), c, 1.8f), footS * 2.4f);
                    pose.popPose();
                }
                if (waving) {
                    pose.pushPose();
                    pose.translate(wxB, wyB, wzB);
                    billboard(pose, gl, argb(0.6f, c, 1.7f), orb * 2.6f);
                    pose.popPose();
                }
                VertexConsumer fl = layer(buf, FxDraw.FLARE);
                if (foot) {
                    pose.pushPose();
                    pose.translate(0.5, 1.0, 0.5);
                    billboard(pose, fl, argb(Math.min(1f, 0.25f + wc + launch + rel), c, 2.2f), footS);
                    pose.popPose();
                }
                if (waving) {
                    pose.pushPose();
                    pose.translate(wxB, wyB, wzB);
                    billboard(pose, fl, argb(1f, c, 2.6f), orb);
                    billboard(pose, fl, argb(0.95f, WHITE_C, 1f), orb * 0.45f);
                    pose.popPose();
                }
                vc = fx(buf);
            }
            for (int k = 0; k < 7; k++) {                                   // pulses racing up the beam
                float u = ((time * 0.012f + k / 7f) % 1f) * beamP;
                pose.pushPose();
                pose.translate(sx0 + dx * u, sy0 + dy * u, sz0 + dz * u);
                pose.mulPose(Axis.YP.rotationDegrees(spin * 0.7f + k * 40f));
                ring(pose.last(), vc, argb(0.7f * (1f - u), c, 1f), 0.38f + u * 0.012f * riftSize, 0.035f, 32);
                pose.popPose();
            }
            if (waving) {                                                   // ring riding the head of the wave
                pose.pushPose();
                pose.translate(wxB, wyB, wzB);
                pose.mulPose(Axis.YP.rotationDegrees(spin * 3f));
                ring(pose.last(), vc, argb(0.95f, c, 2f), 1.4f + wu * 0.03f * riftSize, 0.16f, 28);
                ring(pose.last(), vc, argb(0.6f, c, 1.6f), 2.4f + wu * 0.05f * riftSize, 0.1f, 28);
                ring(pose.last(), vc, argb(0.35f, c, 1.4f), 3.6f + wu * 0.07f * riftSize, 0.08f, 28);
                pose.popPose();
            }
            if (wc > 0f || rel > 0.01f) {                                   // THE CHARGE: gathering, crackling, building
                pose.pushPose();
                pose.translate(0.5, 1.0, 0.5);
                for (int k = 0; k < 4; k++) {                               // rings collapsing onto the machine, faster and faster
                    float ph = (wc * 2.4f + k * 0.25f) % 1f;
                    ring(pose.last(), vc, argb(ph * wc * 0.95f, c, 1.8f), 3.6f * (1f - ph) + 0.25f, 0.04f + 0.08f * ph, 40);
                }
                for (int j = 0; j < 14; j++) {                              // filaments of energy streaming in
                    float ang = j * 0.4488f + spin * 0.02f;
                    float r0 = 3.4f * (1f - 0.45f * wc);
                    float y0 = 0.2f + ((j * 37) % 10) / 10f * 2.2f;
                    float fl = 0.5f + 0.5f * (float) Math.sin(time * 0.9f + j);
                    line(pose.last(), vc, argb(wc * 0.8f * fl, c, 1.8f),
                            (float) Math.cos(ang) * r0, y0, (float) Math.sin(ang) * r0, 0f, 0.45f, 0f, 0.02f + 0.03f * wc);
                }
                pose.pushPose();                                            // lightning leaping off the swelling star
                pose.translate(0, 0.45f, 0);
                long cs = (long) (time * 0.8f);
                for (int k = 0; k < 7; k++) {
                    Random rnd = new Random(cs * 17 + k * 101L);
                    float th = rnd.nextFloat() * 6.2832f, ph2 = (rnd.nextFloat() - 0.4f) * 2f;
                    float len = (1.1f + rnd.nextFloat() * 1.8f) * (0.4f + 0.6f * wc);
                    bolt(pose.last(), vc, c, (0.5f + 0.5f * wc) * Math.max(wc, rel), (float) Math.cos(th) * len, ph2 * len * 0.5f,
                            (float) Math.sin(th) * len, rnd, 1.5f);
                }
                pose.popPose();
                if (rel > 0.01f) {                                          // RELEASE: flash and shockwave
                    ring(pose.last(), vc, argb(rel, c, 2.4f), 0.6f + relT * 0.55f, 0.18f, 48);
                    ring(pose.last(), vc, argb(rel * 0.7f, c, 2f), 0.3f + relT * 0.9f, 0.08f, 48);
                }
                pose.popPose();
            }
            if (beamP < 0.995f) {                                           // bright flare at the climbing tip (boot only)
                pose.pushPose();
                pose.translate(ex, ey, ez);
                pose.mulPose(Axis.YP.rotationDegrees(spin * 2f));
                ring(pose.last(), vc, argb(0.9f, c, 1f), 0.5f + curLen * 0.004f, 0.08f, 24);
                pose.popPose();
            }
            float burst = ss(0.50f, 0.72f, a);
            if (burst > 0f && burst < 1f) {
                pose.pushPose();
                pose.translate(0.5, 1.03, 0.5);
                ring(pose.last(), vc, argb((1f - burst) * 0.8f, c, 1.5f), 0.45f + burst * 2.4f, 0.06f, 40);
                pose.popPose();
            }
            pose.pushPose();
            pose.translate(0.5, 1.02, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-spin * 1.2f));
            ring(pose.last(), vc, argb(0.5f * beamP * pulse, c, 1f), 0.42f, 0.10f, 40);
            pose.popPose();
        }

        // ---- 5) gyroscope rings around the star, with comets
        vc = fx(buf);   // the rift/beam above used other layers, so fetch the plain one again
        int n = 2 + tier;
        for (int i = 0; i < n; i++) {
            float dir = (i % 2 == 0) ? 1f : -1f;
            pose.pushPose();
            pose.translate(0.5, 1.45 + bob, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(i * 55f + spin * (0.6f + i * 0.3f) * dir));
            pose.mulPose(Axis.XP.rotationDegrees(62f + i * 22f + (float) Math.sin(time * 0.05 + i) * 10f));
            float rr = (0.30f + i * 0.13f) * (0.4f + 0.6f * rings);
            ring(pose.last(), vc, argb(0.6f * rings, c, 1f), rr, 0.022f, 40);
            float th = (float) Math.toRadians(spin * (2.5f + i) + i * 90f);
            ringArc(pose.last(), vc, argb(rings, c, 1.7f), rr, 0.05f, th, th + 0.2f, 3);
            ringArc(pose.last(), vc, argb(0.5f * rings, c, 1.3f), rr, 0.038f, th - 0.5f, th, 4);
            ringArc(pose.last(), vc, argb(0.2f * rings, c, 1f), rr, 0.03f, th - 1.1f, th - 0.5f, 4);
            pose.popPose();
        }

        // ---- 6) the Nether Star (flares when a wave charges), and the items it is making
        if (star > 0.01f) {
            float size = (0.55f + 0.1f * (float) Math.sin(time * 0.2) + 0.05f * tier) * back(star) * (1f + 0.9f * wc + 0.6f * rel);
            pose.pushPose();
            pose.translate(0.5, 1.45 + bob - (1f - star) * 0.5f, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(spin * 1.2f));
            pose.scale(size, size, size);
            itemRenderer.renderStatic(new ItemStack(Items.NETHER_STAR), ItemDisplayContext.GROUND,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pose, buf, level, 0);
            pose.popPose();

            List<ItemStack> items = new ArrayList<>();
            for (int i = 0; i < be.activeFilterSlots(); i++) {
                ItemStack s = be.getFilter().getStackInSlot(i);
                if (!s.isEmpty()) items.add(s);
            }
            int count = items.size();
            for (int k = 0; k < count; k++) {
                double ang = Math.toRadians(spin * (1.3 + tier * 0.6) + k * 360.0 / count);
                double r = (0.78 + 0.05 * Math.sin(time * 0.07 + k)) * star;
                pose.pushPose();
                pose.translate(0.5 + Math.cos(ang) * r, 1.45 + bob + Math.sin(time * 0.16 + k * 1.3) * 0.07,
                        0.5 + Math.sin(ang) * r);
                pose.mulPose(Axis.YP.rotationDegrees((float) (-Math.toDegrees(ang) * 2)));
                pose.scale(0.28f * star, 0.28f * star, 0.28f * star);
                itemRenderer.renderStatic(items.get(k), ItemDisplayContext.GROUND,
                        LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pose, buf, level, k);
                pose.popPose();
            }
        }
    }

    /** A column used inside the machine (the plasma core). */
    private static void column(PoseStack.Pose p, VertexConsumer vc, int color, float r, float y0, float y1, float vOff) {
        float v1 = vOff + 1.5f;
        quad(p, vc, color, color, vOff, v1, -r, y0, -r, r, y0, -r, r, y1, -r, -r, y1, -r);
        quad(p, vc, color, color, vOff, v1, r, y0, -r, r, y0, r, r, y1, r, r, y1, -r);
        quad(p, vc, color, color, vOff, v1, r, y0, r, -r, y0, r, -r, y1, r, r, y1, r);
        quad(p, vc, color, color, vOff, v1, -r, y0, r, -r, y0, -r, -r, y1, -r, -r, y1, r);
    }
}
