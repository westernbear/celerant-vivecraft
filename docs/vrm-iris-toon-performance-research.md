# VRM + Iris toon rendering: cost model and an adoption plan

Status: research note, 2026-12-15. The budget below is the pre-change baseline; P0/P1/P4
have since been implemented in the working tree and are recorded in §9. Every number is
labelled:

- **measured** — parsed from the shipped model, or read from code that runs;
- **derived** — arithmetic over measured values, with the formula shown;
- **estimate** — order-of-magnitude from op counts, explicitly not a timing claim;
- **primary** — a source that states the fact directly (code, spec, talk slide).

The earlier report at `docs/toon-render-optimization-research.md` was discarded at the user's
request and is not used here.

## 0. What this document establishes

1. The avatar is **de-indexed at load**: 127,012 unique vertices become 363,351. Every
   per-vertex operation after that is 2.86× larger than the mesh implies, and the morph-target
   arrays grow to **152.7 MiB**.
2. One frame of a *static placed* avatar still **re-emits and re-uploads 13.9 MiB of vertices**
   and rasterizes the avatar **three times** (depth prepass, base, outline), plus a full-screen
   post chain (31.6 MiB/frame at 720p, 71.2 MiB at 1080p, 284.8 MiB at 4K).
3. One frame of the *animated local* avatar adds **≈12.9–13.9 MiB of fresh float arrays,
   ≈57 MFLOP of CPU skinning, 4.28 M morph-weight checks, 1,119 palette matrices, and
   726,702 tiny `float[2]` allocations** — all on the render thread.
4. This is enough added work to explain a large FPS drop on integrated GPUs and modest CPUs,
   and it is paid even when the avatar is off-screen, static, or the toon composite is off.
5. Shipped games solve the same problem with indexed buffers, GPU skinning, culling/pausing,
   zero per-frame allocation, shader variants, and half-resolution composite effects. Celerant
   can adopt those for its **own** avatar draws; it cannot adopt the ones that require owning
   the pack's scene pipeline.
6. The current ON/OFF benchmark cannot measure the mod's cost: OFF switches to a second heavy
   avatar path, and in the current HEAD the test's OFF property is read once at class init and
   then ignored (see §3.4). A correct baseline is avatar-disabled vs avatar-enabled.

## 1. How a frame is built

The toon composite is a mod-owned renderer that runs *after* the pack finishes:

```
VrmRuntime.render()                                  common/.../VrmRuntime.java:333
 ├─ renderPlaced()                                   :341   (no frustum / distance test)
 │   └─ RenderedGltfModel.submit(sceneIndex, …)      :367
 └─ renderFirstPerson() / submitPlayer()             :373 / :259
     └─ submitPosed() → preparePose()                :404 / :453
         └─ RenderedGltfScene.submit()               mcgltf .../RenderedGltfScene.java:27
             └─ Primitive.submit()                   .../RenderedGltfModel.java:503
                 ├─ deform()                         :645   (CPU skinning + morphs)
                 └─ ToonShaderRenderer.queue()       .../ToonShaderRenderer.java:113
                     └─ emit()                       :264   (3 vertices per triangle)
IrisRenderingPipeline.finalizeLevelRendering() RETURN
 └─ Celerant IrisFinalPassMixin                       fabric/.../IrisFinalPassMixin.java:12
     └─ ToonShader.renderFinalPass()                 common/.../toon/ToonShader.java:35
         └─ ToonShaderRenderer.render()              :152
             ├─ depth prepass                        :175
             ├─ full-res depth snapshot              :186
             ├─ HDR pass (base + outline)            :187
             └─ post chain                            :194  (1 pass, or 11 with bloom)
```

The pack itself is untouched: `patched_entity_programs = 0/9` in the recorded matrix runs, and
the mod owns no G-buffer semantics. That boundary is correct and must stay.

## 2. The asset, measured

Parsed from `transformed_jingburger.vrm` (GLB JSON + binary chunk):

| Property | Value |
|---|---:|
| unique vertices | 127,012 |
| indices / triangles | 363,351 / 121,117 |
| primitives (draw units) | 35 |
| materials | 14 (11 OPAQUE, 3 MASK, 0 BLEND) |
| skins / skin joints | 10 / 1,119 |
| morph targets | **706** |
| images | 18 PNG, 216.9 MiB when decoded to RGBA8 with mipmaps |
| outline | generated profile enables it on 34 of 35 primitives (face off) |
| rim | generated profile enables it on every primitive (`rimIntensity` 0.18–0.45) |

Load-time conversion, `RenderedGltfModel.java:365-381`:

```java
positions = deindex(positions, 3, indices);
normals   = deindex(normals, 3, indices);
...
vertexCount = indices.length;
indices = sequentialIndices(vertexCount);
```

For every MToon material (all 14 here), the primitive is expanded before it is ever uploaded.
Consequences, **derived**:

| Quantity | Before de-index | After de-index | Factor |
|---|---:|---:|---:|
| vertices skinned / emitted per frame | 127,012 | 363,351 | 2.86× |
| deformed geometry allocated per animated frame | 4.85 MiB | 13.86 MiB | 2.86× |
| vertex bytes uploaded per frame (40 B format) | 4.85 MiB | 13.86 MiB | 2.86× |
| morph-target arrays retained | 92.6 MiB | **152.7 MiB** | 1.65× |
| static attribute arrays retained | ≈6.8 MiB | ≈19.4 MiB | 2.86× |

The 40-byte toon vertex format is `RGB32F position + RGBA8 color + RG32F uv0 + RG16_SINT back-uv
+ RG16_SINT tangent + RGBA8_SNORM normal + R32_UINT smooth-normal` (`ToonShaderRenderer.java:48`).
Smooth normals are smuggled through the `LineWidth` attribute.

