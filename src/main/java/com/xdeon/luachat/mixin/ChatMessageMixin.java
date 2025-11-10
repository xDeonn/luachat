package com.xdeon.luachat.mixin;

import com.xdeon.luachat.LuaChatClient;
import com.xdeon.luachat.message.ChatMessage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

@Mixin(ClientPlayNetworkHandler.class)
public class ChatMessageMixin {
    // Thread-local flag to prevent recursive processing
    private static final ThreadLocal<Boolean> PROCESSING_MESSAGE = ThreadLocal.withInitial(() -> false);

    // Counter to track recursion depth (for debugging)
    private static final ThreadLocal<AtomicInteger> RECURSION_COUNTER = ThreadLocal.withInitial(() -> new AtomicInteger(0));

    // Detect when player joins a game
    @Inject(method = "onGameJoin", at = @At("RETURN"))
    private void onGameJoinInject(GameJoinS2CPacket packet, CallbackInfo ci) {
        try {
            LuaChatClient.LOGGER.info("Player joined game, initializing Lua scripts");
            LuaChatClient.getScriptManager().onGameJoined();
        } catch (Exception e) {
            LuaChatClient.LOGGER.error("Error during game join handling", e);
        }
    }

    // Detect when player disconnects
    @Inject(method = "clearWorld", at = @At("HEAD"))
    private void onClearWorldInject(CallbackInfo ci) {
        try {
            LuaChatClient.LOGGER.info("Player left game, stopping Lua script execution");
            LuaChatClient.getScriptManager().onGameLeft();
        } catch (Exception e) {
            LuaChatClient.LOGGER.error("Error during game disconnect handling", e);
        }
    }

    // Intercept incoming chat messages
    @Inject(method = "onGameMessage", at = @At("HEAD"), cancellable = true)
    private void onGameMessageInject(GameMessageS2CPacket packet, CallbackInfo ci) {
        try {
            if (packet == null || packet.content() == null) return;

            Text message = packet.content();
            String textContent = message.getString();
            String literalContent = message.getLiteralString();

            // Create a ChatMessage object with all available data
            ChatMessage chatMessage = new ChatMessage.Builder()
                    .content(textContent)
                    .literal(literalContent)
                    .sender(getSenderFromMessage(message)) // Extract sender if possible
                    .timestamp(Instant.now())
                    .isSystem(!hasPlayerSender(message))
                    .rawText(message)
                    .build();

            // Process the message through Lua scripts
            ChatMessage processedMessage = LuaChatClient.getScriptManager().processIncomingMessage(chatMessage);

            // If the message is null or cancelled, cancel the packet
            if (processedMessage == null || processedMessage.isCancelled()) {
                LuaChatClient.LOGGER.debug("Cancelling incoming message: '{}'", textContent);
                ci.cancel();
                return;
            }

            if (processedMessage.isModified()) {
                Text newMessage = processedMessage.getRawText();
                if (newMessage != null) {
                    MinecraftClient client = MinecraftClient.getInstance();
                    client.inGameHud.getChatHud().addMessage(newMessage);
                    ci.cancel();
                    LuaChatClient.LOGGER.debug("Replaced incoming message with modified version");
                }
            }

        } catch (Exception e) {
            LuaChatClient.LOGGER.error("Error processing incoming message", e);
            // Consider whether to cancel on error or let the original message through
            // ci.cancel(); // Uncomment if you want to cancel messages that cause errors
        }
    }

    // FIXED: Corrected method signature to match expected parameters
    @Inject(method = "onChatMessage", at = @At("HEAD"), cancellable = true)
    private void onChatMessage(ChatMessageS2CPacket packet, CallbackInfo ci) {
        try {
            if (packet == null) return;

            // Get the message from the packet - adjust method name if needed based on your MC version
            Text message = packet.unsignedContent(); // or packet, depending on MC version
            if (message == null) return;

            String textContent = message.getString();
            String literalContent = message.toString();

            // Create a ChatMessage object with all available data
            ChatMessage chatMessage = new ChatMessage.Builder()
                    .content(textContent)
                    .literal(literalContent)
                    .sender(getSenderFromMessage(message))
                    .timestamp(Instant.now())
                    .isSystem(!hasPlayerSender(message))
                    .rawText(message)
                    .build();

            // Process the message through Lua scripts
            ChatMessage processedMessage = LuaChatClient.getScriptManager().processIncomingMessage(chatMessage);

            // If the message is null or cancelled, cancel the packet
            if (processedMessage == null || processedMessage.isCancelled()) {
                LuaChatClient.LOGGER.debug("Cancelling incoming chat message: '{}'", textContent);
                ci.cancel();
                return;
            }

            // If the message was modified, create a new message and handle it manually
            if (processedMessage.isModified()) {
                Text newMessage = processedMessage.getRawText();

                // Only process if we have a valid new message
                if (newMessage != null) {
                    // Access the client and message handler
                    MinecraftClient client = MinecraftClient.getInstance();
                    client.getMessageHandler().onGameMessage(newMessage, false);

                    // Cancel the original packet processing
                    ci.cancel();
                    LuaChatClient.LOGGER.debug("Replaced incoming chat message with modified version");
                }
            }
        } catch (Exception e) {
            LuaChatClient.LOGGER.error("Error processing incoming chat message", e);
            // Consider whether to cancel on error or let the original message through
            // ci.cancel(); // Uncomment if you want to cancel messages that cause errors
        }
    }

