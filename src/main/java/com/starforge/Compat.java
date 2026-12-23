package com.starforge;

import com.mojang.logging.LogUtils;

import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import org.slf4j.Logger;

/**
 * Optional integrations. Everything that touches another mod's classes is loaded by name,
 * so Star Forge still works when that mod is not installed.
 */
public final class Compat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String AE2 = "ae2";

    private Compat() {}

    public static IStorageLink createLink(StarForgeBE be) {
        if (!ModList.get().isLoaded(AE2)) return null;
        try {
            return (IStorageLink) Class.forName("com.starforge.compat.ae2.AE2Link")
                    .getConstructor(StarForgeBE.class).newInstance(be);
        } catch (Throwable t) {
            LOGGER.warn("Star Forge: could not set up the AE2 link", t);
            return null;
        }
    }

    public static void registerCaps(RegisterCapabilitiesEvent event) {
        if (!ModList.get().isLoaded(AE2)) return;
        try {
            Class.forName("com.starforge.compat.ae2.AE2Caps")
                    .getMethod("register", RegisterCapabilitiesEvent.class).invoke(null, event);
        } catch (Throwable t) {
            LOGGER.warn("Star Forge: could not register the AE2 capability", t);
        }
    }
}
