# Changelog

## 1.0.0

- Rebuild as a Celerant addon: the mod now compiles against `celerant-api` and requires the Celerant 1.6.0+ loader mod at runtime instead of bundling Celerant sources. Celerant features (toon shading, Warudo-style emotes, VMC/OSC input, blueprints, virtual camera) come from Celerant itself.
- Drive the avatar through the new `VrmAvatarHandle.setTrackingPose` quaternion override on the raw rest skeleton (`rawSkeletonProfile`, `eyeAnchorProfile`), so the solver calibrates against the avatar's real rest pose and the rendered transform (interpolated entity position, body rotation, scale).
- Update tracking once per rendered frame with the same interpolated entity position and body yaw the vanilla avatar renderer uses, replacing the previous custom render path.
- Keep 3/6/10-point modes, tracking-loss fallback, and the Vivecraft arm-hide mixin; add `/celerantvivecraft status` and `/celerantvivecraft tracking` commands.
- Port the synthetic verification suite to the API delta solver: 14 motion patterns at 3/6/10 points checking length, endpoint, pole, eye placement, and stability.
- Add One Euro device smoothing (`/celerantvivecraft filter`), world-space foot planting for the 3-point procedural gait (anti-skating), and a localhost OSC sidecar link with heartbeat handoff (`/celerantvivecraft sidecar`).
- Implement the motion-completion sidecar prototype (`scripts/vr_mocap_helper.py`) with passthrough, NVIDIA ARDY and NVIDIA MotionBricks engine adapters, plus a virtual-sensor replay benchmark (`VrReplayBenchTest`, `scripts/vr_replay_bench.py`) with MPJPE, velocity-error and foot-skating metrics and an AMASS loader.

## 1.4.0-beta1

- Add optional Vivecraft 26.3-1.3.19 tracking through Architectury API 22.1.7 on Fabric and NeoForge. The local VRM uses the headset and hand controllers, optionally adds waist and feet, and uses knee and elbow positions when Vivecraft reports them.
- Preserve ordinary animation without Vivecraft. Fall back to three-point estimates when a waist or foot target is unavailable, or to ordinary animation when the head or a hand is unavailable. Use `/celerant vrm tracking` to check the mode and `/celerant vrm tracking false` to disable it for the session.
- Keep existing VRM loading and preserve arm and leg lengths during retargeting. Read VRM 1.0 head-local eye offset arrays. Fix NeoForge client command registration after rebuilding the dispatcher.
- This is a prerelease. Verified with Vivecraft NullVR and synthetic positions in running Fabric and NeoForge clients, with VRM 0.x and 1.0. Physical headsets and trackers, individual finger motion and remote avatar tracking are outside this verification.

## 1.3.3

- Require MCglTF 26.3-2.5.4. It bundles the public `com.modularmods.mcgltf.api` classes into the Fabric and NeoForge loader JARs, fixing startup `NoClassDefFoundError: com.modularmods/mcgltf/api/MCglTFApi` when only the MCglTF loader JAR is installed.
- MCglTF 26.3-2.5.4 renders character color, depth, rim, and rim-mask targets at 4x supersampling and resolves them into the main target, so inverted-hull outlines and depth-derived rim light are anti-aliased instead of stair-stepped.
- Refresh the README, Modrinth, and CurseForge gallery with 2560x1440 QHD captures from MCglTF 26.3-2.5.4 / Celerant 1.3.3, including new 2560x1440 stills, a time-of-day collage, a 960x540 motion GIF, and a 1280x720 day/night GIF.

## 1.3.2

