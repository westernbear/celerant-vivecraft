package io.github.westernbear.celerant.client;

import com.mojang.blaze3d.platform.InputConstants;

import io.github.westernbear.celerant.Celerant;
import io.github.westernbear.celerant.api.CelerantApiImpl;
import io.github.westernbear.celerant.client.net.CelerantNetworking;
import io.github.westernbear.celerant.platform.Services;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class CelerantClientBootstrap {

	private static final KeyMapping.Category INTERFACE_CATEGORY =
		KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Celerant.MOD_ID, "interface"));
	private static final KeyMapping OPEN_UI_KEY = new KeyMapping("key.celerant.open_ui",
		InputConstants.Type.KEYBOARD, InputConstants.KEY_V, INTERFACE_CATEGORY);
	private static final KeyMapping OPEN_RADIAL_KEY = new KeyMapping("key.celerant.open_radial",
		InputConstants.Type.KEYBOARD, InputConstants.KEY_B, INTERFACE_CATEGORY);
	private static volatile boolean disconnectPending;

	private CelerantClientBootstrap() {
	}

	public static void start(Runnable initializeConfig, Runnable syncConfig) {
		new CelerantApiImpl();
		Services.PLATFORM.registerKeyMapping(OPEN_UI_KEY);
		Services.PLATFORM.registerKeyMapping(OPEN_RADIAL_KEY);
		VrmRuntime.initialize();
		initializeConfig.run();
		Services.PLATFORM.registerClientNetworking();
		Services.PLATFORM.registerClientCommands();
		Services.PLATFORM.registerJoin(CelerantNetworking::announce);
		Services.PLATFORM.registerDisconnect(() -> {
			disconnectPending = true;
			CelerantNetworking.onDisconnect();
		});
		Services.PLATFORM.registerClientTick(() -> {
			syncConfig.run();
			while (OPEN_UI_KEY.consumeClick()) {
				Services.PLATFORM.openConfig();
			}
			while (OPEN_RADIAL_KEY.consumeClick()) {
				RadialMenuActions.open();
			}
			if (!disconnectPending) {
				return;
			}
			disconnectPending = false;
			VrmRuntime runtime = VrmRuntime.getInstance();
			runtime.unload();
			runtime.place(null);
		});
	}

	static KeyMapping uiKey() {
		return OPEN_UI_KEY;
	}

	static KeyMapping radialKey() {
		return OPEN_RADIAL_KEY;
	}
}
