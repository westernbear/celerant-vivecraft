package io.github.westernbear.celerant.vivecraft;

import org.joml.Quaternionf;
import org.vivecraft.api.client.VRClientAPI;
import org.vivecraft.api.client.VRRenderingAPI;
import org.vivecraft.api.data.FBTMode;
import org.vivecraft.api.data.VRBodyPart;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;

import io.github.westernbear.celerant.vivecraft.VrFrame.Devices;
import io.github.westernbear.celerant.vivecraft.VrFrame.Sample;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/**
 * Samples Vivecraft's interpolated VR pose for the tracking solver. No optional Vivecraft or
 * Architectury types appear in the signatures of this outer class, so desktop-only clients can
 * load the addon without either mod on the classpath.
 */
final class VivecraftTracking {
	private boolean installed;
	private boolean enabled = true;
	private boolean warned;
	private String state = "inactive";
	private Object poseKey;
	private VrFrame frame;

	void initialize(Platform platform) {
		try {
			if (!platform.isModLoaded("vivecraft")) {
				state = "Vivecraft missing";
				return;
			}
			platform.onClientPlayerQuit(this::clear);
			installed = true;
			state = "VR inactive";
		} catch (LinkageError | RuntimeException failure) {
			unavailable(failure);
		}
	}

	void setEnabled(boolean enabled) {
		this.enabled = enabled;
		clear();
	}

	void clear() {
		poseKey = null;
		frame = null;
		if (installed) state = "VR inactive";
	}

	String status() {
		return enabled ? state : "disabled";
	}

	/**
	 * Current frame in the rendered avatar's model space, or null when VR is inactive or the
	 * pose is unavailable. {@code playerPos} is the interpolated entity position (feet) and
	 * {@code bodyRot} the interpolated body yaw in degrees.
	 */
	VrFrame view(boolean vrm0, float scale, Vec3 playerPos, float bodyRot) {
		if (!installed || !enabled) return null;
		try {
			return Source.sample(this, vrm0, scale, playerPos, bodyRot);
		} catch (LinkageError | RuntimeException failure) {
			unavailable(failure);
			return null;
		}
	}

	private void unavailable(Throwable failure) {
		clear();
		if (failure instanceof LinkageError) installed = false;
		state = "VR API unavailable";
		if (!warned) {
			warned = true;
			VivecraftAddon.LOGGER.warn("Cannot read VR pose; using ordinary Celerant animation", failure);
		}
	}

	static class Source {
		static VrFrame sample(VivecraftTracking tracking, boolean vrm0, float scale, Vec3 playerPos,
				float bodyRot) {
			VRClientAPI client = VRClientAPI.instance();
			if (!client.isVRActive()) {
				tracking.clear();
				return null;
			}
			VRRenderingAPI renderer = VRRenderingAPI.instance();
			VRPose pose = client.getWorldRenderPose();
			// Vivecraft 1.3.19 caches the immutable VRPose in its interpolated VRData.
			// No stale pose is reused after loss of tracking.
			if (pose == null || pose != tracking.poseKey) {
				tracking.poseKey = pose;
				tracking.frame = null;
				if (pose != null) {
					tracking.frame = read(pose, renderer, vrm0, scale, playerPos, bodyRot);
				}
				tracking.state = tracking.frame == null ? "pose unavailable" : tracking.frame.mode();
			}
			return tracking.frame;
		}

		static VrFrame read(VRPose pose, VRRenderingAPI renderer, boolean vrm0, float scale,
				Vec3 playerPos, float bodyRot) {
			FBTMode mode = pose.getFBTMode();
			boolean full = mode == FBTMode.ARMS_LEGS || mode == FBTMode.WITH_JOINTS;
			boolean joints = mode == FBTMode.WITH_JOINTS;
			Sample main = hand(pose, renderer, InteractionHand.MAIN_HAND);
			Sample off = hand(pose, renderer, InteractionHand.OFF_HAND);
			Devices left = new Devices(pose.isLeftHanded() ? main : off,
				joints ? part(pose, VRBodyPart.LEFT_ELBOW) : null,
				joints ? part(pose, VRBodyPart.LEFT_KNEE) : null,
				full ? part(pose, VRBodyPart.LEFT_FOOT) : null);
			Devices right = new Devices(pose.isLeftHanded() ? off : main,
				joints ? part(pose, VRBodyPart.RIGHT_ELBOW) : null,
				joints ? part(pose, VRBodyPart.RIGHT_KNEE) : null,
				full ? part(pose, VRBodyPart.RIGHT_FOOT) : null);
			return VrFrame.create(part(pose, VRBodyPart.HEAD), left, right,
				full ? part(pose, VRBodyPart.WAIST) : null, vrm0, scale, playerPos, bodyRot);
		}

		private static Sample hand(VRPose pose, VRRenderingAPI renderer, InteractionHand hand) {
			Sample s = part(pose, VRBodyPart.fromInteractionHand(hand));
			if (s == null || !pose.isSeated()) return s;
			Vec3 pos = renderer.getHandRenderPos(hand);
			return new Sample(pos, s.rotation());
		}

		private static Sample part(VRPose pose, VRBodyPart part) {
			VRBodyPartData data = pose.getBodyPartData(part);
			if (data == null || data.getRotation() == null) return null;
			return new Sample(data.getPos(), new Quaternionf(data.getRotation()));
		}
	}
}
