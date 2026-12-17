# Celerant API

Compile-only surface for mods that integrate with Celerant at runtime.

## Gradle

```gradle
dependencies {
    compileOnly "io.github.westernbear.celerant:celerant-api-26.3:1.3.0"
    // runtime: install Celerant-Fabric or Celerant-NeoForge for the active loader
}
```

During local development, `:api` from this repository replaces the Maven coordinate.

## Entry point

```java
import io.github.westernbear.celerant.api.CelerantApi;
import io.github.westernbear.celerant.api.VrmAvatarHandle;

CelerantApi api = CelerantApi.get();
api.localAvatar().ifPresent(avatar -> {
    String path = avatar.loadedPath().map(Path::toString).orElse("");
    float scale = avatar.scale();
    // Layered VRM expressions (VRM 1.0 overrideMouth/Blink/LookAt rules are honoured).
    avatar.setExpressions(Map.of("happy", 0.7F, "blink", 1.0F));
    // Manual humanoid pose override: bone name -> [x, y, z] Euler radians in parent-rest space.
    avatar.setPose(Map.of("rightUpperArm", new float[] {-1.1F, 0.0F, 0.35F}));
    // Optional per-bone local translation deltas (model units), e.g. root motion.
    avatar.setPose(Map.of("hips", new float[] {0.0F, 0.0F, 0.0F}),
        Map.of("hips", new float[] {0.0F, 0.05F, 0.0F}));
    // Actual humanoid rest joint positions in canonical avatar-local space for IK calibration.
    Map<String, float[]> joints = avatar.skeletonProfile();
    // Spring-bone physics stays enabled during the override and can be toggled explicitly.
    avatar.setSpringBonesEnabled(true);
    // Later: avatar.clearPose(); avatar.clearExpressions();
});
api.registerAvatarListener(event -> { /* load / unload / avatar toggle */ });
boolean paper = api.isPaperPluginPresent();
```

## Types

| Type | Role |
|------|------|
| `CelerantApi` | Facade registered by Fabric/NeoForge bootstrap |
| `VrmAvatarHandle` | Local avatar state (path, scale, expression, expression mix, pose override + translations, skeleton profile, spring-bone toggle) |
| `AvatarLifecycleListener` | Load, unload, and avatar-mode lifecycle callbacks |
| `LocoParams` | Read-only remote-player locomotion snapshot |

### Cinematic hooks

- `setExpressions(Map<String, Float>)` / `clearExpressions()` — additive morph expression layers.
  Binary expressions use the 0.5 threshold; VRM 1.0 `overrideMouth`, `overrideBlink` and
  `overrideLookAt` (`block`/`blend`) are applied between emotion and procedural groups.
- `setPose(Map<String, float[]>)` / `setPose(Map<String, float[]>, Map<String, float[]>)` / `clearPose()`
  — suppresses automatic player/locomotion retargeting and composes the supplied parent-rest-space
  Euler deltas plus optional per-bone local translation deltas on the VRM humanoid rig. Idle
  breathing/sway layers and spring-bone physics continue to run; disabling or unloading the avatar
  clears the override.
- `skeletonProfile()` — actual humanoid rest joint positions (canonical x right / y up / z forward,
  model units, arm-down pose-override stance) for addon IK solvers.
- `springBonesEnabled()` / `setSpringBonesEnabled(boolean)` — inspect and force spring-bone
  physics for deterministic captures, restoring the user's setting afterwards.

The API JAR depends on Minecraft and optionally `mcgltf-api`. It does not bundle loader code or OneConfig.
