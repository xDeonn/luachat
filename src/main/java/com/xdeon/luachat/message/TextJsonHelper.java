package com.xdeon.luachat.message;

import com.xdeon.luachat.registry.DynamicRegistryManagerHolder;
import net.minecraft.text.Text;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.Registry;

public class TextJsonHelper {

    /**
     * Converts a Text object to a JSON string.
     * Handles different Minecraft versions appropriately.
     */
    public static String toJsonString(Text text) {
        // Get the registry manager
        DynamicRegistryManager registryManager = DynamicRegistryManagerHolder.get();

        // Use the registry manager with the serialization method
        return Text.Serialization.toJsonString(text, registryManager);
    }

    /**
     * Parses a JSON string into a Text object.
     * Handles different Minecraft versions appropriately.
     */
    public static Text fromJson(String json) {
        // Get the registry manager
        DynamicRegistryManager registryManager = DynamicRegistryManagerHolder.get();

        // Use the registry manager with the deserialization method
        return Text.Serialization.fromJson(json, registryManager);
    }
}