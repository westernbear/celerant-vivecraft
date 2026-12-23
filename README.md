# Celerant Vivecraft

Use a [Celerant](https://github.com/westernbear/celerant) VRM avatar in **Minecraft Java 26.3** and move it with your Vivecraft headset and controllers. Add trackers for the waist and feet, or also elbows and knees.

This is an **addon** for Celerant: it depends on the Celerant mod at runtime and compiles against `celerant-api`. It does not bundle or replace Celerant, so all Celerant features (toon shading, Warudo-style emotes, VMC/OSC mocap input, blueprints, virtual camera, and so on) come from Celerant itself.

[Downloads](https://github.com/westernbear/celerant-vivecraft/releases) · [Installation](docs/README.md) · [Report an issue](https://github.com/westernbear/celerant-vivecraft/issues) · [Changelog](CHANGELOG.md)

## Setup

1. Use **Java 25**. Install **Celerant 1.6.0 or later** for your loader (Fabric or NeoForge) and its dependencies as described in the [Celerant player guide](https://github.com/westernbear/celerant/blob/main/docs/README.md).
2. Add the matching `Celerant-Vivecraft-Fabric-*.jar` or `Celerant-Vivecraft-NeoForge-*.jar` to `mods`.
3. For VR, also install [Vivecraft 26.3-1.3.19](https://github.com/Vivecraft/VivecraftMod/releases/tag/26.3-1.3.19) and Architectury API 22.1.7. Calibrate Vivecraft before entering a world. Both VR mods are optional: without Vivecraft the addon stays idle and Celerant behaves normally.
4. Load and enable an avatar through Celerant (`V` menu or `/celerant vrm load avatar.vrm`, `/celerant vrm avatar true`). Tracking starts automatically when Vivecraft reports an active VR pose.

| Mode | Vivecraft input |
| --- | --- |
| 3-point | Headset and controllers. The pelvis and legs are estimated. |
| 6-point | Adds waist and feet. The solver estimates elbow and knee bends. |
| 10-point | Adds elbow and knee positions to drive the bends. |

Tracking loss clears the override and returns to ordinary Celerant animation; it re-engages when a valid pose arrives again.

```text
/celerantvivecraft status
/celerantvivecraft tracking true|false
/celerantvivecraft filter true|false
/celerantvivecraft sidecar true|false [sendPort] [listenPort]
```

## How it works

Every rendered frame the addon samples Vivecraft's interpolated VR pose, optionally smooths the raw world-space device samples with a One Euro filter (adaptive low-pass; reduces jitter at rest while keeping fast motions responsive), converts the device positions and rotations into the avatar's rendered model space (interpolated entity position, body rotation, and Celerant's scale), and runs an analytic two-bone IK solver against the avatar's real rest skeleton reported by `VrmAvatarHandle.rawSkeletonProfile()`. In three-point mode the procedural feet are planted in world space so stance feet do not skate. The solve is applied through `VrmAvatarHandle.setTrackingPose(...)` as parent-rest-space quaternion deltas plus a model-space hips translation, so Celerant keeps rendering the avatar, its spring bones, and its shaders; the headset is placed on the VRM first-person eye anchor (`eyeAnchorProfile()`).

## Motion-completion sidecar (optional)

`scripts/vr_mocap_helper.py` is an optional localhost sidecar that can replace the analytic lower body with a learned motion model:

- Enable it in game with `/celerantvivecraft sidecar true` (the addon sends world-space device poses to UDP 39600 and listens for heartbeats on 39601).
- Run `python scripts/vr_mocap_helper.py --engine passthrough` to verify the OSC/VMC plumbing, `--engine ardy` for NVIDIA ARDY (streaming, sparse end-effector constraints) or `--engine motionbricks` for NVIDIA MotionBricks (ONNX/TensorRT in-betweening). Model binaries are not shipped; see `docs/vr-mocap-research.md` for setup.
- While heartbeats arrive the addon stands down and the sidecar drives the avatar through Celerant's VMC receiver; when heartbeats stop the analytic solver takes over again.

## Verification and limits

The common test suite drives 14 motion patterns at 3, 6, and 10 points through the solver with forward-kinematics-generated targets and checks bone-length preservation, endpoint accuracy, pole/joint accuracy, eye-anchor placement, and frame-to-frame stability. `VrReplayBenchTest` adds a virtual-sensor replay benchmark in the style of the sparse VR tracking literature (5 mm / 0.5 degree sensor noise, MPJPE in cm, velocity error, foot skating) and `scripts/vr_replay_bench.py` emits the same replay format from the built-in corpus or AMASS sequences (smplx) and can stream device frames to a running addon over OSC. These are synthetic and dataset-driven tests, not physical headset measurements. Finger and face tracking, collision avoidance, and remote avatar tracking are not provided. An avatar with different proportions can miss targets rather than stretch its bones.

## Building

```bash
bash .github/scripts/fetch-celerant.sh   # downloads celerant-api + loader JARs for celerant_version
./gradlew buildAll
```

Pass `-PlocalCelerantApi=/path/to/celerant-api-26.3-1.6.0.jar` to override the API JAR. CI runs the common unit tests and both loader builds.

## Source and credits

This addon is distributed under [AGPL-3.0-only](LICENSE). See [NOTICE.md](NOTICE.md) for source and dependency notices. It is not an official Minecraft or Vivecraft release.
