package com.starforge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Draws a closing Rift: the same portal and sky cracks the machines draw, shrinking and healing as it closes. */
public class RiftRemnantRenderer extends EntityRenderer<RiftRemnant> {
    public RiftRemnantRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0f;
    }

    @Override
    public ResourceLocation getTextureLocation(RiftRemnant e) {
        return FxDraw.WHITE;
    }

    @Override
    public boolean shouldRender(RiftRemnant e, Frustum frustum, double x, double y, double z) {
        return e.shouldRender(x, y, z);
    }

    @Override
    public void render(RiftRemnant e, float yaw, float partial, PoseStack pose, MultiBufferSource buf, int light) {
        float close = e.closeShown(partial);
        float g = e.g0() * (1f - close);
        float open = 1f - FxDraw.ss(0.90f, 1f, close);                    // the portal irises shut at the very end
        float[] c = StarForgeRenderer.tierColor(e.tierIndex());
        float time = (Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : e.tickCount) + partial;
        float R = RiftGeom.radius(g, e.power());
        float flicker = FxDraw.ss(0.86f, 1f, close) * (0.55f + 0.45f * (float) Math.sin(time * 0.8f));
        double cx = Mth.lerp(partial, e.xo, e.getX()), cy = Mth.lerp(partial, e.yo, e.getY()), cz = Mth.lerp(partial, e.zo, e.getZ());

        float sAge = StarForgeRenderer.stormAge(time);
        StarForgeRenderer.drawSkyCracks(pose, buf, cx, cy, cz, c, e.cellKey(), g, R, open,
                Math.max(flicker, sAge < 60f ? (float) Math.exp(-sAge / 10f) : 0f), Math.min(1000f, sAge), time);

        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(StarForgeRenderer.RIFT_YAW));
        pose.mulPose(Axis.XP.rotationDegrees(-90f));
        StarForgeRenderer.drawRift(pose, buf, c, R, open, g, time * 2.5f, time, flicker, 1000f, RiftGeom.skyReach(g), cx, cy, cz, e.cellKey());
        pose.popPose();
    }
}
