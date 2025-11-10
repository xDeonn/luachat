package com.xdeon.luachat.registry;

import net.minecraft.registry.DynamicRegistryManager;

/**
 * Holds a reference to the DynamicRegistryManager for use in utility methods.
 * Implemented for Minecraft 1.21.1
 */
public class DynamicRegistryManagerHolder {
    private static DynamicRegistryManager registryManager;

    /**
     * Sets the registry manager, typically called during mod initialization
     * or when you have access to a world context
     */
    public static void set(DynamicRegistryManager manager) {
        registryManager = manager;
    }

    /**
     * Gets the registry manager, creating a default empty one if none has been set.
     * For Minecraft 1.21.1
     */
    public static DynamicRegistryManager get() {
        if (registryManager == null) {
            // In 1.21.1, we can use the EMPTY constant
            registryManager = DynamicRegistryManager.EMPTY;
        }
        return registryManager;
    }
}