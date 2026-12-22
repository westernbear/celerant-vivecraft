package io.github.westernbear.celerant.vivecraft;

import java.nio.file.Path;

import io.github.westernbear.celerant.api.AvatarLifecycleListener;
import io.github.westernbear.celerant.api.CelerantApi;
import io.github.westernbear.celerant.api.VrmAvatarHandle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Drives Celerant's external tracking pose from Vivecraft once per rendered frame. Targets are
 * converted into the avatar's model space using the same interpolated entity position and body
 * rotation the vanilla avatar renderer uses, then applied through
 * {@link VrmAvatarHandle#setTrackingPose}.
 */
public final class TrackingController {
	private static final TrackingController INSTANCE = new TrackingController();

	private final VivecraftTracking tracking = new VivecraftTracking();
	private boolean enabled = true;
	private boolean overrideApplied;
	private boolean active;
	private String mode = "inactive";
	private Path skeletonPath;
	private boolean skeletonVrm0;
	private VrSolver.Skeleton skeleton;
	private VrSolver.Result lastResult;

	private TrackingController() {
	}

	public static TrackingController getInstance() {
		return INSTANCE;
	}

	/** Loader entrypoints call this once during client initialization. */
	public void initialize(Platform platform) {
		tracking.initialize(platform);
		try {
			CelerantApi.get().registerAvatarListener(this::onAvatarEvent);
		} catch (IllegalStateException | LinkageError failure) {
			VivecraftAddon.LOGGER.warn("Celerant API is not available; VR tracking stays inactive", failure);
		}
	}

	private void onAvatarEvent(AvatarLifecycleListener.Event event, java.util.Optional<Path> path) {
		skeleton = null;
		skeletonPath = null;
		if (event != AvatarLifecycleListener.Event.LOADED) {
			clearOverride();
		}
	}

	/** Called at the head of {@code Minecraft.renderFrame} on the render thread. */
	public static void onRenderFrame(Minecraft client) {
		INSTANCE.update(client);
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
		tracking.setEnabled(enabled);
		if (!enabled) {
			clearOverride();
		}
		mode = enabled ? tracking.status() : "disabled";
	}

	public boolean isEnabled() {
		return enabled;
	}

	/** True while the VR solve is actively driving the avatar (used to hide Vivecraft arms). */
	public boolean isTrackingActive() {
		return active && overrideApplied;
	}

	public String status() {
		return enabled ? tracking.status() + ", solver " + mode : "disabled";
	}

	/** Last solved joint positions in glTF model space, or null before the first solve. */
	VrSolver.Result lastResult() {
		return lastResult;
	}

	private void update(Minecraft client) {
		if (!enabled) {
			clearOverride();
			return;
		}
		AbstractClientPlayer player = client.player;
		if (player == null || client.level == null) {
			clearOverride();
			return;
		}
		VrmAvatarHandle handle;
		try {
			var avatar = CelerantApi.get().localAvatar();
			if (avatar.isEmpty()) {
				clearOverride();
				return;
			}
			handle = avatar.get();
		} catch (IllegalStateException | LinkageError failure) {
			clearOverride();
			return;
		}
		if (!handle.avatarEnabled()) {
			clearOverride();
			return;
		}
		float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		Vec3 position = new Vec3(Mth.lerp(partial, player.xo, player.getX()),
			Mth.lerp(partial, player.yo, player.getY()),
			Mth.lerp(partial, player.zo, player.getZ()));
		float bodyRot = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
		VrFrame frame = tracking.view(handle.isVrm0(), handle.scale(), position, bodyRot);
		if (frame == null) {
			clearOverride();
			mode = tracking.status();
			return;
		}
		VrSolver.Skeleton profile = skeleton(handle);
		if (profile == null) {
			clearOverride();
			mode = "skeleton unavailable";
			return;
		}
		VrSolver.Result result = VrSolver.solve(frame, profile, player.walkAnimation.position(partial),
			player.walkAnimation.speed(partial));
		if (handle.setTrackingPose(result.rotations(), result.translations())) {
			overrideApplied = true;
			active = true;
			mode = frame.mode();
			lastResult = result;
		} else {
			clearOverride();
			mode = "pose rejected";
		}
	}

	private VrSolver.Skeleton skeleton(VrmAvatarHandle handle) {
		Path path = handle.loadedPath().orElse(null);
		if (path == null) {
			return null;
		}
		boolean vrm0 = handle.isVrm0();
		if (skeleton != null && path.equals(skeletonPath) && vrm0 == skeletonVrm0) {
			return skeleton;
		}
		VrSolver.Skeleton built = VrSolver.skeleton(handle.rawSkeletonProfile(),
			handle.eyeAnchorProfile().orElse(null), vrm0);
		if (built == null) {
			return null;
		}
		skeleton = built;
		skeletonPath = path;
		skeletonVrm0 = vrm0;
		return built;
	}

	private void clearOverride() {
		active = false;
		if (!overrideApplied) {
			return;
		}
		overrideApplied = false;
		try {
			CelerantApi.get().localAvatar().ifPresent(VrmAvatarHandle::clearPose);
		} catch (IllegalStateException | LinkageError ignored) {
			// Celerant went away; nothing left to clear.
		}
	}
}
