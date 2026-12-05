# ViaProxy-CommandAPI

A shared command API for ViaProxy extensions.

The goal is to let independent ViaProxy plugins register Brigadier-style commands through one consistent API while preserving commands supplied by the backend and other extensions.

## Project status

**Early development — not ready for production use.**

The first milestone focuses on the public command model and deterministic command registration. The ViaProxy packet bridge, client command-tree synchronization, plugin-to-plugin service discovery, and protocol-version compatibility will be implemented only after their behavior has been verified against the targeted ViaProxy version.

## Design goals

- Register commands and nested subcommands from independent extensions.
- Support typed arguments and dynamic suggestions.
- Keep command execution separate from packet transport.
- Preserve backend command trees and unrelated plugin commands.
- Handle reconnects, lobby/backend transitions, and permission changes.
- Avoid requiring NekoGate, MusicPlay, or Login-Hall as dependencies.

## Compatibility target

- ViaProxy 3.4.x
- Java 17 bytecode target
- Build using JDK 17 or newer

## Development

```powershell
gradle clean build
```

## Planned modules

1. Public command model and registry.
2. ViaProxy runtime integration and service discovery.
3. Brigadier command-tree merge and synchronization.
4. Command packet dispatch and suggestions.
5. Migration examples for NekoGate and MusicPlay.

No command-tree packet behavior is considered validated until it has been tested in a real ViaProxy session with both lobby and backend transitions.
