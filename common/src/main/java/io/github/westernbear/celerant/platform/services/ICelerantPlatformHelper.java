package io.github.westernbear.celerant.platform.services;

import java.util.function.Consumer;

import io.github.westernbear.celerant.Celerant;
import io.github.westernbear.celerant.client.CelerantConfig;
import io.github.westernbear.celerant.platform.LevelRenderBridge;
import net.minecraft.client.KeyMapping;

public interface ICelerantPlatformHelper {

	boolean isModLoaded(String modId);

	void registerClientTick(Runnable onEndTick);

	void registerKeyMapping(KeyMapping mapping);

	void registerCollectSubmits(Consumer<LevelRenderBridge> callback);

	void registerJoin(Runnable onJoin);

	void registerDisconnect(Runnable onDisconnect);

	/**
	 * Fabric registers payloads and receivers here. NeoForge payload registration is
	 * bound to the mod bus at entrypoint construction (RegisterPayloadHandlersEvent);
	 * its implementation here only binds the sender.
	 */
	void registerClientNetworking();

	/**
	 * Fabric registers the client command callback here. NeoForge registers via
	 * RegisterClientCommandsEvent bound to the game bus at entrypoint construction.
	 */
	void registerClientCommands();

	default boolean isShaderPackInUse() {
		if (!isModLoaded("iris") && !isModLoaded("oculus")) {
			return false;
		}
		try {
			Class<?> irisApi = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Object api = irisApi.getMethod("getInstance").invoke(null);
			return (boolean) irisApi.getMethod("isShaderPackInUse").invoke(api);
		} catch (ReflectiveOperationException exception) {
			Celerant.LOGGER.warn("Iris/Oculus mod present but IrisApi is unavailable", exception);
			return false;
		}
	}

	default void openConfig() {
		CelerantConfig.INSTANCE.open();
	}

	default String modelPathValue() {
		return CelerantConfig.INSTANCE.modelPathValue();
	}
}
