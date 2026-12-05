package cn.xd1137.viaproxy.commandapi.runtime;

import cn.xd1137.viaproxy.commandapi.CommandAPI;
import cn.xd1137.viaproxy.commandapi.CommandSpec;
import cn.xd1137.viaproxy.commandapi.brigadier.BrigadierCommandPacketCodec;
import cn.xd1137.viaproxy.commandapi.brigadier.BrigadierCommandTree;
import cn.xd1137.viaproxy.commandapi.brigadier.BrigadierCommandTreeFactory;
import io.netty.channel.ChannelFutureListener;
import net.raphimc.netminecraft.constants.ConnectionState;
import net.raphimc.netminecraft.constants.MCPackets;
import net.raphimc.netminecraft.constants.PacketDirection;
import net.raphimc.netminecraft.packet.Packet;
import net.raphimc.netminecraft.packet.UnknownPacket;
import net.raphimc.viaproxy.proxy.packethandler.PacketHandler;
import net.raphimc.viaproxy.proxy.session.ProxyConnection;

import java.util.ArrayList;
import java.util.List;

/**
 * Injects registered plugin commands into the backend's clientbound
 * Declare Commands packet. Unsupported command-tree payloads are forwarded
 * untouched so this optional plugin cannot break backend connectivity.
 */
final class CommandTreePacketHandler extends PacketHandler {
    CommandTreePacketHandler(ProxyConnection proxyConnection) {
        super(proxyConnection);
    }

    @Override
    public boolean handleP2S(Packet packet, List<ChannelFutureListener> listeners) {
        if (this.proxyConnection.getP2sConnectionState() != ConnectionState.PLAY
                || !(packet instanceof UnknownPacket unknownPacket)) {
            return true;
        }

        if (this.proxyConnection.getServerVersion() == null) return true;
        int protocolVersion = this.proxyConnection.getServerVersion().getVersion();
        int commandsPacketId = MCPackets.S2C_COMMANDS.getId(protocolVersion);
        if (commandsPacketId < 0 || unknownPacket.packetId != commandsPacketId) return true;

        List<CommandSpec> registered = CommandAPI.get().commands().commands().stream().toList();
        if (registered.isEmpty()) return true;

        try {
            List<BrigadierCommandTree> pluginTrees = new ArrayList<>(registered.size());
            for (CommandSpec command : registered) {
                pluginTrees.add(BrigadierCommandTreeFactory.create(command, protocolVersion));
            }
            BrigadierCommandPacketCodec.merge(unknownPacket.data, pluginTrees, protocolVersion)
                    .ifPresent(merged -> unknownPacket.data = merged);
        } catch (RuntimeException exception) {
            // Keep the original backend payload on every unsupported or invalid case.
            System.err.println("[ViaProxy-CommandAPI] Could not inject command tree: "
                    + exception.getMessage());
        }
        return true;
    }
}
