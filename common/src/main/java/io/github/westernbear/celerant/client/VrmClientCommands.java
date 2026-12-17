package io.github.westernbear.celerant.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import io.github.westernbear.celerant.client.remote.RemoteLocoApplicator;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.world.phys.Vec3;

public final class VrmClientCommands {

	public interface Source<S> {
		LiteralArgumentBuilder<S> literal(String name);

		<T> RequiredArgumentBuilder<S, T> argument(String name, ArgumentType<T> type);

		Vec3 position(S source);

		int feedback(S source, String message);

		int error(S source, String message);
	}

	private VrmClientCommands() {
	}

	public static <S> void register(CommandDispatcher<S> dispatcher, Source<S> source) {
		// NeoForge rebuilds its dispatcher when the server command tree arrives.
		// A process-wide flag drops every client command after that first rebuild.
		var existing = dispatcher.getRoot().getChild("celerant");
		if (existing != null && existing.getChild("vrm") != null) return;
		dispatcher.register(
			source.literal("celerant").then(source.literal("vrm")
				.then(source.literal("load")
					.then(source.argument("file", StringArgumentType.string()).executes(context -> {
						VrmRuntime runtime = VrmRuntime.getInstance();
						if (!runtime.load(StringArgumentType.getString(context, "file"),
							source.position(context.getSource()))) {
							return error(source, context.getSource(), "A VRM is already loading");
						}
						return feedback(source, context.getSource(), "Loading VRM asynchronously");
					})))
				.then(source.literal("unload").executes(context -> {
					if (!VrmRuntime.getInstance().unload()) {
						return error(source, context.getSource(), "No VRM is loaded");
					}
					return feedback(source, context.getSource(), "VRM unloaded");
				}))
				.then(source.literal("here").executes(context -> {
					VrmRuntime.getInstance().place(source.position(context.getSource()));
					return feedback(source, context.getSource(), "VRM position set to your current position");
				}))
				.then(source.literal("scale")
					.then(source.argument("value", FloatArgumentType.floatArg(0.001F, 100.0F))
						.executes(context -> {
							float scale = FloatArgumentType.getFloat(context, "value");
							VrmRuntime.getInstance().setScale(scale);
							return feedback(source, context.getSource(), "VRM scale set to " + scale);
						})))
				.then(source.literal("avatar")
					.then(source.argument("enabled", BoolArgumentType.bool()).executes(context -> {
						boolean enabled = BoolArgumentType.getBool(context, "enabled");
						VrmRuntime runtime = VrmRuntime.getInstance();
						if (!runtime.setAvatarEnabled(enabled)) {
							return error(source, context.getSource(),
								"Cannot enable avatar: " + runtime.avatarProblem());
						}
						return feedback(source, context.getSource(),
							"VRM avatar " + (enabled ? "enabled" : "disabled"));
					})))
				.then(source.literal("expression")
					.executes(context -> {
						VrmRuntime runtime = VrmRuntime.getInstance();
						String names = String.join(", ", runtime.expressionNames());
						return feedback(source, context.getSource(),
							names.isEmpty() ? "No morph expressions" : names);
					})
					.then(source.literal("clear").executes(context -> {
						if (!VrmRuntime.getInstance().clearExpression()) {
							return error(source, context.getSource(), "No VRM is loaded");
						}
						return feedback(source, context.getSource(), "VRM expression cleared");
					}))
					.then(source.argument("name", StringArgumentType.word())
						.suggests((context, builder) -> SharedSuggestionProvider.suggest(
							VrmRuntime.getInstance().expressionNames(), builder))
						.executes(context -> setExpression(source, context.getSource(),
							StringArgumentType.getString(context, "name"), 1.0F))
						.then(source.argument("weight", FloatArgumentType.floatArg(0.0F, 1.0F))
							.executes(context -> setExpression(source, context.getSource(),
								StringArgumentType.getString(context, "name"),
								FloatArgumentType.getFloat(context, "weight"))))))
				.then(source.literal("tracking")
					.executes(context -> feedback(source, context.getSource(),
						"Vivecraft: " + VrmRuntime.getInstance().trackingStatus()))
					.then(source.argument("enabled", BoolArgumentType.bool()).executes(context -> {
						boolean enabled = BoolArgumentType.getBool(context, "enabled");
						VrmRuntime.getInstance().setTrackingEnabled(enabled);
						return feedback(source, context.getSource(), "VR tracking " + (enabled ? "enabled" : "disabled"));
					})))
				.then(source.literal("remotes").executes(context ->
					feedback(source, context.getSource(), RemoteLocoApplicator.summarize())))
				.then(source.literal("info").executes(context ->
					feedback(source, context.getSource(), VrmRuntime.getInstance().info())))));
	}

	private static <S> int setExpression(Source<S> source, S commandSource, String name, float weight) {
		if (!VrmRuntime.getInstance().setExpression(name, weight)) {
			return error(source, commandSource, "Unknown expression or no VRM loaded: " + name);
		}
		return feedback(source, commandSource, "VRM expression set to " + name + " at " + weight);
	}

	private static <S> int feedback(Source<S> source, S commandSource, String message) {
		return source.feedback(commandSource, "[Celerant] " + message);
	}

	private static <S> int error(Source<S> source, S commandSource, String message) {
		return source.error(commandSource, "[Celerant] " + message);
	}
}
