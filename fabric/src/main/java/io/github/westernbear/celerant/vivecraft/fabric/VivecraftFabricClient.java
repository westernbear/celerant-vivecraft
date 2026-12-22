package io.github.westernbear.celerant.vivecraft.fabric;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;

import io.github.westernbear.celerant.vivecraft.Platform;
import io.github.westernbear.celerant.vivecraft.TrackingController;
import io.github.westernbear.celerant.vivecraft.VivecraftCommands;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

public final class VivecraftFabricClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		TrackingController.getInstance().initialize(new Platform() {
			@Override
			public boolean isModLoaded(String modId) {
				return FabricLoader.getInstance().isModLoaded(modId);
			}

			@Override
			public void onClientPlayerQuit(Runnable callback) {
				ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> callback.run());
			}
		});
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
			VivecraftCommands.register(dispatcher, new VivecraftCommands.Source<FabricClientCommandSource>() {
				@Override
				public LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
					return ClientCommands.literal(name);
				}

				@Override
				public <T> RequiredArgumentBuilder<FabricClientCommandSource, T> argument(String name,
						ArgumentType<T> type) {
					return ClientCommands.argument(name, type);
				}

				@Override
				public int feedback(FabricClientCommandSource source, String message) {
					source.sendFeedback(Component.literal(message));
					return 1;
				}
			}));
	}
}
