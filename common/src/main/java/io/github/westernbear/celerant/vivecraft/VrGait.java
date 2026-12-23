package io.github.westernbear.celerant.vivecraft;

import net.minecraft.world.phys.Vec3;

/**
 * World-space foot anchors for the procedural three-point gait. A stance foot holds the world
 * position it landed on until its next swing, so procedural feet do not slide across the ground
 * (anti-skating) even while the Minecraft player entity moves.
 */
final class VrGait {
	private Vec3 left;
	private Vec3 right;

	Vec3 anchor(String side) {
		return "left".equals(side) ? left : right;
	}

	void anchor(String side, Vec3 value) {
		if ("left".equals(side)) left = value;
		else right = value;
	}

	void reset() {
		left = null;
		right = null;
	}

	static double distanceXZ(Vec3 a, Vec3 b) {
		double dx = a.x - b.x;
		double dz = a.z - b.z;
		return Math.sqrt(dx * dx + dz * dz);
	}
}
