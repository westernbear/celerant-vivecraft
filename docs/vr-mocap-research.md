# VR mocap research: Warudo, Kimodo-family motion models, and hardware-free validation

Research notes for the Celerant Vivecraft addon (2026-12-22). This document records what was
investigated, what was implemented, and what remains a design.

## 1. Warudo capabilities

Sources: [Warudo Handbook](https://docs.warudo.app/docs/) (Introduction, Motion Capture, Assets,
Blueprints, Modding, Scripting), Warudo product page, and community setup guides.

| Area | Warudo | Celerant 1.6.0 (runtime dependency of this addon) |
| --- | --- | --- |
| Avatars | VRM 0.x/1.0, `.warudo` Unity character mods | VRM 0.x/1.0 via MCglTF |
| Shading | MToon, lilToon, Poiyomi; NiloToon volume (Pro); post-processing volume (bloom, AO, DOF, LUT, ACES tonemapping, chromatic aberration, film grain, motion blur, Panini, split toning, white balance, vignette) | Iris ShaderPack-compatible Celerant toon pipeline (Genshin/ZZZ/Endfield styles, face SDF, ramps, rim, outlines); Minecraft owns the rest of the post stack |
| Mocap | Optical, MediaPipe, OpenSeeFace, iFacialMocap, Leap, SteamVR, VMC, mocopi, Rokoko, Xsens, Virdyn, Noitom, StretchSense, MotionBuilder, Vicon, OptiTrack, Chingmu; mocap smoothing | VMC/OSC UDP receiver with rest calibration (`docs/warudo-parity.md`), helper-process bridge design (`docs/mocap-bridge-design.md`); **this addon adds native Vivecraft VR device input** |
| IK | Body IK, Look-At IK | Analytic two-bone IK in this addon (3/6/10-point) and external tracking override in `celerant-api` |
| Physics | Pendulum, colliders, wind, Magica Cloth, Dynamic Bone | VRM spring bones (UniVRM Verlet), colliders, wind |
| Animation | 500+ idle clips, blending, motion recorder, emotes | Idle presets, procedural locomotion, one-shot emotes, motion record/play |
| Interaction | Blueprints (node graph), chat/redeem triggers, hotkeys, MIDI, Stream Deck | Blueprint rules + node editor, Twitch/YouTube chat and redeems, hotkeys |
| Output | NDI, Spout, virtual camera, chroma key, transparency | MJPEG virtual camera (`/celerant vcam`), camera actions |
| Extensibility | Unity Mod SDK, C# scripting | `celerant-api` (this addon is built on it) |

