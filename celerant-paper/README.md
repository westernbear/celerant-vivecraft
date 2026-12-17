# Celerant Paper plugin

Relays Celerant avatar ciphertext chunks, session keys, and locomotion parameter blobs so Fabric and NeoForge clients can share avatars on a Paper server.

## Important

- **Never stores plaintext VRM** — only opaque plugin-message bytes.
- Requires **Paper 26.3** and **Java 25**.
- Install it alongside the Celerant client mod. Clients without the mod ignore these channels.
- Avatar replacement is client-side; the relay is only needed for shared avatar visibility.

## Install

Download the Paper JAR from the [Modrinth Versions tab](https://modrinth.com/project/celerant/versions) and place it in the server's `plugins/` folder, then restart the server.

## Build

From the repository root:

```bash
./gradlew -p celerant-paper build
```

The JAR is written to `celerant-paper/build/libs/`.
