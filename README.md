# ViaProxy-CommandAPI

A shared command API for independent ViaProxy plugins.

**Early development — not ready for production use.**

The current implementation provides a transport-independent command model, owner-aware registry, shared runtime service, player-session storage, a ViaProxy login/disconnect lifecycle bridge, a protocol-neutral Brigadier graph merger, a strict Declare Commands payload codec, and a runtime command/Tab-completion packet bridge. Standard Java backend connections receive merged plugin command trees; registered plugin command inputs are dispatched locally, and plugin-root completions are answered locally. Unsupported or malformed backend command trees are forwarded unchanged.

## Design goals

- Let independent ViaProxy plugins register commands without depending on one another.
- Keep command definitions independent of ViaProxy connection internals.
- Support literals, typed arguments, executors, permissions, and dynamic suggestions.
- Track player sessions and backend endpoint changes across lobby/backend transitions.
- Preserve backend-provided commands while adding plugin command roots.
- Handle plugin disable and player disconnect cleanup.

## Runtime dependency

Install `ViaProxy-CommandAPI.jar` into ViaProxy's `plugins` directory.

Consumer plugins must declare the API plugin as their ViaProxy dependency:

```yaml
depends:
  - "ViaProxy-CommandAPI"
```

ViaProxy 3.5.0 or newer loads dependency plugins before enabling consumers and connects the consumer plugin class loader to its dependency class loader. This allows consumer plugins to access the shared API class and singleton.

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

The listener is unregistered when the CommandAPI plugin is disabled. The runtime packet hook refreshes the session's backend identifier whenever the active backend socket address changes. By default this is the socket address string; consumers can map it to configured names. Consumer plugins can also update the backend field when they have authoritative routing information:

```java
CommandAPI api = CommandAPI.get();
api.setBackendServerResolver(address -> backendConfig.nameFor(address));

SessionManager sessions = api.sessions();
sessions.updateBackendServer(playerUuid, "survival");
```

## Brigadier tree merge groundwork

The `brigadier` package contains a protocol-neutral indexed graph model, merger, and `BrigadierCommandTreeFactory`. The factory converts a public `CommandSpec` into Brigadier nodes for Java protocol 1.13+ (protocol 393+), including vanilla string, integer, and double parser properties. Dynamic API suggestions are marked with `minecraft:ask_server`. The merger preserves the backend tree, appends plugin graph nodes, remaps child and redirect indices, and rejects duplicate root command names rather than replacing backend commands. Parser-property bytes and suggestion-provider identifiers remain explicit in the graph model.

`BrigadierCommandPacketCodec` reads and writes the Java Declare Commands payload for a conservative parser allowlist: Brigadier bool/string/numeric parsers, entity and score-holder flag parsers, time (protocol 765+), and common zero-property vanilla parsers such as game profile, block position, vectors, item/component/nbt, scoreboard, range, dimension, and UUID arguments. It rejects unknown parser layouts, malformed node flags, invalid indices, and trailing bytes rather than guessing property lengths. `CommandTreePacketHandler` is installed through `Proxy2ServerHandlerCreationEvent` for standard Java backend connections and processes `MCPackets.S2C_COMMANDS` using the backend protocol version; it merges current registry entries and replaces only the raw packet payload when the merge succeeds. Unsupported payloads, duplicate command roots, and unsupported parser layouts leave the original backend payload untouched. This runtime hook does not replace custom proxy-to-server handlers installed by other plugins.

## Dispatching commands

The runtime packet bridge dispatches registered plugin commands from client command packets. The same dispatcher can also be called directly by consumer plugins:

```java
CommandAPI api = CommandAPI.get();
api.setPermissionProvider(
    (session, permission) -> permissionService.hasPermission(session, permission)
);

CommandDispatchResult result = api.dispatcher().dispatch(session, "/music play demo");
```

The dispatcher supports nested literals, WORD/STRING/INTEGER/DECIMAL/GREEDY_STRING arguments, quoted input, permission checks, executor error isolation, and context-aware completion resolution. The runtime bridge intercepts registered roots in legacy chat-command packets and modern command packets, dispatches them, and consumes only plugin-owned commands; unknown commands continue to the backend. Plugin-root tab-completion requests are answered locally using literal children and dynamic `SuggestionProvider` callbacks. Configure permission checks with `CommandAPI.get().setPermissionProvider((session, permission) -> ...)`; permissions are denied by default when no resolver is configured.

## Runtime diagnostics

Command packet diagnostics are opt-in. Start ViaProxy with this JVM system property:

```text
-Dviaproxy.commandapi.debug=true
```

The `[ViaProxy-CommandAPI][DEBUG]` entries report when the backend Declare Commands packet is seen, the protocol and payload size, registered and permission-visible command roots, codec/merge outcomes, and command dispatch results. Unsupported parser diagnostics include the parser identifier and node index. Command argument text is deliberately not logged, so authentication arguments and other command parameters are not written to the log.

Disable diagnostics by removing the JVM property. No command behavior is changed by enabling this flag.

## Build

Requires JDK 17.

```bash
gradle clean build
```

## Current milestones

1. **Command model and registry** — implemented.
2. **Runtime service and session API** — login registration, disconnect cleanup, listener teardown, and backend endpoint change tracking implemented; logical server aliases can be supplied by consumers.
3. **Brigadier command-tree synchronization** — protocol-neutral graph model, CommandSpec-to-Brigadier factory, safe index-remapping merger, strict limited-allowlist payload codec, and standard-handler `S2C_COMMANDS` runtime injection implemented; broader parser coverage and real-client compatibility tests remain.
4. **Command dispatch and completion** — dispatcher, incoming command packet routing, and local tab-completion responses implemented; real client compatibility tests remain.
5. **Protocol compatibility and lobby/backend transition tests** — implementation groundwork is in place, but no real packet-level integration tests have been run yet.

This project remains early development. Command execution and local suggestions are now wired for registered command roots, but real ViaProxy/client testing, parser coverage across popular backend command trees, and lobby/backend transition verification are still required before production use.
