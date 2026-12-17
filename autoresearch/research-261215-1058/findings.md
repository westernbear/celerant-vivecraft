# Research run 2026-12-15 10:58 — VRM + Iris toon performance

Deliverable: [`docs/vrm-iris-toon-performance-research.md`](../../docs/vrm-iris-toon-performance-research.md).

The user discarded the earlier report and asked for fresh research, with the clarification that
“adopt methods” means adopting optimization techniques. No source file was changed.

## Facts the new report is built on

1. **The mesh is de-indexed at load.** `RenderedGltfModel.java:365-381` expands 127,012 unique
   vertices to 363,351 before upload. Every per-vertex operation is 2.86× larger, and the
   de-indexed morph arrays retain **152.7 MiB**.
2. **A static placed avatar still costs 363,351 emits, a 13.9 MiB CPU copy, a 13.9 MiB upload, a
   1,119-joint palette rebuild, 1.09 M vertex invocations, 104 draws, and 31.6 MiB (720p) to
   284.8 MiB (4K) of full-screen post traffic every frame.** There is no frustum/distance test
   and no generation-keyed update.
3. **The animated local avatar adds ~13.9 MiB of fresh arrays, ~61 MFLOP of CPU skinning,
   4.28 M morph checks, 726,702 `float[2]` allocations, and two heap allocations per emitted
   vertex.** This is enough to explain a significant FPS drop on integrated GPUs/CPUs; it is paid
   on the render thread before the GPU draws anything.
4. **The current ON/OFF benchmark is broken at HEAD.** `ToonShader.isEnabled()` now reads the
   test property once into a `static final` (`ToonShader.java:9`; changed by commit `3399955` on
   2026-12-15 09:48), so the matrix's runtime `System.setProperty` no longer disables toon. Even
   when it worked, OFF switches to MCglTF's standard path (4 vertices per triangle, 484k), not
   to “no avatar”; the missing baseline is avatar-disabled.
5. **Shipped games confirm the direction.** Endfield: unified culling, zero per-frame allocation
   via descriptor offsets, GPU-side animation, 80k–100k polygon PC character budget. Genshin:
   separate character pipeline, ¼-res shadow mask, ½-res AO, pause/hide distant skinned meshes.
   GG: skin once, draw twice. Unity: GPU/GPUBatched deformation, stop skinning off-screen, SRP
   Batcher/variant stripping. Iris: `final` is window-resolution and no normal buffer is exposed,
   so the post-final composite is inherently full-window.

## Ranked plan (short form)

- **P0** fix the OFF toggle, add avatar-disabled baseline, 300+ samples, GPU timestamps, JFR.
- **P1** persistent indexed VBO/IBO (`drawIndexed`), stop expanding the mesh.
- **P2** generation-keyed update (skip palette/emit/upload for the static placed avatar).
- **P3** GPU skinning + sparse morphs (removes CPU skinning and the 13.9 MiB upload).
- **P4** frustum/distance/screen-bounds culling and off-screen pause.
- **P5** move rim to a post pass, then remove the depth prepass and snapshot.
- **P6** define variants (drop Shade/Emission/Matcap/face/Normal/Rim samples and the redundant
  vertex lightmap).
- **P7** scissor resolve/depth copy to the avatar bbox; optional half-res rim.
- **P8** bloom pyramid starts at 1/8; RGBA8 HDR intermediate when bloom is off.
- **P9** split material UBO, cache texture views.
- **P10** content budget/LOD (121k tris vs 80k–100k Endfield, ~40k HSR/GG).

## Verification status

- Every code fact is traced to `file:line`; every model number is parsed from
  `transformed_jingburger.vrm`; every derived number shows its arithmetic.
- No real-GPU timing was measured. The only timing evidence in the repo is llvmpipe.
- The Endfield Unite Seoul 2026 talk is cited through a conference report, not the slide deck.
- The OFF-toggle regression is code-read, not executed; confirm with one matrix run before
  trusting the next ON/OFF number.
