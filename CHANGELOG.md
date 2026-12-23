# Changelog

## 1.5.0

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
- Fix the `ëª…ì¡°` alias, which incorrectly selected the Zenless Zone Zero style while Wuthering Waves has no style mapping.
- Show Lyra Archmage (LBG Studios, CC0) in the genshin style as the representative portrait, plus CC0 VRoid Project samples (Vivi, Victoria Rubin, Vita in the endfield style, and Shibu) with BSL 10.1.9 active, including Vita walking and jumping; refresh the Modrinth gallery, icon, and social preview to match.
- Migrate to Fabric + NeoForge multiloader layout (`api`, `common`, `fabric`, `neoforge`) aligned with MCglTF 26.2-2.4.0.
- Add public `celerant-api` module (`CelerantApi`, `VrmAvatarHandle`, lifecycle listeners, `LocoParams`).
- Introduce `ICelerantPlatformHelper` / `ServiceLoader` platform bridge for rendering, networking, config, and Iris probes.
- CI matrix: common unit tests, Fabric client GameTest, NeoForge client smoke harness; release ships Fabric, NeoForge, and API JARs.
- Release workflow builds Fabric / NeoForge / API as separate jobs with per-loader Actions artifacts, then attaches only the main loader JARs to the GitHub Release.
- Fix Fabric GameTest public class filename (`CelerantFabricClientGameTest.java`) and NeoForge GameTest `modId` (`celerant_gametest`, no hyphens).

## 1.2.2

- MCglTF 26.2-Fabric-2.3.2.8ë¡??¬ë¦¬ê³? **Generate Toon assets**ë¥?MCglTF `ToonAssetGenerator`???°ê²°??Python ?„êµ¬?€ ?™ì¼??sidecar/?œíŠ¸ë¥?ê²Œì„ ?ˆì—???ì„±?©ë‹ˆ??
- Python `vrm_toon_assets.py`?€ Java ?ì„±ê¸?ëª¨ë‘ ?¼êµ´ albedoÂ·ê¸°í•˜?ì„œ blush/eye ì¤‘ì‹¬??ì¶”ì •?˜ë„ë¡?ë°”ê¿¨ê³? Sendagaya CC0 ?ˆì‹œ sidecarë¥??¬ìƒ?±í–ˆ?µë‹ˆ??
- Unity ?¤í???outline view-space expansion, outline-pass depth bias, outline-pass scene-depth/alpha skip?¼ë¡œ ?Šê¸´ outlineê³?alpha speckle??ê³ ì³¤?µë‹ˆ??
- 2026-08-25 cross-pack ê²€ì¦?BSL, Complementary Reimagined, Complementary Unbound)?ì„œ face SDF, material ramp, smooth normal, outline, rim/specular, compositing ê²Œì´?¸ë? ëª¨ë‘ PASS?ˆìŠµ?ˆë‹¤.
- README/?ˆì‹œ ?´ë?ì§€??CC0 Sendagaya Shinoë§??¬ìš©?˜ê³ , ?€?‘ê¶Œ ?ˆëŠ” ë¡œì»¬ ê²€ì¦?VRM?€ ?€?¥ì†Œ???¬í•¨?˜ì? ?ŠìŠµ?ˆë‹¤.
- `-PlocalMcgltf=...`?€ `scripts/toon-run-pack.sh`??`LOCAL_MCGLTF`ë¡?ë¡œì»¬ MCglTF JAR???°ëŠ” ?ˆì°¨ë¥?ë¬¸ì„œ?”í–ˆ?µë‹ˆ??
- CI/Releaseê°€ JitPack cold start ?€??GitHub Release JAR??`-PlocalMcgltf`ë¡?ë°›ì•„ ë¹Œë“œ?˜ë„ë¡?ë°”ê¿¨?µë‹ˆ??

## 1.2.1

