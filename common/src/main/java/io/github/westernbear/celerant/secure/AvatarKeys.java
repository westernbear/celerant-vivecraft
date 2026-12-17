package io.github.westernbear.celerant.secure;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

public final class AvatarKeys {
	private AvatarKeys() {
	}

	public static byte[] deriveSubkey(byte[] masterKey, String purpose) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			digest.update(masterKey);
			digest.update(purpose.getBytes(StandardCharsets.UTF_8));
			return digest.digest();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	public static byte[] randomKey() {
		byte[] key = new byte[32];
		new SecureRandom().nextBytes(key);
		return key;
	}
}
