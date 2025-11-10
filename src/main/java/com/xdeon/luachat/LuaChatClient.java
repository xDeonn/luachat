package com.xdeon.luachat;

import com.xdeon.luachat.lua.LuaScriptManager;
import com.xdeon.luachat.commands.LuaCommand;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class LuaChatClient implements ClientModInitializer {
	public static final String MOD_ID = "luachat";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	private static LuaScriptManager scriptManager;
	private static KeyBinding reloadScriptsKey;

	@Override
	public void onInitializeClient() {
		LOGGER.info("Initializing LuaChat client");

		try {
			// Create scripts directory
			Path scriptsDir = Paths.get("config", MOD_ID, "scripts");
			Files.createDirectories(scriptsDir);
			LOGGER.info("Scripts directory created at: {}", scriptsDir.toAbsolutePath());

			// Initialize script manager
			scriptManager = new LuaScriptManager(scriptsDir);

			// Register client commands
			ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
				LuaCommand.register(dispatcher);
			});

			// Register keybindings
			reloadScriptsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
					"key.luachat.reload_scripts",
					InputUtil.Type.KEYSYM,
					GLFW.GLFW_KEY_L,
					"category.luachat.general"
			));

			// Register tick event for handling keybindings
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				if (reloadScriptsKey.wasPressed()) {
					scriptManager.reloadScripts();
					if (client.player != null) {
						client.player.sendMessage(net.minecraft.text.Text.literal("Lua scripts reloaded!"), false);
					}
				}

				// Tick scripts
				scriptManager.tickScripts();
			});

			LOGGER.info("LuaChat client initialized successfully");
		} catch (Exception e) {
			LOGGER.error("Failed to initialize LuaChat client", e);
		}
	}

	public static LuaScriptManager getScriptManager() {
		return scriptManager;
	}
}