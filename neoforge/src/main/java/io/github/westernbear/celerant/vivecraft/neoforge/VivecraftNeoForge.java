package io.github.westernbear.celerant.vivecraft.neoforge;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;

import io.github.westernbear.celerant.vivecraft.Platform;
import io.github.westernbear.celerant.vivecraft.TrackingController;
import io.github.westernbear.celerant.vivecraft.VivecraftAddon;
import io.github.westernbear.celerant.vivecraft.VivecraftCommands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(VivecraftAddon.MOD_ID)
public final class VivecraftNeoForge {

	public VivecraftNeoForge(IEventBus modEventBus) {
		if (!FMLEnvironment.getDist().isClient()) {
			return;
		}
		NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
		NeoForge.EVENT_BUS.addListener(this::onDisconnect);
		TrackingController.getInstance().initialize(new Platform() {
			@Override
			public boolean isModLoaded(String modId) {
				return net.neoforged.fml.ModList.get().isLoaded(modId);
			}

			@Override
			public void onClientPlayerQuit(Runnable callback) {
				quitCallback = callback;
			}
		});
	}

	private static Runnable quitCallback = () -> {
	};

	private void onRegisterCommands(RegisterClientCommandsEvent event) {
		VivecraftCommands.register(event.getDispatcher(), new VivecraftCommands.Source<CommandSourceStack>() {
			@Override
			public LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
				return Commands.literal(name);
			}

			@Override
			public <T> RequiredArgumentBuilder<CommandSourceStack, T> argument(String name,
					ArgumentType<T> type) {
				return Commands.argument(name, type);
			}

			@Override
			public int feedback(CommandSourceStack source, String message) {
				source.sendSuccess(() -> Component.literal(message), false);
				return 1;
			}
		});
	}

	private void onDisconnect(ClientPlayerNetworkEvent.LoggingOut event) {
		quitCallback.run();
	}
}
