package com.starforge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

import static com.starforge.FxDraw.argb;
import static com.starforge.FxDraw.billboard;
import static com.starforge.FxDraw.layer;
import static com.starforge.FxDraw.ribbon;

/** Draws a Rift Visitor: a black-hole orb with a watching eye, a glow of the other world's light, and writhing tentacles trailing beneath. */
public class RiftVisitorRenderer extends EntityRenderer<RiftVisitor> {
    private static final float[] C = {0.65f, 0.55f, 1.0f};
    private static final float[] WHITE = {1f, 1f, 1f};

    public RiftVisitorRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0.3f;
    }

    @Override
    public ResourceLocation getTextureLocation(RiftVisitor e) {
        return FxDraw.TENDRIL;
    }

    @Override
    public void render(RiftVisitor e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light) {
        float time = e.tickCount + partial, seed = e.getId() * 1.37f;
        pose.pushPose();
        pose.translate(0f, 0.6f, 0f);

        // tentacles: six, hanging and swaying
        VertexConsumer body = layer(buf, FxDraw.TENDRIL);
        int col = argb(0.95f, WHITE, 1f);
        for (int k = 0; k < 6; k++) {
            float a0 = k * 1.0472f + time * 0.02f + seed;
            float lx = 0f, ly = 0f, lz = 0f;
            for (int j = 0; j <= 12; j++) {
                float f = j / 12f;
                float sw = (float) Math.sin(time * 0.08f - j * 0.7f + seed + k) * 0.28f * f;
                float sw2 = (float) Math.cos(time * 0.07f - j * 0.6f + seed * 1.3f + k) * 0.28f * f;
                float x = (float) Math.cos(a0) * 0.32f * (1f + 0.5f * f) + sw;
                float y = -0.15f - j * 0.26f;
                float z = (float) Math.sin(a0) * 0.32f * (1f + 0.5f * f) + sw2;
                if (j > 0) ribbon(pose.last(), body, col, col, j * 0.4f - time * 0.03f, (j + 1) * 0.4f - time * 0.03f,
                        lx, ly, lz, x, y, z, 0.15f * (1f - f) + 0.02f, 0.15f * (1f - (j + 1) / 12f) + 0.02f);
                lx = x; ly = y; lz = z;
            }
        }
        // the light of the other world round it
        VertexConsumer gl = layer(buf, FxDraw.GLOW);
        billboard(pose, gl, argb(0.7f, C, 1.6f), 2.6f);
        // the orb: a black hole with its glowing ring...
        VertexConsumer core = layer(buf, FxDraw.RIFT_CORE);
        billboard(pose, core, argb(1f, C, 1.9f), 1.7f);
        // ...and an eye in it, always looking at you
        VertexConsumer eye = layer(buf, FxDraw.EYE);
        billboard(pose, eye, argb(0.95f, C, 2.2f), 0.6f);
        pose.popPose();
    }
}
