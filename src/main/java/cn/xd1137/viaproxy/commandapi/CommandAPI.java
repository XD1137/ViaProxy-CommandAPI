package cn.xd1137.viaproxy.commandapi;

import java.util.Objects;

/**
 * Public entry point exposed by the ViaProxy-CommandAPI runtime plugin.
 *
 * Dependent plugins must declare ViaProxy-CommandAPI in viaproxy.yml.
 * ViaProxy wires the dependent plugin class loader to the dependency class
 * loader before enabling it, so this class and its singleton are shared.
 */
public final class CommandAPI {
    private static volatile CommandAPI instance;

    private final CommandRegistry commands;

    private CommandAPI(CommandRegistry commands) {
        this.commands = Objects.requireNonNull(commands, "commands");
    }

    /** Called by the runtime plugin during enable. */
    public static synchronized CommandAPI initialize() {
        if (instance != null) {
            throw new IllegalStateException("ViaProxy CommandAPI is already initialized");
        }
        instance = new CommandAPI(new SimpleCommandRegistry());
        return instance;
    }

    /** Returns the shared API instance. Requires the runtime dependency to be enabled first. */
    public static CommandAPI get() {
        CommandAPI current = instance;
        if (current == null) {
            throw new IllegalStateException("ViaProxy-CommandAPI is not initialized; "
                    + "declare 'ViaProxy-CommandAPI' in viaproxy.yml depends");
        }
        return current;
    }

    /** Shuts down the runtime service and clears registrations. */
    public static synchronized void shutdown() {
        instance = null;
    }

    public CommandRegistry commands() {
        return commands;
    }
}
