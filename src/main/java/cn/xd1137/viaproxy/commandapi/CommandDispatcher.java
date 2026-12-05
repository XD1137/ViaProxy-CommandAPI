package cn.xd1137.viaproxy.commandapi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Executes registered command definitions without depending on a transport or
 * a specific Brigadier implementation. A packet adapter can translate its
 * input into this dispatcher and map the result back to the client.
 */
public final class CommandDispatcher {
    private final CommandRegistry registry;
    private final PermissionProvider permissions;

    public CommandDispatcher(CommandRegistry registry, PermissionProvider permissions) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
    }

    public CommandDispatchResult dispatch(CommandSession session, String input) {
        if (input == null) return CommandDispatchResult.INCOMPLETE;
        String commandLine = input.startsWith("/") ? input.substring(1) : input;
        List<String> tokens;
        try {
            tokens = tokenize(commandLine);
        } catch (IllegalArgumentException exception) {
            return CommandDispatchResult.INVALID_ARGUMENT;
        }
        if (tokens.isEmpty()) return CommandDispatchResult.INCOMPLETE;

        CommandSpec spec = registry.find(tokens.get(0)).orElse(null);
        if (spec == null) return CommandDispatchResult.UNKNOWN_COMMAND;

        Map<String, String> arguments = new LinkedHashMap<>();
        CommandNode current = spec.root();
        if (!allowed(session, current.permission())) return CommandDispatchResult.PERMISSION_DENIED;

        int index = 1;
        while (index < tokens.size()) {
            String token = tokens.get(index);
            CommandNode next = null;
            for (CommandNode child : current.children()) {
                if (child.kind() == CommandNode.Kind.LITERAL && child.name().equals(token)) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                for (CommandNode child : current.children()) {
                    if (child.kind() == CommandNode.Kind.ARGUMENT) {
                        next = child;
                        break;
                    }
                }
            }
            if (next == null) return CommandDispatchResult.INVALID_ARGUMENT;
            if (!allowed(session, next.permission())) return CommandDispatchResult.PERMISSION_DENIED;

            if (next.kind() == CommandNode.Kind.LITERAL) {
                current = next;
                index++;
                continue;
            }

            String value;
            if (next.argumentKind() == ArgumentKind.GREEDY_STRING) {
                value = String.join(" ", tokens.subList(index, tokens.size()));
                index = tokens.size();
            } else {
                value = token;
                index++;
            }
            if (!valid(next.argumentKind(), value)) return CommandDispatchResult.INVALID_ARGUMENT;
            arguments.put(next.name(), value);
            current = next;
        }

        if (current.executor() == null) return CommandDispatchResult.NO_EXECUTOR;
        try {
            current.executor().execute(new CommandContext(
                    session == null ? null : session.sender(), input, arguments));
            return CommandDispatchResult.EXECUTED;
        } catch (Exception exception) {
            return CommandDispatchResult.EXECUTION_FAILED;
        }
    }

    private boolean allowed(CommandSession session, String permission) {
        return permission == null || permission.isBlank()
                || (session != null && permissions.hasPermission(session, permission));
    }

    private static boolean valid(ArgumentKind kind, String value) {
        try {
            return switch (kind) {
                case WORD -> !value.isBlank() && !value.chars().anyMatch(Character::isWhitespace);
                case STRING, GREEDY_STRING -> true;
                case INTEGER -> {
                    Long.parseLong(value);
                    yield true;
                }
                case DECIMAL -> {
                    Double.parseDouble(value);
                    yield true;
                }
            };
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    /** Tokenizes whitespace-separated input and supports double-quoted arguments. */
    static List<String> tokenize(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        boolean quoted = false;
        boolean escaped = false;
        boolean started = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (escaped) {
                token.append(c);
                escaped = false;
                started = true;
            } else if (quoted && c == '\\') {
                escaped = true;
            } else if (c == '"') {
                quoted = !quoted;
                started = true;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (started) {
                    tokens.add(token.toString());
                    token.setLength(0);
                    started = false;
                }
            } else {
                token.append(c);
                started = true;
            }
        }
        if (quoted || escaped) throw new IllegalArgumentException("Unclosed quoted argument");
        if (started) tokens.add(token.toString());
        return tokens;
    }
}
