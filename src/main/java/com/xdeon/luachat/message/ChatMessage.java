package com.xdeon.luachat.message;

import net.minecraft.registry.RegistryWrapper;
import net.minecraft.text.Text;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.jse.CoerceJavaToLua;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import com.google.gson.JsonElement;

/**
 * Represents a chat message with rich metadata.
 */
public class ChatMessage {
    // Core content
    private String content;
    private String literal;
    private String sender;
    private Instant timestamp;

    // Flags
    private boolean isSystem;
    private boolean isOutgoing;
    private boolean isModified;
    private boolean isCancelled;

    // Styling and additional data
    private Text rawText;
    private Map<String, Object> metadata;

    private ChatMessage(Builder builder) {
        this.content = builder.content;
        this.literal = builder.literal;
        this.sender = builder.sender;
        this.timestamp = builder.timestamp;
        this.isSystem = builder.isSystem;
        this.isOutgoing = builder.isOutgoing;
        this.isModified = builder.isModified;
        this.isCancelled = builder.isCancelled;
        this.rawText = builder.rawText;
        this.metadata = builder.metadata;
    }

    /**
     * Convert to a Lua table representation for use in scripts
     */
    public LuaTable toLuaTable() {
        LuaTable table = new LuaTable();

        // Add basic properties
        table.set("content", content != null ? LuaValue.valueOf(content) : LuaValue.NIL);
        table.set("literal", literal != null ? LuaValue.valueOf(literal) : LuaValue.NIL);
        table.set("sender", sender != null ? LuaValue.valueOf(sender) : LuaValue.NIL);
        table.set("timestamp", timestamp != null ? LuaValue.valueOf(timestamp.toEpochMilli()) : LuaValue.NIL);

        // Add flags
        table.set("isSystem", LuaValue.valueOf(isSystem));
        table.set("isOutgoing", LuaValue.valueOf(isOutgoing));

        // Add raw text as JSON string if available
        if (rawText != null) {
            table.set("rawTextJson", LuaValue.valueOf(TextJsonHelper.toJsonString(rawText)));
        }

        // Add metadata as a nested table
        if (metadata != null && !metadata.isEmpty()) {
            LuaTable metaTable = new LuaTable();
            for (Map.Entry<String, Object> entry : metadata.entrySet()) {
                if (entry.getValue() != null) {
                    metaTable.set(entry.getKey(), CoerceJavaToLua.coerce(entry.getValue()));
                }
            }
            table.set("metadata", metaTable);
        }

        return table;
    }

    /**
     * Create a ChatMessage from a Lua table (for script modifications)
     */
    public static ChatMessage fromLuaTable(LuaTable table, ChatMessage original) {
        Builder builder = new Builder();

        // Start with original properties if provided
        if (original != null) {
            builder.content(original.getContent())
                    .literal(original.getLiteral())
                    .sender(original.getSender())
                    .timestamp(original.getTimestamp())
                    .isSystem(original.isSystem())
                    .isOutgoing(original.isOutgoing())
                    .rawText(original.getRawText());

            // Copy original metadata
            if (original.getMetadata() != null) {
                for (Map.Entry<String, Object> entry : original.getMetadata().entrySet()) {
                    builder.addMetadata(entry.getKey(), entry.getValue());
                }
            }
        }

        // Apply modifications from Lua table
        if (table.get("content").isstring()) {
            builder.content(table.get("content").tojstring()).isModified(true);
        }

        if (table.get("sender").isstring()) {
            builder.sender(table.get("sender").tojstring());
        }

        // Handle raw text from JSON if provided
        if (table.get("rawText").isstring()) {
            try {
                Text raw = TextJsonHelper.fromJson(table.get("rawText").tojstring());
                builder.rawText(raw);
            } catch (Exception e) {
                // Log error or handle gracefully
                System.err.println("Failed to parse raw text JSON: " + e.getMessage());
            }
        }

        // Handle any custom metadata from the Lua side
        if (table.get("metadata").istable()) {
            LuaTable metaTable = table.get("metadata").checktable();

            // Fix: Properly iterate through the Lua table
            LuaValue key = LuaValue.NIL;
            while (true) {
                // This returns Varargs, not directly a LuaValue
                org.luaj.vm2.Varargs n = metaTable.next(key);

                // First argument is the key
                key = n.arg1();

                // Break if we've reached the end
                if (key.isnil()) break;

                // Second argument is the value
                LuaValue value = n.arg(2);

                if (key.isstring()) {
                    String metaKey = key.tojstring();

                    if (value.isstring()) {
                        builder.addMetadata(metaKey, value.tojstring());
                    } else if (value.isnumber()) {
                        builder.addMetadata(metaKey, value.todouble());
                    } else if (value.isboolean()) {
                        builder.addMetadata(metaKey, value.toboolean());
                    }
                }
            }
        }

        // Check for cancellation flag
        if (table.get("cancel").isboolean() && table.get("cancel").toboolean()) {
            builder.isCancelled(true);
        }

        return builder.build();
    }

