package io.github.westernbear.celerant.client;

import io.github.westernbear.celerant.Celerant;
import io.github.westernbear.celerant.platform.NeoForgePlatformHelper;
import io.github.westernbear.celerant.platform.Services;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(Celerant.MOD_ID)
public final class CelerantNeoForge {

	public CelerantNeoForge(IEventBus modEventBus) {
		if (!FMLEnvironment.getDist().isClient()) {
			return;
		}
		NeoForgePlatformHelper.bindModBus(modEventBus);
		NeoForgePlatformHelper.bindGameBus(NeoForge.EVENT_BUS);
		NeoForge.EVENT_BUS.addListener(this::onJoin);
		NeoForge.EVENT_BUS.addListener(this::onDisconnect);
		// ponytail: OneConfig ships no NeoForge build; without it NeoForge runs on defaults plus /celerant vrm commands.
		boolean hasOneConfig = Services.PLATFORM.isModLoaded("oneconfig");
		CelerantClientBootstrap.start(
			() -> {
				if (hasOneConfig) {
					CelerantConfig.INSTANCE.initialize();
				}
			},
			() -> {
				if (hasOneConfig) {
					CelerantConfig.INSTANCE.syncRuntimeState();
				}
			});
	}

	private void onJoin(ClientPlayerNetworkEvent.LoggingIn event) {
		Minecraft.getInstance().execute(NeoForgePlatformHelper::runJoinCallback);
	}

	private void onDisconnect(ClientPlayerNetworkEvent.LoggingOut event) {
		NeoForgePlatformHelper.runDisconnectCallback();
	}
}
