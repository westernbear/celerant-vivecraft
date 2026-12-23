package io.github.westernbear.celerant.vivecraft;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import io.github.westernbear.celerant.api.AvatarLifecycleListener;
import io.github.westernbear.celerant.api.CelerantApi;
import io.github.westernbear.celerant.api.VrmAvatarHandle;
import io.github.westernbear.celerant.vivecraft.VrFrame.Devices;
import io.github.westernbear.celerant.vivecraft.VrFrame.Sample;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Drives Celerant's external tracking pose from Vivecraft once per rendered frame. Raw world-space
 * device samples are optionally smoothed with a One Euro filter, converted into the avatar's model
 * space using the same interpolated entity position and body rotation the vanilla avatar renderer
 * uses, solved with world-space foot planting, and applied through
 * {@link VrmAvatarHandle#setTrackingPose}. When the optional sidecar holds a fresh heartbeat the
 * addon stands down so the sidecar's VMC output drives the avatar instead.
 */
public final class TrackingController {
	private static final TrackingController INSTANCE = new TrackingController();

	private final VivecraftTracking tracking = new VivecraftTracking();
	private final SidecarLink sidecar = new SidecarLink();
	private final VrGait gait = new VrGait();
	private final Map<String, OneEuroFilter.Device> filters = new HashMap<>();
	private boolean enabled = true;
	private boolean filterEnabled = true;
	private boolean overrideApplied;
	private boolean active;
	private String mode = "inactive";
	private Path skeletonPath;
	private boolean skeletonVrm0;
	private VrSolver.Skeleton skeleton;
	private VrSolver.Result lastResult;
	private long lastFrameNs;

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
		gait.reset();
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

	public void setFilterEnabled(boolean filterEnabled) {
		this.filterEnabled = filterEnabled;
		if (!filterEnabled) filters.clear();
	}

	public boolean isFilterEnabled() {
		return filterEnabled;
	}

	public void configureSidecar(boolean enabled, int sendPort, int listenPort) {
		sidecar.configure(enabled, sendPort, listenPort);
	}

	/** True while the VR solve is actively driving the avatar (used to hide Vivecraft arms). */
	public boolean isTrackingActive() {
		return active && overrideApplied;
	}

	public String status() {
		if (!enabled) return "disabled";
		return tracking.status() + ", solver " + mode + ", filter " + (filterEnabled ? "on" : "off")
			+ ", sidecar " + sidecar.status();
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
		VivecraftTracking.Samples raw = tracking.sample();
		if (raw == null) {
			clearOverride();
			resetFilters();
			mode = tracking.status();
			return;
		}
		sidecar.send(raw);
		long now = System.nanoTime();
		float dt = lastFrameNs == 0 ? 1.0F / 60.0F : Math.min(0.1F, (now - lastFrameNs) / 1.0E9F);
		lastFrameNs = now;
		VivecraftTracking.Samples samples = filterEnabled ? filter(raw, dt) : raw;
		float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		Vec3 position = new Vec3(Mth.lerp(partial, player.xo, player.getX()),
			Mth.lerp(partial, player.yo, player.getY()),
			Mth.lerp(partial, player.zo, player.getZ()));
		float bodyRot = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
		VrFrame frame = VrFrame.create(samples.head(), samples.left(), samples.right(), samples.waist(),
			handle.isVrm0(), handle.scale(), position, bodyRot);
		if (frame == null) {
			clearOverride();
			mode = "pose unavailable";
			return;
		}
		if (sidecar.sidecarInControl()) {
			// The sidecar writes full-body bones through Celerant's VMC receiver; stand down.
			clearOverride();
			mode = "sidecar " + frame.mode();
			return;
		}
		VrSolver.Skeleton profile = skeleton(handle);
		if (profile == null) {
			clearOverride();
			mode = "skeleton unavailable";
			return;
		}
		VrSolver.Result result = VrSolver.solve(frame, profile, player.walkAnimation.position(partial),
			player.walkAnimation.speed(partial), gait);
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

	private VivecraftTracking.Samples filter(VivecraftTracking.Samples raw, float dt) {
		Sample head = filterDevice("head", raw.head(), dt);
		Sample waist = filterDevice("waist", raw.waist(), dt);
		return new VivecraftTracking.Samples(head, filterSide("left", raw.left(), dt),
			filterSide("right", raw.right(), dt), waist, raw.mode());
	}

	private Devices filterSide(String prefix, Devices devices, float dt) {
		if (devices == null) return null;
		return new Devices(filterDevice(prefix + "_hand", devices.hand(), dt),
			filterDevice(prefix + "_elbow", devices.elbow(), dt),
			filterDevice(prefix + "_knee", devices.knee(), dt),
			filterDevice(prefix + "_foot", devices.foot(), dt));
	}

	private Sample filterDevice(String name, Sample sample, float dt) {
		if (sample == null) return null;
		return filters.computeIfAbsent(name,
			ignored -> OneEuroFilter.vrDevice()).filter(sample, dt);
	}

	private void resetFilters() {
		filters.clear();
		gait.reset();
		lastFrameNs = 0;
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
