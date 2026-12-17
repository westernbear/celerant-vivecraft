package io.github.westernbear.celerant.client;

import net.fabricmc.api.ClientModInitializer;

public class CelerantFabricClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		CelerantClientBootstrap.start(CelerantConfig.INSTANCE::initialize, CelerantConfig.INSTANCE::syncRuntimeState);
	}
}
