package com.xdeon.luachat.lua;

import com.xdeon.luachat.LuaChatClient;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

public class LuaScript {
    private final String name;
    private final LuaValue chunk;
    private final Globals globals;
    private boolean executed = false;

    public LuaScript(String name, LuaValue chunk, Globals globals) {
        this.name = name;
        this.chunk = chunk;
        this.globals = globals;
    }

    public String getName() {
        return name;
    }

    // Execute the script to define all functions in the globals
    public void execute() {
        try {
            chunk.call();
            executed = true;
            LuaChatClient.LOGGER.info("Executed script: {}", name);
        } catch (LuaError e) {
            LuaChatClient.LOGGER.error("Error executing script {}: {}", name, e.getMessage());
        }
    }

    public LuaValue callFunction(String functionName, LuaValue... args) {
        // Make sure the script has been executed at least once
        if (!executed) {
            execute();
        }

        try {
            LuaValue functionValue = globals.get(functionName);
            if (!functionValue.isfunction()) {
                // Only log at debug level since this is expected in many cases
                LuaChatClient.LOGGER.debug("Function {} does not exist in script {}",
                        functionName, name);
                return LuaValue.NIL;
            }

            LuaFunction function = functionValue.checkfunction();

            return switch (args.length) {
                case 0 -> function.call();
                case 1 -> function.call(args[0]);
                case 2 -> function.call(args[0], args[1]);
                case 3 -> function.call(args[0], args[1], args[2]);
                default ->
                    // For more than 3 arguments, we can use LuaValue.varargsOf
                        function.invoke(LuaValue.varargsOf(args)).arg1();
            };
        } catch (LuaError e) {
            LuaChatClient.LOGGER.error("Error calling function {} in script {}: {}",
                    functionName, name, e.getMessage());
        }
        return LuaValue.NIL;
    }

    public boolean hasFunction(String functionName) {
        // Make sure the script has been executed at least once
        if (!executed) {
            execute();
        }

        LuaValue function = globals.get(functionName);
        // Only log at debug level to reduce spam
        LuaChatClient.LOGGER.debug("Checking for function {} in script {}: {}",
                functionName, name, function.isfunction());
        return function.isfunction();
    }
}