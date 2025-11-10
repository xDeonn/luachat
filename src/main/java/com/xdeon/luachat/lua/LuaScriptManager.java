package com.xdeon.luachat.lua;

import com.google.gson.*;
import com.xdeon.luachat.LuaChatClient;
import com.xdeon.luachat.MinecraftLuaAPI;
import com.xdeon.luachat.message.ChatMessage;
import net.minecraft.client.network.PlayerListEntry;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.*;
import org.luaj.vm2.lib.jse.JsePlatform;

import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.FileReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Stream;
import java.util.ArrayList;  // Add this import
import java.util.List;       // Also add this for List interface

public class LuaScriptManager {
    private final Path scriptsDirectory;
    private final Map<String, LuaScript> loadedScripts;
    private final Globals globals;
    private boolean gameJoined = false;
    private final Map<String, LuaWebSocketWrapper> activeWebSockets = new HashMap<>();
    private static class LuaWebSocketWrapper {
        private final WebSocket webSocket;
        private LuaValue onConnectCallback = LuaValue.NIL;
        private LuaValue onMessageCallback = LuaValue.NIL;
        private LuaValue onCloseCallback = LuaValue.NIL;
        private LuaValue onErrorCallback = LuaValue.NIL;

        public LuaWebSocketWrapper(WebSocket webSocket) {
            this.webSocket = webSocket;
        }

        public WebSocket getWebSocket() {
            return webSocket;
        }

        public void setOnConnectCallback(LuaValue callback) {
            this.onConnectCallback = callback;
        }

        public void setOnMessageCallback(LuaValue callback) {
            this.onMessageCallback = callback;
        }

        public void setOnCloseCallback(LuaValue callback) {
            this.onCloseCallback = callback;
        }

        public void setOnErrorCallback(LuaValue callback) {
            this.onErrorCallback = callback;
        }

        public void fireOnConnect() {
            if (onConnectCallback.isfunction()) {
                try {
                    onConnectCallback.call();
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error in onConnect callback: {}", e.getMessage());
                }
            }
        }

        public void fireOnMessage(String message) {
            if (onMessageCallback.isfunction()) {
                try {
                    onMessageCallback.call(LuaValue.valueOf(message));
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error in onMessage callback: {}", e.getMessage());
                }
            }
        }

        public void fireOnClose(int statusCode, String reason) {
            if (onCloseCallback.isfunction()) {
                try {
                    onCloseCallback.call(LuaValue.valueOf(statusCode), LuaValue.valueOf(reason));
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error in onClose callback: {}", e.getMessage());
                }
            }
        }

        public void fireOnError(String error) {
            if (onErrorCallback.isfunction()) {
                try {
                    onErrorCallback.call(LuaValue.valueOf(error));
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error in onError callback: {}", e.getMessage());
                }
            }
        }
    }


    // In LuaScriptManager constructor
    public LuaScriptManager(Path scriptsDirectory) {
        this.scriptsDirectory = scriptsDirectory;
        this.loadedScripts = new HashMap<>();

        // Initialize Lua globals
        this.globals = JsePlatform.standardGlobals();

        // Add string.split function
        setupStringSplitFunction();

        // Setup wait function first
        setupWaitFunction();

        // Add clipboard functions
        setupClipboardFunctions();

        // Add Base64 encoding/decoding functions
        setupBase64Functions();

        // Add WebSocket support with the new subtable structure
        setupWebSocketTable();

        // Add HTTP request functions
        setupHttpFunctions();

        setupPrintFunction();

        // Add file I/O functions
        setupFileIOFunctions();

        // Add JSON functions
        LuaJSONUtils.registerGlobals(globals);

        // Add Minecraft API to Lua environment
        MinecraftLuaAPI.setupAPI(globals);

        // Load scripts but don't execute them yet
        loadScripts();

        setupTimeFunction();
    }

    private void setupTimeFunction() {
        // Add Unix timestamp function
        globals.set("getTimestamp", new ZeroArgFunction() {
            @Override
            public LuaValue call() {
                double timestamp = System.currentTimeMillis() / 1000.0;
                return LuaValue.valueOf(timestamp);
            }
        });
    }

    // Methods to call the Lua functions when players join/leave
    public void onPlayerJoin(String playerName, String uuid) {
        if (!gameJoined) {
            return;
        }

        for (LuaScript script : loadedScripts.values()) {
            if (script.hasFunction("onPlayerJoin")) {
                // Create player info table
                LuaTable playerInfo = new LuaTable();
                playerInfo.set("name", LuaValue.valueOf(playerName));
                playerInfo.set("uuid", LuaValue.valueOf(uuid));

                // Call the Lua function
                script.callFunction("onPlayerJoin", playerInfo);
            }
        }
    }

