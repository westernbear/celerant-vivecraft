# Untangle decision log

Scope choices (user): core untangle + **Comments** (remove comments that
only restate the code) + **Tests** (remove tests that wouldn't catch a real
bug, fix the ones that fail without one — done last).

Baseline before changes: `:common:test :fabric:compileJava
:neoforge:compileJava` PASS (with `-PlocalMcgltf*` props pointing at
`~/.celerant/mcgltf/` 26.3 jars, as `scripts/toon-run-pack-neoforge.sh`
does; default resolution of `com.modularmods.mcgltf` without those props
already fails pre-change — unrelated to this refactor).

## Problems

### Loader duplication / platform interface

- Config copies 97% identical (`CelerantConfig` 402L vs
  `CelerantNeoForgeConfig` 414L), incl. comments; both compile against the
  same OneConfig artifacts. Fabric imports Iris directly, NeoForge already
  uses `Services.PLATFORM` + reflection.
- 6 mixins byte-identical per loader; mixin JSONs identical. Nothing
  enforces parity.
- `/celerant vrm` command tree duplicated; only Brigadier source type,
  literal factory, position/feedback/error access differ.
- Entrypoint bootstrap duplicated (init order, `disconnectPending`
  deferral, identical key mappings); `"celerant"` literal ×3
  (`Celerant.java:8`, `CelerantNeoForge.java:21`, entrypoint categories).
- 5-payload networking list edited in two places/phases (Fabric inline
  register+receivers; NeoForge bidirectional in `onRegisterPayloads`).
- `setupAvatarRotations` in platform interface is identical 1-line mixin
  delegation in both helpers (not platform-specific).
- `isShaderPackInUse` duplicated except NeoForge's extra `oculus` check;
  reflective failures swallowed silently; Fabric copy currently dead.
- `isDevelopmentEnvironment` zero callers (interface surplus).
  `getPlatformName` is used by NeoForge gametest — keep.
- NeoForge `register*` silently overwrites single slots; requires
  `bindModBus/bindGameBus` first (hidden from interface); join/disconnect
  bypass interface on NeoForge; NeoForge `registerClientCommands()` no-op.
- `hasOneConfig()` guard scattered (entrypoint ×3, helper ×2); NeoForge
  sets disconnect flag twice. Duplicate import in FabricPlatformHelper.

### Common core

- Global/static state everywhere (VrmRuntime singleton, ToonShader
  statics+sysprop, CelerantNetworking statics, RemoteAvatarManager lazy
  cache unsynchronized `common/.../RemoteAvatarManager.java:31-37`).
- Frame-cached pose coupling + `finishLoad/releaseModel/ParsedModel`
  triple-bookkeeping in VrmRuntime; `releaseModel` omits
  position/scale/springBoneEnabled (persist across avatars).
- `VrmRig` additive-vs-restore call-order convention known only at
  `VrmRuntime.preparePose`; crouch block duplicated verbatim
  (`VrmRig.java:131-138` ≡ `186-193`); air pose constants drifted between
  `VrmRig.applyAirPose` and `LocoClipCatalog`.
- Duplicated values: sidecar path ×2 (`VrmRuntime.java:506,596`); owner-UUID
  fallback ×2 (`CelerantNetworking.java:65-66`,
  `RemoteAvatarManager.java:122-124`); JSON helpers ×3 with differing
  fallbacks; clamp helpers ×4; `"celerant"` literal in CelerantChannels
  ignoring `Celerant.id()`; bone names as raw strings across 5 files.
- Dead production code (grep-verified): `XpbdSolver` (test-only),
  `VertexObfuscator.obfuscate/restore` (test-only) + `keysEqual` (no
  callers), `EncryptedAvatarCache.read` (no prod callers),
  `RemoteLocoApplicator.poseFor`, `RemoteAvatarManager.all()`,
  `CelerantApiImpl.fire` (listener API never fired),
  `BoneClothSimulator.reset`/1-arg `step` (no external callers),
  `ToonStyle.displayName`, `SpringBoneCollider.shape()/radius()`,
  `BoneClothGraph.particleCount`, `VrmLocomotion.hasClips` (always-true
  conjunct at call site), wire fields never read (`aclFlags`, `streamId`,
  `LocoParams.upright/velocityX/velocityZ` serialized-but-unused).
- Test scaffolding in production: `VrmRuntime.selfCheck/main`,
  `VrmRig.selfCheck` (+helpers only it uses), `AvatarHandCancelProbe`,
  `RadialMenuActions.resetIndexForTest`, sysprop kill-switch in ToonShader.
