package io.github.westernbear.celerant.vivecraft;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import io.github.westernbear.celerant.vivecraft.VrFrame.Devices;
import io.github.westernbear.celerant.vivecraft.VrFrame.Sample;
import net.minecraft.world.phys.Vec3;

/** World-space foot planting for the procedural three-point gait (anti-skating). */
class VrGaitTest {
	private static final int FRAMES = 240;
	private static final double STEP_Z = -0.015;
	private static final float WALK_INCREMENT = 0.45F;

	@Test void plantedFeetHoldWorldPositionWhileWalking() {
		VrSolver.Skeleton skeleton = VrTrackingTest.skeleton();
		double planted = skatingSpeed(skeleton, new VrGait());
		double legacy = skatingSpeed(skeleton, null);
		System.out.printf(java.util.Locale.ROOT, "GAIT stance skate planted=%.5f legacy=%.5f%n",
			planted, legacy);
		assertTrue(planted < 1.0E-4, "planted stance speed " + planted);
		assertTrue(legacy > 1.0E-3, "legacy stance speed " + legacy);
	}

	@Test void idleFeetStayPlanted() {
		VrSolver.Skeleton skeleton = VrTrackingTest.skeleton();
		VrGait gait = new VrGait();
		Vec3 player = Vec3.ZERO;
		float walk = 0;
		Vec3 previousLeft = null;
		double maxMove = 0;
		for (int i = 0; i < 120; i++) {
			VrFrame frame = frame(player);
			VrSolver.Result result = VrSolver.solve(frame, skeleton, walk, 0.0F, gait);
			Vec3 left = frame.toWorld(result.joints().get("leftFoot"));
			if (previousLeft != null) {
				maxMove = Math.max(maxMove, VrGait.distanceXZ(previousLeft, left));
			}
			previousLeft = left;
			walk += 0.2F;
		}
		assertTrue(maxMove < 1.0E-4, "idle foot drift " + maxMove);
	}

	private static double skatingSpeed(VrSolver.Skeleton skeleton, VrGait gait) {
		Vec3 player = Vec3.ZERO;
		float walk = 0;
		Map<String, Vec3> previous = new LinkedHashMap<>();
		Map<String, Boolean> wasStance = new LinkedHashMap<>();
		double maxSpeed = 0;
		for (int i = 0; i < FRAMES; i++) {
			VrFrame frame = frame(player);
			VrSolver.Result result = VrSolver.solve(frame, skeleton, walk, 0.5F, gait);
			for (String side : new String[] {"leftFoot", "rightFoot"}) {
				Vector3f model = result.joints().get(side);
				boolean stance = model.y <= 0.1005F;
				Vec3 world = frame.toWorld(model);
				Vec3 prior = previous.put(side, world);
				Boolean priorStance = wasStance.put(side, stance);
				if (prior != null && priorStance != null && priorStance && stance) {
					maxSpeed = Math.max(maxSpeed, VrGait.distanceXZ(prior, world));
				}
			}
			player = player.add(0, 0, STEP_Z);
			walk += WALK_INCREMENT;
		}
		return maxSpeed;
	}

	private static VrFrame frame(Vec3 player) {
		Sample head = new Sample(player.add(0, 1.6, 0), new Quaternionf());
		Devices left = new Devices(new Sample(player.add(-.45, 1.2, -.25), new Quaternionf()), null, null, null);
		Devices right = new Devices(new Sample(player.add(.45, 1.2, -.25), new Quaternionf()), null, null, null);
		// bodyRot 180 with VRM 0 makes world -> glTF the identity: model forward (-Z) is world -Z.
		return VrFrame.create(head, left, right, null, true, 1, player, 180.0F);
	}
}
