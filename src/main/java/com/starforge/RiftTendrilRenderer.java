package com.starforge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import static com.starforge.FxDraw.argb;
import static com.starforge.FxDraw.billboard;
import static com.starforge.FxDraw.layer;
import static com.starforge.FxDraw.line;
import static com.starforge.FxDraw.ribbon;
import static com.starforge.FxDraw.ss;

/**
 * Draws a Rift Tendril: the entity is the tip, and a long writhing rope of dark flesh and glowing veins runs from it
 * up to its anchor in the Rift. A wave of motion runs down the rope, and the tip is a hooked, glowing claw.
 */
public class RiftTendrilRenderer extends EntityRenderer<RiftTendril> {
    private static final float[] PURPLE = {0.85f, 0.35f, 1.0f};
    private static final float[] WHITE = {1f, 1f, 1f};

    public RiftTendrilRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0f;
    }

    @Override
    public ResourceLocation getTextureLocation(RiftTendril e) {
        return FxDraw.TENDRIL;
    }

    @Override
    public boolean shouldRender(RiftTendril e, Frustum frustum, double x, double y, double z) {
        return e.shouldRender(x, y, z) && frustum.isVisible(e.getBoundingBoxForCulling().inflate(1.0));
    }

    @Override
    public void render(RiftTendril e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light) {
        float ax = (float) (e.anchorX() - Mth.lerp(partial, e.xo, e.getX()));
        float ay = (float) (e.anchorY() - Mth.lerp(partial, e.yo, e.getY()));
        float az = (float) (e.anchorZ() - Mth.lerp(partial, e.zo, e.getZ()));
        if (ay < 4f) return;                              // anchor not synced yet

        float time = e.tickCount + partial;
        float seed = e.getId() * 1.7f;
        float girth = e.girth();
        float strike = Math.max(0f, e.strike() - partial) / 14f;
        float len = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        float dx = ax / len, dy = ay / len, dz = az / len;
        float p1x = dz, p1z = -dx;                        // two directions perpendicular to the rope
        float pl = (float) Math.sqrt(p1x * p1x + p1z * p1z);
        if (pl < 1e-3f) { p1x = 1f; p1z = 0f; } else { p1x /= pl; p1z /= pl; }
        float p2x = dy * p1z, p2y = dz * p1x - dx * p1z, p2z = -dy * p1x;

        int n = Mth.clamp((int) (len / 2.5f), 24, 90);
        float[] px = new float[n + 1], py = new float[n + 1], pz = new float[n + 1], pw = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;                      // 0 at the tip, 1 at the anchor in the Rift
            float amp = 0.4f + (4.5f + 3f * strike) * (float) Math.sin(Math.PI * u) * ss(0f, 0.2f, u);
            float w1 = (float) Math.sin(time * 0.07f - u * 14f + seed) * amp;
            float w2 = (float) Math.cos(time * 0.055f - u * 9f + 1.7f + seed) * amp;
            float hook = Math.max(0f, 1f - u / 0.12f);    // the end curls into a hook
            hook = hook * hook * 1.7f;
            float c1 = hook * (float) Math.cos(time * 0.08f + seed), c2 = hook * (float) Math.sin(time * 0.08f + seed);
            px[i] = ax * u + p1x * (w1 + c1) + p2x * (w2 + c2);
            py[i] = ay * u + p2y * (w2 + c2);
            pz[i] = az * u + p1z * (w1 + c1) + p2z * (w2 + c2);
            pw[i] = (0.28f + 1.9f * (float) Math.pow(u, 0.7f)) * girth * (1f + 0.25f * strike);
        }

        // 1) the body: dark flesh with glowing veins running along it
        VertexConsumer body = layer(buf, FxDraw.TENDRIL);
        int col = argb(0.96f, WHITE, 1f);
        for (int i = 0; i < n; i++) {
            float v0 = i * 0.35f - time * 0.03f, v1 = (i + 1) * 0.35f - time * 0.03f;
            ribbon(pose.last(), body, col, col, v0, v1, px[i], py[i], pz[i], px[i + 1], py[i + 1], pz[i + 1], pw[i], pw[i + 1]);
        }

        // 2) a faint purple halo, and bright pulses of energy racing up the rope
        VertexConsumer halo = layer(buf, FxDraw.BEAM);
        for (int i = 0; i < n; i++) {
            float v0 = i * 0.2f - time * 0.05f, v1 = (i + 1) * 0.2f - time * 0.05f;
            float pulse = 0.5f + 0.5f * (float) Math.sin(i * 0.5f - time * 0.25f + seed);
            int hc = argb(0.10f + 0.16f * pulse * pulse + 0.2f * strike, PURPLE, 1.5f);
            ribbon(pose.last(), halo, hc, hc, v0, v1, px[i], py[i], pz[i], px[i + 1], py[i + 1], pz[i + 1], pw[i] * 2.3f, pw[i + 1] * 2.3f);
        }

        // 3) the claw: curled glowing spikes around the tip
        VertexConsumer fx = FxDraw.plain(buf);
        for (int k = 0; k < 5; k++) {
            float ang = k * 1.2566f + time * 0.03f + seed;
            float open = 1.3f + 0.8f * strike + 0.2f * (float) Math.sin(time * 0.2f + k);
            float cx = (float) Math.cos(ang) * open, cz = (float) Math.sin(ang) * open;
            line(pose.last(), fx, argb(0.95f, PURPLE, 1.9f), 0f, 0.2f, 0f, cx * 0.6f, -0.2f, cz * 0.6f, 0.11f * girth);
            line(pose.last(), fx, argb(0.95f, PURPLE, 2.2f), cx * 0.6f, -0.2f, cz * 0.6f, cx, -0.9f, cz, 0.06f * girth);
        }

        // 4) the glowing eye in the middle of the claw
        float pulse = 0.75f + 0.25f * (float) Math.sin(time * 0.3f + seed);
        VertexConsumer glow = layer(buf, FxDraw.GLOW);
        pose.pushPose();
        pose.translate(0f, 0.1f, 0f);
        billboard(pose, glow, argb(0.7f, PURPLE, 1.6f), (1.8f + 2.4f * strike) * girth);
        pose.popPose();
        VertexConsumer flare = layer(buf, FxDraw.FLARE);
        pose.pushPose();
        pose.translate(0f, 0.1f, 0f);
        billboard(pose, flare, argb(Math.min(1f, pulse + strike), PURPLE, 2.2f), (0.9f + 1.6f * strike) * girth * pulse);
        billboard(pose, flare, argb(0.9f, WHITE, 1f), 0.35f * girth * (1f + strike));
        pose.popPose();
    }
}
