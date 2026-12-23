# Celerant Vivecraft player guide

Celerant Vivecraft is an addon that drives a [Celerant](https://github.com/westernbear/celerant) VRM avatar from Vivecraft. Use Minecraft Java **26.3** and **Java 25**.

## Install

1. Install **Celerant 1.6.0 or later** for your loader and its dependencies. Follow the [Celerant player guide](https://github.com/westernbear/celerant/blob/main/docs/README.md) to set up Fabric or NeoForge and load an avatar.
2. Put `Celerant-Vivecraft-Fabric-*.jar` (Fabric) or `Celerant-Vivecraft-NeoForge-*.jar` (NeoForge) in your `mods` folder.
3. Optional VR support: install [Vivecraft 26.3-1.3.19](https://github.com/Vivecraft/VivecraftMod/releases/tag/26.3-1.3.19) and Architectury API 22.1.7, then calibrate Vivecraft before entering a world.

## Use

- Load and enable an avatar with Celerant (`V` control center or `/celerant vrm load avatar.vrm` then `/celerant vrm avatar true`).
- Enter VR. The addon picks up Vivecraft's headset, controllers, and any waist/foot/elbow/knee trackers it reports.
- Check the mode with `/celerantvivecraft status` and turn tracking off or on for the session with `/celerantvivecraft tracking false` / `true`.
- Device smoothing is on by default; toggle it with `/celerantvivecraft filter true|false`.
- Optional learned motion completion: run `scripts/vr_mocap_helper.py` (see the repository README) and enable the link with `/celerantvivecraft sidecar true [sendPort] [listenPort]`.
- Adjust avatar size with `/celerant vrm scale`. Use Vivecraft's third-person mirror or switch to third person to see the full rig.

When tracking is lost (VR inactive or pose unavailable) the addon clears its pose override and Celerant's ordinary animation returns. Without Vivecraft installed the addon does nothing.

## Limits

Finger and face tracking, collision avoidance, and remote avatar tracking are not provided. An avatar with different proportions can miss targets rather than stretch its bones.
