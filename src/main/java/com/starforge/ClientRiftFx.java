package com.starforge;

import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Tints the fog/horizon while you stand under a big Rift, and flashes it when a wave strikes. */
@EventBusSubscriber(modid = StarForge.MODID, value = Dist.CLIENT)
public final class ClientRiftFx {
    private static float coverage = 0f, flash = 0f;

    private ClientRiftFx() {}

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        float cov = 0f, fl = 0f;
        if (mc.level != null && mc.player != null) {
            long now = mc.level.getGameTime();
            for (ClientRifts.View v : ClientRifts.views(now, mc.level)) {
                double d = Math.hypot(v.cx - mc.player.getX(), v.cz - mc.player.getZ());
                float under = 1f - FxDraw.ss(v.reach * 0.6f, v.reach * 1.1f, (float) d);
                cov = Math.max(cov, v.open * under * FxDraw.ss(0.0f, 0.6f, v.shown) * 0.7f + v.open * under * 0.12f);
                fl = Math.max(fl, v.flash * (1f - FxDraw.ss(120f, 320f, (float) d)));

                // the other world leaking in: motes of starlight drift down round you under a Rift that has opened far enough
                if (ClientConfig.INCURSION_FX.get() && v.shown >= 0.3f && d < v.reach * 0.85f && v.open > 0.5f) {
                    int n = (int) ((v.shown - 0.25f) * 3f + mc.level.random.nextFloat());
                    for (int k = 0; k < n; k++) {
                        double x = mc.player.getX() + (mc.level.random.nextDouble() - 0.5) * 36, z = mc.player.getZ() + (mc.level.random.nextDouble() - 0.5) * 36;
                        double y = mc.player.getY() + 4 + mc.level.random.nextDouble() * 16;
                        mc.level.addParticle(ParticleTypes.END_ROD, x, y, z, (mc.level.random.nextDouble() - 0.5) * 0.01, -0.03 - mc.level.random.nextDouble() * 0.03, (mc.level.random.nextDouble() - 0.5) * 0.01);
                        if (v.shown > 0.6f && mc.level.random.nextFloat() < 0.3f)
                            mc.level.addParticle(ParticleTypes.REVERSE_PORTAL, x, y, z, 0.0, -0.05, 0.0);
                    }
                }
            }
        }
        coverage += (cov - coverage) * 0.02f;
        flash += (fl - flash) * 0.5f;
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (!ClientConfig.SKY_TINT.get()) return;
        float r = event.getRed(), g = event.getGreen(), b = event.getBlue();
        float t = Math.min(0.85f, coverage);
        r += (0.20f - r) * t; g += (0.05f - g) * t; b += (0.30f - b) * t;          // bruised purple dusk
        float f = Math.min(0.5f, flash * 0.5f);
        r += (0.95f - r) * f; g += (0.75f - g) * f; b += (1.00f - b) * f;           // the flash of a strike
        event.setRed(r);
        event.setGreen(g);
        event.setBlue(b);
    }
}