    public void onPlayerLeave(String playerName, String uuid) {
        if (!gameJoined) {
            return;
        }

        for (LuaScript script : loadedScripts.values()) {
            if (script.hasFunction("onPlayerLeave")) {
                // Create player info table
                LuaTable playerInfo = new LuaTable();
                playerInfo.set("name", LuaValue.valueOf(playerName));
                playerInfo.set("uuid", LuaValue.valueOf(uuid));

                // Call the Lua function
                script.callFunction("onPlayerLeave", playerInfo);
            }
        }
    }

    private void setupStringSplitFunction() {
        LuaValue stringLib = globals.get("string");
        if (stringLib.istable()) {
            LuaTable stringTable = stringLib.checktable();
            stringTable.set("split", new ThreeArgFunction() {
                @Override
                public LuaValue call(LuaValue str, LuaValue sep, LuaValue limit) {
                    String javaStr = str.checkjstring();
                    String javaSep = sep.isnil() ? "\\s+" : sep.checkjstring();

                    // Optional limit parameter
                    int javaLimit = limit.isnil() ? 0 : limit.checkint();

                    String[] parts;
                    if (javaLimit > 0) {
                        parts = javaStr.split(javaSep, javaLimit);
                    } else {
                        parts = javaStr.split(javaSep);
                    }

                    // Convert to Lua table
                    LuaTable result = new LuaTable();
                    for (int i = 0; i < parts.length; i++) {
                        result.set(i+1, LuaValue.valueOf(parts[i]));
                    }
                    return result;
                }
            });
        }
    }