- Require MCglTF 26.3-2.5.2 with smooth-normal interior toon shading, viewport-scaled screen-space outlines, fixed inverted-hull outline culling, derivative-antialiased face SDF, and `faceShadowOffset` parity between the in-game and offline toon asset generators.
- Re-validate BSL 10.1.9, Complementary Reimagined r5.10.1, and Complementary Unbound r5.10.1 in separate fresh JVMs on Minecraft 26.3 / Iris 1.12.3: source ZIP hashes intact, `patched_entity_programs=0/30`, restored stability `1.000`, and toon signal true on all three packs.
- Extend the public `VrmAvatarHandle` API with simultaneous expression mixes (`setExpressions`/`clearExpressions`), manual humanoid pose overrides with optional per-bone local translation deltas (`setPose(euler, translations)`/`clearPose`), actual rest-pose `skeletonProfile()` joints for accurate two-bone IK calibration, and spring-bone physics toggling (`springBonesEnabled`/`setSpringBonesEnabled`).
- `VrmRig.applyPoseOverride` applies pose translation deltas through a stable per-bone translation slot while restoring rest transforms on clear/unload; `skeletonProfile()` returns canonical avatar-local joint positions after the arm-down stance.
- `VrmRuntime.setExpressionMix` applies additive VRM morph layers and honours VRM 1.0 `isBinary`, `overrideMouth`, `overrideBlink` and `overrideLookAt` (`block`/`blend`) rules between emotion and procedural lip-sync/blink/gaze groups.
- `VrmRuntime.setPoseOverride` replaces automatic player/locomotion retargeting with parent-rest-space Euler bone deltas for cinematic posing while keeping idle breathing/sway layers and VRM spring-bone simulation active. Loaded/disabled states restore cleanly.
- `setSpringBoneEnabled`/`springBonesEnabled` are now public runtime hooks so addons can ensure physics during captures and restore the user's setting afterwards.
- Refresh the README, Modrinth, and CurseForge galleries with CC0 Sendagaya Shino time-of-day stills, a walking/jumping GIF, and a day/night cycle GIF captured with BSL 10.1.9 active.

## 1.3.1

- Optimize the MCglTF/Vrm toon pipeline: persistent indexed and resident vertex buffers, vertex-stage GPU skinning with sparse morph targets, a rim G-buffer with half-resolution rim mask, per-material shader variants, bbox-scissored post passes, a smaller bloom pyramid with an RGBA8 HDR fallback when bloom is off, cached material UBOs and texture views, and distance-based outline/accessory LOD.
- Require MCglTF 26.3-2.5.1 with the optimized common and loader JARs.
- Validate BSL 10.1.9, Complementary Reimagined r5.10.1, and Complementary Unbound r5.10.1 in separate fresh JVMs on Minecraft 26.3 / Iris 1.12.3, with source hashes intact, `patched_entity_programs=0/30`, restored stability 1.000, and toon signal true. A 300-sample BSL run recorded ON 5.47 ms / OFF 5.12 ms / baseline 4.86 ms at 1280x720.
- Replace the README, Modrinth, and CurseForge gallery with CC0 Sendagaya Shino captures across BSL 10.1.9, Complementary Reimagined r5.10.1, and Complementary Unbound r5.10.1, plus a toon-off comparison and refreshed icon/social preview.

## 1.3.0

- Migrate to Minecraft 26.3: Fabric API 0.169.0, Fabric Loader 0.19.5, Iris 1.12.3, Sodium 0.9.4, OneConfig 1.11.2, NeoForge 26.3.0.119, and MCglTF 26.3-2.5.0, including the Renderpearl/SDL API changes (`PoseStack.rotate`, `InputConstants.Type.KEYBOARD`, `FirstPersonHandsAndItemsRenderer`).
- Fix VRM visibility with ToonShader on RenderPearl and MToon rendering with ShaderPacks disabled.
- Update OneConfig GameTest interactions for 1.11.2 and make Fabric GameTest failures exit without a crash popup.
- Release tags upload the Fabric and NeoForge JARs to Modrinth automatically when `MODRINTH_ACCESS_TOKEN` is configured.
- The Paper relay targets Paper 26.3 and Java 25, and is published alongside the Fabric and NeoForge releases.
- Loading a valid VRM derives its Toon sidecar and textures automatically when they are missing. Existing profiles retain their textures and receive numeric style settings on load.
- Endfield uses a lower face shadow strength and a lit-side bias for SDF profiles without an authored offset.
- Local avatar locomotion lowers the arms from each VRM's rest pose and applies eye counter-rotation with either locomotion path.
- Toon styles (`genshin`, `zenless-zone-zero`, `endfield`) now record the numeric baseline in the profile and restore it before re-applying, so switching a style no longer compounds multipliers on an already-styled profile.
- Fix the `명조` alias, which incorrectly selected the Zenless Zone Zero style while Wuthering Waves has no style mapping.
- Show Lyra Archmage (LBG Studios, CC0) in the genshin style as the representative portrait, plus CC0 VRoid Project samples (Vivi, Victoria Rubin, Vita in the endfield style, and Shibu) with BSL 10.1.9 active, including Vita walking and jumping; refresh the Modrinth gallery, icon, and social preview to match.
- Migrate to Fabric + NeoForge multiloader layout (`api`, `common`, `fabric`, `neoforge`) aligned with MCglTF 26.2-2.4.0.
- Add public `celerant-api` module (`CelerantApi`, `VrmAvatarHandle`, lifecycle listeners, `LocoParams`).
- Introduce `ICelerantPlatformHelper` / `ServiceLoader` platform bridge for rendering, networking, config, and Iris probes.
- CI matrix: common unit tests, Fabric client GameTest, NeoForge client smoke harness; release ships Fabric, NeoForge, and API JARs.
- Release workflow builds Fabric / NeoForge / API as separate jobs with per-loader Actions artifacts, then attaches only the main loader JARs to the GitHub Release.
- Fix Fabric GameTest public class filename (`CelerantFabricClientGameTest.java`) and NeoForge GameTest `modId` (`celerant_gametest`, no hyphens).