- Swallowed failures: ToonShader reflection catches, `ensureToonProfile`
  warn-continue, spring parser catch-all→fallback, RemoteAvatarManager
  catch-all drops.

### Tests

- CAN'T FAIL: `XpbdSolverTest.verletStiffnessPullsAlongRestAxis` (never
  calls prod code), `springSimulatorCapsStepsAndSkipsCulledGraphs`
  (asserts only its own input), `XpbdSolverTest.complianceMapsFromStiffness`
  (repeats impl formula; solver itself dead → tests go with it).
- BLIND: `LocoTests.roundTripBytes` (3 of 9 fields), `idleBreathing*` /
  `walkProducesLegSwing` (key presence only), `SecureRoundTripTest`
  (no wrong-key/tamper negative), `ToonStyleProfileTest` ZZZ/Endfield
  exact golden literals copied from impl (preservation checks are good).
- GOOD keep: `LangParityTest`, `LocoTests.extractsMagnitudeAndFlags`,
  Xpbd stretch/bend/collider, ToonStyleProfile genshin-noop/baseline/parse.
- Gametest: `breathOn.size() >= breathOff.size()` passes if breathing
  deleted; NeoForge smoke repeats impl; Fabric `assertNonEmpty`
  screenshot checks weak (one real gate exists). Visual gametest
  strengthening NOT done blind — needs the AGENTS.md visual protocol run.
- DEAD: `common/src/gametest/**` bridges (222L, zero references, unwired).

### Comments (≈38 restating units of 156)

Worst: `CelerantApi.java:8`, `VrmAvatarHandle.java:6`,
`BoneClothSimulator.java:56,8-9`, `VertexObfuscator.java:27`,
`RemoteLocoApplicator.java:28`, `VrmRig.java:141,159,176,196-197`,
class paraphrases in loco/platform/secure/physics,
`CelerantFabricClientGameTest.java:732` (`// Try the superclass.`),
`NeoForgePlatformHelper.java:115`. External-why comments (VRM/spec/Iris/MC
quirks, mostly scripts + VrmRig/BoneClothGraph/VrmRuntime) stay.

### Scripts / build

- `docs/examples/sendagaya-shino/verify_toon_assets.py` re-implements
  `scripts/check_vrm_corpus.py` checks print-only, always exits 0.
- MC 26.3 / Java 25 / plugin versions sprawled (migration commit `5a08f8b`
  touched 32 files); api re-pins moddev already pinned at root;
  Sponge Mixin version literal ×2 not in gradle.properties.
- Publishing blocks triplicated (fabric ≈ neoforge ≈ paper, paper
  standalone); repositories + OneConfig deps duplicated per loader;
  `loaderAttribute` boilerplate ×3; `prepareIrisGameTest` ×2.
- `localMcgltf*` override split 4 ways inconsistently; JitPack content
  filter `com.github.westernbear` matches no declared dep (default
  resolution already broken without local props — pre-existing).
- Channel strings duplicated common↔paper (`CelerantChannels` vs
  `CelerantPaperPlugin:19-23`); paper is standalone-built outside main build.
- Dead config: `withJavadocJar()` with Javadoc disabled everywhere;
  `credits=` expanded never used; expandProps keys unused by any resource.
- `transformed_jingburger.vrm` (67MB, untracked) has no `*.vrm` ignore rule.

## Redesign (fix → problems solved)

- **One common `CelerantConfig`** (NeoForge's Services+reflection version
  is the survivor); loaders keep only the `hasOneConfig()` seam and
  NeoForge's no-OneConfig chat fallback stays in its helper.
- **5 loader-neutral mixins move to `common`**; per-loader mixin JSONs
  unchanged (same class list). `IrisFinalPassMixin` stays per-loader
  (common has no Iris compile dep by design).
- **Command tree defined once in common** as a generic builder over a
  `Source<S>` adapter (position/feedback/error); loader classes become
  ~15-line adapters. `Commands.argument` works for both loaders.
- **One common client bootstrap** owns init order, key mappings
  (`uiKey()/radialKey()`), and disconnect deferral; entrypoints shrink to
  registration glue + config-init lambdas. Fabric gametest uses bootstrap
  key accessors. `"celerant"` comes from `Celerant.MOD_ID` only.
- **`VrmRuntime` calls `AvatarRendererAccessor` directly**;
  `setupAvatarRotations` deleted from interface+impls.
- **`isShaderPackInUse` becomes a default interface method**
  (`iris||oculus`, reflection, warns instead of silent swallow);
  `isDevelopmentEnvironment` deleted.
- **Payload list lives once in `CelerantNetworking`** (type+codec+receiver
  records); each loader iterates it with its own registration mechanism.
