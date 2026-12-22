package io.github.westernbear.celerant.vivecraft;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;

/** Client commands for the Vivecraft tracking addon, shared by both loaders. */
public final class VivecraftCommands {

	public interface Source<S> {
		LiteralArgumentBuilder<S> literal(String name);

		<T> RequiredArgumentBuilder<S, T> argument(String name, ArgumentType<T> type);

		int feedback(S source, String message);
	}

	private VivecraftCommands() {
	}

	public static <S> void register(CommandDispatcher<S> dispatcher, Source<S> source) {
		// NeoForge rebuilds its dispatcher when the server command tree arrives.
		if (dispatcher.getRoot().getChild("celerantvivecraft") != null) return;
		dispatcher.register(source.literal("celerantvivecraft")
			.then(source.literal("status").executes(context -> source.feedback(context.getSource(),
				"Vivecraft tracking: " + TrackingController.getInstance().status())))
			.then(source.literal("tracking")
				.executes(context -> source.feedback(context.getSource(),
					"Vivecraft tracking: " + TrackingController.getInstance().status()))
				.then(source.argument("enabled", BoolArgumentType.bool()).executes(context -> {
					boolean enabled = BoolArgumentType.getBool(context, "enabled");
					TrackingController.getInstance().setEnabled(enabled);
					return source.feedback(context.getSource(),
						"Vivecraft tracking " + (enabled ? "enabled" : "disabled"));
				}))));
	}
}
