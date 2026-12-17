# Celerant Vivecraft

Use a VRM avatar in **Minecraft Java 26.3** and move it with your Vivecraft headset and controllers. Add trackers for the waist and feet, or also elbows and knees. This is a standalone edition of [Celerant VRM](https://github.com/westernbear/celerant/tree/feat/minecraft-26.3), for **Fabric** and **NeoForge**.

[Downloads](https://github.com/westernbear/celerant-vivecraft/releases) · [Installation](docs/README.md) · [Report an issue](https://github.com/westernbear/celerant-vivecraft/issues) · [Changelog](CHANGELOG.md)

![Sendagaya Shino model from the upstream Celerant gallery](docs/images/example-shino-bsl.png)

*CC0 Sendagaya Shino in the upstream Celerant gallery, shown for VRM compatibility. This is not a headset-tracking screenshot. [Image and model credits](docs/images/README.md).*

## Setup

1. Use **Java 25** and pick one JAR for your loader from [GitHub Releases](https://github.com/westernbear/celerant-vivecraft/releases). Follow the [loader-specific install guide](docs/README.md) for MCglTF and other base dependencies. Remove the original Celerant JAR from this profile before installing this edition: the mod ID and avatar paths are intentionally compatible.
2. For VR, also install [Vivecraft 26.3-1.3.19](https://github.com/Vivecraft/VivecraftMod/releases/tag/26.3-1.3.19) and Architectury API 22.1.7 ([Fabric](https://modrinth.com/mod/architectury-api/version/BqvOgTp1) or [NeoForge](https://modrinth.com/mod/architectury-api/version/qsquQ3dx)). Calibrate Vivecraft before entering a world.
3. Put a humanoid VRM at `celerant/models/avatar.vrm`. Run `/celerant vrm load avatar.vrm`, wait for the load, then run `/celerant vrm avatar true`. Fabric users can also use the existing `V` menu.
4. `/celerant vrm tracking` shows the detected mode. Tracking defaults to on. Use `/celerant vrm tracking false` to disable it for the session and `/celerant vrm tracking true` to re-enable it. Adjust avatar size with `/celerant vrm scale` and use Vivecraft's third-person mirror to see the full rig.

| Mode | Vivecraft input |
| --- | --- |
| 3-point | Headset and controllers. The torso and legs are estimated. |
| 6-point | Adds waist and feet. The solver estimates elbow and knee bends. |
| 10-point | Adds elbow and knee positions to drive the bends. |

Manual poses have priority. If a waist or foot position is missing, tracking falls back to three points; if the head or a hand is missing, ordinary Celerant animation returns. Both VR mods are optional for desktop animation.

## Verification and limits

We ran 5,082 synthetic poses across 14 motion patterns and exercised two VRM models in live Minecraft clients on both loaders with NullVR. That tests render submission, retargeting and recovery, without a physical headset. Finger and face tracking, collision avoidance and remote avatar tracking are not provided. An avatar with different proportions can miss targets rather than stretch its bones. The existing Celerant multiplayer flow is unchanged.

## Building and releasing

Run the Java 25 Gradle wrapper with the matching MCglTF artifacts (26.3-2.5.4), as described in [CONTRIBUTING.md](CONTRIBUTING.md). GitHub CI runs the common JUnit tests and both loaders' builds and client GameTests. Releases use the JARs from a successful default-branch run at the exact release commit. This repo does not publish to Modrinth or CurseForge.

## Source and credits

This edition retains Celerant's original copyright and licensing notices. The Vivecraft integration was added on 2026-12-17; see [NOTICE.md](NOTICE.md), [CHANGELOG.md](CHANGELOG.md), and the [GNU AGPL-3.0-only license](LICENSE). The source at the release tag corresponds to the downloadable JARs.
