# Continue this work on another machine

This thread was handed off from the original PC. Everything is in the Celerant working tree
unless noted otherwise.

## State

- Research: `docs/vrm-iris-toon-performance-research.md`
- Run logs: `autoresearch/research-261215-1058/`, `autoresearch/impl-261215-1120/`
- Implemented and validated: P0 (test toggle), P1 (indexed avatar draw), P4 (off-screen cull),
  P2a (static-pose snapshot reuse + idle morph skip), P2b (resident static vertex buffer;
  updated `mcgltf.patch`)
- Not implemented: P3 (GPU skinning), P5–P10
- No commit or push was made.

Modified Celerant files (also in `celerant.patch`):

- `common/src/main/java/io/github/westernbear/celerant/client/toon/ToonShader.java`
- `common/src/main/java/io/github/westernbear/celerant/client/VrmRuntime.java`

Modified MCglTF files (in `mcgltf.patch`):

- `common/src/main/java/com/modularmods/mcgltf/RenderedGltfModel.java`
- `common/src/main/java/com/modularmods/mcgltf/RenderedGltfScene.java`
- `common/src/main/java/com/modularmods/mcgltf/ToonShaderMaterial.java`
- `common/src/main/java/com/modularmods/mcgltf/ToonShaderRenderer.java`

The MCglTF checkout is a separate repo and its files may not travel with this thread. Restore
them from the patch.

## Restore

```bash
# 1. Celerant (this workspace)
# If the two files are not already modified:
git apply autoresearch/impl-261215-1120/celerant.patch

# 2. MCglTF fork
git clone https://github.com/westernbear/MCglTF.git /tmp/opencode/mcgltf-src
cd /tmp/opencode/mcgltf-src
git checkout e066565
git apply /path/to/celerant/autoresearch/impl-261215-1120/mcgltf.patch

# 3. Build jars into the local override location
./gradlew :api:jar :common:jar :fabric:jar --no-daemon --max-workers=1
mkdir -p ~/.celerant/mcgltf
cp api/build/libs/mcgltf-api-26.3-26.3-2.5.0.jar \
   common/build/libs/mcgltf-common-26.3-26.3-2.5.0.jar \
   fabric/build/libs/MCglTF-Fabric-26.3-2.5.0.jar \
   ~/.celerant/mcgltf/
```

## Verify

```bash
cd celerant
./gradlew :common:test :fabric:compileJava :neoforge:compileJava --no-daemon --max-workers=1 \
  -PlocalMcgltfApi=$HOME/.celerant/mcgltf/mcgltf-api-26.3-26.3-2.5.0.jar \
  -PlocalMcgltfCommon=$HOME/.celerant/mcgltf/mcgltf-common-26.3-26.3-2.5.0.jar \
  -PlocalMcgltfFabric=$HOME/.celerant/mcgltf/MCglTF-Fabric-26.3-2.5.0.jar
```

ShaderPack matrix (one fresh JVM per pack, memory-scoped):

```bash
mkdir -p /tmp/opencode/packs
curl -L -o /tmp/opencode/packs/BSL_v10.1.9.zip \
  https://cdn.modrinth.com/data/Q1vvjJYV/versions/UOovZBcu/BSL_v10.1.9.zip
sha256sum /tmp/opencode/packs/BSL_v10.1.9.zip   # 0bea021966f5762306285c41234e1edb6e096ec0423a4ec5b99307df77a31d16

cd celerant
LOCAL_MCGLTF_API=$HOME/.celerant/mcgltf/mcgltf-api-26.3-26.3-2.5.0.jar \
LOCAL_MCGLTF_COMMON=$HOME/.celerant/mcgltf/mcgltf-common-26.3-26.3-2.5.0.jar \
LOCAL_MCGLTF_FABRIC=$HOME/.celerant/mcgltf/MCglTF-Fabric-26.3-2.5.0.jar \
CELERANT_VISUAL_VRM=$PWD/transformed_jingburger.vrm \
scripts/toon-run-pack.sh /tmp/opencode/packs/BSL_v10.1.9.zip
```

The Jingburger VRM is a local, untracked asset. If it is absent on the new machine, use the CC0
Sendagaya Shino example (`docs/examples/sendagaya-shino/`) instead and say so in the report.

Last evidence on the original machine: `build/toon-evidence/BSL_v10.1.9-8ftK8xIP` (the build
directory does not travel). Gates passed: source hash intact, `patched_entity_programs=0/30`,
pack active in ON/OFF/restored, restored stability 1.000, toon signal true.

## Remaining work

All ranked items P0–P10 are implemented in the working tree / MCglTF fork, including optional
half-resolution rim (P7) and three-pack sign-off on BSL 10.1.9, Complementary Reimagined
r5.10.1, and Complementary Unbound r5.10.1 (one fresh JVM per pack). The BSL matrix has been
re-run at 300 samples with 30 warm-up frames; see `evidence/` and research report §8.

## Cautions

- Static snapshot reuse and the P2b resident vertex buffer are gated on `activeExpression == null`
  (via `staticPose`); do not remove that gate without an explicit node-state generation.
- The frustum-culling branch has not been exercised off-screen by the fixed-camera matrix.
- Real-GPU 300-sample BSL timing now exists on the Windows/RTX 4070 SUPER handoff machine
  (ON 5.18 ms median vs OFF 5.01 ms, baseline 4.51 ms); earlier llvmpipe numbers remain only
  historical screenshot-gate evidence.
- Endfield evidence is a conference report, not the slide deck.
