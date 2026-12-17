package io.github.westernbear.celerant.client.net;

import io.github.westernbear.celerant.Celerant;
import net.minecraft.resources.Identifier;

// Keep in sync with celerant-paper CelerantPaperPlugin channel names (Paper builds standalone).
public final class CelerantChannels {
	public static final Identifier AVATAR_META = Celerant.id("avatar_meta");
	public static final Identifier AVATAR_CHUNK = Celerant.id("avatar_chunk");
	public static final Identifier AVATAR_KEY = Celerant.id("avatar_key");
	public static final Identifier LOCO = Celerant.id("loco");
	public static final Identifier HELLO = Celerant.id("hello");

	private CelerantChannels() {
	}
}
