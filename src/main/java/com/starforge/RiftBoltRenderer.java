package com.starforge;

import java.util.Random;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import static com.starforge.FxDraw.argb;
import static com.starforge.FxDraw.bigBolt;
import static com.starforge.FxDraw.billboard;
import static com.starforge.FxDraw.layer;
import static com.starforge.FxDraw.line;
import static com.starforge.FxDraw.ss;
import static com.starforge.FxDraw.texSquare;

/** Draws a Rift bolt: first the telegraph on the ground (a ring closing in), then the jagged bolt from the crack to the ground. */
public class RiftBoltRenderer extends EntityRenderer<RiftBolt> {
    private static final float[] C = {0.80f, 0.62f, 1.0f};
    private static final float[] WHITE = {1f, 1f, 1f};

    public RiftBoltRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0f;
    }

    @Override
    public ResourceLocation getTextureLocation(RiftBolt e) {
        return FxDraw.WHITE;
    }

    @Override
    public boolean shouldRender(RiftBolt e, Frustum frustum, double x, double y, double z) {
        return e.shouldRender(x, y, z);
    }

    @Override
    public void render(RiftBolt e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light) {
        float age = e.tickCount + partial;
        float top = (float) (e.anchorY() - Mth.lerp(partial, e.yo, e.getY()));
        if (top < 10f) return;
        float camD = (float) FxDraw.camDist(e.getX(), e.getY(), e.getZ());
        PoseStack.Pose p = pose.last();

        if (age < RiftBolt.STRIKE_AT) {
            float t = age / RiftBolt.STRIKE_AT;
            float pulse = 0.65f + 0.35f * (float) Math.sin(age * 0.9f);
            // the warning: rings of light closing in on the spot, lying on the ground
            VertexConsumer rg = layer(buf, FxDraw.RING);
            pose.pushPose();
            pose.mulPose(Axis.XP.rotationDegrees(-90f));                         // lay flat (local +Z is up)
            pose.translate(0f, 0f, 0.12f);
            float rad = 4.8f * (1.25f - 0.75f * t);
            texSquare(pose.last(), rg, argb((0.30f + 0.55f * t) * pulse, C, 1.8f), rad / 0.82f);
            texSquare(pose.last(), rg, argb((0.20f + 0.50f * t) * pulse, C, 1.8f), rad * 0.55f / 0.82f);
            pose.popPose();
            // a thin thread of light from the crack, brightening
            line(p, FxDraw.plain(buf), argb(0.06f + 0.30f * t * t, C, 2f), 0f, 0.2f, 0f, 0f, top, 0f, 0.05f + 0.0006f * camD);
            return;
        }
        if (age >= RiftBolt.END_AT) return;

        // the strike
        float t = (age - RiftBolt.STRIKE_AT) / (RiftBolt.END_AT - RiftBolt.STRIKE_AT);
        float fade = Mth.clamp(1f - t, 0f, 1f);
        Random rnd = new Random(e.getId() * 31L + (long) (age * 2.1f));              // flickers every frame
        VertexConsumer vc = FxDraw.plain(buf);
        int segs = Mth.clamp((int) (top / 6f), 14, 55);
        float w = 0.25f + 0.0035f * camD;
        float a = (0.75f + 0.25f * rnd.nextFloat()) * fade;
        bigBolt(p, vc, C, a, 0f, top, 0f, 0f, 0f, 0f, rnd, segs, 7f, w);
        for (int k = 0; k < 3; k++) {                                              // forks
            float f = 0.15f + 0.6f * rnd.nextFloat();
            float bx = (rnd.nextFloat() - 0.5f) * 18f, bz = (rnd.nextFloat() - 0.5f) * 18f;
            bigBolt(p, vc, C, a * 0.7f, (rnd.nextFloat() - 0.5f) * 4f, top * f, (rnd.nextFloat() - 0.5f) * 4f, bx, top * f - 30f - 40f * rnd.nextFloat(), bz,
                    rnd, 8, 4f, w * 0.5f);
        }
        // the flash on the ground, and a shockwave
        VertexConsumer fl = layer(buf, FxDraw.FLARE);
        pose.pushPose();
        pose.translate(0f, 0.6f, 0f);
        billboard(pose, fl, argb(fade, C, 2.4f), 7f + 0.03f * camD);
        billboard(pose, fl, argb(fade, WHITE, 1f), 3f);
        pose.popPose();
        VertexConsumer sr = layer(buf, FxDraw.RING);
        pose.pushPose();
        pose.mulPose(Axis.XP.rotationDegrees(-90f));
        pose.translate(0f, 0f, 0.15f);
        texSquare(pose.last(), sr, argb(fade * 0.9f, C, 2.0f), (2f + 9f * ss(0f, 1f, t)) / 0.82f);
        pose.popPose();
    }
}
