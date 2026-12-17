package io.github.westernbear.celerant.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.Map;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import de.javagl.jgltf.model.impl.DefaultNodeModel;
import net.minecraft.world.phys.Vec3;
import io.github.westernbear.celerant.client.VrFrame.Sample;
import io.github.westernbear.celerant.client.VrFrame.Devices;

class VrTrackingTest {
	private static final float EPS = 0.0001f;
	private static final Sample HEAD = at(0, 1.6, 0);
	private static final Devices LEFT = hand(-.45, 1.2, -.25);
	private static final Devices RIGHT = hand(.45, 1.2, -.25);

	@Test void invalidDataAndPartialTrackingFallBack() {
		assertNull(frame(null, LEFT, RIGHT, null));
		assertNull(frame(HEAD, LEFT, hand(Double.NaN, 0, 0), null));
		assertNull(frame(new Sample(Vec3.ZERO, new Quaternionf(0, 0, 0, 0)), LEFT, RIGHT, null));
		assertNull(VrFrame.create(HEAD, LEFT, RIGHT, null, true, 0, 1.6f));
		VrFrame partial = frame(HEAD, LEFT, RIGHT, at(1, 1, 1));
		assertNull(partial.waist());
		assertNotNull(partial.left().hand());
	}

	@Test void analyticBendUsesPoleAndClampsReach() {
		Vector3f axis = new Vector3f(0, -1, 0);
		for (float d : new float[]{0f, .01f, .5f, 5f}) {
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
		Model model = new Model();
		VrFrame pose = frame(HEAD, LEFT, RIGHT, null);
		for (int i = 0; i < 3; i++) {
			model.rig.applyTracking(pose, model.anchor, 0, 0);
			near(model.anchor.position(), new Vector3f());
			near(model.xyz("leftHand"), pose.left().hand().pos());
			near(model.xyz("rightHand"), pose.right().hand().pos());
			assertEquals(-1.5f, model.xyz("leftFoot")[1], EPS);
		}
		model.rig.restore();
		near(model.xyz("hips"), new Vector3f(0, .9f, 0));
		near(model.xyz("leftHand"), new Vector3f(-.8f, 1.35f, 0));
	}

	@Test void trackedWaistFeetAndJointHintsDriveTheRealRig() {
		Model model = new Model();
		Devices left = new Devices(LEFT.hand(), at(-.5, 1.18, .1), at(-.1, .45, -.35), at(-.1, .2, -.1));
		Devices right = new Devices(RIGHT.hand(), at(.5, 1.18, .1), at(.1, .45, -.35), at(.1, .1, 0));
		VrFrame pose = frame(HEAD, left, right, at(0, .85, .03));
		model.rig.applyTracking(pose, model.anchor, 0, 0);
		near(model.xyz("hips"), pose.waist().pos());
		near(model.xyz("leftFoot"), pose.left().foot().pos());
		near(model.xyz("rightFoot"), pose.right().foot().pos());
		assertTrue(model.xyz("rightLowerLeg")[2] < 0);
		assertTrue(model.xyz("leftLowerArm")[2] > -.125f);
	}

	static VrFrame frame(Sample head, Devices left, Devices right, Sample hip) {
		return VrFrame.create(head, left, right, hip, true, 1, 1.6f);
	}
	static Devices hand(double x, double y, double z) {
		return new Devices(at(x, y, z), null, null, null);
	}
	static Sample at(double x, double y, double z) {
		return new Sample(new Vec3(x, y, z), new Quaternionf());
	}
	static void near(float[] xyz, Vector3f expected) {
		assertTrue(expected.distance(xyz[0], xyz[1], xyz[2]) < EPS,
			() -> "expected " + expected + " but got " + java.util.Arrays.toString(xyz));
	}

	static class Model {
		final Map<String, VrmRig.Bone> bones = new LinkedHashMap<>();
		final VrmRig rig;
		final VrmRuntime.FirstPersonAnchor anchor;
		Model() {
			DefaultNodeModel hips = bone(null, "hips", 0, .9f, 0);
			DefaultNodeModel spine = bone(hips, "spine", 0, .1f, 0);
			DefaultNodeModel head = bone(spine, "head", 0, .5f, 0);
			for (int sign : new int[]{-1, 1}) {
				String side = sign < 0 ? "left" : "right";
				DefaultNodeModel shoulder = bone(spine, side+"UpperArm", .2f*sign, .35f, 0);
				DefaultNodeModel elbow = bone(shoulder, side+"LowerArm", .3f*sign, 0, 0);
				bone(elbow, side+"Hand", .3f*sign, 0, 0);
				DefaultNodeModel leg = bone(hips, side+"UpperLeg", .1f*sign, 0, 0);
				DefaultNodeModel knee = bone(leg, side+"LowerLeg", 0, -.4f, 0);
				bone(knee, side+"Foot", 0, -.4f, 0);
			}
			rig = new VrmRig(bones, null);
			anchor = new VrmRuntime.FirstPersonAnchor(head, new float[]{0, .1f, 0});
		}
		DefaultNodeModel bone(DefaultNodeModel parent, String name, float x, float y, float z) {
			DefaultNodeModel node = new DefaultNodeModel();
			if (parent != null) parent.addChild(node);
			node.setTranslation(new float[]{x,y,z});
			bones.put(name, VrmRig.Bone.capture(node));
			return node;
		}
		float[] xyz(String name) {
			float[] m = bones.get(name).node().computeGlobalTransform(new float[16]);
			return new float[]{m[12],m[13],m[14]};
		}
	}
}
