package io.github.westernbear.celerant.client.remote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import io.github.westernbear.celerant.Celerant;
import io.github.westernbear.celerant.client.net.CelerantNetworking;
import io.github.westernbear.celerant.secure.AvatarEnvelope;
import io.github.westernbear.celerant.secure.BinaryScrambler;
import io.github.westernbear.celerant.secure.AvatarKeys;
import io.github.westernbear.celerant.secure.EncryptedAvatarCache;
import net.minecraft.client.Minecraft;

/**
 * Per-owner remote avatar download/assemble and Hardened unwrap.
 */
public final class RemoteAvatarManager {
	private static final int CHUNK = 24 * 1024;
	private static final Map<String, Incoming> incoming = new ConcurrentHashMap<>();
	private static final Map<UUID, RemoteSlot> remotes = new ConcurrentHashMap<>();
	private static EncryptedAvatarCache cache;

	private RemoteAvatarManager() {
	}

	public static Path cacheRoot() {
		return Minecraft.getInstance().gameDirectory.toPath().resolve("celerant/remote-cache");
	}

	private static EncryptedAvatarCache cache() {
		if (cache == null) {
			cache = new EncryptedAvatarCache(cacheRoot());
		}
		return cache;
	}

	public static void clear() {
		incoming.clear();
		remotes.values().forEach(slot -> deleteQuietly(slot.tempVrm()));
		remotes.clear();
	}

	private static void deleteQuietly(Path path) {
		if (path == null) {
			return;
		}
		try {
			Files.deleteIfExists(path);
		} catch (IOException exception) {
			Celerant.LOGGER.warn("Could not delete remote avatar temp file {}", path, exception);
		}
	}

	public static RemoteSlot get(UUID owner) {
		return remotes.get(owner);
	}

	public static void onMeta(CelerantNetworking.AvatarMetaPayload meta) {
		Incoming inc = incoming.computeIfAbsent(meta.avatarId(), id -> new Incoming(meta));
		inc.meta = meta;
	}

	public static void onChunk(CelerantNetworking.AvatarChunkPayload chunk) {
		Incoming inc = incoming.computeIfAbsent(chunk.avatarId(),
			id -> new Incoming(new CelerantNetworking.AvatarMetaPayload(chunk.ownerId(), chunk.avatarId(),
				new byte[32], 0, 0)));
		inc.accept(chunk.index(), chunk.bytes(), chunk.last());
		if (inc.complete) {
			tryAssemble(inc);
		}
	}

	public static void onKey(CelerantNetworking.AvatarKeyPayload key) {
		Incoming inc = incoming.get(key.avatarId());
		if (inc == null) {
			inc = new Incoming(new CelerantNetworking.AvatarMetaPayload(key.ownerId(), key.avatarId(),
				new byte[32], 0, 0));
			incoming.put(key.avatarId(), inc);
		}
		inc.sessionKey = key.keyMaterial();
		if (inc.complete) {
			tryAssemble(inc);
		}
	}

	private static void tryAssemble(Incoming inc) {
		if (inc.sessionKey == null || !inc.complete || inc.assembled) {
			return;
		}
		try {
			byte[] envelope = inc.payload();
			byte[] expected = inc.meta.contentHash();
			byte[] actual = AvatarEnvelope.sha256(envelope);
			if (expected != null && expected.length == 32 && !Arrays.equals(expected, actual)) {
				Celerant.LOGGER.warn("Remote avatar hash mismatch for {}", inc.meta.avatarId());
				cache().delete(inc.meta.avatarId());
				incoming.remove(inc.meta.avatarId());
				return;
			}
			byte[] scrambled = AvatarEnvelope.unwrap(envelope, inc.sessionKey);
			byte[] plain = BinaryScrambler.restore(scrambled, inc.sessionKey);
			byte[] cacheKey = EncryptedAvatarCache.machineCacheKey(inc.sessionKey);
			cache().write(inc.meta.avatarId(), envelope, cacheKey);
			Path tmp = Files.createTempFile("celerant-remote-", ".vrm");
			Files.write(tmp, plain);
			RemoteSlot previous = remotes.put(inc.meta.ownerId(),
				new RemoteSlot(inc.meta.ownerId(), inc.meta.avatarId(), tmp, true));
			if (previous != null && !tmp.equals(previous.tempVrm())) {
				deleteQuietly(previous.tempVrm());
			}
			inc.assembled = true;
			Celerant.LOGGER.info("Assembled remote avatar {} for {}", inc.meta.avatarId(), inc.meta.ownerId());
		} catch (Exception e) {
			Celerant.LOGGER.error("Failed to assemble remote avatar {}", inc.meta.avatarId(), e);
			incoming.remove(inc.meta.avatarId());
		}
	}

	/**
	 * Hardened upload: obfuscate marker + AES wrap original bytes, then chunk to plugin.
	 */
	public static boolean uploadLocal(Path vrmPath) {
		if (!CelerantNetworking.isPluginPresent()) {
			return false;
		}
		try {
			byte[] plain = Files.readAllBytes(vrmPath);
			byte[] key = AvatarKeys.randomKey();
			byte[] scrambled = BinaryScrambler.scramble(plain, key);
			byte[] envelope = AvatarEnvelope.wrap(scrambled, key);
			byte[] hash = AvatarEnvelope.sha256(envelope);
			UUID owner = CelerantNetworking.localPlayerId();
			String avatarId = Long.toHexString(System.currentTimeMillis());
			CelerantNetworking.sendMeta(new CelerantNetworking.AvatarMetaPayload(owner, avatarId, hash,
				envelope.length, 0));
			int streamId = (int) (System.currentTimeMillis() & 0x7fffffff);
			for (int offset = 0, index = 0; offset < envelope.length; index++) {
				int len = Math.min(CHUNK, envelope.length - offset);
				byte[] slice = Arrays.copyOfRange(envelope, offset, offset + len);
				offset += len;
				boolean last = offset >= envelope.length;
				CelerantNetworking.sendChunk(new CelerantNetworking.AvatarChunkPayload(owner, avatarId, streamId,
					index, slice, last));
			}
			onKey(new CelerantNetworking.AvatarKeyPayload(owner, avatarId, key));
			return true;
		} catch (Exception e) {
			Celerant.LOGGER.error("Avatar upload failed", e);
			return false;
		}
	}

	private static final class Incoming {
		CelerantNetworking.AvatarMetaPayload meta;
		byte[] sessionKey;
		final Map<Integer, byte[]> chunks = new ConcurrentHashMap<>();
		boolean complete;
		boolean assembled;
		int lastIndex = -1;

		Incoming(CelerantNetworking.AvatarMetaPayload meta) {
			this.meta = meta;
		}

		void accept(int index, byte[] bytes, boolean last) {
			chunks.put(index, bytes);
			if (last) {
				lastIndex = index;
				complete = true;
				for (int i = 0; i <= lastIndex; i++) {
					if (!chunks.containsKey(i)) {
						complete = false;
						break;
					}
				}
			}
		}

		byte[] payload() throws Exception {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			for (int i = 0; i <= lastIndex; i++) {
				out.write(chunks.get(i));
			}
			return out.toByteArray();
		}
	}

	public record RemoteSlot(UUID ownerId, String avatarId, Path tempVrm, boolean ready) {
	}
}