    /**
     * Sets raw text from a JSON string
     */
    public void setRawTextFromJson(String json) {
        try {
            this.rawText = TextJsonHelper.fromJson(json);
            this.isModified = true;
        } catch (Exception e) {
            // Handle parsing errors
            System.err.println("Failed to parse raw text JSON: " + e.getMessage());
        }
    }

    /**
     * Get the raw text as a JSON string
     */
    public String getRawTextAsJson() {
        if (rawText != null) {
            return TextJsonHelper.toJsonString(rawText);
        }
        return null;
    }

    /**
     * Get the raw text as a JSON element
     */

    // Getters
    public String getContent() { return content; }
    public String getLiteral() { return literal; }
    public String getSender() { return sender; }
    public Instant getTimestamp() { return timestamp; }
    public boolean isSystem() { return isSystem; }
    public boolean isOutgoing() { return isOutgoing; }
    public boolean isModified() { return isModified; }
    public boolean isCancelled() { return isCancelled; }
    public Text getRawText() { return rawText; }
    public Map<String, Object> getMetadata() { return metadata; }

    public void setCancelled(boolean b) {
        this.isCancelled = b;
    }

    public static class Builder {
        // Core content
        private String content;
        private String literal;
        private String sender;
        private Instant timestamp = Instant.now();

        // Flags
        private boolean isSystem = false;
        private boolean isOutgoing = false;
        private boolean isModified = false;
        private boolean isCancelled = false;

        // Styling and additional data
        private Text rawText;
        private Map<String, Object> metadata = new HashMap<>();

        public Builder content(String content) {
            this.content = content;
            return this;
        }

        public Builder literal(String literal) {
            this.literal = literal;
            return this;
        }

        public Builder sender(String sender) {
            this.sender = sender;
            return this;
        }

        public Builder timestamp(Instant timestamp) {
            this.timestamp = timestamp;
            return this;
        }

        public Builder isSystem(boolean isSystem) {
            this.isSystem = isSystem;
            return this;
        }

        public Builder isOutgoing(boolean isOutgoing) {
            this.isOutgoing = isOutgoing;
            return this;
        }

        public Builder isModified(boolean isModified) {
            this.isModified = isModified;
            return this;
        }

        public Builder isCancelled(boolean isCancelled) {
            this.isCancelled = isCancelled;
            return this;
        }

        public Builder rawText(Text rawText) {
            this.rawText = rawText;
            return this;
        }

        /**
         * Set raw text from a JSON string
         */
        public Builder rawTextFromJson(String json) {
            try {
                this.rawText = TextJsonHelper.fromJson(json);
                this.isModified = true;
            } catch (Exception e) {
                // Handle parsing errors
                System.err.println("Failed to parse raw text JSON: " + e.getMessage());
            }
            return this;
        }

        public Builder addMetadata(String key, Object value) {
            this.metadata.put(key, value);
            return this;
        }

        public ChatMessage build() {
            return new ChatMessage(this);
        }
    }
}