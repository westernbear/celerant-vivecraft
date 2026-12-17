# Implementation run 2026-12-15 11:20 — P0/P1/P4

Continues `research-261215-1058`. The user said “진행” after the offer of P0 + P4 + P1/P2.

## Landed

**P0 — measurement toggle**
`common/.../toon/ToonShader.java`: `isEnabled()` reads
`celerant.testing.disableToonShader` on every call instead of a `static final`. The matrix can
really disable the toon pass again (commit `3399955` had broken it at 09:48 today).

**P1 — indexed avatar draw** (MCglTF working tree, `/tmp/opencode/mcgltf-src`)
- `RenderedGltfModel.Primitive.create`: removed the toon-only de-index block and the now-unused
  `deindex`/`sequentialIndices`/`SkinData.deindex` helpers.
- `RenderedGltfModel`: added per-scene model bounds (`sceneBounds`).
- `ToonShaderRenderer`: emits one vertex per unique vertex, caches one `USAGE_INDEX` buffer per
  index-array identity, binds it with `setIndexBuffer` and draws with `drawIndexed`; stale index
  buffers are kept for 2 s before closing, and all are closed with the renderer.
- `RenderedGltfScene`: carries the bounds.

**P4 — off-screen culling**
- Celerant `VrmRuntime.renderPlaced` tests a world-space AABB built from the local model bounds
  against `CameraRenderState.cullFrustum` before submitting; VRM0's 180° Y rotation is applied
  to the bounds centre.

**P2a — static-pose snapshot reuse**
- `RenderedGltfScene.submit(..., staticPose)` keeps `FrameSnapshots` across frames when a placed
  avatar stays in its rest pose, so node transforms, skin palettes and morph weights are not
  rebuilt. Celerant passes `staticPose = activeExpression == null`.
- `RenderedGltfModel.deform` skips the morph-target loop when every weight is zero and skips the
  16-float-per-joint skin-matrix comparison when the palette object is unchanged.

## Result (same model, derived)

| Quantity | Before | After |
|---|---:|---:|
| emitted / skinned vertices | 363,351 | 127,012 / 101,260 |
| upload per frame | 13.86 MiB | 4.85 MiB |
| deformation arrays | 12.9–13.9 MiB | 3.86 MiB |
| skinning | ≈57 MFLOP | ≈17 MFLOP |
| tiny `float[2]` allocations | 726,702 | 254,024 |
| morph arrays | 152.7 MiB | 92.6 MiB |
| idle morph checks | 4.28 M | 0 |
| static palette rebuild | 1,119 matrices/frame | reused |

## Validation

Three BSL 10.1.9 / Jingburger / 1280×720 / llvmpipe matrix runs, one fresh JVM each, memory
scope 9G/10G:

- `build/toon-evidence/BSL_v10.1.9-Y1Cgjwwv` (first, per-frame IBOs): hash intact,
  `patched_entity_programs=0/30`, pack active in all states, restored 1.000, toon signal true.
- `build/toon-evidence/BSL_v10.1.9-PNmFv9n1` (cached IBOs): same gates.
- `build/toon-evidence/BSL_v10.1.9-8ftK8xIP` (P2a): same gates, mesh intact.
- ON/OFF medians: 915.5/912.4, 942.6/866.6 and 933.3/855.2 ms (12 samples). The shaders-off
  baseline moved from ~90 ms in older evidence to 146–206 ms in these runs, so host load
  dominates and no real-GPU claim is made.
- `:common:test`, `:fabric:compileJava`, `:neoforge:compileJava` pass against the rebuilt jars.
- Previous jars backed up at `/tmp/opencode/mcgltf-baseline/`.

## Not done

P2b (resident-buffer reuse for the static upload) needs deferred emission; P3 (GPU skinning);
P5–P10. The culling branch was not exercised by the fixed-camera matrix. No real-GPU timing.


## Handoff machine (2026-12-15, Windows 11) - P2b landed

- Restored the MCglTF fork at e066565 from mcgltf.patch, rebuilt api/common/fabric jars into
  ~/.celerant/mcgltf, and updated mcgltf.patch with P2b (4 files, including ToonShaderMaterial.java).
- P2b - resident static vertex buffer: when staticPose is true, an unchanged DeformedGeometry plus
  index-array identity maps to one persistent USAGE_VERTEX buffer built with ByteBufferBuilder and
  BufferBuilder on the first frame. Later frames reuse its slice and skip emit, the staging copy,
  and StagedVertexBuffer.upload(). The expression gate stays: staticPose is only true when
  activeExpression == null; dynamic frames still use the staged path. Stale resident buffers close
  after 2 s and on renderer close.
- Jingburger was absent. The raw CC0 Sendagaya Shino example has no TANGENT and its mapped-normal
  materials fail MikkTSpace conflict checks, so the toon path skipped it (toon_signal=false). A
  temporary copy with per-vertex tangents added (ShinoToon.vrm) was used for the matrix run instead.
