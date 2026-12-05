package cn.xd1137.viaproxy.commandapi.runtime;

import cn.xd1137.viaproxy.commandapi.CommandAPI;
import net.raphimc.viaproxy.plugins.ViaProxyPlugin;

/** ViaProxy runtime plugin which owns the shared CommandAPI service. */
public final class CommandApiPlugin extends ViaProxyPlugin {
    @Override
    public void onEnable() {
        CommandAPI.initialize();
        System.out.println("[ViaProxy-CommandAPI] Runtime service initialized.");
    }

    @Override
    public void onDisable() {
        CommandAPI.shutdown();
        System.out.println("[ViaProxy-CommandAPI] Runtime service stopped.");
    }
}
