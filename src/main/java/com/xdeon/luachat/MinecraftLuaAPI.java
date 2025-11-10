package com.xdeon.luachat;

// Import Gson exception if not already present
import com.google.gson.JsonSyntaxException;
import com.xdeon.luachat.registry.DynamicRegistryManagerHolder;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs; // Import Varargs
import org.luaj.vm2.lib.OneArgFunction;
import org.luaj.vm2.lib.TwoArgFunction;
import org.luaj.vm2.lib.VarArgFunction; // Import VarArgFunction
import org.luaj.vm2.lib.ZeroArgFunction;

public class MinecraftLuaAPI {

    public static void setupAPI(Globals globals) {
        // Create minecraft table
        LuaTable minecraft = new LuaTable();

        // Add chat functions to the minecraft table
        minecraft.set("sendChatMessage", new SendChatMessageFunction());
        minecraft.set("sendChatCommand", new SendChatCommandFunction());
        // Replace the old DisplayClientMessageFunction with the new VarArg one
        minecraft.set("displayClientMessage", new DisplayClientMessageFunction());
        // Add the new JSON function
        minecraft.set("displayChatMessageJson", new DisplayChatMessageJsonFunction());
        minecraft.set("log", new LogFunction());
        minecraft.set("getUsername", new GetUsernameFunction());
        minecraft.set("getServerName", new GetServerNameFunction());
        minecraft.set("getServer", new GetServerFunction());

        // Create client subtable
        LuaTable client = new LuaTable();
        client.set("getPosition", new GetPositionFunction());
        client.set("getFoodLevel", new GetFoodLevelFunction());
        client.set("getHealth", new GetHealthFunction());
        client.set("getGameMode", new GetGameModeFunction());
        client.set("isCreative", new IsCreativeFunction());
        client.set("isSurvival", new IsSurvivalFunction());
        client.set("isSpectator", new IsSpectatorFunction());
        client.set("isAdventure", new IsAdventureFunction());
        client.set("isRiding", new IsRidingFunction());
        client.set("getExperienceLevel", new GetExperienceLevelFunction());
        client.set("isDead", new IsDeadFunction());
        client.set("getFPS", new GetFPSFunction());

        // Create world subtable
        LuaTable world = new LuaTable();
        world.set("getTime", new GetWorldTimeFunction());
        world.set("isRaining", new IsRainingFunction());
        world.set("isThundering", new IsThunderingFunction());
        world.set("getMoonPhase", new GetMoonPhaseFunction());
        world.set("getDifficulty", new GetDifficultyFunction());
        world.set("getDimensionName", new GetDimensionNameFunction());

        // Create inventory subtable
        LuaTable inventory = new LuaTable();
        inventory.set("getSelectedSlot", new GetSelectedSlotFunction());
        inventory.set("getMainHandItem", new GetMainHandItemFunction());
        inventory.set("getOffHandItem", new GetOffHandItemFunction());
        inventory.set("getSlotItem",new  GetSlotItemFunction());
        inventory.set("getArmorValue", new GetArmorValueFunction());

        // Create settings subtable
        LuaTable settings = new LuaTable();
        settings.set("getRenderDistance", new GetRenderDistanceFunction());
        settings.set("getFOV", new GetFOVFunction());
        settings.set("isFullscreen", new IsFullscreenFunction());

        // Add subtables to minecraft table
        minecraft.set("client", client);
        minecraft.set("world", world);
        minecraft.set("inventory", inventory);
        minecraft.set("settings", settings);

        // Add minecraft table to globals
        globals.set("minecraft", minecraft);

        LuaChatClient.LOGGER.info("Enhanced Minecraft Lua API initialized");
    }

    // --- Chat Functions ---

