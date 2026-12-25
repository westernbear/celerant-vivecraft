Vivecraft full-body tracking addon for Celerant VRM. Play as your own VRM avatar in Minecraft Java 26.3 on Fabric or NeoForge and move it with your Vivecraft headset, controllers and body trackers.

**This is an addon for Celerant.** It requires Celerant 1.6.0 or later for your loader, is tested with 1.7.0, and does not bundle or replace Celerant. Toon shading, emotes, VMC/OSC mocap input, blueprints and the virtual camera come from Celerant itself.

![An avatar waves and cheers, driven by three and by ten tracked points](https://raw.githubusercontent.com/westernbear/celerant-vivecraft/main/docs/images/tracking.webp)

Left: a headset and two controllers. Right: waist, elbows, knees, and feet as well. The blue dots are the tracked points, and the solver of this addon finds the rest of the body.

*The points in this clip are simulated. They come from a generated motion, not from a headset. Avatar: Sendagaya Shino, VRoid Project sample, [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/).*

![A default Minecraft player turns into a VRM avatar](https://raw.githubusercontent.com/westernbear/celerant/feat/minecraft-26.3/docs/images/hero.webp)

![The same avatar with BSL alone and in the three toon styles of Celerant](https://raw.githubusercontent.com/westernbear/celerant/feat/minecraft-26.3/docs/images/styles.webp)

*Your avatar and its look come from Celerant. [More pictures](https://github.com/westernbear/celerant#readme)*

## What it does

- Tracks your VRM avatar from Vivecraft's headset, controllers and optional waist, feet, elbow and knee trackers.
- Solves the pose with an analytic two-bone IK solver calibrated to the avatar's real rest skeleton and first-person eye anchor, so the headset sits on the model's eyes and bone lengths are preserved.
- Smooths tracker input with a One Euro filter (on by default) and plants stance feet in world space so they do not slide in three-point mode.
- Updates once per rendered frame with the interpolated entity position and body yaw.
- Falls back to ordinary Celerant animation when VR is inactive or tracking is lost.

## Requirements

- Minecraft Java 26.3 and Java 25.
- [Celerant](https://modrinth.com/mod/celerant) 1.6.0 or later for Fabric or NeoForge, with its dependencies.
- Optional VR: [Vivecraft 26.3-1.3.19](https://github.com/Vivecraft/VivecraftMod/releases/tag/26.3-1.3.19) and [Architectury API 22.1.7](https://modrinth.com/mod/architectury-api). Without Vivecraft the addon stays idle and Celerant behaves normally.

### Fabric dependencies

Install `Celerant-Vivecraft-Fabric-*.jar` alongside [Celerant](https://modrinth.com/mod/celerant) Fabric and:

- [Fabric API](https://modrinth.com/mod/fabric-api)
- [Iris](https://modrinth.com/mod/iris) with [Sodium](https://modrinth.com/mod/sodium)
- [OneConfig](https://modrinth.com/mod/oneconfig)
- [MCglTF](https://modrinth.com/mod/mcgltf-with-vrm) in the version your Celerant asks for: 26.3-2.6.0 or later for Celerant 1.7.0

### NeoForge dependencies

Install `Celerant-Vivecraft-NeoForge-*.jar` alongside [Celerant](https://modrinth.com/mod/celerant) NeoForge and its dependencies. Iris and Sodium are optional and only needed for toon shading with a ShaderPack.

## Installation

1. Install Celerant 1.6.0 or later for your loader and follow its player guide to load and enable an avatar.
2. Put `Celerant-Vivecraft-Fabric-*.jar` or `Celerant-Vivecraft-NeoForge-*.jar` in your `mods` folder.
3. For VR, install Vivecraft and Architectury API, then calibrate Vivecraft before entering a world.
4. Enter VR. Tracking starts automatically when Vivecraft reports an active VR pose. Switch to third person with F5 or use Vivecraft's third-person mirror to see the full rig.

## Tracking modes

| Mode | Vivecraft input |
| --- | --- |
| 3-point | Headset and controllers. The pelvis and legs are estimated. |
| 6-point | Adds waist and feet. The solver estimates elbow and knee bends. |
| 10-point | Adds elbow and knee positions to drive the bends. |

## Commands

```text
/celerantvivecraft status
/celerantvivecraft tracking true|false
/celerantvivecraft filter true|false
/celerantvivecraft sidecar true|false [sendPort] [listenPort]
```

## Optional motion-completion sidecar

`scripts/vr_mocap_helper.py` is a user-run localhost helper that can replace the analytic lower body with a learned motion model. Enable the link with `/celerantvivecraft sidecar true`. While heartbeats arrive the sidecar drives the avatar through Celerant's VMC receiver; when they stop the analytic solver takes over again. Engines: `passthrough` (plumbing check), `ardy` (NVIDIA ARDY) and `motionbricks` (NVIDIA MotionBricks). Model binaries are not shipped and must be installed separately.

## Verification and limits

The test suite drives 14 motion patterns at 3, 6 and 10 points through the solver and checks bone-length preservation, endpoint accuracy, joint/pole accuracy, eye-anchor placement and stability. A virtual-sensor replay benchmark with 5 mm / 0.5 degree sensor noise reports MPJPE, velocity error and foot skating. These are synthetic and dataset-driven tests, not physical headset measurements.

Finger and face tracking, collision avoidance and remote avatar tracking are not provided. An avatar with different proportions can miss targets rather than stretch its bones.

## Troubleshooting

- Celerant is missing or too old: install Celerant 1.6.0 or later for the same loader.
- Status shows `Vivecraft missing`: install Vivecraft 26.3-1.3.19 and Architectury API 22.1.7.
- Status shows `VR inactive` or `pose unavailable`: start VR in Vivecraft and calibrate it before entering a world.
- Avatar does not move: load and enable an avatar in Celerant and check `/celerantvivecraft tracking true`.
- Sidecar stays `waiting`: run `scripts/vr_mocap_helper.py` and check ports 39600 and 39601 are free.

## Links

- Source code: https://github.com/westernbear/celerant-vivecraft
- Player guide: https://github.com/westernbear/celerant-vivecraft/blob/main/docs/README.md
- Changelog: https://github.com/westernbear/celerant-vivecraft/blob/main/CHANGELOG.md
- Issue tracker: https://github.com/westernbear/celerant-vivecraft/issues
- Celerant VRM: https://github.com/westernbear/celerant
- VR mocap research notes: https://github.com/westernbear/celerant-vivecraft/blob/main/docs/vr-mocap-research.md

## License and credits

Celerant Vivecraft is licensed under AGPL-3.0-only. It is an addon for Celerant by westernbear and contributors; earlier releases were a standalone edition.

- Sample avatar: Sendagaya Shino by the VRoid Project, CC0 1.0.
- Minecraft, Celerant, Vivecraft, Architectury API, MCglTF, Iris, Sodium and OneConfig are separate dependencies with their own licenses.
- Not affiliated with Mojang, Microsoft, pixiv, VRoid, Vivecraft or any ShaderPack author.