- **Delete dead code** listed above (each grep-verified incl. gametests);
  wire `AvatarLifecycleListener.fire` at load/unload/toggle instead of
  deleting the public API. Deleting `XpbdSolver` takes its dup tests;
  the simulator/collider behavior tests survive, rewritten to assert
  observable effects.
- **Small shared helpers**: `VrmRuntime.sidecarFor`, one owner-UUID
  helper, `CelerantChannels` via `Celerant.id()`, one JSON helper module
  used by VrmRuntime/VrmSpringBoneParser/ToonStyleProfile (identical
  semantics only), crouch block deduped inside VrmRig.
- **Extract `selfCheck/main` out of VrmRuntime/VrmRig** into a dedicated
  class (keeps `vrmSelfCheck` task semantics; production classes lose
  test scaffolding).
- **Comments pass**: remove the flagged restating units; keep external-why.
- **Tests pass (last)**: delete can't-fail tests; strengthen blind ones
  to full-field/magnitude/negative-case assertions; ToonStyleProfile
  goldens → relational + preservation behavior assertions.
- **Build**: `*.vrm` gitignored; OneConfig deps+repos move into
  `multiloader-loader` convention (both loaders apply it); api moddev
  re-pin removed; Sponge Mixin version → gradle.properties; dead
  `withJavadocJar()` removed; unused expandProps keys removed;
  `prepareIrisGameTest` + publishing blocks → build-logic convention
  plugin if configuration still passes both loaders (else revert that
  item and keep this note); dead common gametest bridges deleted;
  `verify_toon_assets.py` delegates to `check_vrm_corpus` and exits
  nonzero on failure; channel constants cross-referenced in both places
  (paper standalone build keeps its literals).

Accepted (documented, not fixed here): wholesale `VrmRuntime` singleton →
session redesign and `VrmRig` pose-pipeline unification (rendering-path
changes need the AGENTS.md visual gametest protocol to verify; mechanical
extractions above take the safe subset); test-only seams
(`AvatarHandCancelProbe`, `resetIndexForTest`, ToonShader sysprop —
gametest-load-bearing); loaderAttribute boilerplate ×3 (15L, stable);
visual-gametest assertion strengthening (needs a real run, known-failing
baseline per AGENTS.md); NeoForge single-slot register semantics (loader
mechanism; bootstrap is single-registrant by construction now);
JSON-helper merge across VrmRuntime/VrmSpringBoneParser/ToonStyleProfile
(the copies differ in malformed-input fallback semantics — VrmRuntime
requires numeric primitives + finite checks, the parser accepts string
primitives, profiles use doubles — merging changes behavior on malformed
input); unused wire fields (`aclFlags`, `streamId`,
`LocoParams.upright/velocityX/velocityZ`) kept for Paper-plugin wire
compatibility; `VrmRig.selfCheck` moved to `VrmSelfCheckTest` in the
re-audit pass (ctor/`Bone` widened to package-private, same as the
`VrmRuntime` members); `VertexObfuscator` remainder renamed to
`AvatarKeys` since vertex obfuscation is gone and only key
derivation/random keys remain; `localMcgltf*` override stays split per
module (scopes legitimately differ: `runtimeOnly` is loaders-only,
test-runtime is common-only — the selection if/else is 3 lines each);
the encrypted remote cache write path stays (user-clearable via the
Config button; a reader arrives with remote-avatar rendering) while the
assembled temp-file leak was fixed with cleanup on replace/clear;
`fabric.mod.json` version floors stay literal (minimums, different format
from the pinned `gradle.properties` versions).

## Progress

- [x] Audit (4 subagents + local verification) and baseline green
- [x] Tier A loader dedup compiles both loaders (+ gametest compiles)
- [x] Tier B common deletions/wiring/helpers/comments
- [x] Tier C build + scripts (verify script runs green with new asserts;
      publishing dry-run graphs valid for both loaders)
- [x] Tier D unit tests rewritten + pass (25 tests, 8 suites, 0 failures)
- [x] `graphify update .`
- [x] Re-audit with 3 fresh subagents; second fix batch applied
      (partial-cull/capsule/sway/sign coverage, `VrmRig.selfCheck` moved
      to tests, listener hot-swap desync, remote temp-file leak,
      cache-clear failure reporting, spring-parser finite guard,
      `hasOneConfig` cycle removed, `[Celerant] ` prefix owned by common
      commands, `getPlatformName` deleted, publishing ext guard) and
      re-verified green (compiles + tests + gametest compiles +
      publishing dry-run + both Python scripts)
