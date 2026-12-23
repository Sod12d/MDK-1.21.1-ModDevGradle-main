package com.starforge;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = StarForge.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ClientSetup {
    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(StarForge.FORGE_MENU.get(), StarForgeScreen::new);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(StarForge.FORGE_BE.get(), StarForgeRenderer::new);
        event.registerEntityRenderer(StarForge.TENDRIL.get(), RiftTendrilRenderer::new);
        event.registerEntityRenderer(StarForge.REMNANT.get(), RiftRemnantRenderer::new);
        event.registerEntityRenderer(StarForge.BOLT.get(), RiftBoltRenderer::new);
        event.registerEntityRenderer(StarForge.METEOR.get(), RiftMeteorRenderer::new);
        event.registerEntityRenderer(StarForge.VISITOR.get(), RiftVisitorRenderer::new);
    }
}
