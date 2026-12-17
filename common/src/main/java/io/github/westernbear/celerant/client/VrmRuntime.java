package io.github.westernbear.celerant.client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.modularmods.mcgltf.Constants;
import com.modularmods.mcgltf.RenderedGltfModel;
import com.modularmods.mcgltf.RenderedGltfScene;
import com.modularmods.mcgltf.ToonAssetGenerator;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import de.javagl.jgltf.model.GltfModel;
import de.javagl.jgltf.model.MeshModel;
import de.javagl.jgltf.model.MeshPrimitiveModel;
import de.javagl.jgltf.model.NodeModel;
import de.javagl.jgltf.model.io.GltfModelReader;
import io.github.westernbear.celerant.Celerant;
import io.github.westernbear.celerant.api.AvatarLifecycleListener;
import io.github.westernbear.celerant.api.CelerantApiImpl;
import io.github.westernbear.celerant.client.mixin.AvatarRendererAccessor;
import io.github.westernbear.celerant.client.net.CelerantNetworking;
import io.github.westernbear.celerant.client.toon.ToonShader;
import io.github.westernbear.celerant.client.toon.ToonStyleProfile;
import io.github.westernbear.celerant.platform.LevelRenderBridge;
import io.github.westernbear.celerant.platform.Services;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class VrmRuntime {

	private static final int MAX_BYTES = 256 * 1024 * 1024;
	private static final int GLB_MAGIC = 0x46546C67;
	private static final int GLB_JSON = 0x4E4F534A;
	private static final Set<String> SUPPORTED_REQUIRED_EXTENSIONS = Set.of(
		"VRM",
		"VRMC_vrm",
		"VRMC_springBone",
		"VRMC_materials_mtoon",
		"KHR_materials_unlit",
		"KHR_mesh_quantization"
	);
	private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Celerant VRM loader");
		thread.setDaemon(true);
		return thread;
	});
	private static final VrmRuntime INSTANCE = new VrmRuntime();

	private RenderedGltfModel model;
	private VrmRig rig;
	private final VivecraftTracking tracking = new VivecraftTracking();
	private VrFrame lastTracked;
	private io.github.westernbear.celerant.client.physics.BoneClothSimulator springBones =
		io.github.westernbear.celerant.client.physics.BoneClothSimulator.empty();
	private RenderedGltfModel.RenderView firstPersonView = RenderedGltfModel.FULL_VIEW;
	private RenderedGltfModel.RenderView thirdPersonView = RenderedGltfModel.FULL_VIEW;
	private FirstPersonAnchor firstPersonAnchor;
	private List<Runnable> cleanup = List.of();
	private Map<String, VrmExpression> expressions = Map.of();
	private IdentityHashMap<NodeModel, float[]> baseWeights = new IdentityHashMap<>();
	private Path loadedPath;
	private Vec3 position;
	private float scale = 1.0F;
	private long fileSize;
	private long generation;
	private int sceneIndex;
	private boolean initialized;
	private boolean loading;
	private boolean avatarEnabled;
	private boolean vrm0;
	private boolean springBoneEnabled = true;
	// Pose/physics are prepared once per frame and reused by every submit in that frame
	// (entity-renderer submit and first-person collect can both fire in one frame).
	private long lastPoseFrameNs = Long.MIN_VALUE;
	private long poseAnchorFrameNs = Long.MIN_VALUE;
	private boolean posePrepared;
	private final float[] poseAnchor = new float[3];
	private String vrmVersion = "-";
	private String activeExpression;
	private float activeExpressionWeight;
	private volatile Map<String, float[]> poseOverride;
	private volatile Map<String, float[]> poseOverrideTranslations;

	private VrmRuntime() {
	}

	public static void initialize() {
		if (INSTANCE.initialized) {
			return;
		}
		INSTANCE.initialized = true;
		INSTANCE.tracking.initialize(Services.PLATFORM::isModLoaded);
		Services.PLATFORM.registerCollectSubmits(INSTANCE::render);
	}

	public static VrmRuntime getInstance() {
		return INSTANCE;
	}

	public boolean load(String fileName, Vec3 fallbackPosition) {
		Minecraft client = Minecraft.getInstance();
		Path gameDirectory = client.gameDirectory.toPath();
		return startLoad(client, () -> readModel(gameDirectory, fileName), fallbackPosition, null);
	}

	boolean load(Path path, Vec3 fallbackPosition, BiConsumer<Boolean, String> onFinished) {
		Minecraft client = Minecraft.getInstance();
		return startLoad(client, () -> readModel(path), fallbackPosition, onFinished);
	}

	private boolean startLoad(Minecraft client, Supplier<ParsedModel> reader, Vec3 fallbackPosition,
		BiConsumer<Boolean, String> onFinished) {
		if (loading) {
			return false;
		}

		long ticket = ++generation;
		loading = true;
		CompletableFuture.supplyAsync(reader, LOADER).whenComplete((parsed, error) -> client.execute(() ->
			finishLoad(ticket, parsed, error, fallbackPosition, onFinished)));
		return true;
	}

	boolean unload() {
		if (!loading && model == null) {
			return false;
		}
		Path wasLoaded = loadedPath;
		boolean wasAvatarEnabled = avatarEnabled;
		generation++;
		loading = false;
		releaseModel();
		if (wasLoaded != null) {
			if (wasAvatarEnabled) {
				CelerantApiImpl.fireEvent(AvatarLifecycleListener.Event.AVATAR_DISABLED, wasLoaded);
			}
			CelerantApiImpl.fireEvent(AvatarLifecycleListener.Event.UNLOADED, wasLoaded);
		}
		return true;
	}

	public void place(Vec3 position) {
		this.position = position;
	}

	public boolean setScale(float scale) {
		if (!Float.isFinite(scale) || scale < 0.001F || scale > 100.0F) {
			return false;
		}
		this.scale = scale;
		tracking.clear();
		return true;
	}

	public float scale() {
		return scale;
	}

	public java.nio.file.Path loadedPath() {
		return loadedPath;
	}

	public boolean isAvatarEnabled() {
		return avatarEnabled;
	}

	public String activeExpression() {
		return activeExpression;
	}

	public float activeExpressionWeight() {
		return activeExpressionWeight;
	}

	boolean setAvatarEnabled(boolean enabled) {
		if (enabled && (model == null || rig == null || !rig.isUsable())) {
			return false;
		}
		boolean changed = enabled != avatarEnabled;
		avatarEnabled = enabled;
		if (!enabled) {
			lastTracked = null;
			tracking.clear();
		}
		if (!enabled && posePrepared && rig != null) {
			rig.restore();
			posePrepared = false;
		}
		if (changed) {
			CelerantApiImpl.fireEvent(enabled
				? AvatarLifecycleListener.Event.AVATAR_ENABLED
				: AvatarLifecycleListener.Event.AVATAR_DISABLED);
		}
		return true;
	}

	public boolean setSpringBoneEnabled(boolean enabled) {
		springBoneEnabled = enabled;
		springBones.setEnabled(enabled);
		return true;
	}

	public boolean springBonesEnabled() {
		return springBones.isEnabled();
	}

	int springChainCount() {
		return springBones.graphCount();
	}

	boolean hasSpringBones() {
		return !springBones.isEmpty();
	}

	String avatarProblem() {
		if (model == null) {
			return "No VRM is loaded";
		}
		return rig == null || rig.isUsable() ? "-" : rig.problem();
	}

	public boolean isLocalAvatarActive() {
		return avatarEnabled && model != null && rig != null && rig.isUsable();
	}

	public boolean shouldReplacePlayer(AvatarRenderState state) {
		Minecraft client = Minecraft.getInstance();
		return isLocalAvatarActive() && client.player != null && state.id == client.player.getId();
	}

	private VivecraftTracking.View trackedView() {
		if (!isLocalAvatarActive() || poseOverride != null) return null;
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || client.level == null || client.getCameraEntity() != client.player) return null;
		return tracking.view(vrm0, scale);
	}

	public boolean hasTrackedHands() {
		var view = trackedView();
		return view != null && view.firstPerson();
	}

	void setTrackingEnabled(boolean enabled) {
		tracking.setEnabled(enabled);
	}

	String trackingStatus() {
		if (!isLocalAvatarActive()) return "avatar inactive";
		if (poseOverride != null) return "manual pose";
		return tracking.status();
	}

	public void submitPlayer(AvatarRenderState state, PlayerModel playerModel, PoseStack poseStack,
		SubmitNodeCollector collector) {
		if (!shouldReplacePlayer(state) || state.isInvisible || state.isSpectator || model.renderedGltfScenes.isEmpty()) {
			return;
		}
		// The VR path submits once in the level callback. Vivecraft's entity renderer
		// replaces the vanilla body yaw, so do not compose its setupRotations a second time.
		if (trackedView() != null) return;
		playerModel.setupAnim(state);
		submitPosed(state, playerModel, poseStack, collector, thirdPersonView, null);
	}

	float[] debugBoneRotation(String bone) {
		return rig == null ? null : rig.rotation(bone);
	}

	boolean setExpression(String name, float weight) {
		if (name == null || !Float.isFinite(weight) || weight < 0.0F || weight > 1.0F) {
			return false;
		}
		VrmExpression expression = expressions.get(normalizeName(name));
		if (model == null || expression == null) {
			return false;
		}

		float appliedWeight = expressionWeight(expression.binary(), weight);
		restoreBaseWeights();
		applyExpressionBindings(expression, appliedWeight);
		activeExpression = expression.name();
		activeExpressionWeight = appliedWeight;
		return true;
	}

	/**
	 * Applies multiple expressions at once. Weights are clamped to 0..1, binary expressions use
	 * the VRM 0.5 threshold, and VRM 1.0 overrideMouth/overrideBlink/overrideLookAt rules are
	 * applied between the emotion override and procedural mouth/blink/gaze expression groups.
	 */
	public boolean setExpressionMix(Map<String, Float> weights) {
		if (model == null || weights == null) {
			return false;
		}
		restoreBaseWeights();
		List<ActiveExpression> active = new ArrayList<>();
		for (Map.Entry<String, Float> entry : weights.entrySet()) {
			if (entry.getKey() == null || entry.getValue() == null) {
				continue;
			}
			VrmExpression expression = expressions.get(normalizeName(entry.getKey()));
			float value = entry.getValue();
			if (expression == null || !Float.isFinite(value) || value <= 0.0F) {
				continue;
			}
			float applied = expressionWeight(expression.binary(), value);
			if (applied > 0.0F || expression.binary()) {
				active.add(new ActiveExpression(expression, applied));
			}
		}
		if (active.isEmpty()) {
			activeExpression = null;
			activeExpressionWeight = 0.0F;
			return weights.isEmpty();
		}

		float mouthFactor = overrideFactor(active, ExpressionGroup.MOUTH);
		float blinkFactor = overrideFactor(active, ExpressionGroup.BLINK);
		float lookFactor = overrideFactor(active, ExpressionGroup.LOOK_AT);
		String dominantName = null;
		float dominantWeight = 0.0F;
		for (ActiveExpression candidate : active) {
			float factor = switch (groupOf(candidate.expression().name())) {
				case MOUTH -> mouthFactor;
				case BLINK -> blinkFactor;
				case LOOK_AT -> lookFactor;
				case CUSTOM -> 1.0F;
			};
			float effective = candidate.weight() * factor;
			if (effective <= 0.0F) {
				continue;
			}
			applyExpressionBindings(candidate.expression(), effective);
			if (effective > dominantWeight + 1e-6F) {
				dominantWeight = effective;
				dominantName = candidate.expression().name();
			}
		}
		activeExpression = dominantName;
		activeExpressionWeight = dominantWeight;
		return true;
	}

	public boolean clearExpressionMix() {
		return clearExpression();
	}

	public boolean clearExpression() {
		if (model == null) {
			return false;
		}
		restoreBaseWeights();
		activeExpression = null;
		activeExpressionWeight = 0.0F;
		return true;
	}

	private static float overrideFactor(List<ActiveExpression> active, ExpressionGroup targetGroup) {
		float factor = 1.0F;
		for (ActiveExpression candidate : active) {
			VrmExpression expression = candidate.expression();
			OverrideMode mode = switch (targetGroup) {
				case MOUTH -> expression.overrideMouth();
				case BLINK -> expression.overrideBlink();
				case LOOK_AT -> expression.overrideLookAt();
				case CUSTOM -> OverrideMode.NONE;
			};
			if (mode == OverrideMode.NONE || candidate.weight() <= 0.0F) {
				continue;
			}
			if (mode == OverrideMode.BLOCK) {
				return 0.0F;
			}
			factor *= 1.0F - clamp01(candidate.weight());
		}
		return clamp01(factor);
	}

	private static ExpressionGroup groupOf(String expressionName) {
		String name = normalizeName(expressionName);
		return switch (name) {
			case "aa", "ih", "ou", "ee", "oh", "a", "i", "u", "e", "o" -> ExpressionGroup.MOUTH;
			case "blink", "blinkleft", "blinkright", "blink_l", "blink_r" -> ExpressionGroup.BLINK;
			case "lookup", "lookdown", "lookleft", "lookright" -> ExpressionGroup.LOOK_AT;
			default -> ExpressionGroup.CUSTOM;
		};
	}

	private void applyExpressionBindings(VrmExpression expression, float appliedWeight) {
		for (MorphBinding binding : expression.bindings()) {
			float[] weights = binding.node().getWeights();
			weights[binding.target()] = clamp01(weights[binding.target()] + binding.weight() * appliedWeight);
		}
	}

	/**
	 * Installs a manual humanoid pose override. The override suppresses the automatic player
	 * retarget/locomotion base pose until {@link #clearPoseOverride()} is called, while idle
	 * breathing/sway layers and VRM spring-bone physics keep running.
	 */
	public boolean setPoseOverride(Map<String, float[]> eulerDeltas) {
		return setPoseOverride(eulerDeltas, Map.of());
	}

	/** Installs manual humanoid pose deltas plus optional per-bone local translation deltas. */
	public boolean setPoseOverride(Map<String, float[]> eulerDeltas, Map<String, float[]> translationDeltas) {
		if (eulerDeltas == null) {
			return clearPoseOverride();
		}
		if (rig == null || !rig.isUsable()) {
			return false;
		}
		LinkedHashMap<String, float[]> copy = new LinkedHashMap<>();
		for (Map.Entry<String, float[]> entry : eulerDeltas.entrySet()) {
			if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null
				|| entry.getValue().length < 3) {
				continue;
			}
			float[] xyz = entry.getValue();
			if (!Float.isFinite(xyz[0]) || !Float.isFinite(xyz[1]) || !Float.isFinite(xyz[2])) {
				continue;
			}
			copy.put(entry.getKey(), new float[] {xyz[0], xyz[1], xyz[2]});
		}
		LinkedHashMap<String, float[]> translationCopy = new LinkedHashMap<>();
		if (translationDeltas != null) {
			for (Map.Entry<String, float[]> entry : translationDeltas.entrySet()) {
				if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null
					|| entry.getValue().length < 3) {
					continue;
				}
				float[] xyz = entry.getValue();
				if (!Float.isFinite(xyz[0]) || !Float.isFinite(xyz[1]) || !Float.isFinite(xyz[2])) {
					continue;
				}
				translationCopy.put(entry.getKey(), new float[] {xyz[0], xyz[1], xyz[2]});
			}
		}
		poseOverride = Collections.unmodifiableMap(copy);
		poseOverrideTranslations = Collections.unmodifiableMap(translationCopy);
		return true;
	}

	/** Returns actual humanoid joint positions (canonical avatar-local frame, model units). */
	public Map<String, float[]> skeletonProfile() {
		if (rig == null || !rig.isUsable()) {
			return Map.of();
		}
		return rig.restProfile();
	}

	public boolean clearPoseOverride() {
		if (rig == null) {
			return false;
		}
		poseOverride = null;
		poseOverrideTranslations = null;
		return true;
	}

	public boolean hasPoseOverride() {
		return poseOverride != null;
	}

	List<String> expressionNames() {
		return expressions.values().stream().map(VrmExpression::name).toList();
	}

	public boolean isLoading() {
		return loading;
	}

	boolean isLoaded() {
		return model != null;
	}

	public String info() {
		if (model == null) {
			return loading ? "VRM: loading" : "VRM: not loaded";
		}

		int primitiveCount = model.renderedGltfScenes.stream().mapToInt(RenderedGltfScene::getPrimitiveCount).sum();
		int vertexCount = model.renderedGltfScenes.stream().mapToInt(RenderedGltfScene::getSubmittedVertexCount).sum();
		String location = position == null ? "unset" : String.format(Locale.ROOT, "%.2f %.2f %.2f", position.x, position.y, position.z);
		String expression = activeExpression == null ? "none"
			: String.format(Locale.ROOT, "%s %.2f", activeExpression, activeExpressionWeight);
		String rigInfo = rig == null ? "0" : Integer.toString(rig.boneCount());
		return String.format(Locale.ROOT,
			"VRM: %s, spec %s, %.1f MiB, scenes %d, primitives %d, submitted vertices %d, position %s, scale %.3f, avatar %s, rig %s, expression %s, available %d",
			loadedPath.getFileName(), vrmVersion, fileSize / 1048576.0, model.renderedGltfScenes.size(),
			primitiveCount, vertexCount, location, scale, avatarEnabled ? "on" : "off", rigInfo, expression,
			expressions.size());
	}

	private void render(LevelRenderBridge context) {
		if (isLocalAvatarActive()) {
			var vr = trackedView();
			if (vr != null) renderTracked(context, vr);
			else renderFirstPerson(context);
			return;
		}
		renderPlaced(context);
	}

	private void renderPlaced(LevelRenderBridge context) {
		Minecraft client = Minecraft.getInstance();
		if (model == null || position == null || client.level == null || model.renderedGltfScenes.isEmpty()) {
			return;
		}
		// Placed rendering expects the rest pose; a posed local avatar may have left nodes posed.
		if (posePrepared && rig != null) {
			rig.restore();
			posePrepared = false;
		}

		CameraRenderState camera = context.cameraRenderState();
		PoseStack poseStack = context.poseStack();
		if (camera == null || camera.pos == null || poseStack == null) {
			return;
		}
		if (!isPlacedVisible(camera)) {
			return;
		}

		int light = LightCoordsUtil.getLightCoords(client.level,
			BlockPos.containing(position.x, position.y, position.z));
		poseStack.pushPose();
		try {
			poseStack.translate(position.x - camera.pos.x, position.y - camera.pos.y, position.z - camera.pos.z);
			if (vrm0) {
				poseStack.rotate(Axis.YP.rotationDegrees(180.0F));
			}
			poseStack.scale(scale, scale, scale);
			model.submit(sceneIndex, poseStack, context.submitNodeCollector(), light, vrmOverlay(),
				activeExpression == null);
		} finally {
			poseStack.popPose();
		}
	}

	private boolean isPlacedVisible(CameraRenderState camera) {
		if (!camera.initialized || camera.cullFrustum == null) {
			return true;
		}
		float[] bounds = model.sceneBounds(sceneIndex);
		if (bounds == null) {
			return true;
		}
		double centerX = (bounds[0] + bounds[3]) * 0.5;
		double centerY = (bounds[1] + bounds[4]) * 0.5;
		double centerZ = (bounds[2] + bounds[5]) * 0.5;
		double radius = 0.5 * Math.max(bounds[3] - bounds[0],
			Math.max(bounds[4] - bounds[1], bounds[5] - bounds[2])) * Math.abs(scale);
		if (vrm0) {
			centerX = -centerX;
			centerZ = -centerZ;
		}
		double x = position.x + centerX * scale;
		double y = position.y + centerY * scale;
		double z = position.z + centerZ * scale;
		return camera.cullFrustum.isVisible(
			new AABB(x - radius, y - radius, z - radius, x + radius, y + radius, z + radius));
	}

	private void renderTracked(LevelRenderBridge context, VivecraftTracking.View vr) {
		Minecraft client = Minecraft.getInstance();
		CameraRenderState camera = context.cameraRenderState();
		PoseStack stack = context.poseStack();
		if (camera == null || camera.pos == null || stack == null || model.renderedGltfScenes.isEmpty()) return;
		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
		@SuppressWarnings("unchecked")
		AvatarRenderer<AbstractClientPlayer> renderer = (AvatarRenderer<AbstractClientPlayer>) (Object) client
			.getEntityRenderDispatcher().getRenderer(client.player);
		AvatarRenderState state = renderer.createRenderState(client.player, partialTick);
		if (state.isInvisible || state.isSpectator) return;
		VrFrame frame = vr.frame();
		RenderedGltfModel.RenderView view = vr.firstPerson() ? firstPersonView : thirdPersonView;
		if (!posePrepared || lastTracked != frame) {
			rig.applyTracking(frame, firstPersonAnchor, state.walkAnimationPos, state.walkAnimationSpeed);
			lastTracked = frame;
			posePrepared = true;
			poseAnchorFrameNs = Long.MIN_VALUE;
			// The existing network protocol sends locomotion only, never device coordinates.
			boolean airborne = !client.player.onGround() && !state.isInWater && !state.isPassenger;
			io.github.westernbear.celerant.client.net.CelerantNetworking.broadcastLoco(
				localLocoParams(client.player, state, airborne));
			springBones.step(client.getDeltaTracker().getGameTimeDeltaTicks() / 20f, view.hiddenJoints());
		}
		stack.pushPose();
		try {
			positionTracking(stack, frame, camera.pos);
			model.renderedGltfScenes.get(sceneIndex).submit(stack, context.submitNodeCollector(),
				state.lightCoords, vrmOverlay(), view);
		} finally {
			stack.popPose();
		}
	}

	static void positionTracking(PoseStack stack, VrFrame frame, Vec3 camera) {
		// Keep eye separation: the head center is common, the camera is per render pass.
		stack.translate(frame.origin().subtract(camera));
		stack.rotate(frame.worldFromModel());
		stack.scale(frame.scale(), frame.scale(), frame.scale());
	}

	private void renderFirstPerson(LevelRenderBridge context) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || client.level == null || client.getCameraEntity() != client.player
			|| !client.options.getCameraType().isFirstPerson()) {
			return;
		}

		CameraRenderState camera = context.cameraRenderState();
		PoseStack poseStack = context.poseStack();
		if (camera == null || camera.pos == null || poseStack == null) {
			return;
		}

		float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		@SuppressWarnings("unchecked")
		AvatarRenderer<AbstractClientPlayer> renderer = (AvatarRenderer<AbstractClientPlayer>) (Object) client
			.getEntityRenderDispatcher().getRenderer(client.player);
		AvatarRenderState state = renderer.createRenderState(client.player, partialTick);
		if (state.isInvisible || state.isSpectator) {
			return;
		}
		PlayerModel playerModel = renderer.getModel();
		playerModel.setupAnim(state);

		poseStack.pushPose();
		try {
			if (firstPersonAnchor == null) {
				poseStack.translate(state.x - camera.pos.x, state.y - camera.pos.y, state.z - camera.pos.z);
			}
			poseStack.scale(state.scale, state.scale, state.scale);
			((AvatarRendererAccessor) renderer).celerant$setupRotations(state, poseStack, state.bodyRot, state.scale);
			submitPosed(state, playerModel, poseStack, context.submitNodeCollector(), firstPersonView,
				firstPersonAnchor);
		} finally {
			poseStack.popPose();
		}
	}

	private void submitPosed(AvatarRenderState state, PlayerModel playerModel, PoseStack poseStack,
		SubmitNodeCollector collector, RenderedGltfModel.RenderView view, FirstPersonAnchor cameraAnchor) {
		long frameNs = Minecraft.getInstance().getFrameTimeNs();
		if (!posePrepared || lastTracked != null || frameNs != lastPoseFrameNs) {
			lastTracked = null;
			preparePose(state, playerModel, view);
			lastPoseFrameNs = frameNs;
			posePrepared = true;
			poseAnchorFrameNs = Long.MIN_VALUE;
		}
		float[] anchor = null;
		if (cameraAnchor != null) {
			if (poseAnchorFrameNs != frameNs) {
				float[] current = cameraAnchor.position();
				poseAnchor[0] = current[0];
				poseAnchor[1] = current[1];
				poseAnchor[2] = current[2];
				poseAnchorFrameNs = frameNs;
			}
			anchor = poseAnchor;
			if (!finite(anchor)) {
				rig.restore();
				posePrepared = false;
				return;
			}
		}
		poseStack.pushPose();
		try {
			if (!vrm0) {
				poseStack.rotate(Axis.YP.rotationDegrees(180.0F));
			}
			poseStack.scale(scale, scale, scale);
			if (anchor != null) {
				poseStack.translate(-anchor[0], -anchor[1], -anchor[2]);
			}
			model.renderedGltfScenes.get(sceneIndex).submit(poseStack, collector, state.lightCoords, vrmOverlay(), view);
		} finally {
			poseStack.popPose();
			// The pose stays applied for the rest of the frame (MCglTF snapshots node transforms
			// once per frame); the next preparePose restores first via VrmRig.apply/applyLocoOnly.
		}
	}

	private void preparePose(AvatarRenderState state, PlayerModel playerModel,
		RenderedGltfModel.RenderView view) {
		AbstractClientPlayer player = Minecraft.getInstance().player;
		boolean airborne = player != null && !player.onGround() && !player.getAbilities().flying
			&& !player.onClimbable() && !state.isInWater && state.swimAmount <= 0.0F
			&& !state.isPassenger && !state.isFallFlying && !state.isAutoSpinAttack && state.deathTime <= 0.0F;
		float verticalSpeed = player == null ? 0.0F : (float) player.getDeltaMovement().y;
		io.github.westernbear.celerant.loco.LocoParams locoParams = localLocoParams(player, state, airborne);
		java.util.Map<String, float[]> locoDeltas =
			io.github.westernbear.celerant.loco.VrmLocomotion.evaluate(locoParams);
		java.util.Map<String, float[]> manualPose = poseOverride;
		if (manualPose != null) {
			rig.applyPoseOverride(manualPose, poseOverrideTranslations);
			if (io.github.westernbear.celerant.loco.VrmLocomotion.locomotionEnabled()) {
				rig.applyLocoDeltas(io.github.westernbear.celerant.loco.VrmLocomotion.evaluate(
					io.github.westernbear.celerant.loco.LocoParams.IDLE));
			}
		} else if (io.github.westernbear.celerant.loco.VrmLocomotion.locomotionEnabled()) {
			rig.applyLocoOnly(locoDeltas, state.isCrouching);
			// Keep head/look from vanilla retarget on top of L3 body motion.
			applyHeadFromPlayer(playerModel);
		} else {
			rig.apply(playerModel, state, verticalSpeed, airborne);
			rig.applyLocoDeltas(locoDeltas);
		}
		rig.applyGaze(-playerModel.head.yRot, -playerModel.head.xRot, 0.25F);
		io.github.westernbear.celerant.client.net.CelerantNetworking.broadcastLoco(locoParams);
		float dt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaTicks() / 20.0F;
		// Skip head-attached spring chains in first person (joints already culled from submit).
		springBones.step(dt, view.hiddenJoints());
	}

	private static io.github.westernbear.celerant.loco.LocoParams localLocoParams(
		AbstractClientPlayer player, AvatarRenderState state, boolean airborne) {
		if (player == null) {
			return io.github.westernbear.celerant.loco.LocoParams.IDLE;
		}
		var delta = player.getDeltaMovement();
		float time = player.tickCount / 20.0F;
		return io.github.westernbear.celerant.loco.LocoParamExtractor.from(
			(float) delta.x, (float) delta.y, (float) delta.z,
			!airborne && player.onGround(), state.isCrouching, player.isSprinting(), time);
	}

	private void applyHeadFromPlayer(PlayerModel playerModel) {
		if (rig == null || playerModel == null) {
			return;
		}
		rig.rotateEuler("head", playerModel.head.xRot, playerModel.head.yRot, playerModel.head.zRot);
		rig.rotateEuler("neck",
			playerModel.head.xRot * 0.35F, playerModel.head.yRot * 0.35F, playerModel.head.zRot * 0.35F);
	}

	private void finishLoad(long ticket, ParsedModel parsed, Throwable error, Vec3 fallbackPosition,
		BiConsumer<Boolean, String> onFinished) {
		if (ticket != generation) {
			return;
		}
		loading = false;
		if (error != null) {
			Throwable cause = unwrap(error);
			Celerant.LOGGER.error("Could not load VRM", cause);
			String result = "VRM load failed: " + safeMessage(cause);
			message(result);
			if (onFinished != null) {
				onFinished.accept(false, result);
			}
			return;
		}

		List<Runnable> newCleanup = new ArrayList<>();
		RenderedGltfModel newModel;
		VrmRig newRig;
		io.github.westernbear.celerant.client.physics.BoneClothSimulator newSprings;
		try {
			Path sidecar = sidecarFor(parsed.path());
			newModel = new RenderedGltfModel(newCleanup, parsed.gltfModel(), sidecar);
			newRig = VrmRig.create(parsed.gltfModel(), parsed.humanoid());
			newSprings = parsed.springBones();
		} catch (RuntimeException exception) {
			runCleanup(newCleanup);
			Celerant.LOGGER.error("Could not prepare VRM render data", exception);
			String result = "VRM render preparation failed: " + safeMessage(exception);
			message(result);
			if (onFinished != null) {
				onFinished.accept(false, result);
			}
			return;
		}

		Path previousPath = loadedPath;
		boolean previousAvatarEnabled = avatarEnabled;
		releaseModel();
		model = newModel;
		rig = newRig;
		springBones = newSprings;
		springBones.setEnabled(springBoneEnabled);
		firstPersonView = parsed.renderViews().firstPerson();
		thirdPersonView = parsed.renderViews().thirdPerson();
		firstPersonAnchor = parsed.renderViews().firstPersonAnchor();
		cleanup = newCleanup;
		expressions = parsed.expressions();
		baseWeights = captureBaseWeights(expressions);
		loadedPath = parsed.path();
		fileSize = parsed.fileSize();
		sceneIndex = parsed.sceneIndex();
		vrmVersion = parsed.vrmVersion();
		vrm0 = parsed.vrm0();
		position = position == null ? fallbackPosition : position;
		String result = "Loaded " + loadedPath.getFileName() + " (" + expressions.size() + " expressions"
			+ (springBones.isEmpty() ? "" : ", " + springBones.graphCount() + " spring chains") + ")";
		message(result);
		if (previousAvatarEnabled) {
			CelerantApiImpl.fireEvent(AvatarLifecycleListener.Event.AVATAR_DISABLED, previousPath);
		}
		if (previousPath != null) {
			CelerantApiImpl.fireEvent(AvatarLifecycleListener.Event.UNLOADED, previousPath);
		}
		CelerantApiImpl.fireEvent(AvatarLifecycleListener.Event.LOADED);
		if (onFinished != null) {
			onFinished.accept(true, result);
		}
	}

	private void releaseModel() {
		runCleanup(cleanup);
		model = null;
		posePrepared = false;
		lastPoseFrameNs = Long.MIN_VALUE;
		poseAnchorFrameNs = Long.MIN_VALUE;
		rig = null;
		tracking.clear();
		lastTracked = null;
		springBones = io.github.westernbear.celerant.client.physics.BoneClothSimulator.empty();
		firstPersonView = RenderedGltfModel.FULL_VIEW;
		thirdPersonView = RenderedGltfModel.FULL_VIEW;
		firstPersonAnchor = null;
		cleanup = List.of();
		expressions = Map.of();
		baseWeights = new IdentityHashMap<>();
		loadedPath = null;
		fileSize = 0;
		sceneIndex = 0;
		vrmVersion = "-";
		avatarEnabled = false;
		vrm0 = false;
		activeExpression = null;
		activeExpressionWeight = 0.0F;
		poseOverride = null;
		poseOverrideTranslations = null;
	}

	private void restoreBaseWeights() {
		baseWeights.forEach((node, weights) -> node.setWeights(weights.clone()));
	}

	private static ParsedModel readModel(Path gameDirectory, String fileName) {
		try {
			return readResolvedModel(resolveModelPath(gameDirectory, fileName));
		} catch (IOException | RuntimeException exception) {
			throw new IllegalStateException(exception.getMessage(), exception);
		}
	}

	private static ParsedModel readModel(Path path) {
		try {
			return readResolvedModel(resolveSelectedModelPath(path));
		} catch (IOException | RuntimeException exception) {
			throw new IllegalStateException(exception.getMessage(), exception);
		}
	}

	/**
	 * Derives the sidecar the first time a model is loaded. Derivation only reads
	 * the model and writes new files, so a failure leaves a model without generated
	 * toon data (the neutral fallback) rather than blocking the load.
	 */
	static Path sidecarFor(Path path) {
		return path.resolveSibling(path.getFileName() + ".toon.json");
	}

	private static void ensureToonProfile(Path path) {
		Path profile = sidecarFor(path);
		try {
			if (!Files.isRegularFile(profile)) {
				String name = path.getFileName().toString();
				String stem = name.substring(0, name.length() - ".vrm".length()).toLowerCase(Locale.ROOT);
				Celerant.LOGGER.info("Deriving Toon assets for {} automatically", name);
				ToonAssetGenerator.generate(path, path.getParent(), stem + "-toon", profile);
			}
			// Applies the configured style, or migrates a profile generated before
			// styles were recorded.
			ToonStyleProfile.apply(profile, ToonShader.getStyle());
		} catch (IOException | RuntimeException exception) {
			Celerant.LOGGER.warn("Could not prepare Toon assets for {}", path.getFileName(), exception);
		}
	}

	private static ParsedModel readResolvedModel(Path path) throws IOException {
		byte[] data = readBounded(path);
		JsonObject json = readGlbJson(data);
		validateSelfContained(json);
		RawExpressions rawExpressions = parseRawExpressions(json);
		Map<String, Integer> humanoid = parseHumanoid(json);
		RawFirstPerson rawFirstPerson = parseFirstPerson(json);
		GltfModel gltfModel = new GltfModelReader().readWithoutReferences(new ByteArrayInputStream(data));
		if (gltfModel.getSceneModels().isEmpty()) {
			throw new IOException("VRM has no renderable scene");
		}
		int sceneIndex = integer(json, "scene", 0);
		if (sceneIndex < 0 || sceneIndex >= gltfModel.getSceneModels().size()) {
			throw new IOException("VRM default scene index is out of range");
		}
		for (Map.Entry<String, Integer> bone : humanoid.entrySet()) {
			if (bone.getValue() >= gltfModel.getNodeModels().size()) {
				throw new IOException("VRM humanoid bone " + bone.getKey() + " has an invalid node index");
			}
		}
		Map<String, VrmExpression> expressions = resolveExpressions(gltfModel, rawExpressions);
		RenderViews renderViews = resolveRenderViews(gltfModel, humanoid, rawFirstPerson);
		io.github.westernbear.celerant.client.physics.BoneClothSimulator springBones =
			io.github.westernbear.celerant.client.physics.VrmSpringBoneParser.parse(json, gltfModel, humanoid);
		ensureToonProfile(path);
		return new ParsedModel(path, data.length, gltfModel, expressions, humanoid, renderViews, sceneIndex,
			rawExpressions.version(), "0.x".equals(rawExpressions.version()), springBones);
	}

	private static Path resolveSelectedModelPath(Path path) throws IOException {
		if (path == null || !path.toString().toLowerCase(Locale.ROOT).endsWith(".vrm")) {
			throw new IOException("only .vrm files are allowed");
		}
		Path realPath = path.toAbsolutePath().normalize().toRealPath();
		if (!realPath.toString().toLowerCase(Locale.ROOT).endsWith(".vrm")
			|| !Files.isRegularFile(realPath, LinkOption.NOFOLLOW_LINKS)) {
			throw new IOException("model is not a regular .vrm file");
		}
		return realPath;
	}

	private static Path resolveModelPath(Path gameDirectory, String fileName) throws IOException {
		if (fileName == null || fileName.isBlank()) {
			throw new IOException("model file is empty");
		}

		Path relative;
		try {
			relative = Path.of(fileName.trim());
		} catch (InvalidPathException exception) {
			throw new IOException("invalid model path", exception);
		}
		if (relative.isAbsolute() || !relative.toString().toLowerCase(Locale.ROOT).endsWith(".vrm")) {
			throw new IOException("only relative .vrm paths are allowed");
		}

		Path realGameRoot = gameDirectory.toAbsolutePath().normalize().toRealPath();
		Path celerantDirectory = realGameRoot.resolve("celerant");
		if (Files.isSymbolicLink(celerantDirectory)) {
			throw new IOException("celerant directory may not be a symbolic link");
		}
		Files.createDirectories(celerantDirectory);
		Path modelRoot = celerantDirectory.resolve("models");
		if (Files.isSymbolicLink(modelRoot)) {
			throw new IOException("model directory may not be a symbolic link");
		}
		Files.createDirectories(modelRoot);
		Path realModelRoot = modelRoot.toRealPath();
		if (!realModelRoot.startsWith(realGameRoot)) {
			throw new IOException("model directory escapes the game directory");
		}

		Path candidate = realModelRoot.resolve(relative).normalize();
		if (!candidate.startsWith(realModelRoot)) {
			throw new IOException("model path escapes celerant/models");
		}
		Path realPath = candidate.toRealPath();
		if (!realPath.startsWith(realModelRoot) || !Files.isRegularFile(realPath, LinkOption.NOFOLLOW_LINKS)) {
			throw new IOException("model is not a regular file inside celerant/models");
		}
		return realPath;
	}

	private static byte[] readBounded(Path path) throws IOException {
		try (SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.READ)) {
			long size = channel.size();
			if (size <= 0 || size > MAX_BYTES) {
				throw new IOException("model must be between 1 byte and 256 MiB");
			}

			byte[] data = new byte[(int) size];
			ByteBuffer destination = ByteBuffer.wrap(data);
			while (destination.hasRemaining()) {
				if (channel.read(destination) < 0) {
					throw new IOException("model changed while loading");
				}
			}
			if (channel.read(ByteBuffer.allocate(1)) >= 0) {
				throw new IOException("model grew beyond the checked size");
			}
			return data;
		}
	}

	private static JsonObject readGlbJson(byte[] data) throws IOException {
		if (data.length < 20) {
			throw new IOException("not a GLB/VRM file");
		}
		ByteBuffer header = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		if (header.getInt(0) != GLB_MAGIC || header.getInt(4) != 2
			|| Integer.toUnsignedLong(header.getInt(8)) != data.length) {
			throw new IOException("invalid GLB 2.0 header");
		}

		int jsonLength = header.getInt(12);
		if (jsonLength < 2 || header.getInt(16) != GLB_JSON || jsonLength > data.length - 20) {
			throw new IOException("invalid GLB JSON chunk");
		}
		int jsonEnd = 20 + jsonLength;
		while (jsonEnd > 20 && (data[jsonEnd - 1] == 0 || Character.isWhitespace(data[jsonEnd - 1]))) {
			jsonEnd--;
		}
		JsonElement root = JsonParser.parseString(new String(data, 20, jsonEnd - 20, StandardCharsets.UTF_8));
		if (!root.isJsonObject()) {
			throw new IOException("GLB JSON root is not an object");
		}
		return root.getAsJsonObject();
	}

	private static void validateSelfContained(JsonObject root) throws IOException {
		JsonObject extensions = object(root, "extensions");
		if (object(extensions, "VRM") == null && object(extensions, "VRMC_vrm") == null) {
			throw new IOException("file does not contain a VRM 0.x or VRM 1.0 extension");
		}
		JsonArray required = array(root, "extensionsRequired");
		if (required != null) {
			for (JsonElement element : required) {
				if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
					throw new IOException("invalid required glTF extension name");
				}
				String extension = element.getAsString();
				if (!SUPPORTED_REQUIRED_EXTENSIONS.contains(extension)) {
					throw new IOException("unsupported required glTF extension: " + extension);
				}
			}
		}
		validateResources(array(root, "buffers"), "buffer");
		validateResources(array(root, "images"), "image");
	}

	private static void validateResources(JsonArray resources, String kind) throws IOException {
		if (resources == null) {
			return;
		}
		for (JsonElement element : resources) {
			if (!element.isJsonObject()) {
				throw new IOException("invalid " + kind + " entry");
			}
			JsonObject resource = element.getAsJsonObject();
			String uri = string(resource, "uri");
			JsonObject extras = object(resource, "extras");
			if ((uri != null && !uri.startsWith("data:"))
				|| (extras != null && extras.has(Constants.RESOURCE_LOCATION))) {
				throw new IOException("external " + kind + " resources are not allowed");
			}
		}
	}

	static Map<String, Integer> parseHumanoid(JsonObject root) throws IOException {
		JsonObject extensions = object(root, "extensions");
		JsonObject vrm1 = object(extensions, "VRMC_vrm");
		LinkedHashMap<String, Integer> bones = new LinkedHashMap<>();
		if (vrm1 != null) {
			JsonObject humanBones = object(object(vrm1, "humanoid"), "humanBones");
			if (humanBones != null) {
				for (Map.Entry<String, JsonElement> entry : humanBones.entrySet()) {
					JsonObject bone = entry.getValue().isJsonObject() ? entry.getValue().getAsJsonObject() : null;
					addHumanoidBone(bones, entry.getKey(), integer(bone, "node", -1));
				}
			}
		} else {
			JsonArray humanBones = array(object(object(extensions, "VRM"), "humanoid"), "humanBones");
			if (humanBones != null) {
				for (JsonElement element : humanBones) {
					JsonObject bone = element.isJsonObject() ? element.getAsJsonObject() : null;
					addHumanoidBone(bones, string(bone, "bone"), integer(bone, "node", -1));
				}
			}
		}

		HashSet<Integer> nodes = new HashSet<>();
		for (Map.Entry<String, Integer> bone : bones.entrySet()) {
			if (!nodes.add(bone.getValue())) {
				throw new IOException("VRM humanoid maps more than one bone to node " + bone.getValue());
			}
		}
		return Map.copyOf(bones);
	}

	private static void addHumanoidBone(Map<String, Integer> output, String name, int node) throws IOException {
		if (name == null || name.isBlank() || node < 0) {
			return;
		}
		if (output.putIfAbsent(name, node) != null) {
			throw new IOException("VRM humanoid contains duplicate bone " + name);
		}
	}

	static RawFirstPerson parseFirstPerson(JsonObject root) throws IOException {
		JsonObject extensions = object(root, "extensions");
		JsonObject vrm1 = object(extensions, "VRMC_vrm");
		boolean nodeIndexed = vrm1 != null;
		JsonObject firstPerson = object(nodeIndexed ? vrm1 : object(extensions, "VRM"), "firstPerson");
		int firstPersonBone = nodeIndexed ? -1 : integer(firstPerson, "firstPersonBone", -1);
		float[] offset = null;
		// VRM0: firstPersonBoneOffset. VRM1: lookAt.offsetFromHeadBone (HMD/eye hint).
		JsonObject rawOffset = nodeIndexed
			? object(object(vrm1, "lookAt"), "offsetFromHeadBone")
			: object(firstPerson, "firstPersonBoneOffset");
		JsonArray vector = nodeIndexed ? array(object(vrm1, "lookAt"), "offsetFromHeadBone") : null;
		if (vector != null) {
			// VRM 1.0 uses a glTF-local [x,y,z], not the legacy Unity-space object.
			if (vector.size() != 3) throw new IOException("invalid VRM lookAt offset");
			offset = new float[3];
			for (int i = 0; i < 3; i++) {
				JsonElement value = vector.get(i);
				if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
					|| !Float.isFinite(offset[i] = value.getAsFloat())) {
					throw new IOException("invalid VRM lookAt offset");
				}
			}
		} else if (rawOffset != null) {
			float[] parsed = {
				decimal(rawOffset, "x", 0.0F), decimal(rawOffset, "y", 0.0F), -decimal(rawOffset, "z", 0.0F)
			};
			if (!finite(parsed)) {
				throw new IOException("VRM first-person bone offset is not finite");
			}
			offset = parsed;
		}
		JsonArray annotations = array(firstPerson, "meshAnnotations");
		LinkedHashMap<Integer, ViewType> result = new LinkedHashMap<>();
		if (annotations == null) {
			return new RawFirstPerson(nodeIndexed, firstPersonBone, offset, result);
		}

		String indexName = nodeIndexed ? "node" : "mesh";
		String typeName = nodeIndexed ? "type" : "firstPersonFlag";
		for (JsonElement element : annotations) {
			JsonObject annotation = element.isJsonObject() ? element.getAsJsonObject() : null;
			int index = integer(annotation, indexName, -1);
			String rawType = string(annotation, typeName);
			if (index < 0 || rawType == null) {
				throw new IOException("invalid VRM first-person mesh annotation");
			}
			ViewType type = switch (rawType.toLowerCase(Locale.ROOT)) {
				case "auto" -> ViewType.AUTO;
				case "both" -> ViewType.BOTH;
				case "firstpersononly" -> ViewType.FIRST_PERSON_ONLY;
				case "thirdpersononly" -> ViewType.THIRD_PERSON_ONLY;
				default -> throw new IOException("unsupported VRM first-person annotation type: " + rawType);
			};
			if (result.putIfAbsent(index, type) != null) {
				throw new IOException("duplicate VRM first-person annotation index " + index);
			}
		}
		return new RawFirstPerson(nodeIndexed, firstPersonBone, offset, result);
	}

	private static RenderViews resolveRenderViews(GltfModel model, Map<String, Integer> humanoid,
		RawFirstPerson raw) throws IOException {
		Set<NodeModel> hiddenJoints = identitySet();
		Integer headIndex = raw.firstPersonBone() >= 0 ? raw.firstPersonBone() : humanoid.get("head");
		FirstPersonAnchor firstPersonAnchor = null;
		if (headIndex != null) {
			if (headIndex >= model.getNodeModels().size()) {
				throw new IOException("VRM first-person bone index is out of range");
			}
			NodeModel head = model.getNodeModels().get(headIndex);
			collectDescendants(head, hiddenJoints);
			// Always anchor FP to the head (default offset 0). Without this, FP falls back to
			// foot-relative placement and draws the full body into the near plane (huge fill-rate hit).
			float[] offset = raw.offset() != null ? raw.offset() : new float[] {0.0F, 0.0F, 0.0F};
			firstPersonAnchor = new FirstPersonAnchor(head, offset);
			if (!finite(firstPersonAnchor.position())) {
				throw new IOException("VRM first-person camera anchor is not finite");
			}
		}
		Integer neckIndex = humanoid.get("neck");
		if (neckIndex != null) {
			// ponytail: the Minecraft eye camera exposes neck-weighted head seam triangles on common VRM0 exports.
			hiddenJoints.add(model.getNodeModels().get(neckIndex));
		}

		Set<NodeModel> firstOnlyNodes = identitySet();
		Set<NodeModel> thirdOnlyNodes = identitySet();
		Set<NodeModel> autoNodes = identitySet();
		Set<MeshModel> firstOnlyMeshes = identitySet();
		Set<MeshModel> thirdOnlyMeshes = identitySet();
		Set<MeshModel> autoMeshes = identitySet();
		if (raw.nodeIndexed()) {
			List<NodeModel> nodes = model.getNodeModels();
			IdentityHashMap<NodeModel, ViewType> types = new IdentityHashMap<>();
			for (NodeModel node : nodes) {
				if (!node.getMeshModels().isEmpty()) {
					types.put(node, ViewType.AUTO);
				}
			}
			for (Map.Entry<Integer, ViewType> annotation : raw.annotations().entrySet()) {
				if (annotation.getKey() >= nodes.size()) {
					throw new IOException("VRM first-person node index is out of range");
				}
				types.put(nodes.get(annotation.getKey()), annotation.getValue());
			}
			types.forEach((node, type) -> addViewType(type, node, firstOnlyNodes, thirdOnlyNodes, autoNodes));
		} else {
			List<MeshModel> meshes = model.getMeshModels();
			IdentityHashMap<MeshModel, ViewType> types = new IdentityHashMap<>();
			for (MeshModel mesh : meshes) {
				types.put(mesh, ViewType.AUTO);
			}
			for (Map.Entry<Integer, ViewType> annotation : raw.annotations().entrySet()) {
				if (annotation.getKey() >= meshes.size()) {
					throw new IOException("VRM first-person mesh index is out of range");
				}
				types.put(meshes.get(annotation.getKey()), annotation.getValue());
			}
			types.forEach((mesh, type) -> addViewType(type, mesh, firstOnlyMeshes, thirdOnlyMeshes, autoMeshes));
		}

		return new RenderViews(
			new RenderedGltfModel.RenderView(hiddenJoints, thirdOnlyNodes, thirdOnlyMeshes, autoNodes, autoMeshes),
			new RenderedGltfModel.RenderView(Set.of(), firstOnlyNodes, firstOnlyMeshes, Set.of(), Set.of()),
			firstPersonAnchor);
	}

	private static <T> void addViewType(ViewType type, T value, Set<T> firstOnly, Set<T> thirdOnly,
		Set<T> automatic) {
		switch (type) {
			case FIRST_PERSON_ONLY -> firstOnly.add(value);
			case THIRD_PERSON_ONLY -> thirdOnly.add(value);
			case AUTO -> automatic.add(value);
			case BOTH -> {
			}
		}
	}

	private static void collectDescendants(NodeModel node, Set<NodeModel> output) {
		if (!output.add(node)) {
			return;
		}
		for (NodeModel child : node.getChildren()) {
			collectDescendants(child, output);
		}
	}

	private static <T> Set<T> identitySet() {
		return Collections.newSetFromMap(new IdentityHashMap<>());
	}

	static RawExpressions parseRawExpressions(JsonObject root) {
		JsonObject extensions = object(root, "extensions");
		JsonObject vrm1 = object(extensions, "VRMC_vrm");
		if (vrm1 != null) {
			LinkedHashMap<String, RawExpression> expressions = new LinkedHashMap<>();
			JsonObject groups = object(vrm1, "expressions");
			parseVrm1Expressions(object(groups, "preset"), expressions);
			parseVrm1Expressions(object(groups, "custom"), expressions);
			return new RawExpressions("1.0", expressions);
		}

		LinkedHashMap<String, RawExpression> expressions = new LinkedHashMap<>();
		JsonObject vrm0 = object(extensions, "VRM");
		JsonObject master = object(vrm0, "blendShapeMaster");
		JsonArray groups = array(master, "blendShapeGroups");
		if (groups != null) {
			for (JsonElement element : groups) {
				if (!element.isJsonObject()) {
					continue;
				}
				JsonObject group = element.getAsJsonObject();
				String preset = string(group, "presetName");
				String name = preset == null || preset.isBlank() || "unknown".equalsIgnoreCase(preset)
					? string(group, "name") : preset;
				boolean binary = bool(group, "isBinary", false);
				List<RawBinding> bindings = new ArrayList<>();
				JsonArray binds = array(group, "binds");
				if (binds != null) {
					for (JsonElement bindElement : binds) {
						JsonObject bind = bindElement.isJsonObject() ? bindElement.getAsJsonObject() : null;
						int mesh = integer(bind, "mesh", -1);
						int target = integer(bind, "index", -1);
						float weight = decimal(bind, "weight", 0.0F) / 100.0F;
						if (mesh >= 0 && target >= 0) {
							bindings.add(new RawBinding(-1, mesh, target, clamp01(weight)));
						}
					}
				}
				addRawExpression(expressions, name, bindings, binary);
			}
		}
		return new RawExpressions("0.x", expressions);
	}

	private static void parseVrm1Expressions(JsonObject source, LinkedHashMap<String, RawExpression> output) {
		if (source == null) {
			return;
		}
		for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
			if (!entry.getValue().isJsonObject()) {
				continue;
			}
			JsonObject expression = entry.getValue().getAsJsonObject();
			List<RawBinding> bindings = new ArrayList<>();
			JsonArray binds = array(expression, "morphTargetBinds");
			if (binds != null) {
				for (JsonElement bindElement : binds) {
					JsonObject bind = bindElement.isJsonObject() ? bindElement.getAsJsonObject() : null;
					int node = integer(bind, "node", -1);
					int target = integer(bind, "index", -1);
					float weight = decimal(bind, "weight", 0.0F);
					if (node >= 0 && target >= 0) {
						bindings.add(new RawBinding(node, -1, target, clamp01(weight)));
					}
				}
			}
			addRawExpression(output, entry.getKey(), bindings, bool(expression, "isBinary", false),
				overrideMode(expression, "overrideMouth"),
				overrideMode(expression, "overrideBlink"),
				overrideMode(expression, "overrideLookAt"));
		}
	}

	private static OverrideMode overrideMode(JsonObject expression, String key) {
		String value = string(expression, key);
		if (value == null) {
			return OverrideMode.NONE;
		}
		return switch (value.trim().toLowerCase(Locale.ROOT)) {
			case "block" -> OverrideMode.BLOCK;
			case "blend" -> OverrideMode.BLEND;
			default -> OverrideMode.NONE;
		};
	}

	private static void addRawExpression(LinkedHashMap<String, RawExpression> output, String name,
		List<RawBinding> bindings, boolean binary) {
		addRawExpression(output, name, bindings, binary, OverrideMode.NONE, OverrideMode.NONE, OverrideMode.NONE);
	}

	private static void addRawExpression(LinkedHashMap<String, RawExpression> output, String name,
		List<RawBinding> bindings, boolean binary, OverrideMode overrideMouth, OverrideMode overrideBlink,
		OverrideMode overrideLookAt) {
		if (name != null && !name.isBlank() && !bindings.isEmpty()) {
			output.putIfAbsent(normalizeName(name), new RawExpression(name, List.copyOf(bindings), binary,
				overrideMouth, overrideBlink, overrideLookAt));
		}
	}

	private static Map<String, VrmExpression> resolveExpressions(GltfModel model, RawExpressions raw) {
		LinkedHashMap<String, VrmExpression> resolved = new LinkedHashMap<>();
		List<NodeModel> nodes = model.getNodeModels();
		List<MeshModel> meshes = model.getMeshModels();
		for (Map.Entry<String, RawExpression> entry : raw.expressions().entrySet()) {
			List<MorphBinding> bindings = new ArrayList<>();
			for (RawBinding rawBinding : entry.getValue().bindings()) {
				if (rawBinding.node() >= 0 && rawBinding.node() < nodes.size()) {
					addResolvedBinding(bindings, nodes.get(rawBinding.node()), rawBinding);
				} else if (rawBinding.mesh() >= 0 && rawBinding.mesh() < meshes.size()) {
					MeshModel mesh = meshes.get(rawBinding.mesh());
					for (NodeModel node : nodes) {
						if (node.getMeshModels().contains(mesh)) {
							addResolvedBinding(bindings, node, rawBinding);
						}
					}
				}
			}
			if (!bindings.isEmpty()) {
				RawExpression rawExpression = entry.getValue();
				resolved.put(entry.getKey(), new VrmExpression(
					rawExpression.name(), List.copyOf(bindings), rawExpression.binary(),
					rawExpression.overrideMouth(), rawExpression.overrideBlink(), rawExpression.overrideLookAt()));
			}
		}
		return resolved;
	}

	private static void addResolvedBinding(List<MorphBinding> output, NodeModel node, RawBinding binding) {
		if (binding.target() < targetCount(node)) {
			output.add(new MorphBinding(node, binding.target(), binding.weight()));
		}
	}

	private static IdentityHashMap<NodeModel, float[]> captureBaseWeights(Map<String, VrmExpression> expressions) {
		IdentityHashMap<NodeModel, Integer> requiredSizes = new IdentityHashMap<>();
		for (VrmExpression expression : expressions.values()) {
			for (MorphBinding binding : expression.bindings()) {
				requiredSizes.merge(binding.node(), binding.target() + 1, Math::max);
			}
		}

		IdentityHashMap<NodeModel, float[]> result = new IdentityHashMap<>();
		requiredSizes.forEach((node, requiredSize) -> {
			int size = Math.max(requiredSize, targetCount(node));
			float[] weights = node.getWeights();
			if (weights == null) {
				weights = node.getMeshModels().stream().map(MeshModel::getWeights).filter(value -> value != null)
					.findFirst().orElse(new float[0]);
			}
			float[] base = Arrays.copyOf(weights, Math.max(size, weights.length));
			node.setWeights(base.clone());
			result.put(node, base);
		});
		return result;
	}

	private static int targetCount(NodeModel node) {
		int count = 0;
		for (MeshModel mesh : node.getMeshModels()) {
			if (mesh.getWeights() != null) {
				count = Math.max(count, mesh.getWeights().length);
			}
			for (MeshPrimitiveModel primitive : mesh.getMeshPrimitiveModels()) {
				count = Math.max(count, primitive.getTargets().size());
			}
		}
		return count;
	}

	private static void runCleanup(List<Runnable> cleanup) {
		for (Runnable action : cleanup) {
			try {
				action.run();
			} catch (RuntimeException exception) {
				Celerant.LOGGER.warn("Could not release VRM render resource", exception);
			}
		}
	}

	private static void message(String text) {
		Minecraft client = Minecraft.getInstance();
		if (client.player != null) {
			client.player.sendSystemMessage(Component.literal("[Celerant] " + text));
		}
	}

	private static Throwable unwrap(Throwable error) {
		Throwable current = error;
		while (current.getCause() != null
			&& (current instanceof java.util.concurrent.CompletionException
				|| current instanceof java.util.concurrent.ExecutionException)) {
			current = current.getCause();
		}
		return current;
	}

	private static String safeMessage(Throwable error) {
		return error.getMessage() == null || error.getMessage().isBlank()
			? error.getClass().getSimpleName() : error.getMessage();
	}

	private static String normalizeName(String name) {
		return name.toLowerCase(Locale.ROOT);
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	static float expressionWeight(boolean binary, float value) {
		return binary ? (value >= 0.5F ? 1.0F : 0.0F) : clamp01(value);
	}

	private static JsonObject object(JsonObject parent, String name) {
		if (parent == null) {
			return null;
		}
		JsonElement element = parent.get(name);
		return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
	}

	private static JsonArray array(JsonObject parent, String name) {
		if (parent == null) {
			return null;
		}
		JsonElement element = parent.get(name);
		return element != null && element.isJsonArray() ? element.getAsJsonArray() : null;
	}

	private static String string(JsonObject parent, String name) {
		if (parent == null) {
			return null;
		}
		JsonElement element = parent.get(name);
		return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
			? element.getAsString() : null;
	}

	private static int integer(JsonObject parent, String name, int fallback) {
		if (parent == null) {
			return fallback;
		}
		JsonElement element = parent.get(name);
		try {
			return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
				? element.getAsInt() : fallback;
		} catch (NumberFormatException exception) {
			return fallback;
		}
	}

	private static float decimal(JsonObject parent, String name, float fallback) {
		if (parent == null) {
			return fallback;
		}
		JsonElement element = parent.get(name);
		try {
			float value = element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
				? element.getAsFloat() : fallback;
			return Float.isFinite(value) ? value : fallback;
		} catch (NumberFormatException exception) {
			return fallback;
		}
	}

	private static boolean bool(JsonObject parent, String name, boolean fallback) {
		if (parent == null) {
			return fallback;
		}
		JsonElement element = parent.get(name);
		return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()
			? element.getAsBoolean() : fallback;
	}

	private static boolean finite(float[] values) {
		for (float value : values) {
			if (!Float.isFinite(value)) {
				return false;
			}
		}
		return true;
	}

	static int vrmOverlay() {
		return ToonShader.isEnabled()
			? RenderedGltfModel.MTOON_OVERLAY_REQUEST : OverlayTexture.NO_OVERLAY;
	}


	private record ParsedModel(Path path, long fileSize, GltfModel gltfModel,
		Map<String, VrmExpression> expressions, Map<String, Integer> humanoid, RenderViews renderViews, int sceneIndex,
		String vrmVersion, boolean vrm0,
		io.github.westernbear.celerant.client.physics.BoneClothSimulator springBones) {
	}

	private record RenderViews(RenderedGltfModel.RenderView firstPerson,
		RenderedGltfModel.RenderView thirdPerson, FirstPersonAnchor firstPersonAnchor) {
	}

	static final class FirstPersonAnchor {
		private final NodeModel bone;
		private final float[] offset;
		private final float[] transform = new float[16];
		private final float[] position = new float[3];

		FirstPersonAnchor(NodeModel bone, float[] offset) {
			this.bone = bone;
			this.offset = offset.clone();
		}

		float[] position() {
			float[] matrix = bone.computeGlobalTransform(transform);
			float x = offset[0];
			float y = offset[1];
			float z = offset[2];
			position[0] = matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12];
			position[1] = matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13];
			position[2] = matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14];
			return position;
		}
	}

	record RawFirstPerson(boolean nodeIndexed, int firstPersonBone, float[] offset,
		LinkedHashMap<Integer, ViewType> annotations) {
	}

	enum ViewType {
		AUTO,
		BOTH,
		FIRST_PERSON_ONLY,
		THIRD_PERSON_ONLY
	}

	private record VrmExpression(String name, List<MorphBinding> bindings, boolean binary,
		OverrideMode overrideMouth, OverrideMode overrideBlink, OverrideMode overrideLookAt) {
	}

	private record ActiveExpression(VrmExpression expression, float weight) {
	}

	private record MorphBinding(NodeModel node, int target, float weight) {
	}

	enum OverrideMode {
		NONE,
		BLOCK,
		BLEND
	}

	enum ExpressionGroup {
		MOUTH,
		BLINK,
		LOOK_AT,
		CUSTOM
	}

	record RawExpressions(String version, LinkedHashMap<String, RawExpression> expressions) {
	}

	record RawExpression(String name, List<RawBinding> bindings, boolean binary,
		OverrideMode overrideMouth, OverrideMode overrideBlink, OverrideMode overrideLookAt) {
	}

	record RawBinding(int node, int mesh, int target, float weight) {
	}
}
