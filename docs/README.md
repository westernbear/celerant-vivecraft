# Celerant player guide

Use an existing VRM 0.x or 1.0 avatar in Minecraft Java. Start with [Fabric](#fabric) or [NeoForge](#neoforge), then [try the CC0 sample](#try-a-sample-avatar). See [troubleshooting](#troubleshooting) or the [developer API](../api/README.md) for integration.

## Install

Use Minecraft Java **26.3** and **Java 25**. Select your loader's player JAR under **Assets** on the [latest release](https://github.com/westernbear/celerant-vivecraft/releases). Place that JAR and the dependencies below in your instance's `mods` folder. The `celerant-api-*.jar` is a compile-time dependency for mod developers.

### Fabric

Set up [Fabric Loader 0.19.5 or later](https://fabricmc.net/use/installer/). Install `Celerant-Vivecraft-Fabric-*.jar` with these mods.

- [Fabric API 0.169.0+26.3](https://modrinth.com/mod/fabric-api/version/nhe4QKNC)
- [MCglTF 26.3-2.5.4 for Fabric](https://github.com/westernbear/MCglTF/releases/download/v26.3-2.5.4/MCglTF-Fabric-26.3-2.5.4.jar)
- [Iris 1.12.3 for Fabric 26.3](https://modrinth.com/mod/iris/version/fvZhQOqk) with [Sodium 0.9.4 for Fabric 26.3](https://modrinth.com/mod/sodium/version/WpLMZKBh)
- [OneConfig 1.11.2 for Fabric 26.3](https://modrinth.com/mod/oneconfig/version/bLwmVvHA) with [PolyCompose 3.1.5](https://modrinth.com/mod/polycompose/version/m4uSNYKb) and [Fabric Language Kotlin 1.14.4](https://modrinth.com/mod/fabric-language-kotlin/version/5gm6MHc3)

Fabric requires Iris and OneConfig for startup. You can leave ShaderPacks disabled when loading an avatar.

1. Enter a world and press `V` to open the **Celerant VRM** control center.
2. Under **VRM model**, choose a self-contained `.vrm` file and select **Load selected VRM**.
3. Enable **Replace local player** under **Avatar**. Switch to third person with `F5` to see your model. Use **Unload VRM** to restore your vanilla player.

### NeoForge

Set up [NeoForge 26.3.0.119 or later for Minecraft 26.3](https://projects.neoforged.net/neoforged/neoforge) and install `Celerant-Vivecraft-NeoForge-*.jar` with [MCglTF 26.3-2.5.4 for NeoForge](https://github.com/westernbear/MCglTF/releases/download/v26.3-2.5.4/MCglTF-NeoForge-26.3-2.5.4.jar).

For optional Iris toon shading, add [Iris 1.12.3 for NeoForge 26.3](https://modrinth.com/mod/iris/version/FXnlSFOS) and [Sodium 0.9.4 for NeoForge 26.3](https://modrinth.com/mod/sodium/version/oDyChBjA).

1. Put a self-contained `.vrm` named `avatar.vrm` in `celerant/models/` under your Minecraft instance directory. Create the folder if needed.
2. Enter a world and run both commands.

   ```text
   /celerant vrm load avatar.vrm
   /celerant vrm avatar true
   ```

3. Switch to third person with `F5` to see your model. Use `/celerant vrm unload` to restore your vanilla player, or `/celerant vrm here` to place a preview at your position.

Both quickstarts change the player model on your client. Separate multiplayer avatar sharing requires a Celerant client (Fabric or NeoForge) and a server running the [Celerant Paper relay](../celerant-paper/README.md).

## Vivecraft tracking

For optional VR tracking, install matched Vivecraft and Architectury API releases and calibrate in Vivecraft. See the [Vivecraft setup and modes](../README.md#setup). Use this edition in place of upstream Celerant.

## Try a sample avatar

[Download Sendagaya Shino](https://opengameart.org/sites/default/files/sendagaya_shino.zip), extract the ZIP, and use the `.vrm` in the quickstart for your loader. Rename it to `avatar.vrm` if you follow the NeoForge commands above. Models by the VRoid Project, released under [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). [Official model terms](https://vroid.pixiv.help/hc/en-us/articles/4402614652569-Do-VRoid-Studio-s-sample-models-come-with-conditions-of-use) · [Download mirror and attribution](https://opengameart.org/content/vroid-studio-cc0-models)

![Sendagaya Shino in third person with BSL 10.1.9 and the genshin toon style](images/example-shino-bsl.png)

The gallery uses an active Iris ShaderPack and the genshin toon style. The first-avatar steps work with the extracted VRM. See [capture details](images/README.md) and [sidecar tools](examples/sendagaya-shino/README.md) for customizing its materials.

## Troubleshooting

- **Minecraft stops during startup.** Check Java 25 and match all JARs to Minecraft 26.3 and the same loader. Remove duplicate or older Celerant and MCglTF JARs from the instance's `mods` folder.
- **The Fabric control center stays closed.** Enter a world and check the `V` binding in Minecraft Controls or OneConfig's keybinds. Once open, **Runtime status** shows the loaded model and ShaderPack.
- **The model loads but the player stays vanilla.** Enable **Replace local player** or run `/celerant vrm avatar true`, then check in third person. Use a self-contained VRM with a humanoid rig. [Model requirements](../README.md#model-compatibility)
- **A problem persists.** [Report it with your loader, mod versions, and reproduction steps](https://github.com/westernbear/celerant-vivecraft/issues/new?template=bug.yml).