Non-portable desktop-renderer features (`.warudo` mods, C# scripts, NDI/Spout transports) stay out
of scope; Celerant's `docs/warudo-parity.md` tracks the mapping.

## 2. NVIDIA Kimodo family

| Project | Mode | Inputs | License | Fit for VR |
| --- | --- | --- | --- | --- |
| [Kimodo](https://research.nvidia.com/labs/sil/projects/kimodo/) | Offline kinematic diffusion (700 h optical mocap) | Text, full-body keyframes, sparse joint pos/rot, end-effector pos/rot, root waypoints/paths | Apache-2.0 (code/models on HF) | Best for **offline**: refine or in-between recorded clips with full-body constraints |
| [ARDY](https://research.nvidia.com/labs/sil/projects/ardy/) (SIGGRAPH 2026) | Real-time autoregressive streaming | Online text + long-horizon sparse joint positions/rotations, end-effector pos/rot, root trajectories | Apache-2.0 | Best **real-time** fit: HMD/controllers/trackers are exactly sparse end-effector constraints |
| [MotionBricks](https://nvlabs.github.io/motionbricks/) | Real-time in-betweening (ONNX, TensorRT, 30 Hz, ~2 ms latency) | 4 recent poses + up to 4 target poses on the 30-joint SOMA skeleton | Models usable commercially/non-commercially; TensorRT needs an NVIDIA GPU (tested on RTX 4090) | Easiest deployment, pose-to-pose; needs a retarget from VR constraints to target poses |

Academic baselines for sparse VR tracking (used to define "near mocap" targets): AvatarPoser
(ECCV 2022), AGRoL, HMD-Poser (CVPR 2024), SparsePoser, DragPoser. Published numbers on AMASS:
HMD-only 3-point HMD-Poser MPJPE 3.2-5.4 cm, HMD+3 IMUs 1.9-3.1 cm; analytic IK baselines
(FinalIK-style) are around 9-18 cm, which is why a learned prior helps.

### Ways to use Kimodo/ARDY/MotionBricks to complement VR

1. **Real-time full-body completion (ARDY, recommended).** Send the VR devices as sparse
   end-effector constraints (head, hands, waist, feet, optionally elbows/knees) and take the
   generated full body as the avatar pose. Lower body, spine and elbows become mocap-like instead
   of heuristics.
2. **Real-time in-betweening (MotionBricks).** Convert the VR constraints into target poses and
   let the ONNX model fill transitions; lower latency, TensorRT deployment, needs a pose retarget.
3. **Offline clip refinement (Kimodo).** Record with Celerant's motion recorder, then use Kimodo
   with full-body keyframes to denoise, complete, or extend the clip and import it back as a
   motion clip.
4. **Fallback chain.** Analytic solver (this addon) always runs; the sidecar overrides it when
   available and a timeout returns control to the analytic solve.

## 3. Hardware-free validation at hardware level

Physical headsets give no ground truth, so the literature validates sparse VR tracking by
replaying real optical mocap with virtual sensors:

- Take real mocap (AMASS SMPL sequences or the public BONES-SEED dataset on Hugging Face).
- Attach virtual HMD/controllers/trackers to head/hands/pelvis/feet joints and emit 6-DoF poses.
- Add sensor noise, dropouts, latency and calibration error models (HMD-Poser reports the
  synthetic-vs-real gap: MPJPE 4.75 cm synthetic vs 6.55 cm real for HMD+2 IMUs).
- Measure MPJPE (cm), MPJRE (deg), MPJVE (cm/s), jitter, hand/upper/lower/root errors against
  the mocap ground truth.

SteamVR's null driver can run without a headset but does not emulate tracking; Vivecraft's NullVR
and this repository's synthetic suite are the in-engine equivalent. The next verification step is
to replay AMASS/BONES-SEED through `VrFrame.create` with a noise model and report the metrics
above for the analytic solver and for the ARDY/MotionBricks sidecar on the same clips.

## 4. Calibration and sidecar architecture

Implemented in this addon:

- Calibration against the avatar's real rest skeleton (`rawSkeletonProfile`) and first-person eye
  anchor (`eyeAnchorProfile`) instead of approximate proportions.
- Model-space conversion using the rendered transform: interpolated entity position, body yaw and
  Celerant scale, updated once per rendered frame.
- 3-point pelvis height/tilt estimate from headset height and orientation; measured waist/feet and
  joint hints when trackers exist.
- One Euro device smoothing (`OneEuroFilter`, min cutoff 2 Hz, beta 1.5; `/celerantvivecraft filter`).
- World-space foot planting for the procedural three-point gait (`VrGait`; stance feet hold their
  landing point, swing feet ease forward by one stride).
- Localhost OSC link (`SidecarLink`, `/celerantvivecraft sidecar`) that sends world-space device
  poses to the sidecar and listens for its heartbeat; the analytic solver resumes on timeout.
- Replay benchmark (`VrReplayBenchTest`, `scripts/vr_replay_bench.py`). Measured on the in-repo
  corpus with 5 mm / 0.5 degree sensor noise (MPJPE cm; raw -> One Euro filtered):
  10-point upper 0.92 -> 2.53, feet 0.86 -> 2.38, velocity error 41.8 -> 9.2 cm/s;
  6-point upper 4.42 -> 4.99, feet 0.86 -> 2.37, velocity error 41.9 -> 9.7 cm/s;
  3-point upper 10.22 -> 10.45 (lower body is procedural). Planted stance foot skating drops from
  0.048 model units/frame (legacy step formula) to 0.000 with `VrGait`.

Sidecar (`scripts/vr_mocap_helper.py`, prototype-grade adapters):

```text
Vivecraft devices -> Celerant Vivecraft addon --OSC/UDP 39600--> vr_mocap_helper.py
    -> MocapEngine (ardy | motionbricks | passthrough) -> full-body joint rotations
    --VMC /VMC/Ext/Bone/Pos--> Celerant VMC receiver -> avatar pose
```

- `passthrough` forwards device rotations to matching bones and is self-tested without a model.
- `ardy` loads the SOMA streaming model (nv-tlabs/ardy), keeps the motion history, builds
  end-effector constraints from the VR devices, runs `autoregressive_step`, and decodes SOMA global
  rotations to VRM bones. It requires the ARDY checkout, CUDA PyTorch and a Hugging Face login for
  the gated text encoder. Constraint mask encoding depends on the installed ARDY version's
  `ardy.constraints` API; the adapter raises a clear error if the API differs from the reference
  demo (`compute_constraint_mask`).
- `motionbricks` uses the `GeneratedMotionPlayer` runtime API (SOMA ONNX/TensorRT) and converts
  sampled local SOMA transforms to global rotations for VMC. Exact VR end-effector retargeting onto
  SOMA target poses is left as the documented next step.
- The helper is optional, user-installed, listens on localhost only and ships no model binaries.
- Licensing: ARDY code is Apache-2.0 with model weights under the NVIDIA Open Model Agreement;
  MotionBricks code is Apache-2.0 with models under the NVIDIA Open Model Agreement.
- Not validated end-to-end here: ARDY/MotionBricks inference needs their environments, GPU models
  and (for ARDY) gated text-encoder access, which are not available in this workspace.
