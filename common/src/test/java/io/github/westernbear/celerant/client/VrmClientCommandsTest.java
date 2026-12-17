package io.github.westernbear.celerant.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class VrmClientCommandsTest {
	@Test void commandsSurviveClientDispatcherRebuilds() {
		var adapter = new VrmClientCommands.Source<String>() {
			public LiteralArgumentBuilder<String> literal(String name) {
				return LiteralArgumentBuilder.literal(name);
			}
			public <T> RequiredArgumentBuilder<String, T> argument(String name, ArgumentType<T> type) {
				return RequiredArgumentBuilder.argument(name, type);
			}
			public Vec3 position(String source) { return Vec3.ZERO; }
			public int feedback(String source, String message) { return 1; }
			public int error(String source, String message) { return 0; }
		};
		for (int pass = 0; pass < 3; pass++) {
			var dispatcher = new CommandDispatcher<String>();
			VrmClientCommands.register(dispatcher, adapter);
			VrmClientCommands.register(dispatcher, adapter);
			for (String command : new String[]{"load probe.vrm", "avatar true", "tracking", "tracking false", "unload"}) {
				var parsed = dispatcher.parse("celerant vrm " + command, "client");
				assertFalse(parsed.getReader().canRead(), "dispatcher " + pass + ": " + command);
				assertNotNull(parsed.getContext().getCommand());
			}
		}
	}
}
