package com.starforge;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Applies the shake to the camera. */
@EventBusSubscriber(modid = StarForge.MODID, value = Dist.CLIENT)
public class ClientShake {
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        ShakeState.tick();
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        float k = (float) (double) ClientConfig.SHAKE.get();
        float trauma = ShakeState.level();
        if (k <= 0f || trauma < 0.002f) return;
        var level = Minecraft.getInstance().level;
        double t = (level != null ? level.getGameTime() : 0) + event.getPartialTick();
        float a = trauma * trauma * k;                       // squared: small shakes stay subtle, big ones hit hard
        event.setYaw(event.getYaw() + (float) (a * 3.0 * (Math.sin(t * 1.9) + 0.6 * Math.sin(t * 4.3 + 1))));
        event.setPitch(event.getPitch() + (float) (a * 2.5 * (Math.sin(t * 2.3 + 2) + 0.6 * Math.sin(t * 5.1))));
        event.setRoll(event.getRoll() + (float) (a * 3.5 * (Math.sin(t * 1.3 + 4) + 0.5 * Math.sin(t * 3.7))));
    }
}
