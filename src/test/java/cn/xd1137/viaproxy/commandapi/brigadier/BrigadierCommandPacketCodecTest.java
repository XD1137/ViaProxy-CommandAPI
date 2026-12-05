package cn.xd1137.viaproxy.commandapi.brigadier;

import cn.xd1137.viaproxy.commandapi.ArgumentKind;
import cn.xd1137.viaproxy.commandapi.CommandSpec;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class BrigadierCommandPacketCodecTest {
    @Test
    void roundTripsFactoryGeneratedTree() {
        CommandSpec command = CommandSpec.command("music")
                .argument("track", ArgumentKind.STRING, track -> track.executes(context -> { }))
                .build();
        BrigadierCommandTree original = BrigadierCommandTreeFactory.create(command, 765);

        byte[] encoded = BrigadierCommandPacketCodec.encode(original, 765);
        BrigadierCommandTree decoded = BrigadierCommandPacketCodec.decode(encoded, 765).orElseThrow();

        assertEquals(original.nodes().size(), decoded.nodes().size());
        assertEquals(original.root().children(), decoded.root().children());
        assertEquals("music", decoded.nodes().get(1).name());
        assertEquals("track", decoded.nodes().get(2).name());
        assertEquals("brigadier:string", decoded.nodes().get(2).parser());
        assertArrayEquals(new byte[]{1}, decoded.nodes().get(2).parserProperties());
        assertTrue(decoded.nodes().get(2).executable());
        assertArrayEquals(encoded, BrigadierCommandPacketCodec.encode(decoded, 765));
    }

    @Test
    void decodesProtocol774NumericParserIdsAndNonZeroRootIndex() {
        byte[] payload = java.util.HexFormat.of().parseHex((
                "07 06 00 06 70 6c 61 79 65 72 05 00 01 01 00 03 73 65 74 "
              + "06 00 03 75 72 6c 05 00 01 01 02 03 75 72 6c 05 00 "
              + "05 72 65 73 65 74 05 03 01 03 04 04 73 6b 69 6e 00 01 05 06"
        ).replace(" ", ""));

        BrigadierCommandTree decoded = BrigadierCommandPacketCodec.decode(payload, 774).orElseThrow();

        assertEquals(7, decoded.nodes().size());
        assertEquals(BrigadierNode.Kind.ROOT, decoded.root().kind());
        assertEquals("skin", decoded.nodes().get(6).name());
        assertEquals("player", decoded.nodes().get(1).name());
        assertEquals("brigadier:string", decoded.nodes().get(1).parser());
        assertArrayEquals(new byte[]{0}, decoded.nodes().get(1).parserProperties());
        assertEquals(java.util.List.of(6), decoded.root().children());

        byte[] reencoded = BrigadierCommandPacketCodec.encode(decoded, 774);
        BrigadierCommandTree roundTripped = BrigadierCommandPacketCodec.decode(reencoded, 774).orElseThrow();
        assertEquals(decoded.nodes().size(), roundTripped.nodes().size());
        assertEquals(decoded.root().children(), roundTripped.root().children());
        assertEquals("brigadier:string", roundTripped.nodes().get(1).parser());
    }

    @Test
    void unsupportedParserReturnsEmptyInsteadOfGuessingPropertyLength() {
        byte[] payload = new PayloadWriter()
                .varInt(2)
                .node(0, new int[]{1}, null, null, null, null)
                .node(2, new int[0], null, "value", "minecraft:unknown_parser", null)
                .varInt(0)
                .bytes();

        assertTrue(BrigadierCommandPacketCodec.decode(payload, 758).isEmpty());
    }

    @Test
    void decodesCommonVanillaZeroPropertyParsers() {
        byte[] payload = new PayloadWriter()
                .varInt(3)
                .node(0, new int[]{1, 2}, null, null, null, null)
                .node(2, new int[0], null, "player", "minecraft:game_profile", new byte[0])
                .node(2, new int[0], null, "position", "minecraft:block_pos", new byte[0])
                .varInt(0)
                .bytes();

        BrigadierCommandTree decoded = BrigadierCommandPacketCodec.decode(payload, 758).orElseThrow();
        assertEquals("minecraft:game_profile", decoded.nodes().get(1).parser());
        assertEquals("minecraft:block_pos", decoded.nodes().get(2).parser());
    }

    @Test
    void malformedAndTrailingPayloadsAreRejected() {
        assertTrue(BrigadierCommandPacketCodec.decode(new byte[]{(byte) 0x80}, 765).isEmpty());

        BrigadierCommandTree tree = BrigadierCommandTreeFactory.create(
                CommandSpec.command("hello").build(), 765);
        byte[] encoded = BrigadierCommandPacketCodec.encode(tree, 765);
        byte[] withTrailingByte = java.util.Arrays.copyOf(encoded, encoded.length + 1);
        assertTrue(BrigadierCommandPacketCodec.decode(withTrailingByte, 765).isEmpty());
    }

    @Test
    void decodesAndPreservesRestrictedNodeFlag() {
        byte[] payload = new PayloadWriter()
                .varInt(2)
                .node(0, new int[]{1}, null, null, null, null)
                .node(0x21, new int[0], null, "restricted", null, null)
                .varInt(0)
                .bytes();

        BrigadierCommandTree decoded = BrigadierCommandPacketCodec.decode(payload, 777).orElseThrow();
        BrigadierNode restricted = decoded.nodes().get(1);
        assertEquals("restricted", restricted.name());
        assertTrue(restricted.restricted());

        byte[] encoded = BrigadierCommandPacketCodec.encode(decoded, 777);
        assertArrayEquals(payload, encoded);
        assertTrue(BrigadierCommandPacketCodec.decode(encoded, 777).orElseThrow()
                .nodes().get(1).restricted());
    }


    @Test
    void decodesProtocol777MessageParserId20() {
        byte[] payload = new PayloadWriter()
                .varInt(2)
                .node(0, new int[]{1}, null, null, null, null)
                .nodeWithParserId(2, new int[0], null, "action", 20)
                .varInt(0)
                .bytes();

        BrigadierCommandTree decoded = BrigadierCommandPacketCodec.decode(payload, 777).orElseThrow();

        assertEquals("action", decoded.nodes().get(1).name());
        assertEquals("minecraft:message", decoded.nodes().get(1).parser());
        assertArrayEquals(payload, BrigadierCommandPacketCodec.encode(decoded, 777));
    }

    @Test
    void protocol777UsesItsOwnRegistryForPluginStringArguments() {
        CommandSpec command = CommandSpec.command("music")
                .argument("track", ArgumentKind.STRING, track -> track.executes(context -> { }))
                .build();
        BrigadierCommandTree pluginTree = BrigadierCommandTreeFactory.create(command, 765);

        byte[] encoded = BrigadierCommandPacketCodec.encode(pluginTree, 777);
        BrigadierCommandTree decoded = BrigadierCommandPacketCodec.decode(encoded, 777).orElseThrow();

        assertEquals("brigadier:string", decoded.nodes().get(2).parser());
        assertArrayEquals(new byte[]{1}, decoded.nodes().get(2).parserProperties());
        assertArrayEquals(encoded, BrigadierCommandPacketCodec.encode(decoded, 777));
    }

    @Test
    void decodesProtocol777RegistryEntriesWithKnownEmptyProperties() {
        int[] parserIds = {16, 17, 19, 20, 35, 58, 59, 60, 61};
        String[] parsers = {
                "minecraft:team_color", "minecraft:hex_color", "minecraft:style",
                "minecraft:message", "minecraft:item_slots", "minecraft:dialog",
                "minecraft:feature", "minecraft:swing_animation", "minecraft:uuid"
        };

        for (int i = 0; i < parserIds.length; i++) {
            byte[] payload = new PayloadWriter()
                    .varInt(2)
                    .node(0, new int[]{1}, null, null, null, null)
                    .nodeWithParserId(2, new int[0], null, "value", parserIds[i])
                    .varInt(0)
                    .bytes();

            // Registry identity is decoded separately from parser-property support.
            // Entries without a registered property codec must remain fail-closed.
            if (parserIds[i] == 20 || parserIds[i] == 61) {
                BrigadierCommandTree decoded = BrigadierCommandPacketCodec.decode(payload, 777).orElseThrow();
                assertEquals(parsers[i], decoded.nodes().get(1).parser());
            } else {
                assertTrue(BrigadierCommandPacketCodec.decode(payload, 777).isEmpty());
            }
        }
    }

    @Test
    void rejectsInvalidNodeMetadata() {
        byte[] reservedFlags = new PayloadWriter()
                .varInt(1)
                .node(0x40, new int[0], null, null, null, null)
                .varInt(0)
                .bytes();
        byte[] reservedNodeType = new PayloadWriter()
                .varInt(1)
                .node(3, new int[0], null, null, null, null)
                .varInt(0)
                .bytes();
        byte[] invalidChildIndex = new PayloadWriter()
                .varInt(1)
                .node(0, new int[]{1}, null, null, null, null)
                .varInt(0)
                .bytes();
        byte[] invalidRedirectIndex = new PayloadWriter()
                .varInt(1)
                .node(0x08, new int[0], 1, null, null, null)
                .varInt(0)
                .bytes();

        assertTrue(BrigadierCommandPacketCodec.decode(reservedFlags, 765).isEmpty());
        assertTrue(BrigadierCommandPacketCodec.decode(reservedNodeType, 765).isEmpty());
        assertTrue(BrigadierCommandPacketCodec.decode(invalidChildIndex, 765).isEmpty());
        assertTrue(BrigadierCommandPacketCodec.decode(invalidRedirectIndex, 765).isEmpty());
    }

    @Test
    void mergesPluginTreeWithoutReplacingBackendRootCommands() {
        byte[] backendPayload = new PayloadWriter()
                .varInt(2)
                .node(0, new int[]{1}, null, null, null, null)
                .node(1, new int[0], null, "backend", null, null)
                .varInt(0)
                .bytes();
        BrigadierCommandTree plugin = BrigadierCommandTreeFactory.create(
                CommandSpec.command("music").build(), 765);

        byte[] mergedPayload = BrigadierCommandPacketCodec
                .merge(backendPayload, java.util.List.of(plugin), 765).orElseThrow();
        BrigadierCommandTree merged = BrigadierCommandPacketCodec.decode(mergedPayload, 765).orElseThrow();

        assertEquals(java.util.List.of(1, 2), merged.root().children());
        assertEquals("backend", merged.nodes().get(1).name());
        assertEquals("music", merged.nodes().get(2).name());
    }

    @Test
    void duplicatePluginRootMakesMergeFailClosed() {
        byte[] backendPayload = new PayloadWriter()
                .varInt(2)
                .node(0, new int[]{1}, null, null, null, null)
                .node(1, new int[0], null, "music", null, null)
                .varInt(0)
                .bytes();
        BrigadierCommandTree plugin = BrigadierCommandTreeFactory.create(
                CommandSpec.command("music").build(), 765);

        assertTrue(BrigadierCommandPacketCodec
                .merge(backendPayload, java.util.List.of(plugin), 765).isEmpty());
    }

    @Test
    void preservesBackendParserPropertiesForSupportedNumericParser() {
        byte[] payload = new PayloadWriter()
                .varInt(2)
                .node(0, new int[]{1}, null, null, null, null)
                .node(2, new int[0], null, "count", "brigadier:integer", new byte[]{3, 1, 0, 0, 0, 10, 0, 0, 0})
                .varInt(0)
                .bytes();

        BrigadierNode argument = BrigadierCommandPacketCodec.decode(payload, 758).orElseThrow().nodes().get(1);
        assertArrayEquals(new byte[]{3, 1, 0, 0, 0, 10, 0, 0, 0}, argument.parserProperties());
    }

    private static final class PayloadWriter {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        PayloadWriter varInt(int value) {
            do {
                int part = value & 0x7f;
                value >>>= 7;
                if (value != 0) part |= 0x80;
                out.write(part);
            } while (value != 0);
            return this;
        }

        PayloadWriter string(String value) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            varInt(bytes.length);
            out.writeBytes(bytes);
            return this;
        }

        PayloadWriter node(int flags, int[] children, Integer redirect, String name,
                           String parser, byte[] properties) {
            out.write(flags);
            varInt(children.length);
            for (int child : children) varInt(child);
            if (redirect != null) varInt(redirect);
            if (name != null) string(name);
            if (parser != null) {
                string(parser);
                if (properties != null) out.writeBytes(properties);
            }
            return this;
        }

        PayloadWriter nodeWithParserId(int flags, int[] children, Integer redirect,
                                       String name, int parserId) {
            out.write(flags);
            varInt(children.length);
            for (int child : children) varInt(child);
            if (redirect != null) varInt(redirect);
            if (name != null) string(name);
            varInt(parserId);
            return this;
        }

        byte[] bytes() { return out.toByteArray(); }
    }
}
