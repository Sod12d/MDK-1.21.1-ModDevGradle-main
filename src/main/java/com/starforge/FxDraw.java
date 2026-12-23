package com.starforge;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Shared drawing helpers for the glowing geometry (client only). */
public final class FxDraw {
    public static final ResourceLocation WHITE = BeaconRenderer.BEAM_LOCATION;
    public static final ResourceLocation BEAM = tex("textures/effect/beam.png");
    public static final ResourceLocation RIFT = tex("textures/effect/rift.png");
    public static final ResourceLocation RIFT_SWIRL = tex("textures/effect/rift_swirl.png");
    public static final ResourceLocation RIFT_CORE = tex("textures/effect/rift_core.png");
    public static final ResourceLocation GLOW = tex("textures/effect/glow.png");
    public static final ResourceLocation FLARE = tex("textures/effect/flare.png");
    public static final ResourceLocation RING = tex("textures/effect/ring.png");
    public static final ResourceLocation TENDRIL = tex("textures/entity/tendril.png");
    public static final ResourceLocation CRACK = tex("textures/effect/crack.png");
    public static final ResourceLocation EYE = tex("textures/effect/eye.png");
    public static final ResourceLocation COSMOS = tex("textures/effect/cosmos.png");
    public static final ResourceLocation EYELIDS = tex("textures/effect/eyelids.png");
    public static final ResourceLocation SCLERA = tex("textures/effect/sclera.png");

    private FxDraw() {}

    private static ResourceLocation tex(String path) {
        return ResourceLocation.fromNamespaceAndPath(StarForge.MODID, path);
    }

    /**
     * IMPORTANT: a MultiBufferSource only keeps ONE of these layers open at a time. Asking for another layer closes
     * the previous one, so a VertexConsumer must be fetched right before drawing with it and never kept across a switch.
     */
    public static VertexConsumer layer(MultiBufferSource buf, ResourceLocation tex) {
        return buf.getBuffer(Types.glow(tex));
    }

    /**
     * Our glowing layers use the plain "position, texture, colour" shader, which has NO distance fog. The vanilla beacon
     * beam shader fogs everything past the render distance into the sky colour, and the rift (200+ blocks up) was
     * being washed out into a pale blob.
     */
    private static final class Types extends RenderType {
        private static final Map<ResourceLocation, RenderType> CACHE = new HashMap<>();

        private Types(String n, VertexFormat f, VertexFormat.Mode m, int b, boolean a, boolean s, Runnable setup, Runnable clear) {
            super(n, f, m, b, a, s, setup, clear);
            throw new IllegalStateException("not instantiable");
        }

