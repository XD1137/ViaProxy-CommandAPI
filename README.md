# ViaProxy-CommandAPI

A shared command API for ViaProxy extensions.

The goal is to let independent ViaProxy plugins register Brigadier-style commands through one consistent API while preserving commands supplied by the backend and other extensions.

## Project status

**Early development — not ready for production use.**

The first milestone contains a transport-independent command definition model and an owner-aware, thread-safe in-memory registry. The ViaProxy packet bridge, client command-tree synchronization, plugin-to-plugin service discovery, and protocol-version compatibility are not implemented yet.

## Design goals

- Register commands and nested subcommands from independent extensions.
- Support typed arguments and dynamic suggestions.
- Keep command execution separate from packet transport.
- Preserve backend command trees and unrelated plugin commands.
- Handle reconnects, lobby/backend transitions, and permission changes.
- Avoid requiring NekoGate, MusicPlay, or Login-Hall as dependencies.

## Current API example

```java
CommandRegistry registry = new SimpleCommandRegistry();

registry.register("MusicPlay",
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

The owner id is used for safe cleanup when an extension is disabled. Duplicate root names are rejected instead of silently replacing another plugin's command.

## Compatibility target

- ViaProxy 3.4.x
- Java 17 bytecode target
- Build using JDK 17 or newer

## Development

```powershell
gradle clean build
```

## Planned milestones

1. **Command model and registry** — in progress.
2. ViaProxy runtime integration and service discovery.
3. Brigadier command-tree merge and synchronization.
4. Command packet dispatch and suggestions.
5. Migration examples for NekoGate and MusicPlay.

No command-tree packet behavior is considered validated until it has been tested in a real ViaProxy session with both lobby and backend transitions.