Two claims in the discarded note do not survive this code: the mesh it treats as “indexed at
load, 127k vertices” is expanded to 363k before upload, and `StagedVertexBuffer` cannot draw a
custom index buffer (it always uses the engine's sequential indices). Those two corrections are
why the budget below is 2.86× larger than that note's.

## 3. The per-frame budget

### 3.1 CPU, animated local avatar

All of this runs inside `Primitive.submit` → `deform` → `emit`, on the render thread, once per
frame while the local avatar is active. `preparePose` runs every frame (`VrmRuntime.java:453`)
and breathing/sway/locomotion rewrite bone nodes, so the deform cache misses.

| Work | Count per frame | Source |
|---|---:|---|
| vertices processed | 363,351 (15 primitives have `JOINTS_0`; 339,327 of them are skinned × 4 influences) | `RenderedGltfModel.java:712-800` |
| matrix chains for the palette | 1,119 joints × (3 mat4 products + 3×3 inverse/transpose) | `:905-918` |
| palette object allocations | 1,119 `Matrix4f` + 1,119 `Matrix3f` | `:909-910` |
| morph-weight checks | **4,282,326** (19,554 de-indexed body vertices × 219 targets; only the body mesh is expression-bound) | `:727-730` |
| deformed arrays allocated | 13.86 MiB (`v·(3+3+4)·4`) | `:651-653` |
| texture-packed vertices emitted | 363,351 | `ToonShaderRenderer.java:264-292` |
| tiny `float[2]` allocations | 726,702 (2 per vertex, `octEncode`) | `ToonShaderVertexPacking.java:23` |
| `Math.round` calls in packing | ≈2.18 M (6 per vertex) | `ToonShaderRenderer.java:283-290` |
| bytes written to `BufferBuilder` | 13.86 MiB | `:288-291` |
| bytes copied into the staging buffer | 13.86 MiB | `StagedVertexBuffer.java:126-145` |
| bytes copied to the GPU vertex buffer | 13.86 MiB | `:146-148` |
| texture-manager lookups | ≈1,352 (13 per draw × 104 draws) | `ToonShaderRenderer.java:244-262` |
| 496-byte material UBO writes | 104 (35 base + 34 outline + 35 prepass) | `:223-225` |
| cache-validation float compares | 27,776 (1,736 joints × 16) | `RenderedGltfModel.java:688-697` |

Skinning arithmetic is **≈57 MFLOP/frame** (`339,327 × 4 × ~42` flops for position, normal and
tangent), plus a `sqrt` normalize per vertex and a tangent re-orthogonalization.

The deformation cache is keyed on both morph weights and skin matrices
(`RenderedGltfModel.java:646-648`). For the **placed** avatar, which is submitted in the rest
pose, the cache hits and the skinning/morph loops are skipped. Three costs survive: the palette
is still captured before the cache test (`:514-516`), so 1,119 matrices and 1,119 inverse
transposes are built every frame; `queue()` still re-emits every vertex; and `BUFFER.upload()`
still runs. Emission and upload are never skipped.

### 3.2 GPU, every frame

| Work | Count |
|---|---:|
| draw calls | 35 base + 34 outline + 35 prepass = **104** |
| vertex-shader invocations | 3 × 363,351 = **1,090,053** |
| `MinecraftLightmap` vertex samples | 1 per vertex per pass = **1,090,053** |
| `OutlineWidthTexture` vertex samples | 1 per outline vertex = **363k** (the second call is skipped when profiled) |
| body fragment samples | 11 + conditional (SceneDepth, Base, LightMap, Normal, Shade, Ramp, Matcap, Emission, Rim, ToonDepth×2) |
| face fragment samples | +FaceLightMap (1–2), FaceShadow, blush |
| alpha-test materials | +AlphaTexture (3 of 14 materials) |

Full-screen post traffic, **derived** from `ToonShaderPostProcess.java`:

| Resolution | depth copy (R+W) | HDR clear | resolve (R+R+W) | total/frame, bloom off |
|---|---:|---:|---:|---:|
| 1280×720 | 7.0 MiB | 7.0 MiB | 17.6 MiB | **31.6 MiB** |
| 1920×1080 | 15.8 MiB | 15.8 MiB | 39.6 MiB | **71.2 MiB** |
| 2560×1440 | 28.1 MiB | 28.1 MiB | 70.3 MiB | **126.6 MiB** |
| 3840×2160 | 63.3 MiB | 63.3 MiB | 158.2 MiB | **284.8 MiB** |

Bloom is off by default (`CelerantConfig.java:73`); when on, the chain is 11 fullscreen passes
starting at **½ resolution** and ending at 1/16 (`ToonShaderPostProcess.java:27,120-129,159-184`).

The HDR target is full-resolution `RGBA16_FLOAT` even with bloom off (`:252-255`). The depth
target and the sampled depth snapshot are both full resolution (`:112-118`). No pass uses
scissor (`grep scissor` finds only the vendored glTF technique model).

### 3.3 Why FPS drops

- **Static placed avatar** (the common “village NPC” case) pays, every frame: 363,351 emits,
  13.9 MiB CPU copy, 13.9 MiB bus copy, the 1,119-joint palette rebuild, 1.09 M vertex
  invocations, 104 draws, and 31.6 MiB (720p) to 284.8 MiB (4K) of post traffic. None of it can
  be skipped today.
- **Animated local avatar** adds the full CPU skinning and morph budget. A back-of-envelope
  **estimate** at 30–100 ns per emitted vertex gives **11–36 ms/frame** for emission alone;
  skinning and morph checks are the same order. That is a 60 fps budget or more before the
  pack draws anything. The exact split needs measurement (P0).
- The cost is **not** limited to the avatar's screen area: the resolve and depth snapshot are
  full-window operations, and `final` is by contract the window resolution (Iris docs).
- Turning the toon composite off is **not** a fast path: it switches to MCglTF's standard
  collector path, which emits **4 vertices per triangle** (484,468) and, with a pack active,
  loses the outline pass entirely (`RenderedGltfModel.java:537`). OFF can therefore be more CPU
  vertex work than ON, while looking wrong.
- With no pack active, the standard path emits base + outline, both at 4 vertices per triangle:
  **≈968k vertices/frame** for the animated avatar, on top of CPU skinning and morphs. The FPS
  drop is not an Iris-only problem; it exists without a ShaderPack too.
- The placed avatar is submitted even when the local avatar is disabled and even when it is
  outside the camera. `renderPlaced` has no frustum/distance test (`VrmRuntime.java:341-371`),
  so a placed prop pays the full budget from any camera angle.
- Non-render per-frame work is not the main cause: 18 spring joints, a small locomotion map, and
  a network broadcast throttled to 20 Hz (`CelerantNetworking.java:59-69`). The vertex budget
  above is two to three orders of magnitude larger.

### 3.4 What the current ON/OFF matrix actually measures

The matrix captures `on`, `off` and `restored` with the same pack and camera
(`CelerantFabricClientGameTest.java:1385-1395`). `off` sets the system property
`celerant.testing.disableToonShader` (`:2032-2040`), which `ToonShader.isEnabled()` reads **once
into a `static final` field at class initialization** (`ToonShader.java:9`). `CelerantConfig`
initializes that class during client startup (`CelerantConfig.java:114`), long before the matrix
runs. At HEAD, therefore, the runtime `System.setProperty` cannot change the toggle. The old
matrix evidence predates commit `3399955` (2026-12-15 09:48), which replaced the dynamic read
with the static field; that is why the December images show a real toon-off state and a current
run would not.

**Consequence:** any performance claim from a current ON/OFF matrix is comparing the same
renderer to itself. Even when the toggle worked, ON/OFF is a comparison of two avatar paths,
not a measure of the mod's cost. The missing baseline is **avatar disabled**.

### 3.5 Costs specific to VRM

- **Morph targets dominate memory.** 706 targets become 152.7 MiB of retained deltas after
  de-indexing. The VRM's 69 blend-shape groups bind only the body mesh (`mesh 10`, node 372), so
  the per-frame loop is 19,554 body vertices × 219 targets = 4.28 M checks. Only 75 of the body's
  657 targets are referenced by an expression, and none of the other 49 non-body targets are;
  that unused majority is dead weight in RAM. A sparse active-target list, half-float storage, or
  lazy decode of targets not referenced by any expression would remove most of the memory and the
  4.28 M checks. This is the largest single VRM-specific number in the budget.
- **Textures are the second memory block.** 18 PNGs decode to ≈217 MiB (RGBA8 + mips), larger
  than the static geometry and second only to the morph arrays. Several are 2048² and only a few
  are used per material. Atlas/compression or residency limits would help memory pressure,
  though not per-frame CPU.
- **Skins are small but numerous.** 10 skins / 1,119 joints; per-skin palettes fit a UBO. The
  cost is not the matrix count, it is rebuilding 1,119 matrices and 1,119 inverse-transposes per
  frame and then skinning 339k duplicated vertices with them.
- **Spring bones are not the problem.** 18 joints and 9 colliders, a few hundred distance tests
  per frame.

## 4. What shipped games do

The useful distinction is not “toon vs realistic”; it is **what owns the vertices and the
render targets**. Celerant owns its avatar geometry and its own post targets, so it can adopt
the first group. It does not own the pack's scene passes, so it cannot adopt the second.

### 4.1 Verified practices

| Practice | Game / engine | Primary source | What it buys |
|---|---|---|---|
| Unified culling + software occlusion; 500k candidates → tens of thousands; batching 3 ms Android / 1 ms PC | Arknights: Endfield | Unite Seoul 2026 talk, reported by [Inven](https://www.invenglobal.com/articles/24006/the-know-how-behind-arknights-endfield-seamlessly-implementing-fields-and-factories-with-unity) (secondary report) | No per-view visibility lists; only visible draws cost |
| Per-frame allocation ≈ 0 via one large descriptor buffer + dynamic offsets | Endfield | same | Removes allocator/GC pressure from the render loop |
| Custom ECS, C++ render graph, explicit passes/barriers | Endfield | same; [Apple developer report](https://developer.apple.com/news/?id=cpt08xv8) | Control over state changes and barriers |
| Character budget: 80k–100k polygons PC/PS5, 40k–50k mobile, four characters on screen | Endfield | [GCORES interview](https://gcores.com/articles/207170) | Content budget, not a runtime trick |
| GPU-side factory animation + GPU instancing | Endfield | GCORES | Moves per-object work off the CPU |
| Separate forward character pipeline; face dynamic lightmap | Genshin Impact | [GDC 2021 slides](https://media.gdcvault.com/GDC+2021/2021GDC+_+Haoyu+Cai+_+presentation+file.pdf) | Art control without paying the scene path |
| 8 shadow cascades, 5 updated per frame, all within 8 frames | Genshin Impact | [Unite Seoul 2020 slides](https://image.docswell.com/s/UnityJapan/KWRPQ5-210617-unity-dojo20211mihoyozhenzhongyi) | Amortises shadow cost |
| Quarter-resolution shadow mask; soft shadows only in the penumbra (2–2.6 ms → 1.3–1.7 ms) | Genshin Impact | same | Expensive term only where visible |
| Half-resolution AO with bilateral upsample | Genshin Impact | same | Halves the expensive target |
| LOD2 = 100% paused; pause animations; hide skinned meshes; LOD1 50% tick | Genshin Impact AI | [GDC 2021 AI talk](https://media.gdcvault.com/GDC+2021/20210528_+GDC21_shuo_presentation+_Final.pdf) | Off-screen/distant actors cost nothing |
| ~40k triangles, ~500 bones; data in vertex attributes; inverted hull | Guilty Gear Xrd | [GDC 2015 slides](https://web.archive.org/web/2023id_/https://www.ggxrd.com/Motomura_Junya_GuiltyGearXrd.pdf) | Budgets and per-vertex control instead of textures |
| Skin once, draw twice; distance/FOV-compensated outline width | Guilty Gear (CEDEC 2024) | [ASW CEDEC 2024](https://www.docswell.com/s/ASW_Academy/5LVY67-GG-Toonline-Eng) | One deformation for base+outline |
| ~40k polygons per character; face ≈ 1/3 of modelling | Honkai: Star Rail | [GDC 2025 slides](https://media.gdcvault.com/gdc2025/Slides/An_ChengNan_Honkai+Star+Rail.pdf) | Budget |
| Bloom mips 1/8, 1/4, 1/16, 1/32 | Honkai Impact 3rd | [Unite Tokyo 2018](https://docswell.com/s/UnityJapan/KWLQP5-unite-tokyo-20183rd) | Four fewer large fullscreen levels |
| One deferred toon pass at 60 fps native | Hi-Fi RUSH | [GDC 2024](https://www.youtube.com/watch?v=gdBACyIOCtc) | Single-pass stylisation, not a second renderer |
| GPU / GPUBatched mesh deformation; default is GPUBatched | Unity 6.2 | [MeshDeformation](https://docs.unity3d.com/6000.2/Documentation/ScriptReference/MeshDeformation.html) | Skinning on the GPU |
| Stop skinning off-screen; one SkinnedMeshRenderer; ≤4 influences | Unity 6.2 | [Skinned Mesh Renderer](https://docs.unity3d.com/6000.2/Documentation/Manual/class-SkinnedMeshRenderer.html) | Off-screen cost zero; bounded vertex work |
| Animator culling / cull-completely; URO at 15 Hz by distance | Unity / Unreal | [Animator](https://docs.unity3d.com/6000.2/Documentation/Manual/class-Animator.html), [URO](https://dev.epicgames.com/documentation/en-us/unreal-engine/animation-optimization-in-unreal-engine) | Update-rate budget |
| Fewer variants + SRP Batcher; strip variants | Unity 6.2 | [SRP Batcher](https://docs.unity3d.com/6000.2/Documentation/Manual/SRPBatcher.html), [variant stripping](https://docs.unity3d.com/6000.2/Documentation/Manual/shader-variant-stripping.html) | Less state change and compile/runtime cost |
| LOD groups, billboards, occlusion culling, mip streaming | Unity 6.2 | [LOD](https://docs.unity3d.com/6000.2/Documentation/Manual/class-LODGroup.html), [occlusion](https://docs.unity3d.com/6000.2/Documentation/Manual/occlusion-culling-getting-started.html), [streaming](https://docs.unity3d.com/6000.2/Documentation/Manual/TextureStreaming-introduction.html) | Distant/occluded work removed |
| `final` is always window resolution; no built-in normal buffer; no per-pass ms published | Iris | [final](https://raw.githubusercontent.com/IrisShaders/docs/main/src/content/docs/current/Reference/Programs/final.mdx), [buffers](https://raw.githubusercontent.com/IrisShaders/docs/main/src/content/docs/current/Reference/Buffers/overview.mdx) | The post-final composite is inherently full-window |

### 4.2 What transfers to Celerant

| Technique | Transfers? | Where it lands |
|---|---|---|
| Indexed mesh + one VBO/IBO | **Yes** — Celerant owns the avatar draws; `RenderPass.setIndexBuffer/drawIndexed` exist | MCglTF renderer |
| GPU skinning with a joint palette | **Yes** — own pipeline, own vertex shader | MCglTF renderer + shaders |
| Culling / off-screen pause / update throttle | **Yes** — submit is mod-side | Celerant `VrmRuntime` |
| Zero per-frame allocation | **Yes** — scratch arrays, persistent buffers | both |
| Fewer shader variants, material state grouping | **Yes** — 3 real feature combinations here | MCglTF |
| Half-resolution rim/bloom, scissor, 1/8 bloom start | **Yes** — own post targets | MCglTF post chain |
| Content budget / LOD / decimation | **Yes, at import** — 121k tris is above the shipped hero budget | asset pipeline |
| Separate character path, face mask, skin-once-draw-twice | Already present | keep |
| Pack shadow cascades, G-buffer, stencil, packed normal buffer | **No** — pack owns them | out of scope |
| Shadow atlases, per-light shadow strategy | **No** — Iris owns `shadow` | out of scope |

### 4.3 The Iris boundary

What can be optimized on the Iris side is narrow, and most of it is “do not make the pack do
more work”:

- The pack's `gbuffers`/`shadow`/`composite` chain is fixed. The mod does not patch entity
  programs (`patched_entity_programs=0/9`) and should not start: any extra pack variant is paid
  by every user of the pack.
- The toon pass runs after `final`, and `final` is by contract the window resolution. That makes
  the resolve and the depth snapshot inherently full-window; **scissor is the only way to shrink
  them** (P7).
- `bypass`/`isRenderingLevel` only affect the mod's own passes and cost a handful of static field
  writes per frame. They are not a performance lever; their real risk is fail-open when Iris
  renames the fields (`ToonShader.java:85-103`).
- Iris exposes depth (`depthtex*`), colour, noise and shadow buffers, but **no portable normal
  buffer** and no material ID. Screen-space outlines and material-aware edge detection cannot be
  built from the pack alone; the current inverted hull is the portable choice.
- The avatar is not in the pack's shadow maps, reflections or SSAO. That is a visual consistency
  issue, not a per-frame cost, and fixing it would add pack-side work, not remove it.
- Iris publishes no per-pass millisecond cost. Any “the pack costs X ms” table must be measured
  on the target machine; it cannot be sourced from the docs.

## 5. Adoption plan

Ranked by (bytes/ops removed) ÷ (gate risk × code size). Most of the work is in the MCglTF fork
(`/tmp/opencode/mcgltf-src`) and is consumed through the documented `-PlocalMcgltf*` props.

If the only goal is to recover FPS now: P0 (fix the OFF toggle so a measurement is possible),
then P4 (do not submit an off-screen avatar), then P1 (one persistent indexed buffer — it is the
foundation for P2), then P2 (do not re-upload a static avatar). Those four remove most of the
always-on cost without touching the toon look. P3 and P5–P8 are the deeper wins; P9–P10 are
secondary.

### P0 — Make the claim measurable (do first)

- Fix the OFF toggle: replace the `static final` property read with a dynamic read or have the
  harness call `ToonShader.setEnabled(false)`.
- Add an **avatar-disabled** baseline, plus placed-static, local-animated, toon-on and toon-off.
- Raise the recorder from 12 samples to ≥300 after 30 warm-up frames
  (`CelerantFabricClientGameTest.java:2633-2687`).
- Add GPU timestamps around the depth prepass, snapshot, HDR pass, resolve and bloom using
  `GpuDevice.createTimestampQueryPool` + `RenderPass.writeTimestamp` (the API already exists);
  surface the already-collected `ToonShaderRenderer.lastRenderNanos()`.
- Run one pack per fresh JVM under the AGENTS memory scope.

Metric: median/p95/p99 frame time and ms per stage, avatar-off vs placed vs local, at 720p and
1080p. Gate risk: none.

### P1 — Persistent indexed geometry buffer

Keep the 127,012-vertex arrays and the 363,351 indices; upload once into a persistent VBO+IBO;
draw with `setIndexBuffer` + `drawIndexed` instead of the sequential non-indexed draw at
`ToonShaderRenderer.java:232`. `StagedVertexBuffer` cannot carry a custom index buffer (it uses
the engine's auto-storage sequential indices, `StagedVertexBuffer.java:112-124`), so this needs
a small dedicated buffer, not an API tweak.

Removes: 2.86× of emit and upload, 3.86 MiB instead of 13.9 MiB of deformation arrays, and
60.0 MiB of retained morph arrays; gives the GPU a post-transform cache. Expected: the single
largest structural win.
Gate risk: low (same triangles) — verify parity with the existing screenshot gate.

### P2 — Generation-keyed update

Track a deform/geometry generation (including the palette). When it has not changed (placed
avatar in rest pose), skip palette capture, `emit` and the upload, and draw the resident buffer
again. Today the placed avatar rebuilds the palette and re-emits/re-uploads 13.9 MiB every frame
for no new data.

Removes: the entire static-avatar vertex cost. Gate risk: low; needs an explicit stale-buffer
test (frozen limbs are the failure mode).

### P3 — GPU skinning + sparse morphs

Move the 4-influence skin to the vertex stage: static bind-pose VBO, joint/weight attributes
(add `JOINTS_0`/`WEIGHTS_0` to the 40-byte format, ≈12 bytes more per vertex), palette in a
uniform buffer (`198 × 64 B = 12.7 KiB` per skin here, 71.6 KiB/frame for all skins). Keep morphs
on the CPU only when weights change and only for the active targets; do not loop 219 targets per
vertex when all weights are zero. This is a P1-dependent change: GPU skinning without indexed
vertices still uploads 363k duplicated vertices.

Removes: ≈57 MFLOP, 13.9 MiB/frame of arrays and upload, 4.28 M checks, 1,119 palette matrices.
Gate risk: high (morph + skin parity); land behind a pixel-parity toggle.

### P4 — Visibility gating

Frustum/distance/screen-bounds test for the placed avatar and each primitive; skip submit,
deform and spring updates when hidden. There is no such test anywhere today
(`VrmRuntime.java:341-371`). This is the Genshin “pause animations / hide skinned meshes” and
Unity “Update When Offscreen” policy, applied to a mod-owned actor.

Removes: 100% when off-screen. Gate risk: medium (pop-in); test with the camera sweep.

### P5 — Move rim to a post pass, then remove the depth prepass

The prepass has two jobs, not one: it gives outlines a complete depth to be occluded by, and it
is the source of the full-res `ToonDepth` snapshot that the base fragment shader reads for rim
occlusion. It cannot simply be deleted while rim stays in the base pass.

Do this instead: draw all opaque base primitives, then evaluate rim in a depth-reading pass
(scissored to the avatar bbox, optionally half-res — P7), then draw all outlines. Base depth is
complete before the rim pass, and complete again before the outlines; the prepass and the
full-resolution snapshot both disappear. That removes a 363k-vertex rasterization, its depth
clear and a full-res copy, at the cost of one bbox-scissored depth sample pass.

Gate risk: medium (rim occlusion and outline ordering); verify silhouette, internal lines, rim
and 4× crops.

### P6 — Define variants instead of runtime branches

Compile per-combination variants for the three real cases in this model (body/non-metal,
face, metal), plus pass variants:

- profiled body: drop `ShadeTexture` (result discarded), `EmissionTexture` (zero), face maps;
- non-metal: drop `MatcapTexture`;
- no authored normal map: drop `NormalTexture` (the fallback sample is constant);
- no-rim: drop both `ToonDepth` fetches and `RimTexture`;
- depth-only: for OPAQUE materials return before `BaseTexture`/`SceneDepth` sampling; MASK
  materials still need the alpha fetch;
- profiled: drop the per-vertex `MinecraftLightmap` sample.

The mechanism already exists (`withShaderDefine("TOON_SHADER_OUTLINE")` /
`TOON_SHADER_DEPTH_ONLY`). Removes 3–4 of 11 fragment samples on the common path and ≈1.09 M
vertex lightmap fetches. Gate risk: low if guards are exact; parity test.

### P7 — Scissor and half-resolution masks

Scissor the resolve and the depth copy to the union of the avatar's screen bounds; pixels outside
are already correct from the pack. At 4K this cuts the 284.8 MiB/frame post traffic to the avatar
bbox. Optionally evaluate the depth rim at half resolution and upsample, following Genshin's
quarter-res penumbra mask. Gate risk: low for scissor, medium for rim (thin silhouettes).

### P8 — Bloom and HDR format

Start the bloom pyramid at 1/8 (Honkai does) instead of 1/2; remove the two largest levels and
four draws. Use an RGBA8 HDR intermediate when bloom is off (emission above 1.0 clips; decide
with the colour gate). Gate risk: visual.

### P9 — Material and state caching

Split the 496-byte material uniform into per-material constants (written once per frame) and
per-draw matrices; cache texture views per material instead of ≈1,352 texture-manager lookups
per frame. Small, free, no gate risk.

### P10 — Budget and LOD

121,117 triangles is above Endfield's 80k–100k PC character budget, HSR's ~40k and GG's ~40k.
A VRM has no authored LODs, so the practical options are: decimate at import for a distance
LOD, disable outline/prepass beyond a distance, and skip small accessories. Gate risk: high
(silhouette quality); measure before adopting.

### Not worth doing

- Screen-space outlines through the pack: Iris exposes depth but no portable normal buffer.
- Stencil masks inside pack passes: not a documented contract.
- Half-resolution base shading: breaks the outline gate.
- Keying any behavior on pack name or archive hash: forbidden by `AGENTS.md`.

## 6. Measurement protocol

1. **States:** avatar disabled / placed static / local animated; toon on / off. Same camera, time,
   weather, pack, resolution. One pack per fresh JVM.
2. **Frame time:** ≥300 samples after 30 warm-up frames; report median, p95, p99 and 1% low.
   Keep the existing 12-sample matrix as a screenshot gate, not a performance number.
3. **Stage time:** GPU timestamp queries around prepass, snapshot, HDR, resolve and bloom; CPU
   `System.nanoTime` around `deform`, `emit`, `upload`, `resolve`. `lastRenderNanos()` already
   exists and has no consumer.
4. **CPU attribution:** JFR `jdk.ExecutionSample` (or async-profiler) over a fixed 30 s scene;
   confirm the share of `fillVertex`, `emitVertex`, `ToonShaderVertexPacking.octEncode`,
   `SkinPalette.capture`, `StagedVertexBuffer.upload`.
5. **Resolution sweep:** 720p / 1080p / 1440p / 4K to separate fixed full-screen cost from
   geometry/skinning. The post table in §3.2 predicts a linear-with-pixels term; this isolates it.
6. **Memory:** heap after load, retained morph arrays, decoded texture bytes, VBO/IBO sizes.
7. **Gates after every change:** ON/OFF/restored pixel parity, 4× crops, source ZIP hash,
   `patched_entity_programs=0`, pack active in all three states.

## 7. Limits and open questions

- No real-GPU timing was measured for this note. The machine is headless; the recorded matrix
  numbers are llvmpipe and self-declared non-representative (`README.md:143`). The ms estimates
  in §3.3 are op-count estimates, not measurements.
- The 152.7 MiB morph figure is the retained de-indexed arrays; peak load memory is higher
  because the parsed glTF model still holds its accessors during conversion.
- Whether `mcgltf-common` upstream GPU skinning ports cleanly onto the RenderPearl pipeline is
  unproven; the API has `drawIndexed`, `USAGE_INDEX` and uniform buffers, but no compute-write
  to vertex buffers. A vertex-stage skin is the portable path; compute skinning is desktop-only.
- The generated profile enables rim on every material, so the “dead rim” variant only applies to
  custom sidecars, not the default derivation.
- The 1,119 joints are spread over 10 skins; per-skin palettes fit a uniform buffer, but the
  largest skin (198 joints) is already 12.7 KiB, so a per-draw UBO is the simple choice.
- Only one model was measured. A typical VRM may have fewer morph targets and more BLEND
  materials; the ranking is driven by the structural facts (de-index, CPU skin, passes), not by
  this model's exact counts.
- Endfield's Unite Seoul 2026 talk is cited through a conference report, not the slide deck;
  exact numbers in that talk should be re-checked against the official recording if it appears.

## 8. Implementation status

Landed in the working tree on 2026-12-15:

| Item | Change | Files |
|---|---|---|
| P0 | `isEnabled()` reads the test property on every call, so the matrix can really turn toon off again | `common/.../toon/ToonShader.java` |
| P1 | Removed the toon-only de-index step; emit one vertex per unique vertex; cache one `USAGE_INDEX` buffer per index array; draw with `setIndexBuffer` + `drawIndexed` | `mcgltf RenderedGltfModel.java`, `ToonShaderRenderer.java` |
| P4 | Added scene bounds and a `Frustum.isVisible` test before a placed avatar is submitted | `mcgltf RenderedGltfModel.java`, `RenderedGltfScene.java`, Celerant `VrmRuntime.java` |
| P2a | Static placed avatars reuse node transforms, skin palettes and morph weights across frames; the palette-rebuild path is skipped when `staticPose` and no expression is active; the morph-target loop is skipped when every weight is zero | `mcgltf RenderedGltfScene.java`, `RenderedGltfModel.java`, Celerant `VrmRuntime.java` |
| P2b | Static placed avatars cache one persistent `USAGE_VERTEX` buffer per unchanged `(DeformedGeometry, indices)` pair; later frames queue draws against the resident slice and skip both `emit` and the staged upload. Still gated on `staticPose` (`activeExpression == null`); stale entries close after 2 s and on renderer close | `mcgltf RenderedGltfModel.java`, `RenderedGltfScene.java`, `ToonShaderMaterial.java`, `ToonShaderRenderer.java` |
| P3 | Vertex-stage GPU skinning: bind-pose vertex buffers are reused even for the animated local avatar when morphs are zero; JOINTS/WEIGHTS live in an `RGBA32F` texel buffer addressed by `gl_VertexIndex`, and per-skin palette `mat4` arrays live in a `std140` UBO (256 joints max; CPU fallback for more/complex skins). Normals use inverse-transpose in the vertex shader; morph application is sparse over active targets; lazy `SkinPalette.normals()` avoids computing unused CPU normal matrices on the GPU path | `mcgltf RenderedGltfModel.java`, `ToonShaderRenderer.java`, `toon_shader_entity.vsh` |
| P5 | Removed the depth prepass and full-res depth snapshot. Base pass writes depth itself and a rim G-buffer (RGBA16F rim colour + RG16F rim params), then a bbox-scissored fullscreen rim composite samples the completed depth directly with additive blending; outlines draw after the rim pass against the completed base depth | `mcgltf ToonShaderRenderer.java`, `ToonShaderPostProcess.java`, `toon_shader_entity.fsh`, `toon_rim_composite.fsh` |
| P6 | Shader variants per material define dead work away: `TOON_NO_SHADE`, `TOON_NO_EMISSION`, `TOON_NO_MATCAP`, `TOON_NO_FACE`, `TOON_NO_NORMAL`, `TOON_NO_RIM`, `TOON_NO_ALPHA`, and `TOON_NO_VERTEX_LIGHTMAP` for profiled materials; pipelines are cached per variant/format | `mcgltf ToonShaderRenderer.java`, `toon_shader_entity.{vsh,fsh}` |
| P7 | Rim composite and resolve are scissored to the union of projected primitive bounds; depth copy is gone with P5. Rim depth mask is evaluated at half resolution (`toon_rim_mask.fsh` into RG16F) and bilinearly upsampled in the full-res composite pass | `mcgltf ToonShaderRenderer.java`, `ToonShaderPostProcess.java`, `toon_rim_composite.fsh`, `toon_rim_mask.fsh` |
| P8 | Bloom pyramid starts at 1/8 with two levels (4 fewer bloom draws) and a two-tap upsample; when bloom is disabled the HDR intermediate is RGBA8 instead of RGBA16F, with matching pipeline variants | `mcgltf ToonShaderPostProcess.java`, `ToonShaderRenderer.java`, `toon_bloom_upsample.fsh` |
| P9 | Persistent per-material `USAGE_UNIFORM` buffer for the static 304-byte material block (split from the per-draw 208-byte `ToonDraw` block); cached per-material texture views/samplers with closed-view invalidation | `mcgltf ToonShaderRenderer.java`, shaders |
| P10 | Distance LOD: outlines are dropped beyond `celerant.toon.lodOutlineDistance` (default 48 blocks); primitives whose projected diameter is below `celerant.toon.lodSmallPixels` (default 1.5 px) and farther than 12 blocks are skipped | `mcgltf ToonShaderRenderer.java` |

Post-P1 budget, derived from the same model (pre-change values in brackets):

| Quantity | Before P1 | After P1 |
|---|---:|---:|
| unique vertices emitted / skinned | 363,351 | **127,012 / 101,260 skinned** |
| vertex bytes uploaded per frame | 13.86 MiB | **4.85 MiB** |
| deformation arrays per animated frame | 12.9–13.9 MiB | **3.86 MiB** |
| CPU skinning | ≈57 MFLOP | **≈17 MFLOP** |
| morph-weight checks | 4.28 M | **3.47 M** (15,828 unique body vertices × 219) |
| tiny `float[2]` allocations | 726,702 | **254,024** |
| morph arrays retained | 152.7 MiB | **92.6 MiB** |
| morph checks, idle / no expression | 4.28 M | **0** (P2a skips the loop) |
| palette matrices, static placed | 1,119 / frame | **reused across frames** (P2a) |
| GPU vertex-shader invocations | 1.09 M | 1.09 M (index count unchanged; the GPU core may reuse vertices via the post-transform cache) |

P2b reuses a dedicated resident vertex buffer for unchanged static geometry instead of mixing
reused ranges into the shared `StagedVertexBuffer`. P2b landed in the MCglTF fork, so on a static
placed frame (`staticPose == true` and the deform cache hits) the per-frame vertex `emit`, the
staging copy and the staging upload are all skipped; only transform/uniform updates and the
already-cached index buffer remain. P3–P10 also landed in the MCglTF fork and Celerant test
harness, including the optional half-resolution rim (P7) and representative-pack sign-off on
BSL 10.1.9, Complementary Reimagined r5.10.1, and Complementary Unbound r5.10.1.

Validation runs: BSL `10.1.9`, Jingburger, 1280×720, llvmpipe, one fresh JVM each:
source SHA-256 intact, `patched_entity_programs=0/30`, pack active in ON/OFF/restored,
restored pixel stability `1.000`, toon signal true on ~41,270 pixels. The ON/OFF screenshots
show the indexed mesh intact (no scrambled triangles) and the expected toon-on difference.
Evidence: `build/toon-evidence/BSL_v10.1.9-8ftK8xIP` (latest, P2a), `BSL_v10.1.9-PNmFv9n1`
(cached index buffers) and `BSL_v10.1.9-Y1Cgjwwv` (first, per-frame index buffers).

Handoff-machine validation (`2026-12-15`, Windows 11, RTX 4070 SUPER, one fresh JVM):
Jingburger was absent, so the CC0 Sendagaya Shino example was used. The raw example has no
`TANGENT` accessor and its mapped-normal materials reject MikkTSpace conflicts, causing every
primitive to be skipped by the toon path (`toon_signal=false`). A temporary copy with
per-vertex MikkTSpace-style tangents added (`ShinoToon.vrm`, outside the repo) exercised the
toon path instead. BSL `10.1.9` matrix after the P2b rebuild passed: source SHA-256 intact,
`patched_entity_programs=0/30`, pack active in ON/OFF/restored, restored stability `1.000`,
`toon_signal=true` on 50,354 pixels, 12-sample medians ON 7.24 ms / OFF 6.70 ms (screenshot gate
only, not a performance claim). Evidence TSV copied to
`autoresearch/impl-261215-1120/evidence/BSL_v10.1.9-ShinoToon-P2b.tsv`; full screenshots/logs
are in the local `build/toon-evidence/BSL_v10.1.9-ShinoToon-P2b/` directory. `:common:test`,
`:fabric:compileJava`, `:neoforge:compileJava` pass against the rebuilt jars.

P3–P10 validation on the same Windows 11 / RTX 4070 SUPER machine, BSL `10.1.9`, fresh JVM:
- 300-sample BSL matrix final code (30 warm-up frames, bloom off / default config, `ShinoToon.vrm`,
  includes half-res rim): source SHA-256 intact (`0bea0219…a31d16`), `patched_entity_programs=0/30`,
  pack active in ON/OFF/restored, restored stability `1.000`, `toon_signal=true` on 46,056 pixels.
  300-sample frame timings: ON median 5.47 ms (p95 6.89, p99 7.56), OFF median 5.12 ms
  (p95 6.34, p99 7.31), shaders-off baseline 4.86 ms (p95 6.33, p99 7.20). These are real-GPU
  measurements for this scene, not a cross-hardware performance claim.
- Three-pack sign-off (one fresh JVM per pack, `ShinoToon.vrm`, bloom off default, 12-sample
  screenshot-gate matrices):
  - BSL 10.1.9 (`0bea0219…a31d16`): hash intact, `patched=0/30`, pack active ON/OFF/restored,
    restored stability 1.000, `toon_signal=true` (45,946 px), ON/OFF median 12.07/6.73 ms.
  - Complementary Reimagined r5.10.1 (`f4044091…5a928`): hash intact, `patched=0/30`, pack
    active all states, restored stability 1.000, `toon_signal=true` (35,004 px), ON/OFF median
    10.38/6.79 ms.
  - Complementary Unbound r5.10.1 (`1e0f191d…2759c4`): hash intact, `patched=0/30`, pack active
    all states, restored stability 1.000, `toon_signal=true` (42,302 px), ON/OFF median
    9.89/7.45 ms.
  ON/OFF/restored and opposed-light screenshots were captured for each pack; ON frames inspected
  directly and show the toon character intact over the active pack scene. Full archives per pack
  are under `build/toon-evidence/3pack-*`; per-pack TSVs are in `evidence/`.
- Bloom-on path (temporarily forcing `toonBloomEnabled=true`, fresh JVM): same gates passed,
  `toon_signal=true` on 46,035 px, 12-sample median 13.06 ms ON / 6.76 ms OFF.
- Evidence TSVs: `autoresearch/impl-261215-1120/evidence/BSL_v10.1.9-ShinoToon-P3-P10-300s.tsv`
  and `BSL_v10.1.9-ShinoToon-P3-P9-bloomon.tsv`; full local archives under `build/toon-evidence/`.
- `:common:test`, `:fabric:compileJava`, `:neoforge:compileJava` pass against the rebuilt jars.
  The matrix test now accepts `CELERANT_MATRIX_SAMPLES` / `CELERANT_MATRIX_WARMUP` env overrides
  (defaults remain 12/5).

Frame medians were 8ftK8xIP ON 933.3 / OFF 855.2 ms, PNmFv9n1 ON 942.6 / OFF 866.6 ms,
Y1Cgjwwv ON 915.5 / OFF 912.4 ms (12 samples, software renderer). The shaders-off baseline was
146–206 ms versus ~90 ms in the older evidence, so host load varied between runs; these numbers
validate correctness, not a real-GPU speed-up. The culling path was compiled but not exercised
off-screen by the fixed-camera matrix.

Build/test: `:common:test`, `:fabric:compileJava`, `:neoforge:compileJava` pass against the
locally rebuilt MCglTF jars (`-PlocalMcgltf*`). The previous jars are in
`/tmp/opencode/mcgltf-baseline/`.

## 9. Sources

Code (local):

- Celerant: `common/.../client/VrmRuntime.java`, `client/toon/ToonShader.java`,
  `client/CelerantConfig.java`, `fabric/.../IrisFinalPassMixin.java`,
  `fabric/src/gametest/.../CelerantFabricClientGameTest.java`.
- MCglTF fork: `RenderedGltfModel.java`, `RenderedGltfScene.java`, `ToonShaderRenderer.java`,
  `ToonShaderMaterial.java`, `ToonShaderPostProcess.java`, `ToonShaderVertexPacking.java`,
  `ToonShaderGeometry.java`, `ToonAssetGenerator.java`,
  `common/src/main/resources/assets/mcgltf/shaders/core/toon_shader_entity.{vsh,fsh}`.
- Minecraft 26.3: `StagedVertexBuffer.java`, `RenderPass.java`, `GpuDevice.java` (sources jar).
- Asset: `transformed_jingburger.vrm`, parsed directly.

Primary talks and articles:

- Genshin Impact, “Crafting an Anime Style Open World”, GDC 2021:
  <https://media.gdcvault.com/GDC+2021/2021GDC+_+Haoyu+Cai+_+presentation+file.pdf>
- Genshin Impact, “Building a Scalable AI System”, GDC 2021:
  <https://media.gdcvault.com/GDC+2021/20210528_+GDC21_shuo_presentation+_Final.pdf>
- Genshin console optimisation, Unite Seoul 2020:
  <https://image.docswell.com/s/UnityJapan/KWRPQ5-210617-unity-dojo20211mihoyozhenzhongyi>
- Guilty Gear Xrd, GDC 2015:
  <https://web.archive.org/web/2023id_/https://www.ggxrd.com/Motomura_Junya_GuiltyGearXrd.pdf>
- Guilty Gear toon line control, CEDEC 2024:
  <https://www.docswell.com/s/ASW_Academy/5LVY67-GG-Toonline-Eng>
- Honkai Impact 3rd, Unite Tokyo 2018:
  <https://docswell.com/s/UnityJapan/KWLQP5-unite-tokyo-20183rd>
- Honkai: Star Rail, GDC 2025:
  <https://media.gdcvault.com/gdc2025/Slides/An_ChengNan_Honkai+Star+Rail.pdf>
- Hi-Fi RUSH 3D toon rendering, GDC 2024: <https://www.youtube.com/watch?v=gdBACyIOCtc>
- Arknights: Endfield, Unite Seoul 2026 report:
  <https://www.invenglobal.com/articles/24006/the-know-how-behind-arknights-endfield-seamlessly-implementing-fields-and-factories-with-unity>
- Endfield developer interview: <https://gcores.com/articles/207170>
- Apple developer report on Endfield's custom Unity stack:
  <https://developer.apple.com/news/?id=cpt08xv8>

Engine and Iris docs:

- Unity Skinned Mesh Renderer:
  <https://docs.unity3d.com/6000.2/Documentation/Manual/class-SkinnedMeshRenderer.html>
- Unity MeshDeformation:
  <https://docs.unity3d.com/6000.2/Documentation/ScriptReference/MeshDeformation.html>
- Unity Animator culling:
  <https://docs.unity3d.com/6000.2/Documentation/Manual/class-Animator.html>
- Unreal animation optimisation:
  <https://dev.epicgames.com/documentation/en-us/unreal-engine/animation-optimization-in-unreal-engine>
- Unity SRP Batcher: <https://docs.unity3d.com/6000.2/Documentation/Manual/SRPBatcher.html>
- Unity variant stripping:
  <https://docs.unity3d.com/6000.2/Documentation/Manual/shader-variant-stripping.html>
- Unity LOD Group: <https://docs.unity3d.com/6000.2/Documentation/Manual/class-LODGroup.html>
- Unity occlusion culling:
  <https://docs.unity3d.com/6000.2/Documentation/Manual/occlusion-culling-getting-started.html>
- Unity mipmap streaming:
  <https://docs.unity3d.com/6000.2/Documentation/Manual/TextureStreaming-introduction.html>
- Iris programs overview:
  <https://raw.githubusercontent.com/IrisShaders/docs/main/src/content/docs/current/Reference/Programs/overview.mdx>
- Iris final pass:
  <https://raw.githubusercontent.com/IrisShaders/docs/main/src/content/docs/current/Reference/Programs/final.mdx>
- Iris buffers:
  <https://raw.githubusercontent.com/IrisShaders/docs/main/src/content/docs/current/Reference/Buffers/overview.mdx>
- Iris colortex:
  <https://raw.githubusercontent.com/IrisShaders/docs/main/src/content/docs/current/Reference/Buffers/colortex.mdx>

Not relied on: any per-character ms/draw-call budget for a shipped game, Endfield's shader-level
internals, and any Iris per-pass millisecond figure (none is published).
