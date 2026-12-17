package io.github.westernbear.celerant.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import io.github.westernbear.celerant.client.CelerantConfig;
import io.github.westernbear.celerant.client.VrmClientCommands;
import io.github.westernbear.celerant.client.net.CelerantNetworking;
import io.github.westernbear.celerant.platform.services.ICelerantPlatformHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class NeoForgePlatformHelper implements ICelerantPlatformHelper {

	private static final List<KeyMapping> pendingKeys = new ArrayList<>();
	private static Consumer<LevelRenderBridge> collectSubmits;
	private static Runnable tickCallback;
	private static Runnable joinCallback;
	private static Runnable disconnectCallback;

	public static void bindModBus(IEventBus modEventBus) {
		modEventBus.addListener(NeoForgePlatformHelper::onRegisterKeys);
		modEventBus.addListener(NeoForgePlatformHelper::onRegisterPayloads);
	}

	public static void bindGameBus(IEventBus gameBus) {
		gameBus.addListener(NeoForgePlatformHelper::onSubmitCustomGeometry);
		gameBus.addListener(NeoForgePlatformHelper::onClientTick);
		gameBus.addListener(NeoForgePlatformHelper::onRegisterCommands);
	}

	@Override
	public boolean isModLoaded(String modId) {
		return ModList.get().isLoaded(modId);
	}

	@Override
	public void registerClientTick(Runnable onEndTick) {
		tickCallback = onEndTick;
	}

	@Override
	public void registerKeyMapping(KeyMapping mapping) {
		pendingKeys.add(mapping);
	}

	@Override
	public void registerCollectSubmits(Consumer<LevelRenderBridge> callback) {
		collectSubmits = callback;
	}

	@Override
	public void registerJoin(Runnable onJoin) {
		joinCallback = onJoin;
	}

	@Override
	public void registerDisconnect(Runnable onDisconnect) {
		disconnectCallback = onDisconnect;
	}

	public static void runJoinCallback() {
		if (joinCallback != null) {
			joinCallback.run();
		}
	}

	public static void runDisconnectCallback() {
		if (disconnectCallback != null) {
			disconnectCallback.run();
		}
	}

	@Override
	public void registerClientNetworking() {
		CelerantNetworking.bind((type, payload) -> {
			var connection = net.minecraft.client.Minecraft.getInstance().getConnection();
			if (connection == null) {
				return false;
			}
			connection.send(payload);
			return true;
		});
	}

	@Override
	public void registerClientCommands() {
		// Registered via onRegisterCommands on the game bus.
	}

	@Override
	public void openConfig() {
		if (isModLoaded("oneconfig")) {
			CelerantConfig.INSTANCE.open();
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (client.player != null) {
			client.player.sendSystemMessage(Component.literal(
				"[Celerant] Settings UI needs OneConfig, which has no NeoForge build. Use /celerant vrm instead."));
		}
	}

	@Override
	public String modelPathValue() {
		return isModLoaded("oneconfig") ? CelerantConfig.INSTANCE.modelPathValue() : "";
	}

	private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
		for (KeyMapping mapping : pendingKeys) {
			event.register(mapping);
		}
	}

	private static void onRegisterCommands(RegisterClientCommandsEvent event) {
		VrmClientCommands.register(event.getDispatcher(), new VrmClientCommands.Source<CommandSourceStack>() {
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
			public Vec3 position(CommandSourceStack source) {
				return source.getPosition();
			}

			@Override
			public int feedback(CommandSourceStack source, String message) {
				source.sendSuccess(() -> Component.literal(message), false);
				return 1;
			}

			@Override
			public int error(CommandSourceStack source, String message) {
				source.sendFailure(Component.literal(message));
				return 0;
			}
		});
	}

	private static void onClientTick(ClientTickEvent.Post event) {
		if (tickCallback != null) {
			tickCallback.run();
		}
	}

	private static void onSubmitCustomGeometry(SubmitCustomGeometryEvent event) {
		if (collectSubmits == null) {
			return;
		}
		collectSubmits.accept(new LevelRenderBridge() {
			@Override
			public PoseStack poseStack() {
				return event.getPoseStack();
			}

			@Override
			public net.minecraft.client.renderer.SubmitNodeCollector submitNodeCollector() {
				return event.getSubmitNodeCollector();
			}

			@Override
			public net.minecraft.client.renderer.state.level.CameraRenderState cameraRenderState() {
				return event.getLevelRenderState().cameraRenderState;
			}
		});
	}

	private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
		// Optional: the server side is a Paper plugin, so these channels may be absent.
		PayloadRegistrar registrar = event.registrar(String.valueOf(CelerantNetworking.PROTOCOL)).optional();
		CelerantNetworking.PAYLOADS.forEach(payload -> registerPayload(registrar, payload));
	}

	private static <T extends CustomPacketPayload> void registerPayload(PayloadRegistrar registrar,
		CelerantNetworking.PayloadRegistration<T> payload) {
		registrar.playBidirectional(payload.type(), payload.codec(),
			(body, context) -> payload.receiver().accept(body), (body, context) -> { });
	}
}