        static RenderType glow(ResourceLocation tex) {
            return CACHE.computeIfAbsent(tex, t -> RenderType.create("starforge_fx",
                    DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS, 1536, false, true,
                    RenderType.CompositeState.builder()
                            .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionTexColorShader))
                            .setTextureState(new RenderStateShard.TextureStateShard(t, true, false))
                            .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false)));
        }
    }

    public static VertexConsumer plain(MultiBufferSource buf) {
        return layer(buf, WHITE);
    }

    public static float ss(float lo, float hi, float x) {
        float t = Mth.clamp((x - lo) / (hi - lo), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    public static int argb(float alpha, float[] c, float bright) {
        int a = (int) (Mth.clamp(alpha, 0f, 1f) * 255);
        int r = (int) (Mth.clamp(c[0] * bright, 0f, 1f) * 255);
        int g = (int) (Mth.clamp(c[1] * bright, 0f, 1f) * 255);
        int b = (int) (Mth.clamp(c[2] * bright, 0f, 1f) * 255);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static void vert(PoseStack.Pose p, VertexConsumer vc, int color, float x, float y, float z, float u, float v) {
        vc.addVertex(p, x, y, z).setColor(color).setUv(u, v)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(p, 0f, 1f, 0f);
    }

    /** A one-sided quad with its own texture coordinate at every corner. */
    public static void quadUV(PoseStack.Pose p, VertexConsumer vc, int col,
            float x1, float y1, float z1, float u1, float v1, float x2, float y2, float z2, float u2, float v2,
            float x3, float y3, float z3, float u3, float v3, float x4, float y4, float z4, float u4, float v4) {
        vert(p, vc, col, x1, y1, z1, u1, v1);
        vert(p, vc, col, x2, y2, z2, u2, v2);
        vert(p, vc, col, x3, y3, z3, u3, v3);
        vert(p, vc, col, x4, y4, z4, u4, v4);
    }

    /** A one-sided quad (our render types do not cull, so it is visible from both sides): half the vertices of quad(). */
    public static void quad1(PoseStack.Pose p, VertexConsumer vc, int cA, int cB, float v0, float v1,
            float x1, float y1, float z1, float x2, float y2, float z2,
            float x3, float y3, float z3, float x4, float y4, float z4) {
        vert(p, vc, cA, x1, y1, z1, 0, v0);
        vert(p, vc, cA, x2, y2, z2, 1, v0);
        vert(p, vc, cB, x3, y3, z3, 1, v1);
        vert(p, vc, cB, x4, y4, z4, 0, v1);
    }

    /** A two-sided quad: first two corners use colour cA / texture row v0, the last two cB / v1. */
    public static void quad(PoseStack.Pose p, VertexConsumer vc, int cA, int cB, float v0, float v1,
            float x1, float y1, float z1, float x2, float y2, float z2,
            float x3, float y3, float z3, float x4, float y4, float z4) {
        vert(p, vc, cA, x1, y1, z1, 0, v0);
        vert(p, vc, cA, x2, y2, z2, 1, v0);
        vert(p, vc, cB, x3, y3, z3, 1, v1);
        vert(p, vc, cB, x4, y4, z4, 0, v1);
        vert(p, vc, cB, x4, y4, z4, 0, v1);
        vert(p, vc, cB, x3, y3, z3, 1, v1);
        vert(p, vc, cA, x2, y2, z2, 1, v0);
        vert(p, vc, cA, x1, y1, z1, 0, v0);
    }

    /** Two crossed ribbons from point 0 to point 1 (visible from every side); width w0 at the start, w1 at the end. */
    public static void ribbon(PoseStack.Pose p, VertexConsumer vc, int cA, int cB, float v0, float v1,
            float x0, float y0, float z0, float x1, float y1, float z1, float w0, float w1) {
        float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f) return;
        dx /= len; dy /= len; dz /= len;
        float px = -dz, pz = dx;
        float pl = (float) Math.sqrt(px * px + pz * pz);
        if (pl < 1e-3f) { px = 1f; pz = 0f; } else { px /= pl; pz /= pl; }
        float qx = dy * pz, qy = dz * px - dx * pz, qz = -dy * px;
        float ql = (float) Math.sqrt(qx * qx + qy * qy + qz * qz);
        qx /= ql; qy /= ql; qz /= ql;
        quad(p, vc, cA, cB, v0, v1,
                x0 - px * w0, y0, z0 - pz * w0, x0 + px * w0, y0, z0 + pz * w0,
                x1 + px * w1, y1, z1 + pz * w1, x1 - px * w1, y1, z1 - pz * w1);
        quad(p, vc, cA, cB, v0, v1,
                x0 - qx * w0, y0 - qy * w0, z0 - qz * w0, x0 + qx * w0, y0 + qy * w0, z0 + qz * w0,
                x1 + qx * w1, y1 + qy * w1, z1 + qz * w1, x1 - qx * w1, y1 - qy * w1, z1 - qz * w1);
    }

    public static void line(PoseStack.Pose p, VertexConsumer vc, int color,
            float x0, float y0, float z0, float x1, float y1, float z1, float w) {
        ribbon(p, vc, color, color, 0f, 1f, x0, y0, z0, x1, y1, z1, w, w);
    }

    public static void ringArc(PoseStack.Pose p, VertexConsumer vc, int color, float r, float w,
            float a0, float a1, int segs) {
        float ro = r + w, ri = Math.max(0f, r - w);
        for (int i = 0; i < segs; i++) {
            float s0 = a0 + (a1 - a0) * i / segs, s1 = a0 + (a1 - a0) * (i + 1) / segs;
            float c0 = (float) Math.cos(s0), n0 = (float) Math.sin(s0);
            float c1 = (float) Math.cos(s1), n1 = (float) Math.sin(s1);
            quad(p, vc, color, color, 0f, 1f,
                    c0 * ro, 0, n0 * ro, c1 * ro, 0, n1 * ro, c1 * ri, 0, n1 * ri, c0 * ri, 0, n0 * ri);
        }
    }

    public static void ring(PoseStack.Pose p, VertexConsumer vc, int color, float r, float w, int segs) {
        ringArc(p, vc, color, r, w, 0f, (float) (Math.PI * 2), segs);
    }

    /** A jagged lightning bolt from (0,0,0) to (tx,ty,tz). s scales its thickness and jaggedness. */
    public static void bolt(PoseStack.Pose p, VertexConsumer vc, float[] c, float alpha,
            float tx, float ty, float tz, Random rnd, float s) {
        int segs = 5;
        float px = 0, py = 0, pz = 0;
        for (int i = 1; i <= segs; i++) {
            float f = i / (float) segs;
            float nx = tx * f, ny = ty * f, nz = tz * f;
            if (i < segs) {
                nx += (rnd.nextFloat() - 0.5f) * 0.09f * s;
                ny += (rnd.nextFloat() - 0.5f) * 0.09f * s;
                nz += (rnd.nextFloat() - 0.5f) * 0.09f * s;
            }
            line(p, vc, argb(alpha, c, 1f), px, py, pz, nx, ny, nz, 0.008f * s);
            line(p, vc, argb(alpha * 0.35f, c, 1f), px, py, pz, nx, ny, nz, 0.022f * s);
            px = nx; py = ny; pz = nz;
        }
    }

    /** A long jagged bolt (the sky lightning that crashes down when a wave strikes). */
    public static void bigBolt(PoseStack.Pose p, VertexConsumer vc, float[] c, float alpha,
            float x0, float y0, float z0, float x1, float y1, float z1, Random rnd, int segs, float jit, float w) {
        float px = x0, py = y0, pz = z0;
        for (int i = 1; i <= segs; i++) {
            float f = i / (float) segs;
            float nx = x0 + (x1 - x0) * f, ny = y0 + (y1 - y0) * f, nz = z0 + (z1 - z0) * f;
            if (i < segs) {
                nx += (rnd.nextFloat() - 0.5f) * jit;
                nz += (rnd.nextFloat() - 0.5f) * jit;
            }
            line(p, vc, argb(alpha, c, 2f), px, py, pz, nx, ny, nz, w);
            line(p, vc, argb(alpha * 0.3f, c, 1.5f), px, py, pz, nx, ny, nz, w * 3.5f);
            px = nx; py = ny; pz = nz;
        }
    }

    /** A soft elliptical glow made of triangles (centre colour fading to the edge colour). */
    public static void disc(PoseStack.Pose p, VertexConsumer vc, int cC, int cE, float rx, float ry, int n) {
        for (int i = 0; i < n; i++) {
            float t0 = (float) (Math.PI * 2 * i / n), t1 = (float) (Math.PI * 2 * (i + 1) / n);
            quad(p, vc, cC, cE, 0f, 1f, 0, 0, 0, 0, 0, 0,
                    (float) Math.cos(t1) * rx, (float) Math.sin(t1) * ry, 0,
                    (float) Math.cos(t0) * rx, (float) Math.sin(t0) * ry, 0);
        }
    }

    public static void diamond(PoseStack.Pose p, VertexConsumer vc, int color, float x, float y, float s) {
        quad(p, vc, color, color, 0f, 1f, x - s, y, 0, x, y - s, 0, x + s, y, 0, x, y + s, 0);
    }

    /** A small crystal: two crossed diamonds (tall along local z). */
    public static void crystal(PoseStack.Pose p, VertexConsumer vc, int color, float x, float y, float z, float s, float ang) {
        float ux = (float) Math.cos(ang) * s, uy = (float) Math.sin(ang) * s;
        float vx = -uy, vy = ux, h = s * 1.7f;
        quad(p, vc, color, color, 0f, 1f, x - ux, y - uy, z, x, y, z - h, x + ux, y + uy, z, x, y, z + h);
        quad(p, vc, color, color, 0f, 1f, x - vx, y - vy, z, x, y, z - h, x + vx, y + vy, z, x, y, z + h);
    }

    /** A whole texture on a square in the local XY plane, centred, half-size s. */
    public static void texSquare(PoseStack.Pose p, VertexConsumer vc, int color, float s) {
        quad(p, vc, color, color, 0f, 1f, -s, -s, 0, s, -s, 0, s, s, 0, -s, s, 0);
    }

    /** Same as texSquare, but at depth z in the local plane (used to put one coplanar layer reliably in front of another). */
    public static void texSquareZ(PoseStack.Pose p, VertexConsumer vc, int color, float s, float z) {
        quad(p, vc, color, color, 0f, 1f, -s, -s, z, s, -s, z, s, s, z, -s, s, z);
    }

    /** Same, centred on (cx, cy, cz) in the local plane. */
    public static void texSquareAt(PoseStack.Pose p, VertexConsumer vc, int color, float cx, float cy, float cz, float s) {
        quad(p, vc, color, color, 0f, 1f, cx - s, cy - s, cz, cx + s, cy - s, cz, cx + s, cy + s, cz, cx - s, cy + s, cz);
    }

    /** A camera-facing glow/flare at the pose's origin. The caller must have fetched the right texture layer. */
    public static void billboard(PoseStack pose, VertexConsumer vc, int color, float size) {
        pose.pushPose();
        pose.mulPose(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
        texSquare(pose.last(), vc, color, size);
        pose.popPose();
    }

    /** Distance from the camera to a point given relative to the current pose origin's world position. */
    public static double camDist(double wx, double wy, double wz) {
        var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double dx = wx - cam.x, dy = wy - cam.y, dz = wz - cam.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
