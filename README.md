# Celerant Vivecraft

[![CI](https://img.shields.io/github/actions/workflow/status/westernbear/celerant-vivecraft/build.yml?branch=main&label=CI)](https://github.com/westernbear/celerant-vivecraft/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/westernbear/celerant-vivecraft)](https://github.com/westernbear/celerant-vivecraft/releases)
[![License](https://img.shields.io/github/license/westernbear/celerant-vivecraft)](LICENSE)
![Minecraft](https://img.shields.io/badge/Minecraft-26.3-informational)
![Java](https://img.shields.io/badge/Java-25-informational)
![Loaders](https://img.shields.io/badge/loaders-Fabric%20%7C%20NeoForge-informational)

Move your [Celerant](https://github.com/westernbear/celerant) VRM avatar with your Vivecraft headset and controllers. Add trackers for the waist and feet, or also elbows and knees.

**Celerant Vivecraft is an addon for Celerant.** It requires Celerant 1.6.0 or later on Fabric or NeoForge, is tested with 1.7.0, and does not bundle or replace it. Toon shading, emotes, VMC/OSC mocap input, blueprints, and the virtual camera come from Celerant itself.

![An avatar waves and cheers, driven by three and by ten tracked points](docs/images/tracking.webp)

Left: a headset and two controllers. Right: waist, elbows, knees, and feet as well. The blue dots are the tracked points, and the solver of this addon finds the rest of the body.

*The points in this clip are simulated. They come from a generated motion, not from a headset. Avatar: Sendagaya Shino, VRoid Project sample, [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/).*

![A default Minecraft player turns into a VRM avatar](https://raw.githubusercontent.com/westernbear/celerant/feat/minecraft-26.3/docs/images/hero.webp)

![The same avatar with BSL alone and in the three toon styles of Celerant](https://raw.githubusercontent.com/westernbear/celerant/feat/minecraft-26.3/docs/images/styles.webp)

*Your avatar and its look come from Celerant. [More pictures](https://github.com/westernbear/celerant#readme)*

## Contents

- [Features](#features)
- [Requirements](#requirements)
- [Installation](#installation)
- [Usage](#usage)
- [How it works](#how-it-works)
- [Motion-completion sidecar (optional)](#motion-completion-sidecar-optional)
- [Verification and limits](#verification-and-limits)
- [Troubleshooting](#troubleshooting)
- [Building from source](#building-from-source)
- [Links](#links)
- [License and credits](#license-and-credits)

## Features

- **3-point, 6-point and 10-point tracking** — headset and controllers drive the upper body; waist and feet trackers add measured hips and feet; elbow and knee trackers drive the bends. Missing trackers fall back gracefully.
- **Avatar-calibrated IK** — the solver uses the avatar's real rest skeleton and first-person eye anchor reported by `celerant-api`, and targets the rendered transform (entity position, body rotation, scale), so the headset sits on the model's eyes and bone lengths are preserved.
- **One Euro device smoothing** (on by default) — removes tracker jitter at rest while keeping fast motions responsive.
- **World-space foot planting** — stance feet stay planted while walking in three-point mode instead of sliding.
- **Per-frame updates** — tracking is applied once per rendered frame with the interpolated entity position and body yaw.
- **Tracking-loss fallback** — when VR is inactive or the pose is unavailable, the addon clears its pose override and ordinary Celerant animation returns.
- **Optional motion-completion sidecar** — a localhost OSC bridge to a user-run helper with NVIDIA ARDY and MotionBricks engine adapters; the analytic solver resumes automatically if the sidecar stops.

## Requirements

| | |
| --- | --- |
| Minecraft | Java 26.3 |
| Java | 25 |
| Loader | Fabric Loader 0.19.5+ or NeoForge 26.3.0.119+ |
| Required mod | [Celerant](https://github.com/westernbear/celerant) 1.6.0 or later for your loader, with its dependencies |
| Optional VR | [Vivecraft 26.3-1.3.19](https://github.com/Vivecraft/VivecraftMod/releases/tag/26.3-1.3.19) and Architectury API 22.1.7 |

Without Vivecraft the addon stays idle and Celerant behaves normally.

## Installation

1. Use **Java 25**. Install **Celerant 1.6.0 or later** for your loader and its dependencies as described in the [Celerant player guide](https://github.com/westernbear/celerant/blob/main/docs/README.md).
2. Download `Celerant-Vivecraft-Fabric-*.jar` or `Celerant-Vivecraft-NeoForge-*.jar` from [Releases](https://github.com/westernbear/celerant-vivecraft/releases) and put it in your `mods` folder.
3. For VR, also install Vivecraft 26.3-1.3.19 and Architectury API 22.1.7. Calibrate Vivecraft before entering a world.
4. Load and enable an avatar through Celerant: press `V` for the control center, or run `/celerant vrm load avatar.vrm` then `/celerant vrm avatar true`.
5. Enter VR. Tracking starts automatically when Vivecraft reports an active VR pose. Use Vivecraft's third-person mirror or switch to third person (`F5`) to see the full rig.

## Usage

| Mode | Vivecraft input |
| --- | --- |
| 3-point | Headset and controllers. The pelvis and legs are estimated. |
| 6-point | Adds waist and feet. The solver estimates elbow and knee bends. |
| 10-point | Adds elbow and knee positions to drive the bends. |

All commands are client-side and work on Fabric and NeoForge:

```text
/celerantvivecraft status
/celerantvivecraft tracking true|false
/celerantvivecraft filter true|false
/celerantvivecraft sidecar true|false [sendPort] [listenPort]
```

- `status` shows the Vivecraft state, solver mode, smoothing, and sidecar state.
- `tracking false` disables tracking for the session; `true` re-enables it.
- `filter` toggles One Euro device smoothing.
- `sidecar` toggles the optional motion-completion link and its localhost ports.

## How it works

Every rendered frame the addon samples Vivecraft's interpolated VR pose, optionally smooths the raw world-space device samples with a One Euro filter, converts them into the avatar's rendered model space (interpolated entity position, body rotation, and Celerant's scale), and runs an analytic two-bone IK solver against the avatar's real rest skeleton from `VrmAvatarHandle.rawSkeletonProfile()`. In three-point mode the procedural feet are planted in world space so stance feet do not skate. The solve is applied through `VrmAvatarHandle.setTrackingPose(...)` as parent-rest-space quaternion deltas plus a model-space hips translation, so Celerant keeps rendering the avatar, its spring bones, and its shaders; the headset is placed on the VRM first-person eye anchor (`eyeAnchorProfile()`).

## Motion-completion sidecar (optional)

`scripts/vr_mocap_helper.py` is an optional user-run localhost sidecar that can replace the analytic lower body with a learned motion model:

1. Run `python scripts/vr_mocap_helper.py --engine passthrough` to verify the OSC/VMC plumbing without a model.
2. Choose `--engine ardy` for NVIDIA ARDY (streaming, sparse end-effector constraints) or `--engine motionbricks` for NVIDIA MotionBricks (ONNX/TensorRT in-betweening). Model binaries are not shipped; see [`docs/vr-mocap-research.md`](docs/vr-mocap-research.md) for setup.
3. In game, run `/celerantvivecraft sidecar true`. While heartbeats arrive the addon stands down and the sidecar drives the avatar through Celerant's VMC receiver; when heartbeats stop the analytic solver takes over again.

## Verification and limits

The common test suite drives 14 motion patterns at 3, 6, and 10 points through the solver with forward-kinematics-generated targets and checks bone-length preservation, endpoint accuracy, pole/joint accuracy, eye-anchor placement, and frame-to-frame stability. `VrReplayBenchTest` adds a virtual-sensor replay benchmark in the style of the sparse VR tracking literature (5 mm / 0.5 degree sensor noise, MPJPE in cm, velocity error, foot skating), and `scripts/vr_replay_bench.py` emits the same replay format from the built-in corpus or AMASS sequences (smplx) and can stream device frames to a running addon over OSC.

These are synthetic and dataset-driven tests, not physical headset measurements. Finger and face tracking, collision avoidance, and remote avatar tracking are not provided. An avatar with different proportions can miss targets rather than stretch its bones.

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| Game reports Celerant is missing or too old | Install Celerant 1.6.0 or later for the same loader. The addon does not bundle Celerant. |
| `/celerantvivecraft status` says `Vivecraft missing` | Install Vivecraft 26.3-1.3.19 and Architectury API 22.1.7. The addon stays idle without them. |
| Status says `VR inactive` or `pose unavailable` | Start VR in Vivecraft and calibrate it before entering a world. |
| Avatar does not move | Load and enable an avatar in Celerant (`/celerant vrm avatar true`), and check `/celerantvivecraft tracking true`. |
| Feet slide while walking | Keep smoothing and foot planting enabled (defaults). In 3-point mode the legs are estimated; waist and feet trackers give measured feet. |
| Sidecar stays `waiting` | Run `scripts/vr_mocap_helper.py` and check that ports 39600 (send) and 39601 (heartbeat) are free and not firewalled. |

## Building from source

Use Java 25. Fetch the Celerant API and loader JARs for the version pinned in `gradle.properties`, then build all modules:

```bash
bash .github/scripts/fetch-celerant.sh
./gradlew buildAll
```

Pass `-PlocalCelerantApi=/path/to/celerant-api-26.3-1.6.0.jar` to use a local API JAR. `buildAll` runs the common tests and both loader builds. See [CONTRIBUTING.md](CONTRIBUTING.md) for verification and release notes.

## Links

- [Installation and player guide](docs/README.md)
- [Changelog](CHANGELOG.md)
- [VR mocap research notes](docs/vr-mocap-research.md)
- [Modrinth description source](docs/modrinth.md) and [CurseForge description source](docs/curseforge.md)
- [Celerant VRM](https://github.com/westernbear/celerant) and its [player guide](https://github.com/westernbear/celerant/blob/main/docs/README.md)
- [Issue tracker](https://github.com/westernbear/celerant-vivecraft/issues)

## License and credits

Celerant Vivecraft is distributed under [AGPL-3.0-only](LICENSE). It is an addon for [Celerant](https://github.com/westernbear/celerant) by westernbear and contributors; earlier releases were a standalone edition. See [NOTICE.md](NOTICE.md) for source and dependency notices. Not an official Minecraft or Vivecraft release.
