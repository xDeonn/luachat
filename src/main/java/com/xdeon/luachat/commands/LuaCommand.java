package com.xdeon.luachat.commands;

import com.xdeon.luachat.LuaChatClient;
import com.xdeon.luachat.lua.LuaScript;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.minecraft.text.Text;

import java.util.Map;
import java.util.Set;

public class LuaCommand {

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(
                ClientCommandManager.literal("lua")
                        .then(ClientCommandManager.literal("run")
                                .then(ClientCommandManager.argument("script", StringArgumentType.string())
                                        .executes(context -> runScript(context, StringArgumentType.getString(context, "script"))))
                        )
                        .then(ClientCommandManager.literal("reload")
                                .executes(LuaCommand::reloadScripts)
                        )
                        .then(ClientCommandManager.literal("list")
                                .executes(LuaCommand::listScripts)
                        )
                        .then(ClientCommandManager.literal("exec")
                                .then(ClientCommandManager.argument("code", StringArgumentType.greedyString())
                                        .executes(context -> execLuaCode(context, StringArgumentType.getString(context, "code"))))
                        )
        );
    }

    private static int runScript(CommandContext<FabricClientCommandSource> context, String scriptName) {
        FabricClientCommandSource source = context.getSource();
        try {
            // We don't need to add .lua here since the executeScript method now handles it
            boolean success = LuaChatClient.getScriptManager().executeScript(scriptName);

            if (success) {
                source.sendFeedback(Text.literal("Executed Lua script: " + scriptName));
                return 1;
            } else {
                source.sendError(Text.literal("Script not found: " + scriptName));

                // Get list of available scripts for better user feedback
                Set<String> availableScripts = LuaChatClient.getScriptManager().getLoadedScripts().keySet();
                if (!availableScripts.isEmpty()) {
                    source.sendFeedback(Text.literal("Available scripts: " + String.join(", ", availableScripts)));
                } else {
                    source.sendFeedback(Text.literal("No scripts are currently loaded."));
                }

                return 0;
            }
        } catch (Exception e) {
            source.sendError(Text.literal("Error executing script: " + e.getMessage()));
            LuaChatClient.LOGGER.error("Error executing script: {}", scriptName, e);
            return 0;
        }
    }

    private static int reloadScripts(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        try {
            LuaChatClient.getScriptManager().reloadScripts();
            source.sendFeedback(Text.literal("Reloaded all Lua scripts"));
            return 1;
        } catch (Exception e) {
            source.sendError(Text.literal("Error reloading scripts: " + e.getMessage()));
            return 0;
        }
    }

    private static int listScripts(CommandContext<FabricClientCommandSource> context) {
        FabricClientCommandSource source = context.getSource();
        Map<String, LuaScript> scripts = LuaChatClient.getScriptManager().getLoadedScripts();

        if (scripts.isEmpty()) {
            source.sendFeedback(Text.literal("No Lua scripts loaded"));
        } else {
            source.sendFeedback(Text.literal("Loaded Lua scripts (" + scripts.size() + "):"));
            for (String scriptName : scripts.keySet()) {
                source.sendFeedback(Text.literal("- " + scriptName));
            }
        }

        return 1;
    }

    private static int execLuaCode(CommandContext<FabricClientCommandSource> context, String code) {
        FabricClientCommandSource source = context.getSource();
        try {
            LuaChatClient.getScriptManager().runLuaString(code);
            source.sendFeedback(Text.literal("Executed Lua code"));
            return 1;
        } catch (Exception e) {
            source.sendError(Text.literal("Error executing Lua code: " + e.getMessage()));
            return 0;
        }
    }
}