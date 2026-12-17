package io.github.westernbear.celerant.client;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.vivecraft.api.data.FBTMode;
import org.vivecraft.common.api_impl.data.VRBodyPartDataImpl;
import org.vivecraft.common.api_impl.data.VRPoseImpl;

/** Exercise the published Vivecraft records rather than local stand-ins. No HMD/native startup. */
class VivecraftBridgeTest {
	private static final float EPS = 1e-4f;

	@Test void missingModsNeverTriggerTheOptionalBridge() {
		VivecraftTracking bridge = new VivecraftTracking();
		bridge.initialize(id -> false);
		assertNull(bridge.view(true, 1));
		bridge.setEnabled(false);
		assertEquals("disabled", bridge.status());
	}

	@Test void threeSixTenPointAndLeftHandedModes() {
		for (var mode : FBTMode.values()) {
			for (boolean reversed : new boolean[]{false, true}) {
				var right = sample(.45, 1.2, -.25);
				var left = sample(-.45, 1.2, -.25);
				var input = new VRPoseImpl(sample(0, 1.6, 0), reversed ? left : right, reversed ? right : left,
					sample(.1, .1, 0), sample(-.1, .2, -.1), sample(0, .85, .03),
					sample(.1, .45, -.35), sample(-.1, .45, -.35),
					sample(.5, 1.18, .1), sample(-.5, 1.18, .1), false, reversed, mode);
				var frame = VivecraftTracking.Source.read(input, null, true, 1, 1.6f);
				assertEquals(mode != FBTMode.ARMS_ONLY, frame.waist() != null);
				assertEquals(mode == FBTMode.WITH_JOINTS, frame.left().elbow() != null);
				assertEquals(mode == FBTMode.WITH_JOINTS, frame.right().knee() != null);
				var model = new VrTrackingTest.Model();
				model.rig.applyTracking(frame, model.anchor, 0, 0);
				VrTrackingTest.near(model.xyz("rightHand"), new Vector3f(.45f, -.4f, -.25f));
				VrTrackingTest.near(model.xyz("leftHand"), new Vector3f(-.45f, -.4f, -.25f));
				if (mode != FBTMode.ARMS_ONLY) {
					VrTrackingTest.near(model.xyz("hips"), new Vector3f(0, -.75f, .03f));
					VrTrackingTest.near(model.xyz("leftFoot"), new Vector3f(-.1f, -1.4f, -.1f));
				}
			}
		}
	}

	@Test void nonZeroVrmOneEyeOffsetPreservesGltfZ() throws Exception {
		var source = JsonParser.parseString("""
			{"extensions":{"VRMC_vrm":{"lookAt":{"offsetFromHeadBone":[0.02,0.1,0.09]}}}}
			""").getAsJsonObject();
		assertArrayEquals(new float[]{.02f,.1f,.09f}, VrmRuntime.parseFirstPerson(source).offset(), EPS);
	}

	@Test void farWorldCoordinatesBothVrmVersionsAndStereoSubmission() {
		Vec3 origin = new Vec3(29999980.75, 64.25, -29999980.5);
		Quaternionf yaw = new Quaternionf().rotationY((float)Math.atan2(-.6, .8));
		var head = new VrFrame.Sample(origin, yaw);
		var left = new VrFrame.Devices(new VrFrame.Sample(origin.add(-.025, 1.5, -.4875), yaw), null, null, head);
		var right = new VrFrame.Devices(new VrFrame.Sample(origin.add(.65, 1.375, -.1375), yaw), null, null, head);
		for (boolean vrm0 : new boolean[]{true, false}) {
			var frame = VrFrame.create(head, left, right, head, vrm0, 1.25f, 2);
			int flip = vrm0 ? 1 : -1;
			assertTrue(frame.right().hand().pos().distance(.35f*flip, 1.1f, -.4f*flip) < EPS);
			assertTrue(frame.left().hand().pos().distance(-.25f*flip, 1.2f, -.3f*flip) < EPS);
			assertEquals(1, Math.abs(frame.head().rotation().w), EPS);
			for (float eye : new float[]{-.032f, .032f}) {
				PoseStack stack = new PoseStack();
				VrmRuntime.positionTracking(stack, frame, origin.add(eye, 0, 0));
				Vector3f wrist = stack.last().pose().transformPosition(new Vector3f(frame.right().hand().pos()));
				assertTrue(wrist.distance(.65f-eye, 1.375f, -.1375f) < EPS);
			}
		}
	}

	@Test void tiltedParentDoesNotRotateTheTrackedHeadTwice() {
		var model = new VrTrackingTest.Model();
		var pose = new VrFrame.Sample(new Vec3(0,1.60,0), new Quaternionf().rotationXYZ(.33f,.2f,-.3f));
		var waist = new VrFrame.Sample(new Vec3(.1,.9,.07), new Quaternionf().rotationX(-.2f));
		var left = new VrFrame.Devices(VrTrackingTest.at(-.4,1,-.3),null,null,VrTrackingTest.at(-.1,.15,0));
		var right = new VrFrame.Devices(VrTrackingTest.at(.4,1,-.3),null,null,VrTrackingTest.at(.1,.15,0));
		var frame = VrTrackingTest.frame(pose,left,right,waist);
		model.rig.applyTracking(frame,model.anchor,0,0);
		var global = model.bones.get("head").node().computeGlobalTransform(new float[16]);
		var actual = new org.joml.Matrix4f().set(global).getUnnormalizedRotation(new Quaternionf());
		assertEquals(1, Math.abs(frame.head().rotation().dot(actual)), EPS);
	}

	private static VRBodyPartDataImpl sample(double x, double y, double z) {
		return new VRBodyPartDataImpl(new Vec3(x,y,z), new Vec3(0,0,-1), new Quaternionf());
	}
}
