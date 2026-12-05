package cn.xd1137.viaproxy.commandapi.runtime;

import cn.xd1137.viaproxy.commandapi.CommandAPI;
import net.raphimc.viaproxy.plugins.ViaProxyPlugin;

/** ViaProxy runtime plugin which owns the shared CommandAPI service. */
public final class CommandApiPlugin extends ViaProxyPlugin {
    private ViaProxySessionListener sessionListener;

    @Override
    public void onEnable() {
        CommandAPI.initialize();
        sessionListener = new ViaProxySessionListener();
        sessionListener.register();
        System.out.println("[ViaProxy-CommandAPI] Runtime service initialized.");
    }

    @Override
    public void onDisable() {
        if (sessionListener != null) {
            sessionListener.close();
            sessionListener = null;
        }
        CommandAPI.shutdown();
        System.out.println("[ViaProxy-CommandAPI] Runtime service stopped.");
    }
}