    private static class SendChatMessageFunction extends OneArgFunction {
        @Override
        public LuaValue call(LuaValue message) {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                String messageStr = message.checkjstring();
                // Ensure the call doesn't trigger the outgoing message hook again if called from Lua
                // This is handled by the PROCESSING_MESSAGE flag in ChatMessageMixin
                client.player.networkHandler.sendChatMessage(messageStr);
                return LuaValue.TRUE;
            }
            return LuaValue.FALSE;
        }
    }

    private static class SendChatCommandFunction extends OneArgFunction {
        @Override
        public LuaValue call(LuaValue command) {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                String commandStr = command.checkjstring();
                // Strip leading slash if present to ensure proper command format
                if (commandStr.startsWith("/")) {
                    commandStr = commandStr.substring(1);
                }
                // Use sendCommand instead of sendChatMessage for commands
                client.player.networkHandler.sendCommand(commandStr);
                return LuaValue.TRUE;
            }
            return LuaValue.FALSE;
        }
    }

    /**
     * Displays a message to the client.
     * Takes 1 or 2 arguments:
     * 1. message (string): The text message to display.
     * 2. isOverlay (boolean, optional): If true, display on the action bar. Defaults to false (display in chat).
     */
    private static class DisplayClientMessageFunction extends VarArgFunction { // Changed to VarArgFunction
        @Override
        public Varargs invoke(Varargs args) { // Changed method signature
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player == null) {
                return LuaValue.FALSE;
            }

            // Check for minimum one argument
            if (args.narg() < 1) {
                return LuaValue.argerror(1,"Expected at least 1 argument (message)");
            }

            try {
                String messageStr = args.checkjstring(1);
                boolean isOverlay = false;
                // Check for optional second argument (boolean)
                if (args.narg() > 1) {
                    isOverlay = args.checkboolean(2);
                }

                client.player.sendMessage(Text.literal(messageStr), isOverlay);
                return LuaValue.TRUE;
            } catch (Exception e) {
                LuaChatClient.LOGGER.error("Error in displayClientMessage:", e);
                return LuaValue.error("Error processing arguments: " + e.getMessage());
            }
        }
    }

    /**
     * Displays a rich text message to the client parsed from a JSON string.
     * Takes 1 argument:
     * 1. jsonMessage (string): The JSON representation of the Minecraft Text object.
     */
    private static class DisplayChatMessageJsonFunction extends OneArgFunction {
        @Override
        public LuaValue call(LuaValue jsonMessage) {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player == null) {
                return LuaValue.FALSE;
            }

            String jsonString = jsonMessage.checkjstring();
            try {
                Text messageText = Text.Serialization.fromJson(jsonString, DynamicRegistryManagerHolder.get());
                if (messageText != null) {
                    // Display in chat by default, not overlay
                    client.player.sendMessage(messageText, false);
                    return LuaValue.TRUE;
                } else {
                    LuaChatClient.LOGGER.warn("[Lua] Failed to parse JSON message (result was null): {}", jsonString);
                    return LuaValue.FALSE;
                }
            } catch (JsonSyntaxException e) {
                LuaChatClient.LOGGER.error("[Lua] Invalid JSON syntax provided to displayChatMessageJson: {}", jsonString, e);
                return LuaValue.FALSE;
            } catch (Exception e) { // Catch other potential errors during parsing/sending
                LuaChatClient.LOGGER.error("[Lua] Error displaying JSON message: {}", jsonString, e);
                return LuaValue.FALSE;
            }
        }
    }


    private static class LogFunction extends TwoArgFunction {
        @Override
        public LuaValue call(LuaValue level, LuaValue message) {
            String levelStr = level.checkjstring().toLowerCase();
            String messageStr = message.checkjstring();

            switch (levelStr) {
                case "info":
                    LuaChatClient.LOGGER.info("[Lua] {}", messageStr);
                    break;
                case "warn":
                    LuaChatClient.LOGGER.warn("[Lua] {}", messageStr);
                    break;
                case "error":
                    LuaChatClient.LOGGER.error("[Lua] {}", messageStr);
                    break;
                default:
                    LuaChatClient.LOGGER.info("[Lua] {}", messageStr); // Default to info
                    break;
            }

            return LuaValue.NIL;
        }
    }

    private static class GetUsernameFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return LuaValue.valueOf(client.player.getName().getString());
            }
            return LuaValue.NIL;
        }
    }

    private static class GetServerNameFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.getCurrentServerEntry() != null) {
                return LuaValue.valueOf(client.getCurrentServerEntry().name);
            } else if (client.isIntegratedServerRunning()) {
                return LuaValue.valueOf("Local Server");
            }
            return LuaValue.valueOf("Not Connected");
        }
    }
    private static class GetServerFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.getCurrentServerEntry() != null) {
                return LuaValue.valueOf(client.getCurrentServerEntry().address);
            } else if (client.isIntegratedServerRunning()) {
                return LuaValue.valueOf("Local Server");
            }
            return LuaValue.valueOf("Not Connected");
        }
    }

    // --- Client Functions ---
    private static class GetPositionFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                Vec3d pos = client.player.getPos();
                LuaTable position = new LuaTable();
                position.set("x", LuaValue.valueOf(pos.x));
                position.set("y", LuaValue.valueOf(pos.y));
                position.set("z", LuaValue.valueOf(pos.z));
                return position;
            }
            return LuaValue.NIL;
        }
    }

    private static class GetHealthFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return LuaValue.valueOf(client.player.getHealth());
            }
            return LuaValue.NIL;
        }
    }

    private static class GetFoodLevelFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return LuaValue.valueOf(client.player.getHungerManager().getFoodLevel());
            }
            return LuaValue.NIL;
        }
    }

    private static class GetGameModeFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.interactionManager != null) {
                GameMode gameMode = client.interactionManager.getCurrentGameMode();
                return LuaValue.valueOf(gameMode.getName());
            }
            return LuaValue.NIL;
        }
    }

    private static class IsCreativeFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.interactionManager != null) {
                return LuaValue.valueOf(client.interactionManager.getCurrentGameMode() == GameMode.CREATIVE);
            }
            return LuaValue.FALSE;
        }
    }

    private static class IsSurvivalFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.interactionManager != null) {
                return LuaValue.valueOf(client.interactionManager.getCurrentGameMode() == GameMode.SURVIVAL);
            }
            return LuaValue.FALSE;
        }
    }

    private static class IsSpectatorFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.interactionManager != null) {
                return LuaValue.valueOf(client.interactionManager.getCurrentGameMode() == GameMode.SPECTATOR);
            }
            return LuaValue.FALSE;
        }
    }

    private static class IsAdventureFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.interactionManager != null) {
                return LuaValue.valueOf(client.interactionManager.getCurrentGameMode() == GameMode.ADVENTURE);
            }
            return LuaValue.FALSE;
        }
    }

    private static class IsRidingFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return LuaValue.valueOf(client.player.hasVehicle());
            }
            return LuaValue.FALSE;
        }
    }

    private static class GetExperienceLevelFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return LuaValue.valueOf(client.player.experienceLevel);
            }
            return LuaValue.NIL;
        }
    }

    private static class IsDeadFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return LuaValue.valueOf(client.player.isDead());
            }
            return LuaValue.FALSE;
        }
    }

    private static class GetFPSFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            return LuaValue.valueOf(MinecraftClient.getInstance().getCurrentFps());
        }
    }

    // --- World Functions ---
    private static class GetWorldTimeFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null) {
                return LuaValue.valueOf(client.world.getTimeOfDay());
            }
            return LuaValue.NIL;
        }
    }

    private static class IsRainingFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null) {
                return LuaValue.valueOf(client.world.isRaining());
            }
            return LuaValue.FALSE;
        }
    }

    private static class IsThunderingFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null) {
                return LuaValue.valueOf(client.world.isThundering());
            }
            return LuaValue.FALSE;
        }
    }

    private static class GetMoonPhaseFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null) {
                return LuaValue.valueOf(client.world.getMoonPhase());
            }
            return LuaValue.NIL;
        }
    }

    private static class GetDifficultyFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null) {
                return LuaValue.valueOf(client.world.getDifficulty().getName());
            }
            return LuaValue.NIL;
        }
    }

    private static class GetDimensionNameFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world != null) {
                String dimension = client.world.getRegistryKey().getValue().toString();
                return LuaValue.valueOf(dimension);
            }
            return LuaValue.NIL;
        }
    }

    // --- Inventory Functions ---
    private static class GetSelectedSlotFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return LuaValue.valueOf(client.player.getInventory().selectedSlot);
            }
            return LuaValue.NIL;
        }
    }

    // Helper to create item table
    private static LuaTable createItemTable(ItemStack itemStack) {
        if (itemStack == null || itemStack.isEmpty()) {
            return (LuaTable) LuaValue.NIL; // Return nil for empty slots/hands
        }
        String itemName = itemStack.getName().getString(); // Get translated name
        String itemId = net.minecraft.registry.Registries.ITEM.getId(itemStack.getItem()).toString(); // Get registry name (e.g., "minecraft:diamond_sword")
        int count = itemStack.getCount();
        // Convert components to string - might be verbose, consider alternatives if needed
        String components = itemStack.getComponents().toString();

        LuaTable item = new LuaTable();
        item.set("name", LuaValue.valueOf(itemName));
        item.set("id", LuaValue.valueOf(itemId));
        item.set("count", LuaValue.valueOf(count));
        item.set("components", LuaValue.valueOf(components)); // Note: This component string is complex

        return item;
    }

    private static class GetMainHandItemFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return createItemTable(client.player.getMainHandStack());
            }
            return LuaValue.NIL;
        }
    }

    private static class GetSlotItemFunction extends OneArgFunction {
        @Override
        public LuaValue call(LuaValue slotArg) {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                try {
                    int slotIndex = slotArg.checkint();
                    // Validate slot index (basic check, PlayerInventory has more complex ranges)
                    if (slotIndex >= 0 && slotIndex < client.player.getInventory().size()) {
                        return createItemTable(client.player.getInventory().getStack(slotIndex));
                    } else {
                        LuaChatClient.LOGGER.warn("[Lua] getSlotItem called with invalid slot index: {}", slotIndex);
                        return LuaValue.NIL; // Return nil for invalid slots
                    }
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("[Lua] Error getting slot item:", e);
                    return LuaValue.error("Invalid argument: " + e.getMessage());
                }
            }
            return LuaValue.NIL;
        }
    }


    private static class GetOffHandItemFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return createItemTable(client.player.getOffHandStack());
            }
            return LuaValue.NIL;
        }
    }


    private static class GetArmorValueFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player != null) {
                return LuaValue.valueOf(client.player.getArmor());
            }
            return LuaValue.NIL;
        }
    }

    // --- Settings Functions ---
    private static class GetRenderDistanceFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            return LuaValue.valueOf(client.options.getViewDistance().getValue());
        }
    }

    private static class GetFOVFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            return LuaValue.valueOf(client.options.getFov().getValue());
        }
    }

    private static class IsFullscreenFunction extends ZeroArgFunction {
        @Override
        public LuaValue call() {
            MinecraftClient client = MinecraftClient.getInstance();
            return LuaValue.valueOf(client.options.getFullscreen().getValue());
        }
    }
}