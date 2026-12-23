package com.starforge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

import static com.starforge.FxDraw.argb;
import static com.starforge.FxDraw.billboard;
import static com.starforge.FxDraw.layer;
import static com.starforge.FxDraw.ribbon;
import static com.starforge.FxDraw.texSquare;

/** Draws a falling star: a ring of light on the ground where it will land, then a blazing head with a long tail, then the flash of the landing. */
public class RiftMeteorRenderer extends EntityRenderer<RiftMeteor> {
    private static final float[] C = {0.55f, 0.65f, 1.0f};
    private static final float[] WHITE = {1f, 1f, 1f};

    public RiftMeteorRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0f;
    }

    @Override
    public ResourceLocation getTextureLocation(RiftMeteor e) {
        return FxDraw.WHITE;
    }

    @Override
    public boolean shouldRender(RiftMeteor e, Frustum frustum, double x, double y, double z) {
        return e.shouldRender(x, y, z);
    }

    @Override
    public void render(RiftMeteor e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light) {
        float age = e.tickCount + partial;
        float sx = e.sx(), sy = e.sy(), sz = e.sz();
        PoseStack.Pose p = pose.last();
        if (age < RiftMeteor.FALL) {
            float t = age / RiftMeteor.FALL;
            float pulse = 0.65f + 0.35f * (float) Math.sin(age * 0.5f);
            // where it will land: rings of light on the ground, closing in as it comes
            VertexConsumer rg = layer(buf, FxDraw.RING);
            pose.pushPose();
            pose.mulPose(Axis.XP.rotationDegrees(-90f));
            pose.translate(0f, 0f, 0.12f);
            float rad = 6.5f * (1.25f - 0.65f * t);
            texSquare(pose.last(), rg, argb((0.25f + 0.6f * t) * pulse, C, 1.8f), rad / 0.82f);
            texSquare(pose.last(), rg, argb((0.2f + 0.5f * t) * pulse, C, 1.8f), rad * 0.5f / 0.82f);
            pose.popPose();

            float ease = t * t;
            float hx = sx * (1f - ease), hy = sy * (1f - ease) + 0.5f, hz = sz * (1f - ease);
            float len = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
            float dx = sx / len, dy = sy / len, dz = sz / len;
            float camD = (float) FxDraw.camDist(e.getX() + hx, e.getY() + hy, e.getZ() + hz);
            float tail = 70f * (0.3f + 0.7f * t);
            VertexConsumer tr = layer(buf, FxDraw.BEAM);                         // the tail streaming back up towards the crack
            int hot = argb(0.95f, C, 2.0f), cold = argb(0f, C, 1.2f);
            ribbon(p, tr, hot, cold, 0f, 1f, hx, hy, hz, hx + dx * tail, hy + dy * tail, hz + dz * tail, 0.8f + 0.012f * camD, 0.08f);
            VertexConsumer gl = layer(buf, FxDraw.GLOW);
            pose.pushPose();
            pose.translate(hx, hy, hz);
            billboard(pose, gl, argb(0.8f, C, 1.7f), 4f + 0.05f * camD);
            pose.popPose();
            VertexConsumer fl = layer(buf, FxDraw.FLARE);
            pose.pushPose();
            pose.translate(hx, hy, hz);
            billboard(pose, fl, argb(1f, C, 2.4f), 2.4f + 0.03f * camD);
            billboard(pose, fl, argb(1f, WHITE, 1f), 1.1f + 0.012f * camD);
            pose.popPose();
        } else if (age < RiftMeteor.END) {
            float t = (age - RiftMeteor.FALL) / (RiftMeteor.END - RiftMeteor.FALL);
            float fade = 1f - t;
            float camD = (float) FxDraw.camDist(e.getX(), e.getY(), e.getZ());
            VertexConsumer fl = layer(buf, FxDraw.FLARE);
            pose.pushPose();
            pose.translate(0f, 1.2f, 0f);
            billboard(pose, fl, argb(fade, C, 2.4f), 8f + 0.04f * camD);
            billboard(pose, fl, argb(fade, WHITE, 1f), 3.5f);
            pose.popPose();
            VertexConsumer sr = layer(buf, FxDraw.RING);
            pose.pushPose();
            pose.mulPose(Axis.XP.rotationDegrees(-90f));
            pose.translate(0f, 0f, 0.15f);
            texSquare(pose.last(), sr, argb(fade * 0.9f, C, 2.0f), (2f + 12f * t) / 0.82f);
            pose.popPose();
        }
    }
}
