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

class VrTrackingTest {
	private static final float EPS = 0.0001f;
	private static final Sample HEAD = at(0, 1.6, 0);
	private static final Devices LEFT = hand(-.45, 1.2, -.25);
	private static final Devices RIGHT = hand(.45, 1.2, -.25);

	@Test void invalidDataAndPartialTrackingFallBack() {
		assertNull(frame(null, LEFT, RIGHT, null));
		assertNull(frame(HEAD, LEFT, hand(Double.NaN, 0, 0), null));
		assertNull(frame(new Sample(Vec3.ZERO, new Quaternionf(0, 0, 0, 0)), LEFT, RIGHT, null));
		assertNull(VrFrame.create(HEAD, LEFT, RIGHT, null, true, 0, Vec3.ZERO, 180.0F));
		VrFrame partial = frame(HEAD, LEFT, RIGHT, at(1, 1, 1));
		assertNull(partial.waist());
		assertNotNull(partial.left().hand());
	}

	@Test void analyticBendUsesPoleAndClampsReach() {
		Vector3f axis = new Vector3f(0, -1, 0);
		for (float d : new float[] {0f, .01f, .5f, 5f}) {
			Vector3f wrist = new Vector3f(axis).mul(d);
			Vector3f joint = VrSolver.bend(wrist, new Vector3f(0, 0, -1), .3f, .25f);
			assertTrue(joint.isFinite());
			assertEquals(.3f, joint.length(), EPS);
			if (d == .5f) {
				assertEquals(.25f, joint.distance(wrist), EPS);
				assertTrue(joint.z < 0);
			}
		}
		assertTrue(VrSolver.bend(axis, axis, .3f, .25f).isFinite());
	}

	@Test void actualRigTracksHeadAndBothArmsWithoutAccumulation() {
		VrSolver.Skeleton skeleton = skeleton();
		VrFrame pose = frame(HEAD, LEFT, RIGHT, null);
		VrSolver.Result result = null;
		for (int i = 0; i < 3; i++) {
			result = VrSolver.solve(pose, skeleton, 0, 0);
		}
		Map<String, Vector3f> joints = result.joints();
		near(eyes(joints, result, skeleton), pose.head().pos());
		near(joints.get("leftHand"), pose.left().hand().pos());
		near(joints.get("rightHand"), pose.right().hand().pos());
		assertEquals(.1f, joints.get("leftFoot").y, EPS);
	}

	@Test void trackedWaistFeetAndJointHintsDriveTheRig() {
		VrSolver.Skeleton skeleton = skeleton();
		Devices left = new Devices(LEFT.hand(), at(-.5, 1.18, .1), at(-.1, .45, -.35), at(-.1, .2, -.1));
		Devices right = new Devices(RIGHT.hand(), at(.5, 1.18, .1), at(.1, .45, -.35), at(.1, .1, 0));
		VrFrame pose = frame(HEAD, left, right, at(0, .85, .03));
		VrSolver.Result result = VrSolver.solve(pose, skeleton, 0, 0);
		Map<String, Vector3f> joints = result.joints();
		near(joints.get("hips"), pose.waist().pos());
		near(joints.get("leftFoot"), pose.left().foot().pos());
		near(joints.get("rightFoot"), pose.right().foot().pos());
		assertTrue(joints.get("rightLowerLeg").z < 0);
		assertTrue(joints.get("leftLowerArm").z > -.125f);
	}

	/** World-space rotation deltas reconstructed from parent-rest-space output deltas. */
	static Map<String, Quaternionf> worldDeltas(Map<String, float[]> rotations) {
		Map<String, Quaternionf> d = new LinkedHashMap<>();
		Quaternionf hips = quat(rotations.get("hips"));
		d.put("hips", hips);
		Quaternionf spine = rotations.containsKey("spine")
			? new Quaternionf(hips).mul(quat(rotations.get("spine"))) : new Quaternionf(hips);
		d.put("spine", spine);
		d.put("head", new Quaternionf(spine).mul(quat(rotations.get("head"))));
		for (String side : new String[] {"left", "right"}) {
			Quaternionf upperArm = new Quaternionf(spine).mul(quat(rotations.get(side + "UpperArm")));
			Quaternionf lowerArm = new Quaternionf(upperArm).mul(quat(rotations.get(side + "LowerArm")));
			d.put(side + "UpperArm", upperArm);
			d.put(side + "LowerArm", lowerArm);
			d.put(side + "Hand", new Quaternionf(lowerArm).mul(quat(rotations.get(side + "Hand"))));
			Quaternionf upperLeg = new Quaternionf(hips).mul(quat(rotations.get(side + "UpperLeg")));
			Quaternionf lowerLeg = new Quaternionf(upperLeg).mul(quat(rotations.get(side + "LowerLeg")));
			d.put(side + "UpperLeg", upperLeg);
			d.put(side + "LowerLeg", lowerLeg);
			d.put(side + "Foot", new Quaternionf(lowerLeg).mul(quat(rotations.get(side + "Foot"))));
		}
		return d;
	}

	static Quaternionf quat(float[] q) {
		return q == null ? new Quaternionf() : new Quaternionf(q[0], q[1], q[2], q[3]).normalize();
	}

	static Vector3f eyes(Map<String, Vector3f> joints, VrSolver.Result result, VrSolver.Skeleton skeleton) {
		Quaternionf head = worldDeltas(result.rotations()).get("head");
		Vector3f offset = new Vector3f(skeleton.eye()).sub(skeleton.rest("head")).rotate(head);
		return new Vector3f(joints.get("head")).add(offset);
	}

	/** The reference avatar used by the synthetic suites: hips .9, spine +.1, head +.5, eye +.1. */
	static VrSolver.Skeleton skeleton() {
		Map<String, float[]> profile = new LinkedHashMap<>();
		profile.put("hips", new float[] {0, .9f, 0});
		profile.put("spine", new float[] {0, 1.0f, 0});
		profile.put("head", new float[] {0, 1.5f, 0});
		for (int sign : new int[] {-1, 1}) {
			String side = sign < 0 ? "left" : "right";
			profile.put(side + "UpperArm", new float[] {.2f * sign, 1.35f, 0});
			profile.put(side + "LowerArm", new float[] {.5f * sign, 1.35f, 0});
			profile.put(side + "Hand", new float[] {.8f * sign, 1.35f, 0});
			profile.put(side + "UpperLeg", new float[] {.1f * sign, .9f, 0});
			profile.put(side + "LowerLeg", new float[] {.1f * sign, .5f, 0});
			profile.put(side + "Foot", new float[] {.1f * sign, .1f, 0});
		}
		return VrSolver.skeleton(profile, new float[] {0, 1.6f, 0}, true);
	}

	static VrFrame frame(Sample head, Devices left, Devices right, Sample hip) {
		// bodyRot 180 with VRM 0 makes world -> glTF the identity, so synthetic samples authored in
		// model space pass through unchanged.
		return VrFrame.create(head, left, right, hip, true, 1, Vec3.ZERO, 180.0F);
	}

	static Devices hand(double x, double y, double z) {
		return new Devices(at(x, y, z), null, null, null);
	}

	static Sample at(double x, double y, double z) {
		return new Sample(new Vec3(x, y, z), new Quaternionf());
	}

	static void near(Vector3f actual, Vector3f expected) {
		assertTrue(expected.distance(actual) < EPS,
			() -> "expected " + expected + " but got " + actual);
	}
}
