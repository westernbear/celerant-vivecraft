# Example images

Committed README images use only **CC0** VRM models. The repository does not
ship copyrighted character assets in `docs/images/`.

## Sendagaya Shino ShaderPack gallery (2026-12-16)

`example-shino-bsl.png`, `example-shino-reimagined.png`, `example-shino-unbound.png`,
and `example-shino-toon-off.png` are the representative gallery. They show
**Sendagaya Shino** (VRoid Project sample, CC0 1.0) with its derived v2 toon sidecar.
The same capture is used for `modrinth-icon.png` and `github-social-preview.png`.

- Model: [Sendagaya Shino, VRoid CC0 sample models](https://opengameart.org/content/vroid-studio-cc0-models)
  - License: [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/)
- ShaderPacks:
  - BSL 10.1.9 (SHA-256 `0bea0219...a31d16`)
  - Complementary Reimagined r5.10.1 (SHA-256 `f4044091...5a928`)
  - Complementary Unbound r5.10.1 (SHA-256 `1e0f191d...2759c4`)
  - Each was active in its own fresh Minecraft 26.3 / Iris 1.12.3 / MCglTF 26.3-2.5.4 / Celerant 1.3.3 process.
- Toon style/data: generated `Sendagaya_Shino.vrm.toon.json` + maps from
  `scripts/vrm_toon_assets.py`; test copy `ShinoToon.vrm` with per-vertex tangents added
  outside the repo for the mapped-normal materials.
- Capture: 2026-12-16, **2560x1440 (QHD)**, noon, clear weather, placed-avatar camera,
  Toon ON in `genshin` style (first three) and Toon OFF (last, BSL 10.1.9), lossless RGB PNG.
  MCglTF 26.3-2.5.4 renders character targets at 4x supersampling, so outlines and rim
  light are anti-aliased before the QHD resolve.
- Visual baseline: [UnityGenshinToonShader](https://github.com/kaze-mio/UnityGenshinToonShader) `Images/image_1.png`
- Capture run: Fabric GameTest with only `MCglTF-Fabric-26.3-2.5.4.jar` on the runtime classpath
  (also verifying the bundled API classes from the issue #5 fix).

### Time-of-day, motion, and day/night captures (2026-12-16)

`example-shino-times-of-day.png`, `example-shino-motion.gif`, and `example-shino-daynight.gif`
extend the gallery with the same **Sendagaya Shino** CC0 model, derived v2 toon sidecar,
tangent-augmented capture copy, and MCglTF 26.3-2.5.4 / Celerant 1.3.3, with BSL 10.1.9
active in a fresh Minecraft 26.3 / Iris 1.12.3 process. Toon ON, `genshin` style, clear weather.

- `example-shino-times-of-day.png`: 2560x1440 2x2 collage (1280x720 tiles downscaled from
  2560x1440 frames) at morning (tick 1000), noon (6000), sunset (12500), and night (15000),
  with labels added.
- `example-shino-motion.gif`: 25 frames at 80 ms (12.5 fps), 960x540, downscaled from 2560x1440
  captures of the local avatar in third person (3 idle frames, 16 walking frames, 6 jump frames)
  at noon.
- `example-shino-daynight.gif`: 12 frames across ticks 0, 2000, ..., 22000, 1280x720, 0.6 s per frame.
- `modrinth-icon.png` and `github-social-preview.png` were regenerated from the 2560x1440 BSL capture.
- Capture run: 2026-12-16, Fabric GameTest with the CC0 Shino example; all three ShaderPacks
  verified active with the source ZIP hash intact and `patched_entity_programs=0/30` in the
  accompanying matrix run.
