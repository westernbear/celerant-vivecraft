package io.github.westernbear.celerant.api;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

public interface VrmAvatarHandle {

	Optional<Path> loadedPath();

	float scale();

	boolean avatarEnabled();

	Optional<String> activeExpression();

	float activeExpressionWeight();

	/**
	 * Applies several VRM expressions at once (for example an emotion baseline plus blink and
	 * lip-sync). VRM 1.0 overrideMouth/Blink/LookAt rules and binary weights are honoured.
	 */
	default boolean setExpressions(Map<String, Float> weights) {
		return false;
	}

	default boolean clearExpressions() {
		return false;
	}

	/**
	 * Replaces the automatic locomotion/player retarget pose with manual humanoid bone deltas.
	 * Keys are VRM humanoid bone names; values are {@code [x, y, z]} Euler radians composed in
	 * each bone's parent-rest space. Spring-bone physics and optional idle layers keep running.
	 */
	default boolean setPose(Map<String, float[]> eulerDeltas) {
		return false;
	}

	/**
	 * Manual humanoid pose with optional per-bone local translation deltas in model units.
	 * Used for root motion (for example VMD center translation) and layered IK offsets.
	 */
	default boolean setPose(Map<String, float[]> eulerDeltas, Map<String, float[]> translationDeltas) {
		return false;
	}

	/**
	 * Actual humanoid joint rest positions in a canonical avatar-local frame (x right, y up,
	 * z forward, model units) after the pose-override arm-down stance. Addons use this to
	 * calibrate IK lengths against the real avatar rather than approximate proportions.
	 */
	default Map<String, float[]> skeletonProfile() {
		return Map.of();
	}

	default boolean clearPose() {
		return false;
	}

	default boolean springBonesEnabled() {
		return false;
	}

	default boolean setSpringBonesEnabled(boolean enabled) {
		return false;
	}
}
