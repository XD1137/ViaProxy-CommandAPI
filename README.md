# ViaProxy-CommandAPI

A shared command API for independent ViaProxy plugins.

**Early development — not ready for production use.**

The current implementation provides a transport-independent command model, owner-aware registry, shared runtime service, player-session storage, and a basic ViaProxy login/disconnect lifecycle bridge. It does **not** yet synchronize commands to Minecraft clients or dispatch client command packets.

## Design goals

- Let independent ViaProxy plugins register commands without depending on one another.
- Keep command definitions independent of ViaProxy connection internals.
- Support literals, typed arguments, executors, permissions, and dynamic suggestions.
- Track player sessions across backend/lobby transitions.
- Preserve backend-provided commands when the Brigadier bridge is implemented.
- Handle plugin disable and player disconnect cleanup.

## Runtime dependency

Install `ViaProxy-CommandAPI.jar` into ViaProxy's `plugins` directory.

Consumer plugins must declare the API plugin as their ViaProxy dependency:

```yaml
depends:
  - "ViaProxy-CommandAPI"
```

ViaProxy 3.4.14 loads dependency plugins before enabling consumers and connects the consumer plugin class loader to its dependency class loader. This allows consumer plugins to access the shared API class and singleton.

## Registering a command

```java
CommandAPI api = CommandAPI.get();

api.commands().register("MusicPlay",
    CommandSpec.command("music")
        .literal("play", play -> play
            .argument("song", ArgumentKind.WORD, song -> song
                .suggests(context -> List.of("demo", "theme"))
                .executes(context -> {
                    String songName = context.requireArgument("song");
                    // Delegate to the plugin's playback service.
                })))
        .build());
```

The owner id is used for safe cleanup when a consumer plugin is disabled. Duplicate root names are rejected instead of silently replacing another plugin's command.

## Player sessions

The shared session store is available through `CommandAPI.get().sessions()`. Sessions contain a UUID, username, opaque sender reference, optional backend name, protocol version, and join timestamp.

The runtime plugin now listens for ViaProxy's `ClientLoggedInEvent`. It registers a session using the authenticated GameProfile UUID/name and client protocol version. When the client-side channel closes, the matching session is removed. The close callback checks sender identity so a delayed close from an old connection cannot remove a newer reconnect using the same UUID.

The listener is unregistered when the CommandAPI plugin is disabled. Backend names remain unset: the login event does not identify the backend, and ViaProxy's server-id hash is not treated as a server name.

Consumer plugins can still update the backend field when they have authoritative routing information:

```java
SessionManager sessions = CommandAPI.get().sessions();
sessions.updateBackendServer(playerUuid, "survival");
```

## Dispatching commands

The transport-independent dispatcher can execute a registered command once a packet adapter has identified the player session:

```java
CommandAPI api = CommandAPI.get();
CommandDispatcher dispatcher = new CommandDispatcher(
    api.commands(),
    (session, permission) -> permissionService.hasPermission(session, permission)
);

CommandDispatchResult result = dispatcher.dispatch(session, "/music play demo");
```

The dispatcher supports nested literals, WORD/STRING/INTEGER/DECIMAL/GREEDY_STRING arguments, quoted input, permission checks, and executor error isolation. It is not yet connected to ViaProxy's Minecraft packet pipeline; calling it directly from a consumer plugin does not by itself make a command visible to the client.

## Build

Requires JDK 17.

```bash
gradle clean build
```

## Current milestones

1. **Command model and registry** — implemented.
2. **Runtime service and session API** — login registration, disconnect cleanup, and listener teardown implemented; backend/server-switch tracking remains.
3. **Brigadier command-tree merge and synchronization** — not implemented.
4. **Transport-independent command dispatch** — implemented; ViaProxy packet integration and client suggestions are not implemented.
5. **Protocol compatibility and lobby/backend transition tests** — not implemented.

This project deliberately does not claim that registered commands are usable in-game until the packet bridge and real ViaProxy integration tests are complete.
