package io.github.westernbear.celerant.api;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.westernbear.celerant.Celerant;
import io.github.westernbear.celerant.client.VrmRuntime;
import io.github.westernbear.celerant.client.net.CelerantNetworking;
import io.github.westernbear.celerant.loco.LocoParams;

public final class CelerantApiImpl extends CelerantApi {

	private final List<AvatarLifecycleListener> listeners = new CopyOnWriteArrayList<>();

	public CelerantApiImpl() {
		register(this);
	}

	@Override
	public Optional<VrmAvatarHandle> localAvatar() {
		VrmRuntime runtime = VrmRuntime.getInstance();
		if (runtime.loadedPath() == null) {
			return Optional.empty();
		}
		return Optional.of(new VrmAvatarHandleImpl(runtime));
	}

	@Override
	public LocoParams remoteLoco(UUID playerId) {
		return CelerantNetworking.remoteLoco(playerId);
	}

	@Override
	public boolean isPaperPluginPresent() {
		return CelerantNetworking.isPluginPresent();
	}

	@Override
	public void registerAvatarListener(AvatarLifecycleListener listener) {
		listeners.add(listener);
	}

	private void fire(AvatarLifecycleListener.Event event, Optional<Path> path) {
		for (AvatarLifecycleListener listener : listeners) {
			try {
				listener.onAvatarEvent(event, path);
			} catch (RuntimeException exception) {
				Celerant.LOGGER.warn("Avatar lifecycle listener failed for {}", event, exception);
			}
		}
	}

	public static void fireEvent(AvatarLifecycleListener.Event event) {
		fireEvent(event, VrmRuntime.getInstance().loadedPath());
	}

	public static void fireEvent(AvatarLifecycleListener.Event event, Path path) {
		CelerantApi current;
		try {
			current = CelerantApi.get();
		} catch (IllegalStateException ignored) {
			return;
		}
		if (current instanceof CelerantApiImpl impl) {
			impl.fire(event, Optional.ofNullable(path));
		}
	}

	private record VrmAvatarHandleImpl(VrmRuntime runtime) implements VrmAvatarHandle {

		@Override
		public Optional<java.nio.file.Path> loadedPath() {
			return Optional.ofNullable(runtime.loadedPath());
		}

		@Override
		public float scale() {
			return runtime.scale();
		}

		@Override
		public boolean avatarEnabled() {
			return runtime.isAvatarEnabled();
		}

		@Override
		public Optional<String> activeExpression() {
			return Optional.ofNullable(runtime.activeExpression());
		}

		@Override
		public float activeExpressionWeight() {
			return runtime.activeExpressionWeight();
		}

		@Override
		public boolean setExpressions(java.util.Map<String, Float> weights) {
			return runtime.setExpressionMix(weights);
		}

		@Override
		public boolean clearExpressions() {
			return runtime.clearExpressionMix();
		}

		@Override
		public boolean setPose(java.util.Map<String, float[]> eulerDeltas) {
			return runtime.setPoseOverride(eulerDeltas);
		}

		@Override
		public boolean setPose(java.util.Map<String, float[]> eulerDeltas,
				java.util.Map<String, float[]> translationDeltas) {
			return runtime.setPoseOverride(eulerDeltas, translationDeltas);
		}

		@Override
		public java.util.Map<String, float[]> skeletonProfile() {
			return runtime.skeletonProfile();
		}

		@Override
		public boolean clearPose() {
			return runtime.clearPoseOverride();
		}

		@Override
		public boolean springBonesEnabled() {
			return runtime.springBonesEnabled();
		}

		@Override
		public boolean setSpringBonesEnabled(boolean enabled) {
			return runtime.setSpringBoneEnabled(enabled);
		}
	}
}
