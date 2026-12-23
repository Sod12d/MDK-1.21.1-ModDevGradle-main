package com.starforge.compat.ae2;

import appeng.api.AECapabilities;

import com.starforge.StarForge;

import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

public final class AE2Caps {
    private AE2Caps() {}

    public static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST, StarForge.FORGE_BE.get(),
                (be, side) -> be.getLink() instanceof AE2Link link ? link : null);
    }
}
