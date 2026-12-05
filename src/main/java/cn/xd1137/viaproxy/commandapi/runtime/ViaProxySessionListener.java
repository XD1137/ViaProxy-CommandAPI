package cn.xd1137.viaproxy.commandapi.runtime;

import cn.xd1137.viaproxy.commandapi.CommandAPI;
import cn.xd1137.viaproxy.commandapi.CommandSession;
import io.netty.channel.ChannelFutureListener;
import net.raphimc.viaproxy.ViaProxy;
import net.raphimc.viaproxy.plugins.events.ClientLoggedInEvent;
import net.raphimc.viaproxy.proxy.session.ProxyConnection;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Bridges ViaProxy's authenticated-client lifecycle into the public session store.
 *
 * Backend names are intentionally left unset here: ClientLoggedInEvent does not
 * identify a backend server, and a server-id hash is not a reversible name.
 */
final class ViaProxySessionListener implements AutoCloseable {
    private final Consumer<ClientLoggedInEvent> loginHandler = this::onClientLoggedIn;
    private boolean registered;

    void register() {
        if (registered) return;
        ViaProxy.EVENT_MANAGER.register(loginHandler, 0, ClientLoggedInEvent.class);
        registered = true;
    }

    private void onClientLoggedIn(ClientLoggedInEvent event) {
        ProxyConnection connection = event.getProxyConnection();
        if (connection == null || connection.getGameProfile() == null
                || connection.getGameProfile().getId() == null
                || connection.getClientVersion() == null) {
            return;
        }

        UUID playerId = connection.getGameProfile().getId();
        String username = connection.getGameProfile().getName();
        if (username == null || username.isBlank()) return;

        CommandSession session = new CommandSession(
                playerId,
                username,
                connection,
                null,
                connection.getClientVersion().getVersion(),
                System.currentTimeMillis()
        );
        CommandAPI.get().sessions().register(session);

        // Do not let an old connection's delayed close remove a newer reconnect.
        connection.getC2P().closeFuture().addListener((ChannelFutureListener) future ->
                CommandAPI.get().sessions().find(playerId)
                        .filter(current -> current.sender() == connection)
                        .ifPresent(current -> CommandAPI.get().sessions().unregister(playerId)));
    }

    @Override
    public void close() {
        if (!registered) return;
        ViaProxy.EVENT_MANAGER.unregister(loginHandler, ClientLoggedInEvent.class);
        registered = false;
    }
}
