package io.github.westernbear.celerant.client;

import java.util.function.Predicate;

import org.joml.Quaternionf;
import org.vivecraft.api.client.VRClientAPI;
import org.vivecraft.api.client.VRRenderingAPI;
import org.vivecraft.api.client.data.RenderPass;
import org.vivecraft.api.data.FBTMode;
import org.vivecraft.api.data.VRBodyPart;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;

import dev.architectury.event.events.client.ClientPlayerEvent;
import dev.architectury.platform.Platform;
import io.github.westernbear.celerant.Celerant;
import io.github.westernbear.celerant.client.VrFrame.Devices;
import io.github.westernbear.celerant.client.VrFrame.Sample;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/** No optional types in the signatures of this outer class. Desktop-only clients
 * can load VrmRuntime without either Architectury or Vivecraft on the classpath. */
final class VivecraftTracking {
	record View(VrFrame frame, boolean firstPerson) {}

	private boolean installed;
	private boolean enabled = true;
	private boolean warned;
	private String state = "inactive";
	private Object poseKey;
	private VrFrame frame;

	void initialize(Predicate<String> loaded) {
		try {
			if (!loaded.test("architectury")) {
				state = "Architectury API missing";
				return;
			}
			installed = Architecture.connect(this::clear);
			state = installed ? "VR inactive" : "Vivecraft missing";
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

	View view(boolean vrm0, float scale) {
		if (!installed || !enabled) return null;
		try {
			return Source.sample(this, vrm0, scale);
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
			Celerant.LOGGER.warn("Cannot read VR pose; using ordinary Celerant animation", failure);
		}
	}

	private static class Architecture {
		static boolean connect(Runnable reset) {
			if (!Platform.isModLoaded("vivecraft")) return false;
			ClientPlayerEvent.CLIENT_PLAYER_QUIT.register(player -> reset.run());
			return true;
		}
	}

	static class Source {
		static View sample(VivecraftTracking tracking, boolean vrm0, float scale) {
			VRClientAPI client = VRClientAPI.instance();
			if (!client.isVRActive()) {
				tracking.clear();
				return null;
			}
			VRRenderingAPI renderer = VRRenderingAPI.instance();
			RenderPass pass = renderer.getCurrentRenderPass();
			if (renderer.isVanillaRenderPass() ||
					(!RenderPass.isFirstPerson(pass) && !RenderPass.isThirdPerson(pass))) return null;
			VRPose pose = client.getWorldRenderPose();
			// Vivecraft 1.3.19 caches the immutable VRPose in its interpolated VRData.
			// Stereo eyes share one snapshot. No stale pose is reused after loss of tracking.
			if (pose == null || pose != tracking.poseKey) {
				tracking.poseKey = pose;
				tracking.frame = null;
				if (pose != null) {
					VRPose room = client.getLatestRoomPose();
					float height = room != null && room.getHead() != null && room.getHead().getPos() != null
						? (float)room.getHead().getPos().y : 1.62f;
					float world = client.getWorldScale();
					tracking.frame = read(pose, renderer, vrm0, scale * world, height * world);
				}
				tracking.state = tracking.frame == null ? "pose unavailable" : tracking.frame.mode();
			}
			return tracking.frame == null ? null : new View(tracking.frame, RenderPass.isFirstPerson(pass));
		}

		static VrFrame read(VRPose pose, VRRenderingAPI renderer, boolean vrm0, float scale, float height) {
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
				full ? part(pose, VRBodyPart.WAIST) : null, vrm0, scale, height);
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