    // Hook for outgoing chat messages
    @Inject(method = "sendChatMessage", at = @At("HEAD"), cancellable = true)
    private void onSendChatMessage(String message, CallbackInfo ci) {
        try {
            // Get current recursion depth
            int depth = RECURSION_COUNTER.get().incrementAndGet();

            // Log the start of message processing with recursion depth
            LuaChatClient.LOGGER.debug("[DEBUG] Starting message processing - depth: {}, message: '{}'", depth, message);

            // Check if we're already processing a message to prevent recursion
            if (PROCESSING_MESSAGE.get()) {
                LuaChatClient.LOGGER.warn("[DEBUG] Recursion detected! Depth: {}, message: '{}'", depth, message);
                RECURSION_COUNTER.get().decrementAndGet();
                return; // Skip processing if already in progress
            }

            // Set the processing flag
            PROCESSING_MESSAGE.set(true);
            LuaChatClient.LOGGER.debug("[DEBUG] Set processing flag to TRUE");

            try {
                MinecraftClient client = MinecraftClient.getInstance();
                String playerName = client.getSession().getUsername();

                LuaChatClient.LOGGER.debug("[DEBUG] Creating chat message for player: {}", playerName);

                // Create a ChatMessage object for outgoing message
                ChatMessage chatMessage = new ChatMessage.Builder()
                        .content(message)
                        .sender(playerName)
                        .timestamp(Instant.now())
                        .isOutgoing(true)
                        .build();

                LuaChatClient.LOGGER.debug("[DEBUG] Processing outgoing message through Lua scripts");

                // Process the outgoing message through Lua scripts
                ChatMessage processedMessage = LuaChatClient.getScriptManager().processOutgoingMessage(chatMessage);

                // If the message is null or cancelled, cancel sending
                if (processedMessage == null) {
                    LuaChatClient.LOGGER.debug("[DEBUG] Message processing returned null, cancelling");
                    ci.cancel();
                }
                else if (processedMessage.isCancelled()) {
                    LuaChatClient.LOGGER.debug("[DEBUG] Message was cancelled by a Lua script");
                    ci.cancel();
                }
                // If the message was modified, we need to cancel this one and send the modified version
                else if (processedMessage.isModified()) {
                    LuaChatClient.LOGGER.debug("[DEBUG] Message was modified from '{}' to '{}'",
                            message, processedMessage.getContent());
                    ci.cancel();

                    // Log that we're about to send the modified message
                    LuaChatClient.LOGGER.debug("[DEBUG] Sending modified message: '{}'", processedMessage.getContent());

                    // Get the network handler and send the modified message
                    ((ClientPlayNetworkHandler)(Object)this).sendChatMessage(processedMessage.getContent());

                    LuaChatClient.LOGGER.debug("[DEBUG] Modified message sent successfully");
                }
                else {
                    LuaChatClient.LOGGER.debug("[DEBUG] Message processed without modifications");
                }
            } finally {
                // Always reset the processing flag
                PROCESSING_MESSAGE.set(false);
                LuaChatClient.LOGGER.debug("[DEBUG] Set processing flag to FALSE");
                RECURSION_COUNTER.get().decrementAndGet();
            }
        } catch (Exception e) {
            // Reset the flag in case of exceptions too
            PROCESSING_MESSAGE.set(false);
            LuaChatClient.LOGGER.error("[DEBUG] Error processing outgoing message", e);
            RECURSION_COUNTER.get().decrementAndGet();
        }
    }

    // Helper methods for extracting message metadata
    private String getSenderFromMessage(Text message) {
        // Implementation depends on how sender information is stored in Text objects
        // This is a placeholder - you'll need to implement based on Minecraft's message format
        // Look for patterns like "<PlayerName> message" or similar
        String fullText = message.getString();
        if (fullText.startsWith("<") && fullText.contains(">")) {
            return fullText.substring(1, fullText.indexOf(">"));
        }
        return null;
    }

    private boolean hasPlayerSender(Text message) {
        // Check if this is a player message or system message
        // Again, implementation depends on Minecraft's message format
        String fullText = message.getString();
        return fullText.startsWith("<") && fullText.contains(">");
    }
}