- MCglTF 26.2-Fabric-2.3.2.6??ë¶„ë¦¬??Genshin-style ToonShader ê²½ë¡œë¥??¬ìš©??ê³µì‹ face SDFÂ·LightMapÂ·ramp, smooth normal, ?¬ì§ˆë³?outline, rim/specular?€ HDR ?©ì„±??ì§€?í•©?ˆë‹¤.
- BSL R10.1.3, Complementary Reimagined r5.8.1, Complementary Unbound r5.8.1?ì„œ ë¡œì»¬ ê²€ì¦?VRM?¼ë¡œ ON/OFF/restoredÂ·ë°˜ë? ë°©í–¥ ?¼êµ´ê´‘Â·ì›ë³?4Ã— ?¬ë¡­???˜ì§‘?˜ê³  ê³µì‹ ?ˆí¼?°ìŠ¤ ?€ë¹?ëª¨ë“  ?œê°Â·ê¸°ìˆ  ê²Œì´?¸ë? ê²€ì¦í•©?ˆë‹¤.
- ?€??ShaderPack??ê°ê° ??Minecraft JVMê³??œí•œ??memory scope?ì„œ ?¤í–‰?˜ë„ë¡?OOM ë°©ì? ?ˆì°¨ë¥?ë¬¸ì„œ?”í•©?ˆë‹¤.

## 1.2.0

- ëª¨ë“  VRM ?¬ìš©???‘ì—…??OneConfig 1.1.6 ?œì–´ ?¼í„°?ì„œ ?˜í–‰?˜ê³ , native `.vrm` ? íƒê¸? ?Œë¦¼, `V` ?¨ì¶•?¤ì? Minecraft/OneConfig ???¤ì •???œê³µ?©ë‹ˆ??
- ?¤ì œ OneConfig ?”ë©´ ?´ê¸°Â·?¬ì§„?…ë????Œì¼ ? íƒ, ?…ë ¥, ?¬ë¼?´ë”, ?¤ìœ„ì¹˜ì? ëª¨ë“  ë²„íŠ¼??pointer/key ?´ë²¤?¸ë¡œ ì¡°ì‘?˜ê³ , ë¡œë“œÂ·ë°°ì¹˜Â·?œì •Â·?Œë ˆ?´ì–´ êµì²´Â·Iris toonÂ·?¸ë¡œ??ê²°ê³¼ë¥?Client GameTestë¡?ê²€ì¦í•©?ˆë‹¤.

## 1.1.1

- Iris???„ë¡œê·¸ë¨ ?´ë¦„???¬í•¨?˜ì? ?Šì? ë³€??ìºì‹œ ë°–ì—??VRM toon ?¨ì¹˜ë¥??ìš©?©ë‹ˆ??
- ?¤ì œ `entities_*` ë³€??GLSLê³?ê³ ì • ?¥ë©´ patch ON/OFF/ë³µêµ¬ ON GPU ?½ì? ì°¨ì´ë¥?Client GameTest ë¦´ë¦¬??ê²Œì´?¸ë¡œ ê²€ì¦í•©?ˆë‹¤.
- ?˜ê²½ë³€?˜ë¡œ ì§€?•í•œ ë¡œì»¬ VRM?ë„ ê°™ì? GPU ?€ì¡?ê²€ì¦ì„ ?ìš©?˜ê³ , ?í”„ ?ìŠ¹ê³??˜ê°• ?¬ì¦ˆë¥?ëª…í™•??êµ¬ë¶„?©ë‹ˆ??
- three-vrm??normalized humanoid ?˜ì‹??ê¸°ì??¼ë¡œ bone rollê³?ë¶€ëª??Œì „/?¤ì??¼ì„ ë³´ì¡´?˜ê³ , matrix ê¸°ë°˜ humanoid node?€ VRM0 first-person Zì¶•ì„ ì²˜ë¦¬?©ë‹ˆ??
- ???¬ì§ˆ highlight clippingê³??‘ë©´ hair-card??texture-edge ?Œí¸??ì¤„ì´?„ë¡ toon ramp/rim/edgeë¥?ì¡°ì •?©ë‹ˆ??
- êµì •: 1.1.0???¤í¬ë¦°ìƒ·?€ ShaderPack ë¡œë“œ?€ ?©ì„± GLSL ë³€?˜ë§Œ ?•ì¸?ˆìœ¼ë©? ë¡œì»¬ ê²€ì¦?VRM ?½ì????°í???toon ?¨ì¹˜ê°€ ?ìš©?ë‹¤???ë™ ì¦ê±°???„ë‹ˆ?ˆìŠµ?ˆë‹¤.
