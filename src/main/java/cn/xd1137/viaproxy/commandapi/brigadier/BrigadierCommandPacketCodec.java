package cn.xd1137.viaproxy.commandapi.brigadier;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Strict codec for the Java Play clientbound Declare Commands payload.
 *
 * <p>Only parser property layouts explicitly listed here are decoded. If a
 * backend uses another parser, malformed data, or trailing bytes, decode
 * returns {@link Optional#empty()} so callers can forward the original packet
 * unchanged. This conservative behavior is intentional: parser properties
 * are not length-prefixed in the protocol.</p>
 */
public final class BrigadierCommandPacketCodec {
    private static final int MAX_NODES = 32_767;
    private static final int MAX_STRING_BYTES = 32_767;
    /** Protocol 759 is Java 1.19, where command argument parsers became registry VarInts. */
    private static final int NUMERIC_PARSER_ID_PROTOCOL = 759;
    private static final boolean DEBUG = Boolean.getBoolean("viaproxy.commandapi.debug");

    private static void debug(String message) {
        if (DEBUG) System.err.println("[ViaProxy-CommandAPI][DEBUG] " + message);
    }

    private static String hex(byte[] bytes) {
        if (bytes == null) return "null";
        StringBuilder result = new StringBuilder(Math.min(bytes.length, 256) * 3);
        int length = Math.min(bytes.length, 256);
        for (int i = 0; i < length; i++) {
            if (i > 0) result.append(' ');
            result.append(String.format("%02x", bytes[i] & 0xff));
        }
        if (bytes.length > length) result.append(" ... (").append(bytes.length).append(" bytes total)");
        return result.toString();
    }

    private BrigadierCommandPacketCodec() {
    }

    public static Optional<BrigadierCommandTree> decode(byte[] payload, int protocolVersion) {
        if (payload == null || protocolVersion < BrigadierCommandTreeFactory.MIN_PROTOCOL_VERSION) return Optional.empty();
        try {
            Reader in = new Reader(payload);
            int count = in.readVarInt();
            if (count < 1 || count > MAX_NODES) {
                debug("Backend command tree decode failed: invalid node count=" + count
                        + ", payloadBytes=" + payload.length + ", protocol=" + protocolVersion);
                return Optional.empty();
            }

            List<BrigadierNode> nodes = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int nodeStart = in.position();
                int flags = in.readUnsignedByte();
                if ((flags & ~0x1f) != 0) return Optional.empty();
                int nodeType = flags & 0x03;
                if (nodeType > 2) return Optional.empty();

                int childCount = in.readVarInt();
                if (childCount < 0 || childCount > count) return Optional.empty();
                List<Integer> children = new ArrayList<>(childCount);
                for (int child = 0; child < childCount; child++) {
                    children.add(in.readVarInt());
                }

                Integer redirect = (flags & 0x08) != 0 ? in.readVarInt() : null;
                String name = nodeType == 0 ? null : in.readString();
                String parser = null;
                byte[] properties = new byte[0];
                String suggestions = null;
                if (nodeType == 2) {
                    int parserOffset = in.position();
                    int parserId = -1;
                    if (protocolVersion >= NUMERIC_PARSER_ID_PROTOCOL) {
                        parserId = in.readVarInt();
                        parser = parserIdentifier(parserId);
                    } else {
                        parser = in.readString();
                    }
                    if (parser == null) {
                        debug("Backend command tree decode failed: unsupported parserId=" + parserId
                                + ", nodeIndex=" + i + ", nodeStart=" + nodeStart
                                + ", parserOffset=" + parserOffset + ", protocol=" + protocolVersion
                                + ", payloadBytes=" + payload.length + ", payloadHex=" + hex(payload));
                        return Optional.empty();
                    }
                    properties = readParserProperties(in, parser, protocolVersion);
                    if (properties == null) {
                        debug("Backend command tree decode failed: unsupported parser=\"" + parser
                                + "\", parserId=" + parserId + ", nodeIndex=" + i + ", nodeStart=" + nodeStart
                                + ", parserOffset=" + parserOffset + ", protocol=" + protocolVersion
                                + ", payloadBytes=" + payload.length + ", payloadHex=" + hex(payload));
                        return Optional.empty();
                    }
                    if ((flags & 0x10) != 0) suggestions = in.readString();
                }

                nodes.add(new BrigadierNode(
                        switch (nodeType) {
                            case 0 -> BrigadierNode.Kind.ROOT;
                            case 1 -> BrigadierNode.Kind.LITERAL;
                            default -> BrigadierNode.Kind.ARGUMENT;
                        },
                        name, children, redirect, parser, properties, suggestions,
                        (flags & 0x04) != 0));
            }

            int rootIndex = in.readVarInt();
            if (rootIndex < 0 || rootIndex >= nodes.size() || in.remaining() != 0
                    || nodes.get(rootIndex).kind() != BrigadierNode.Kind.ROOT) {
                debug("Backend command tree decode failed: rootIndex=" + rootIndex
                        + ", trailingBytes=" + in.remaining() + ", nodes=" + count
                        + ", protocol=" + protocolVersion);
                return Optional.empty();
            }
            return Optional.of(new BrigadierCommandTree(normalizeRoot(nodes, rootIndex)));
        } catch (RuntimeException exception) {
            debug("Backend command tree decode failed: " + exception.getClass().getSimpleName()
                    + ": " + exception.getMessage() + ", protocol=" + protocolVersion
                    + ", payloadBytes=" + (payload == null ? -1 : payload.length));
            return Optional.empty();
        }
    }

    /**
     * Decodes, merges, and re-encodes a backend payload. Empty means the caller
     * must forward the original payload unchanged.
     */
    public static Optional<byte[]> merge(byte[] backendPayload,
                                         List<BrigadierCommandTree> pluginTrees,
                                         int protocolVersion) {
        Optional<BrigadierCommandTree> backend = decode(backendPayload, protocolVersion);
        if (backend.isEmpty()) return Optional.empty();
        try {
            BrigadierCommandTree merged = BrigadierTreeMerger.merge(backend.get(), pluginTrees);
            byte[] encoded = encode(merged, protocolVersion);
            debug("Command tree codec merge complete: backendNodes=" + backend.get().nodes().size()
                    + ", pluginTrees=" + pluginTrees.size() + ", mergedNodes=" + merged.nodes().size()
                    + ", outputBytes=" + encoded.length);
            return Optional.of(encoded);
        } catch (IllegalArgumentException exception) {
            debug("Command tree merge/encode failed: " + exception.getMessage());
            return Optional.empty();
        }
    }

    public static byte[] encode(BrigadierCommandTree tree, int protocolVersion) {
        if (tree == null) throw new IllegalArgumentException("tree cannot be null");
        if (protocolVersion < BrigadierCommandTreeFactory.MIN_PROTOCOL_VERSION) throw new IllegalArgumentException("Unsupported protocol version: " + protocolVersion);
        Writer out = new Writer();
        out.writeVarInt(tree.nodes().size());
        for (BrigadierNode node : tree.nodes()) {
            int type = switch (node.kind()) {
                case ROOT -> 0;
                case LITERAL -> 1;
                case ARGUMENT -> 2;
            };
            int flags = type | (node.executable() ? 0x04 : 0)
                    | (node.redirect() != null ? 0x08 : 0)
                    | (node.suggestionProvider() != null ? 0x10 : 0);
            out.writeByte(flags);
            out.writeVarInt(node.children().size());
            for (int child : node.children()) out.writeVarInt(child);
            if (node.redirect() != null) out.writeVarInt(node.redirect());
            if (node.kind() != BrigadierNode.Kind.ROOT) out.writeString(node.name());
            if (node.kind() == BrigadierNode.Kind.ARGUMENT) {
                // Validate that the parser layout is understood before emitting it.
                if (!isSupportedParser(node.parser(), protocolVersion)) {
                    throw new IllegalArgumentException("Unsupported Brigadier parser: " + node.parser());
                }
                if (protocolVersion >= NUMERIC_PARSER_ID_PROTOCOL) {
                    int parserId = parserId(node.parser());
                    if (parserId < 0) {
                        throw new IllegalArgumentException("Unsupported Brigadier parser for protocol "
                                + protocolVersion + ": " + node.parser());
                    }
                    out.writeVarInt(parserId);
                } else {
                    out.writeString(node.parser());
                }
                out.writeBytes(node.parserProperties());
                if (node.suggestionProvider() != null) out.writeString(node.suggestionProvider());
            }
        }
        out.writeVarInt(0);
        byte[] encoded = out.toByteArray();
        if (decode(encoded, protocolVersion).isEmpty()) throw new IllegalArgumentException("Invalid or unsupported parser properties");
        return encoded;
    }

    /**
     * The wire format carries an explicit root index; it is not required to be
     * zero. The in-memory graph uses node zero as its root, so normalize the
     * indices while preserving every edge and redirect.
     */
    private static List<BrigadierNode> normalizeRoot(List<BrigadierNode> nodes, int rootIndex) {
        int[] remap = new int[nodes.size()];
        remap[rootIndex] = 0;
        int next = 1;
        for (int i = 0; i < nodes.size(); i++) {
            if (i != rootIndex) remap[i] = next++;
        }

        List<BrigadierNode> normalized = new ArrayList<>(nodes.size());
        for (int newIndex = 0; newIndex < nodes.size(); newIndex++) {
            int oldIndex = newIndex == 0 ? rootIndex : findOldIndex(remap, newIndex);
            BrigadierNode node = nodes.get(oldIndex);
            List<Integer> children = node.children().stream().map(index -> remap[index]).toList();
            Integer redirect = node.redirect() == null ? null : remap[node.redirect()];
            normalized.add(new BrigadierNode(node.kind(), node.name(), children, redirect,
                    node.parser(), node.parserProperties(), node.suggestionProvider(), node.executable()));
        }
        return normalized;
    }

    private static int findOldIndex(int[] remap, int newIndex) {
        for (int oldIndex = 0; oldIndex < remap.length; oldIndex++) {
            if (remap[oldIndex] == newIndex) return oldIndex;
        }
        throw new IllegalArgumentException("Missing remapped node index " + newIndex);
    }

    /**
     * The first nine parser IDs are stable across the supported post-1.19
     * protocol range. Unknown IDs are rejected because parser properties
     * are not length-prefixed.
     */
    private static String parserIdentifier(int id) {
        return switch (id) {
            case 0 -> "brigadier:bool";
            case 1 -> "brigadier:float";
            case 2 -> "brigadier:double";
            case 3 -> "brigadier:integer";
            case 4 -> "brigadier:long";
            case 5 -> "brigadier:string";
            case 6 -> "minecraft:entity";
            case 7 -> "minecraft:game_profile";
            case 8 -> "minecraft:block_pos";
            default -> null;
        };
    }

    private static int parserId(String parser) {
        return switch (parser) {
            case "brigadier:bool" -> 0;
            case "brigadier:float" -> 1;
            case "brigadier:double" -> 2;
            case "brigadier:integer" -> 3;
            case "brigadier:long" -> 4;
            case "brigadier:string" -> 5;
            case "minecraft:entity" -> 6;
            case "minecraft:game_profile" -> 7;
            case "minecraft:block_pos" -> 8;
            default -> -1;
        };
    }

    private static byte[] readParserProperties(Reader in, String parser, int protocolVersion) {
        int start = in.position();
        switch (parser) {
            case "brigadier:bool" -> { }
            case "minecraft:game_profile", "minecraft:block_pos", "minecraft:vec3",
                    "minecraft:vec2", "minecraft:block_state", "minecraft:block_predicate",
                    "minecraft:item_stack", "minecraft:item_predicate", "minecraft:color",
                    "minecraft:component", "minecraft:message", "minecraft:nbt",
                    "minecraft:nbt_tag", "minecraft:nbt_compound_tag", "minecraft:objective",
                    "minecraft:objective_criteria", "minecraft:operation", "minecraft:particle",
                    "minecraft:angle", "minecraft:rotation", "minecraft:scoreboard_slot",
                    "minecraft:swizzle", "minecraft:team", "minecraft:item_slot",
                    "minecraft:resource_location", "minecraft:function", "minecraft:entity_anchor",
                    "minecraft:int_range", "minecraft:float_range", "minecraft:dimension",
                    "minecraft:gamemode", "minecraft:uuid", "minecraft:mob_effect",
                    "minecraft:entity_summon", "minecraft:nbt_path" -> { }
            case "brigadier:string" -> {
                int mode = in.readVarInt();
                if (mode < 0 || mode > 2) throw new IllegalArgumentException("Invalid string mode");
            }
            case "brigadier:integer", "brigadier:float",
                    "brigadier:long", "brigadier:double" -> {
                int flags = in.readUnsignedByte();
                if ((flags & ~0x03) != 0) throw new IllegalArgumentException("Unknown numeric flags");
                int width = switch (parser) {
                    case "brigadier:integer", "brigadier:float" -> 4;
                    default -> 8;
                };
                if ((flags & 0x01) != 0) in.skip(width);
                if ((flags & 0x02) != 0) in.skip(width);
            }
            case "minecraft:entity", "minecraft:score_holder" -> in.skip(1);
            case "minecraft:time" -> { if (protocolVersion < 765) return null; in.skip(4); }
            default -> { return null; }
        }
        return in.copyRange(start, in.position());
    }

    private static boolean isSupportedParser(String parser, int protocolVersion) {
        return switch (parser) {
            case "brigadier:bool", "brigadier:string", "brigadier:integer",
                    "brigadier:float", "brigadier:long", "brigadier:double",
                    "minecraft:entity", "minecraft:score_holder",
                    "minecraft:game_profile", "minecraft:block_pos", "minecraft:vec3",
                    "minecraft:vec2", "minecraft:block_state", "minecraft:block_predicate",
                    "minecraft:item_stack", "minecraft:item_predicate", "minecraft:color",
                    "minecraft:component", "minecraft:message", "minecraft:nbt",
                    "minecraft:nbt_tag", "minecraft:nbt_compound_tag", "minecraft:objective",
                    "minecraft:objective_criteria", "minecraft:operation", "minecraft:particle",
                    "minecraft:angle", "minecraft:rotation", "minecraft:scoreboard_slot",
                    "minecraft:swizzle", "minecraft:team", "minecraft:item_slot",
                    "minecraft:resource_location", "minecraft:function", "minecraft:entity_anchor",
                    "minecraft:int_range", "minecraft:float_range", "minecraft:dimension",
                    "minecraft:gamemode", "minecraft:uuid", "minecraft:mob_effect",
                    "minecraft:entity_summon", "minecraft:nbt_path" -> true;
            case "minecraft:time" -> protocolVersion >= 765;
            default -> false;
        };
    }

    private static final class Reader {
        private final byte[] data;
        private int index;

        private Reader(byte[] data) { this.data = data; }
        private int position() { return index; }
        private int remaining() { return data.length - index; }

        private int readUnsignedByte() {
            require(1);
            return data[index++] & 0xff;
        }

        private int readVarInt() {
            int value = 0;
            int shift = 0;
            while (shift < 35) {
                int part = readUnsignedByte();
                value |= (part & 0x7f) << shift;
                if ((part & 0x80) == 0) return value;
                shift += 7;
            }
            throw new IllegalArgumentException("VarInt too big");
        }

        private String readString() {
            int length = readVarInt();
            if (length < 0 || length > MAX_STRING_BYTES) throw new IllegalArgumentException("Invalid string length");
            require(length);
            String value = new String(data, index, length, StandardCharsets.UTF_8);
            index += length;
            return value;
        }

        private void skip(int length) {
            if (length < 0) throw new IllegalArgumentException("Negative skip");
            require(length);
            index += length;
        }

        private void require(int length) {
            if (length > remaining()) throw new IllegalArgumentException("Truncated command payload");
        }

        private byte[] copyRange(int start, int end) {
            return java.util.Arrays.copyOfRange(data, start, end);
        }
    }

    private static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        private void writeByte(int value) { out.write(value); }
        private void writeBytes(byte[] bytes) { out.writeBytes(bytes); }

        private void writeVarInt(int value) {
            if (value < 0) throw new IllegalArgumentException("Negative VarInt");
            do {
                int part = value & 0x7f;
                value >>>= 7;
                if (value != 0) part |= 0x80;
                out.write(part);
            } while (value != 0);
        }

        private void writeString(String value) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            writeVarInt(bytes.length);
            writeBytes(bytes);
        }

        private void writeVarInt(int value) {
            if (value < 0) throw new IllegalArgumentException("Negative VarInt");
            do {
                int part = value & 0x7f;
                value >>>= 7;
                if (value != 0) part |= 0x80;
                out.write(part);
            } while (value != 0);
        }

        private byte[] toByteArray() { return out.toByteArray(); }
    }
}