- Validation on Windows/RTX 4070 SUPER, BSL 10.1.9, fresh JVM: hash intact,
  patched_entity_programs=0/30, pack active in ON/OFF/restored, restored stability 1.000,
  toon_signal=true (50,354 px). ON/OFF medians 7.24/6.70 ms (12 samples, screenshot gate only).
  :common:test, :fabric:compileJava, :neoforge:compileJava pass. Evidence TSV:
  evidence/BSL_v10.1.9-ShinoToon-P2b.tsv; local-only full archive:
  build/toon-evidence/BSL_v10.1.9-ShinoToon-P2b/.
- Not done: P3 (GPU skinning), P5-P10, 300-sample real-GPU timing.


## Handoff machine (2026-12-15) - P3-P10 landed

- P3: vertex-stage GPU skinning via RGBA32F skin-data texel buffer (JOINTS/WEIGHTS addressed by
  gl_VertexIndex), per-skin std140 mat4 palette UBO (256 max joints, CPU fallback), inverse-
  transpose normals in vsh, lazy SkinPalette.normals(), sparse active morph targets. Bind-pose
  resident vertex buffers are reused for animated no-morph frames too.
- P5: removed depth prepass and depth snapshot; base pass writes depth + rim G-buffer (RGBA16F
  rim + RG16F rim params), bbox-scissored fullscreen rim composite samples ToonDepth directly,
  outlines draw after rim against completed base depth.
- P6: per-material pipeline variants with TOON_NO_SHADE/EMISSION/MATCAP/FACE/NORMAL/RIM/ALPHA/
  VERTEX_LIGHTMAP defines and cached pipelines.
- P7: scissor rim composite and resolve to accumulated projected primitive bounds; optional
  half-res rim not implemented.
- P8: bloom starts at 1/8 with 2 levels (4 fewer draws) and 2-tap upsample; RGBA8 HDR
  intermediate when bloom is disabled (tested by default bloom-off config).
- P9: persistent static material UBO per Material split from per-draw ToonDraw UBO; cached
  per-material texture views/samplers invalidated on closed views.
- P10: distance-based outline drop (celerant.toon.lodOutlineDistance, default 48 blocks) and
  tiny-primitive skip (celerant.toon.lodSmallPixels, default 1.5 px beyond 12 blocks).
- Celerant GameTest FrameTimeRecorder now supports CELERANT_MATRIX_SAMPLES /
  CELERANT_MATRIX_WARMUP env overrides (defaults 12/5).
- Validation: 300-sample BSL matrix with 30 warm-up, bloom off, ShinoToon.vrm: hash intact,
  patched_entity_programs=0/30, pack active all states, restored stability 1.000,
  toon_signal=true (46,077 px). ON median 5.18 ms (p95 7.45/p99 9.90), OFF 5.01 ms (p95 6.17/
  p99 6.69), shaders-off baseline 4.51 ms. Bloom-on fresh-JVM run also passed (46,035 px,
  ON 13.06 ms/OFF 6.76 ms, 12 samples). Evidence TSVs in evidence/.
- :common:test, :fabric:compileJava, :neoforge:compileJava pass against rebuilt jars.
- Patches refreshed: mcgltf.patch includes 9 files including toon_rim_composite.fsh;
  celerant.patch includes VrmRuntime.java, ToonShader.java, CelerantFabricClientGameTest.java.
- Not done: optional half-res rim (P7), representative 3-pack visual sign-off, true avatar-
  disabled baseline in matrix.


## Final follow-up (2026-12-15) - optional half-res rim + 3-pack sign-off

- P7 half-res rim: toon_rim_mask.fsh renders depth-rim mask into half-res RG16F target,
  toon_rim_composite.fsh upsamples bilinearly and multiplies full-res rim colour; mask pass
  scissored to half-res bbox, target cleared each frame.
- mcgltf.patch refreshed with 10 files including toon_rim_mask.fsh.
- Three-pack sign-off, one fresh JVM each, ShinoToon.vrm, bloom off:
  * BSL 10.1.9 (0BEA...A31D16): hash intact, patched=0/30, pack active all states,
    restored stability 1.000, toon_signal=true (45,946 px), ON/OFF 12.07/6.73 ms (12 samples).
  * Complementary Reimagined r5.10.1 (F404...5A928): hash intact, patched=0/30, all states,
    restored 1.000, toon_signal=true (35,004 px), ON/OFF 10.38/6.79 ms.
  * Complementary Unbound r5.10.1 (1E0F...759C4): hash intact, patched=0/30, all states,
    restored 1.000, toon_signal=true (42,302 px), ON/OFF 9.89/7.45 ms.
- Final 300-sample BSL run with half-res rim: ON 5.47 ms (p95 6.89/p99 7.56), OFF 5.12 ms
  (p95 6.34/p99 7.31), baseline 4.86 ms; toon_signal 46,056 px, all gates pass.
- Evidence TSVs in evidence/: BSL_v10.1.9-ShinoToon-P3-P10-300s.tsv, 3pack-BSL.tsv,
  3pack-Reimagined.tsv, 3pack-Unbound.tsv. Full archives in build/toon-evidence/3pack-* and
  3pack-BSL-300s-final.
- :common:test, :fabric:compileJava, :neoforge:compileJava pass.