## 1.2.2

- MCglTF 26.2-Fabric-2.3.2.8로 올리고, **Generate Toon assets**를 MCglTF `ToonAssetGenerator`에 연결해 Python 도구와 동일한 sidecar/시트를 게임 안에서 생성합니다.
- Python `vrm_toon_assets.py`와 Java 생성기 모두 얼굴 albedo·기하에서 blush/eye 중심을 추정하도록 바꿨고, Sendagaya CC0 예시 sidecar를 재생성했습니다.
- Unity 스타일 outline view-space expansion, outline-pass depth bias, outline-pass scene-depth/alpha skip으로 끊긴 outline과 alpha speckle을 고쳤습니다.
- 2026-08-25 cross-pack 검증(BSL, Complementary Reimagined, Complementary Unbound)에서 face SDF, material ramp, smooth normal, outline, rim/specular, compositing 게이트를 모두 PASS했습니다.
- README/예시 이미지는 CC0 Sendagaya Shino만 사용하고, 저작권 있는 로컬 검증 VRM은 저장소에 포함하지 않습니다.
- `-PlocalMcgltf=...`와 `scripts/toon-run-pack.sh`의 `LOCAL_MCGLTF`로 로컬 MCglTF JAR을 쓰는 절차를 문서화했습니다.
- CI/Release가 JitPack cold start 대신 GitHub Release JAR을 `-PlocalMcgltf`로 받아 빌드하도록 바꿨습니다.

## 1.2.1

- MCglTF 26.2-Fabric-2.3.2.6의 분리된 Genshin-style ToonShader 경로를 사용해 공식 face SDF·LightMap·ramp, smooth normal, 재질별 outline, rim/specular와 HDR 합성을 지원합니다.
- BSL R10.1.3, Complementary Reimagined r5.8.1, Complementary Unbound r5.8.1에서 로컬 검증 VRM으로 ON/OFF/restored·반대 방향 얼굴광·원본/4× 크롭을 수집하고 공식 레퍼런스 대비 모든 시각·기술 게이트를 검증합니다.
- 대표 ShaderPack을 각각 새 Minecraft JVM과 제한된 memory scope에서 실행하도록 OOM 방지 절차를 문서화합니다.

## 1.2.0

- 모든 VRM 사용자 작업을 OneConfig 1.1.6 제어 센터에서 수행하고, native `.vrm` 선택기, 알림, `V` 단축키와 Minecraft/OneConfig 키 설정을 제공합니다.
- 실제 OneConfig 화면 열기·재진입부터 파일 선택, 입력, 슬라이더, 스위치와 모든 버튼을 pointer/key 이벤트로 조작하고, 로드·배치·표정·플레이어 교체·Iris toon·언로드 결과를 Client GameTest로 검증합니다.

## 1.1.1

- Iris의 프로그램 이름이 포함되지 않은 변환 캐시 밖에서 VRM toon 패치를 적용합니다.
- 실제 `entities_*` 변환 GLSL과 고정 장면 patch ON/OFF/복구 ON GPU 픽셀 차이를 Client GameTest 릴리스 게이트로 검증합니다.
- 환경변수로 지정한 로컬 VRM에도 같은 GPU 대조 검증을 적용하고, 점프 상승과 하강 포즈를 명확히 구분합니다.
- three-vrm의 normalized humanoid 수식을 기준으로 bone roll과 부모 회전/스케일을 보존하고, matrix 기반 humanoid node와 VRM0 first-person Z축을 처리합니다.
- 흰 재질 highlight clipping과 양면 hair-card의 texture-edge 파편을 줄이도록 toon ramp/rim/edge를 조정합니다.
- 교정: 1.1.0의 스크린샷은 ShaderPack 로드와 합성 GLSL 변환만 확인했으며, 로컬 검증 VRM 픽셀에 런타임 toon 패치가 적용됐다는 자동 증거는 아니었습니다.