    private void setupClipboardFunctions() {
        // Set clipboard function
        globals.set("setclipboard", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue text) {
                try {
                    String content = text.checkjstring();
                    Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
                    StringSelection selection = new StringSelection(content);
                    clipboard.setContents(selection, null);
                    return LuaValue.TRUE;
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error setting clipboard: {}", e.getMessage());
                    return LuaValue.FALSE;
                }
            }
        });

        // Get clipboard function
        globals.set("getclipboard", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue arg) {
                try {
                    Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
                    if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                        String content = (String) clipboard.getData(DataFlavor.stringFlavor);
                        return LuaValue.valueOf(content);
                    }
                    return LuaValue.NIL;
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error getting clipboard: {}", e.getMessage());
                    return LuaValue.NIL;
                }
            }
        });
    }

    private void setupBase64Functions() {
        // Base64 encode function
        globals.set("base64_encode", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue text) {
                try {
                    String input = text.checkjstring();
                    String encoded = Base64.getEncoder().encodeToString(input.getBytes());
                    return LuaValue.valueOf(encoded);
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error encoding to Base64: {}", e.getMessage());
                    return LuaValue.NIL;
                }
            }
        });

        // Base64 decode function
        globals.set("base64_decode", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue text) {
                try {
                    String input = text.checkjstring();
                    byte[] decoded = Base64.getDecoder().decode(input);
                    return LuaValue.valueOf(new String(decoded));
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error decoding from Base64: {}", e.getMessage());
                    return LuaValue.NIL;
                }
            }
        });
    }

    private void setupWebSocketTable() {
        // Create WebSocket table
        LuaTable webSocketTable = new LuaTable();

        // Add connect function to the table
        webSocketTable.set("connect", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue url) {
                try {
                    String wsUrl = url.checkjstring();

                    // Generate a unique ID for this connection
                    final String connectionId = "ws_" + System.currentTimeMillis();

                    // Create a Lua table that will represent the websocket instance
                    final LuaTable websocketInstance = new LuaTable();

                    // Set default callback placeholders
                    websocketInstance.set("onConnect", LuaValue.NIL);
                    websocketInstance.set("onMessage", LuaValue.NIL);
                    websocketInstance.set("onClose", LuaValue.NIL);
                    websocketInstance.set("onError", LuaValue.NIL);

                    // Set up the send method
                    websocketInstance.set("send", new OneArgFunction() {
                        @Override
                        public LuaValue call(LuaValue message) {
                            try {
                                String msg = message.checkjstring();
                                LuaWebSocketWrapper wrapper = activeWebSockets.get(connectionId);
                                if (wrapper != null) {
                                    wrapper.getWebSocket().sendText(msg, true);
                                    return LuaValue.TRUE;
                                }
                                return LuaValue.FALSE;
                            } catch (Exception e) {
                                LuaChatClient.LOGGER.error("Error sending WebSocket message: {}", e.getMessage());
                                return LuaValue.FALSE;
                            }
                        }
                    });

                    // Set up the disconnect method
                    websocketInstance.set("disconnect", new ZeroArgFunction() {
                        @Override
                        public LuaValue call() {
                            try {
                                LuaWebSocketWrapper wrapper = activeWebSockets.get(connectionId);
                                if (wrapper != null) {
                                    wrapper.getWebSocket().sendClose(WebSocket.NORMAL_CLOSURE, "Closed by script");
                                    activeWebSockets.remove(connectionId);
                                    return LuaValue.TRUE;
                                }
                                return LuaValue.FALSE;
                            } catch (Exception e) {
                                LuaChatClient.LOGGER.error("Error closing WebSocket: {}", e.getMessage());
                                return LuaValue.FALSE;
                            }
                        }
                    });

                    // Create WebSocket listener
                    WebSocket.Listener listener = new WebSocket.Listener() {
                        StringBuilder messageBuilder = new StringBuilder();

                        @Override
                        public void onOpen(WebSocket webSocket) {
                            webSocket.request(1);
                            LuaWebSocketWrapper wrapper = activeWebSockets.get(connectionId);
                            if (wrapper != null) {
                                // Update the callback references
                                wrapper.setOnConnectCallback(websocketInstance.get("onConnect"));
                                wrapper.setOnMessageCallback(websocketInstance.get("onMessage"));
                                wrapper.setOnCloseCallback(websocketInstance.get("onClose"));
                                wrapper.setOnErrorCallback(websocketInstance.get("onError"));

                                // Fire the onConnect event
                                wrapper.fireOnConnect();
                            }
                        }

                        @Override
                        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                            messageBuilder.append(data);
                            if (last) {
                                String completeMessage = messageBuilder.toString();
                                messageBuilder = new StringBuilder();

                                LuaWebSocketWrapper wrapper = activeWebSockets.get(connectionId);
                                if (wrapper != null) {
                                    // Update the callback reference (in case it changed)
                                    wrapper.setOnMessageCallback(websocketInstance.get("onMessage"));

                                    // Fire the onMessage event
                                    wrapper.fireOnMessage(completeMessage);
                                }
                            }
                            webSocket.request(1);
                            return CompletableFuture.completedFuture(null);
                        }

                        @Override
                        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                            LuaWebSocketWrapper wrapper = activeWebSockets.remove(connectionId);
                            if (wrapper != null) {
                                // Update the callback reference (in case it changed)
                                wrapper.setOnCloseCallback(websocketInstance.get("onClose"));

                                // Fire the onClose event
                                wrapper.fireOnClose(statusCode, reason);
                            }
                            return CompletableFuture.completedFuture(null);
                        }

                        @Override
                        public void onError(WebSocket webSocket, Throwable error) {
                            LuaWebSocketWrapper wrapper = activeWebSockets.get(connectionId);
                            if (wrapper != null) {
                                // Update the callback reference (in case it changed)
                                wrapper.setOnErrorCallback(websocketInstance.get("onError"));

                                // Fire the onError event
                                wrapper.fireOnError(error.getMessage());
                            }
                        }
                    };

                    // Build and connect the WebSocket
                    HttpClient client = HttpClient.newHttpClient();
                    CompletableFuture<WebSocket> webSocketFuture = client.newWebSocketBuilder()
                            .buildAsync(URI.create(wsUrl), listener);

                    WebSocket webSocket = webSocketFuture.join();

                    // Create wrapper and store it
                    LuaWebSocketWrapper wrapper = new LuaWebSocketWrapper(webSocket);
                    activeWebSockets.put(connectionId, wrapper);

                    // Return the websocket instance to the Lua script
                    return websocketInstance;
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error creating WebSocket: {}", e.getMessage());
                    return LuaValue.NIL;
                }
            }
        });

        // Add the WebSocket table to globals
        globals.set("WebSocket", webSocketTable);
    }

    private void setupHttpFunctions() {
        // HTTP GET function
        globals.set("http_get", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue url) {
                try {
                    String urlStr = url.checkjstring();
                    HttpClient client = HttpClient.newHttpClient();
                    java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                            .uri(URI.create(urlStr))
                            .GET()
                            .build();

                    java.net.http.HttpResponse<String> response = client.send(
                            request, java.net.http.HttpResponse.BodyHandlers.ofString());

                    LuaTable result = new LuaTable();
                    result.set("body", LuaValue.valueOf(response.body()));
                    result.set("status", LuaValue.valueOf(response.statusCode()));

                    return result;
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error in HTTP GET: {}", e.getMessage());
                    return LuaValue.NIL;
                }
            }
        });

        // HTTP POST function
        globals.set("http_post", new TwoArgFunction() {
            @Override
            public LuaValue call(LuaValue url, LuaValue data) {
                try {
                    String urlStr = url.checkjstring();
                    String bodyData = data.checkjstring();

                    HttpClient client = HttpClient.newHttpClient();
                    java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                            .uri(URI.create(urlStr))
                            .header("Content-Type", "application/json")
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(bodyData))
                            .build();

                    java.net.http.HttpResponse<String> response = client.send(
                            request, java.net.http.HttpResponse.BodyHandlers.ofString());

                    LuaTable result = new LuaTable();
                    result.set("body", LuaValue.valueOf(response.body()));
                    result.set("status", LuaValue.valueOf(response.statusCode()));

                    return result;
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error in HTTP POST: {}", e.getMessage());
                    return LuaValue.NIL;
                }
            }
        });
    }

    private void setupPrintFunction() {
        // Override the default Lua print function
        globals.set("print", new VarArgFunction() {
            @Override
            public Varargs invoke(Varargs args) {
                StringBuilder sb = new StringBuilder();

                // Concatenate all arguments with spaces between them
                for (int i = 1; i <= args.narg(); i++) {
                    if (i > 1) sb.append(" ");
                    sb.append(args.arg(i).tojstring());
                }

                String message = sb.toString();

                // Log to console
                LuaChatClient.LOGGER.info("[Lua] {}", message);


                return LuaValue.NIL;
            }
        });
    }

    private void setupFileIOFunctions() {
        // Read file function
        globals.set("readfile", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue filename) {
                try {
                    String fname = filename.checkjstring();
                    Path filePath = scriptsDirectory.resolve(fname);
                    String content = Files.readString(filePath);
                    return LuaValue.valueOf(content);
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error reading file: {}", e.getMessage());
                    return LuaValue.NIL;
                }
            }
        });

        // Write file function
        globals.set("writefile", new TwoArgFunction() {
            @Override
            public LuaValue call(LuaValue filename, LuaValue content) {
                try {
                    String fname = filename.checkjstring();
                    String data = content.checkjstring();
                    Path filePath = scriptsDirectory.resolve(fname);
                    Files.writeString(filePath, data);
                    return LuaValue.TRUE;
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error writing file: {}", e.getMessage());
                    return LuaValue.FALSE;
                }
            }
        });

        // Append to file function
        globals.set("appendfile", new TwoArgFunction() {
            @Override
            public LuaValue call(LuaValue filename, LuaValue content) {
                try {
                    String fname = filename.checkjstring();
                    String data = content.checkjstring();
                    Path filePath = scriptsDirectory.resolve(fname);
                    Files.writeString(filePath, data,
                            java.nio.file.StandardOpenOption.CREATE,
                            java.nio.file.StandardOpenOption.APPEND);
                    return LuaValue.TRUE;
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error appending to file: {}", e.getMessage());
                    return LuaValue.FALSE;
                }
            }
        });

        // List files function
        globals.set("listfiles", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue arg) {
                try {
                    LuaTable result = new LuaTable();
                    try (Stream<Path> paths = Files.list(scriptsDirectory)) {
                        int index = 1;
                        for (Path path : paths.toList()) {
                            result.set(index++, LuaValue.valueOf(path.getFileName().toString()));
                        }
                    }
                    return result;
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error listing files: {}", e.getMessage());
                    return LuaValue.NIL;
                }
            }
        });
    }

    public class LuaJSONUtils { // Made public for clarity, adjust if needed
        private static final Gson GSON = new Gson();

        public static void registerGlobals(Globals globals) {
            globals.set("JSONEncode", new JSONEncodeFunction());
            globals.set("JSONDecode", new JSONDecodeFunction());
        }

        static class JSONEncodeFunction extends OneArgFunction {
            @Override
            public LuaValue call(LuaValue table) {
                try {
                    if (!table.istable()) {
                        // Maybe return error string instead? Or empty object/array?
                        LuaChatClient.LOGGER.warn("JSONEncode expects a table, got {}", table.typename());
                        return LuaValue.NIL;
                    }
                    // TODO: Enhance luaTableToMap/luaValueToJava to handle arrays correctly for encoding too
                    String json = GSON.toJson(luaTableToValue(table.checktable()));
                    return LuaValue.valueOf(json);
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error encoding JSON: {}", e.getMessage(), e); // Log stack trace
                    return LuaValue.NIL;
                }
            }
        }

        static class JSONDecodeFunction extends OneArgFunction {
            @Override
            public LuaValue call(LuaValue jsonStr) {
                try {
                    if (!jsonStr.isstring()) {
                        LuaChatClient.LOGGER.warn("JSONDecode expects a string, got {}", jsonStr.typename());
                        return LuaValue.NIL;
                    }
                    String jsonJavaString = jsonStr.checkjstring();
                    if (jsonJavaString.trim().isEmpty()) {
                        LuaChatClient.LOGGER.warn("JSONDecode received an empty string.");
                        return LuaValue.NIL; // Or return an empty table? LuaValue.tableOf();
                    }
                    JsonElement jsonElement = JsonParser.parseString(jsonJavaString);
                    return jsonToLuaValue(jsonElement);
                } catch (JsonSyntaxException e) {
                    LuaChatClient.LOGGER.error("Error parsing JSON string: {} - Input: '{}'", e.getMessage(), jsonStr.tojstring());
                    return LuaValue.NIL; // Specific error for bad JSON
                }
                catch (Exception e) {
                    // Catch other potential errors during conversion
                    LuaChatClient.LOGGER.error("Error decoding JSON: {}", e.getMessage(), e); // Log stack trace
                    return LuaValue.NIL;
                }
            }
        }

        // --- Conversion from Lua to Java (for JSONEncode) ---
        // Needs enhancement to properly detect and handle Lua arrays vs objects

        private static Object luaTableToValue(LuaTable table) {
            // Basic check: if keys are sequential integers 1..n, treat as list
            if (isLuaArray(table)) {
                List<Object> list = new ArrayList<>();
                for (int i = 1; i <= table.length(); i++) {
                    list.add(luaValueToJava(table.get(i)));
                }
                return list;
            } else {
                // Treat as map (object)
                Map<String, Object> map = new HashMap<>();
                LuaValue key = LuaValue.NIL;
                while (true) {
                    org.luaj.vm2.Varargs next = table.next(key); // Use Varargs from LuaJ
                    key = next.arg1();
                    if (key.isnil()) break;
                    LuaValue value = next.arg(2);
                    // Ensure key is string for JSON object keys
                    map.put(key.tojstring(), luaValueToJava(value));
                }
                return map;
            }
        }

        private static boolean isLuaArray(LuaTable table) {
            int maxIntKey = 0;
            int numIntKeys = 0;
            LuaValue key = LuaValue.NIL;
            while (true) {
                org.luaj.vm2.Varargs next = table.next(key);
                key = next.arg1();
                if (key.isnil()) break;
                if (key.isinttype()) {
                    int ik = key.toint();
                    if (ik > 0) { // Lua arrays are 1-based
                        numIntKeys++;
                        if (ik > maxIntKey) {
                            maxIntKey = ik;
                        }
                    } else {
                        return false; // 0 or negative int key -> not a simple array
                    }
                } else {
                    // Allow mixed tables? For strict array check, return false here
                    // For now, let's assume if it has non-int keys it's an object
                    return false;
                }
            }
            // Check if the integer keys are sequential from 1 to length
            return numIntKeys > 0 && maxIntKey == numIntKeys && numIntKeys == table.length();
        }


        private static Object luaValueToJava(LuaValue value) {
            switch (value.type()) {
                case LuaValue.TSTRING:
                    return value.tojstring();
                case LuaValue.TNUMBER:
                    // Distinguish between int and double if necessary for Gson
                    if (value.isinttype()) return value.toint();
                    return value.todouble();
                case LuaValue.TBOOLEAN:
                    return value.toboolean();
                case LuaValue.TTABLE:
                    // Recursive call using the enhanced table converter
                    return luaTableToValue(value.checktable());
                case LuaValue.TNIL:
                default:
                    return null; // Represent nil and other types as Java null in JSON
            }
        }

        // --- Conversion from JSON (Gson) to Lua (LuaJ) ---

        private static LuaValue jsonToLuaValue(JsonElement element) {
            if (element == null || element.isJsonNull()) {
                return LuaValue.NIL;
            } else if (element.isJsonPrimitive()) {
                JsonPrimitive primitive = element.getAsJsonPrimitive();
                if (primitive.isString()) return LuaValue.valueOf(primitive.getAsString());
                if (primitive.isNumber()) {
                    // Try to preserve integer types if possible
                    try {
                        long l = primitive.getAsLong();
                        // Check if it fits in Lua's default number representation without loss
                        if (l == primitive.getAsDouble()) {
                            return LuaValue.valueOf(l);
                        }
                    } catch (NumberFormatException nfe) {
                        // Fallback to double if not representable as long
                    }
                    return LuaValue.valueOf(primitive.getAsDouble());

                }
                if (primitive.isBoolean()) return LuaValue.valueOf(primitive.getAsBoolean());
                // Should not happen with standard JSON, but handle just in case
                return LuaValue.NIL;
            } else if (element.isJsonObject()) {
                return jsonObjectToLuaTable(element.getAsJsonObject());
            } else if (element.isJsonArray()) { // <-- ***** ADD THIS CASE *****
                return jsonArrayToLuaTable(element.getAsJsonArray());
            }
            // Should not be reached if element is valid JSON
            LuaChatClient.LOGGER.warn("Unhandled JsonElement type: {}", element.getClass().getName());
            return LuaValue.NIL;
        }

        private static LuaTable jsonObjectToLuaTable(JsonObject jsonObject) {
            LuaTable table = LuaValue.tableOf(); // Use factory method
            for (Map.Entry<String, JsonElement> entry : jsonObject.entrySet()) {
                String key = entry.getKey();
                JsonElement valueElement = entry.getValue();
                table.set(LuaValue.valueOf(key), jsonToLuaValue(valueElement)); // Use LuaValue key
            }
            return table;
        }

        // ***** ADD THIS FUNCTION *****
        private static LuaTable jsonArrayToLuaTable(JsonArray jsonArray) {
            LuaTable table = LuaValue.tableOf(); // Use factory method, pre-size if possible?
            int index = 1; // Lua arrays are 1-based
            for (JsonElement element : jsonArray) {
                table.set(index++, jsonToLuaValue(element));
            }
            return table;
        }
    }


    public void loadScripts() {
        loadedScripts.clear();
        try {
            if (!Files.exists(scriptsDirectory)) {
                Files.createDirectories(scriptsDirectory);
                // Create example script
                Path examplePath = scriptsDirectory.resolve("chat_example.lua");
                if (!Files.exists(examplePath)) {
                    Files.writeString(examplePath,
                            "-- Example Lua script for Minecraft Chat\n" +
                                    "function init()\n" +
                                    "    print(\"Chat script initialized!\")\n" +
                                    "end\n\n" +
                                    "function tick()\n" +
                                    "    -- This runs every client tick\n" +
                                    "end\n\n" +
                                    "-- This processes incoming chat messages\n" +
                                    "function processMessage(message)\n" +
                                    "    -- message is a table with fields:\n" +
                                    "    -- message.content - The message text\n" +
                                    "    -- message.literal - Raw text without formatting\n" +
                                    "    -- message.sender - The player who sent it (if available)\n" +
                                    "    -- message.timestamp - Time in milliseconds when received\n" +
                                    "    -- message.isSystem - True for system messages\n" +
                                    "    -- message.metadata - Any custom metadata\n" +
                                    "\n" +
                                    "    -- Example: prepend all player messages with sender's name in brackets\n" +
                                    "    if message.sender and not message.isSystem then\n" +
                                    "        message.content = \"[\" .. message.sender .. \"] \" .. message.content\n" +
                                    "    end\n" +
                                    "    \n" +
                                    "    -- You can add custom metadata\n" +
                                    "    if not message.metadata then message.metadata = {} end\n" +
                                    "    message.metadata.processedBy = \"example_script\"\n" +
                                    "    \n" +
                                    "    return message\n" +
                                    "end\n\n" +
                                    "-- This processes outgoing chat messages\n" +
                                    "function processOutgoingMessage(message)\n" +
                                    "    -- Example: Don't allow sending messages with bad words\n" +
                                    "    if message.content:find(\"badword\") then\n" +
                                    "        minecraft.displayClientMessage(\"That message contains inappropriate content\")\n" +
                                    "        message.cancel = true -- Set to cancel the message\n" +
                                    "        return message\n" +
                                    "    end\n" +
                                    "    \n" +
                                    "    -- Example: Add a prefix to messages starting with !\n" +
                                    "    if message.content:sub(1, 1) == \"!\" then\n" +
                                    "        message.content = \"[CMD] \" .. message.content:sub(2)\n" +
                                    "    end\n" +
                                    "    \n" +
                                    "    return message\n" +
                                    "end\n"
                    );
                }
            }

            try (Stream<Path> paths = Files.walk(scriptsDirectory)) {
                paths.filter(path -> path.toString().endsWith(".lua"))
                        .forEach(this::loadScript);
            }

            LuaChatClient.LOGGER.info("Loaded {} Lua scripts", loadedScripts.size());
        } catch (Exception e) {
            LuaChatClient.LOGGER.error("Error loading Lua scripts", e);
        }
    }

    private void loadScript(Path path) {
        String scriptName = path.getFileName().toString();
        try {
            File scriptFile = path.toFile();
            LuaValue chunk = globals.load(new FileReader(scriptFile), scriptName);

            LuaScript script = new LuaScript(scriptName, chunk, globals);

            // Execute the script right away to define functions, but don't call init yet
            script.execute();

            loadedScripts.put(scriptName, script);
            LuaChatClient.LOGGER.info("Loaded script: {}", scriptName);
        } catch (Exception e) {
            LuaChatClient.LOGGER.error("Failed to load script: {}", scriptName, e);
        }
    }

    // Call this method when the player joins a game
    public void onGameJoined() {
        gameJoined = true;
        LuaChatClient.LOGGER.info("Game joined, initializing all Lua scripts");

        // Now initialize all scripts
        for (LuaScript script : loadedScripts.values()) {
            if (script.hasFunction("init")) {
                script.callFunction("init");
                LuaChatClient.LOGGER.info("Initialized script: {}", script.getName());
            }
        }
    }

    // Call this method when the player leaves a game
    public void onGameLeft() {
        gameJoined = false;
        LuaChatClient.LOGGER.info("Game left, disabling Lua script execution");
    }

    public void reloadScripts() {
        LuaChatClient.LOGGER.info("Reloading all Lua scripts");
        boolean wasJoined = gameJoined;
        gameJoined = false; // Temporarily disable execution
        loadScripts();

        if (wasJoined) {
            onGameJoined(); // Re-initialize if we were in a game
        }
    }

    private final Map<Integer, DelayedTask> delayedTasks = new HashMap<>();
    private int nextTaskId = 1;

    private static class DelayedTask {
        private final long executionTime;
        private final LuaValue callback;

        public DelayedTask(long executionTime, LuaValue callback) {
            this.executionTime = executionTime;
            this.callback = callback;
        }

        public boolean isReady() {
            return System.currentTimeMillis() >= executionTime;
        }

        public void execute() {
            if (callback != null && callback.isfunction()) {
                try {
                    callback.call();
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error executing delayed task: {}", e.getMessage());
                }
            }
        }
    }

    private void setupWaitFunction() {
        // Add setTimeout function (similar to JavaScript's setTimeout)
        globals.set("setTimeout", new TwoArgFunction() {
            @Override
            public LuaValue call(LuaValue callback, LuaValue delay) {
                if (!callback.isfunction()) {
                    return LuaValue.valueOf(-1);
                }

                try {
                    long delayMs = delay.checklong();
                    if (delayMs < 0) delayMs = 0;

                    int taskId = nextTaskId++;
                    long executionTime = System.currentTimeMillis() + delayMs;

                    delayedTasks.put(taskId, new DelayedTask(executionTime, callback));

                    return LuaValue.valueOf(taskId);
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error scheduling delayed task: {}", e.getMessage());
                    return LuaValue.valueOf(-1);
                }
            }
        });

        // Add clearTimeout function
        globals.set("clearTimeout", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue taskId) {
                try {
                    int id = taskId.checkint();
                    boolean removed = delayedTasks.remove(id) != null;
                    return LuaValue.valueOf(removed);
                } catch (Exception e) {
                    LuaChatClient.LOGGER.error("Error clearing timeout: {}", e.getMessage());
                    return LuaValue.FALSE;
                }
            }
        });


    }

    public void tickScripts() {
        // Only tick scripts if the player is in a game
        if (!gameJoined) {
            return;
        }

        // Process any delayed tasks that are ready
        List<Integer> completedTasks = new ArrayList<>();

        for (Map.Entry<Integer, DelayedTask> entry : delayedTasks.entrySet()) {
            if (entry.getValue().isReady()) {
                entry.getValue().execute();
                completedTasks.add(entry.getKey());
            }
        }

        // Remove completed tasks
        for (Integer taskId : completedTasks) {
            delayedTasks.remove(taskId);
        }

        // Call tick function in scripts
        for (LuaScript script : loadedScripts.values()) {
            if (script.hasFunction("tick")) {
                script.callFunction("tick");
            }
        }
    }



    public ChatMessage processIncomingMessage(ChatMessage message) {
        // Only process messages if the player is in a game
        if (!gameJoined) {
            return message;
        }

        ChatMessage processedMessage = message;

        for (LuaScript script : loadedScripts.values()) {
            if (script.hasFunction("processMessage")) {
                // Convert message to Lua table
                LuaTable messageTable = processedMessage.toLuaTable();

                // Call the Lua function
                LuaValue result = script.callFunction("processMessage", messageTable);
                // If result is nil, cancel the message
                if (result.isnil()) {
                    processedMessage.setCancelled(true);
                    return processedMessage;
                }

                // If we got a valid table result, convert it back to a ChatMessage
                if (result.istable()) {
                    processedMessage = ChatMessage.fromLuaTable(result.checktable(), processedMessage);

                    // If the script requested to cancel the message
                    if (processedMessage.isCancelled()) {
                        return processedMessage;
                    }
                }
            }
        }

        return processedMessage;
    }

    public ChatMessage processOutgoingMessage(ChatMessage message) {
        // Only process outgoing messages if the player is in a game
        if (!gameJoined) {
            return message;
        }

        ChatMessage processedMessage = message;

        for (LuaScript script : loadedScripts.values()) {
            if (script.hasFunction("processOutgoingMessage")) {
                // Convert message to Lua table
                LuaTable messageTable = processedMessage.toLuaTable();

                // Call the Lua function
                LuaValue result = script.callFunction("processOutgoingMessage", messageTable);

                // If we got a valid result, convert it back to a ChatMessage
                if (!result.isnil() && result.istable()) {
                    processedMessage = ChatMessage.fromLuaTable(result.checktable(), processedMessage);

                    // If the script requested to cancel the message
                    if (processedMessage.isCancelled()) {
                        return processedMessage; // Return the cancelled message
                    }
                }
            }
        }

        return processedMessage;
    }

    public Map<String, LuaScript> getLoadedScripts() {
        return loadedScripts;
    }

    public void runLuaString(String luaCode) {
        // Only run Lua code if the player is in a game
        if (!gameJoined) {
            LuaChatClient.LOGGER.warn("Cannot run Lua code because player is not in a game");
            return;
        }

        try {
            globals.load(luaCode).call();
        } catch (Exception e) {
            LuaChatClient.LOGGER.error("Error executing Lua code: {}", e.getMessage());
        }
    }
    /**
     * Executes a Lua script by name.
     *
     * @param scriptName The name of the script to execute (with or without .lua extension)
     * @return true if the script was found and executed, false otherwise
     */
    public boolean executeScript(String scriptName) {
        // Only execute if the player is in a game
        if (!gameJoined) {
            LuaChatClient.LOGGER.warn("Cannot execute script {} because player is not in a game", scriptName);
            return false;
        }

        // First try with the name as provided
        LuaScript script = loadedScripts.get(scriptName);

        // If not found and doesn't end with .lua, try adding the extension
        if (script == null && !scriptName.endsWith(".lua")) {
            script = loadedScripts.get(scriptName + ".lua");
        }

        // If not found and ends with .lua, try removing the extension
        if (script == null && scriptName.endsWith(".lua")) {
            String nameWithoutExtension = scriptName.substring(0, scriptName.length() - 4);
            script = loadedScripts.get(nameWithoutExtension);
        }

        if (script != null) {
            try {
                script.execute();
                LuaChatClient.LOGGER.info("Successfully executed script: {}", script.getName());
                return true;
            } catch (Exception e) {
                LuaChatClient.LOGGER.error("Error executing script {}: {}", script.getName(), e.getMessage());
                throw e; // Re-throw to be caught by the command handler
            }
        } else {
            LuaChatClient.LOGGER.warn("Script not found: {}. Available scripts: {}",
                    scriptName, String.join(", ", loadedScripts.keySet()));
            return false;
        }
    }
    // Check if the game is joined (useful for other classes)
    public boolean isGameJoined() {
        return gameJoined;
    }
}