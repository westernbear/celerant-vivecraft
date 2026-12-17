package io.github.westernbear.celerant.platform;

import java.util.function.Consumer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import io.github.westernbear.celerant.client.VrmClientCommands;
import io.github.westernbear.celerant.client.net.CelerantNetworking;
import io.github.westernbear.celerant.platform.services.ICelerantPlatformHelper;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

public final class FabricPlatformHelper implements ICelerantPlatformHelper {

	@Override
	public boolean isModLoaded(String modId) {
		return FabricLoader.getInstance().isModLoaded(modId);
	}

	@Override
	public void registerClientTick(Runnable onEndTick) {
		ClientTickEvents.END_CLIENT_TICK.register(client -> onEndTick.run());
	}

	@Override
	public void registerKeyMapping(KeyMapping mapping) {
		KeyMappingHelper.registerKeyMapping(mapping);
	}

	@Override
	public void registerCollectSubmits(Consumer<LevelRenderBridge> callback) {
		LevelRenderEvents.COLLECT_SUBMITS.register(context -> callback.accept(adapt(context)));
	}

	@Override
	public void registerJoin(Runnable onJoin) {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(onJoin));
	}

	@Override
	public void registerDisconnect(Runnable onDisconnect) {
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onDisconnect.run());
	}

	@Override
	public void registerClientNetworking() {
		CelerantNetworking.PAYLOADS.forEach(FabricPlatformHelper::registerPayload);
		CelerantNetworking.bind((type, payload) -> {
			if (ClientPlayNetworking.canSend(type)) {
				ClientPlayNetworking.send(payload);
				return true;
			}
			return false;
		});
	}

	private static <T extends CustomPacketPayload> void registerPayload(
		CelerantNetworking.PayloadRegistration<T> payload) {
		PayloadTypeRegistry.serverboundPlay().register(payload.type(), payload.codec());
		PayloadTypeRegistry.clientboundPlay().register(payload.type(), payload.codec());
		ClientPlayNetworking.registerGlobalReceiver(payload.type(),
			(body, context) -> payload.receiver().accept(body));
	}

	@Override
	public void registerClientCommands() {
		ClientCommandRegistrationCallback.EVENT.register(
			(dispatcher, registryAccess) -> VrmClientCommands.register(dispatcher,
				new VrmClientCommands.Source<FabricClientCommandSource>() {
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
					public Vec3 position(FabricClientCommandSource source) {
						return source.getPosition();
					}

					@Override
					public int feedback(FabricClientCommandSource source, String message) {
						source.sendFeedback(Component.literal(message));
						return 1;
					}

					@Override
					public int error(FabricClientCommandSource source, String message) {
						source.sendError(Component.literal(message));
						return 0;
					}
				}));
	}

	private static LevelRenderBridge adapt(LevelRenderContext context) {
		return new LevelRenderBridge() {
			@Override
			public PoseStack poseStack() {
				return context.poseStack();
			}

			@Override
			public net.minecraft.client.renderer.SubmitNodeCollector submitNodeCollector() {
				return context.submitNodeCollector();
			}

			@Override
			public net.minecraft.client.renderer.state.level.CameraRenderState cameraRenderState() {
				return context.levelState().cameraRenderState;
			}
		};
	}
}
