package io.github.westernbear.celerant.secure;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

class SecureRoundTripTest {

	@Test
	void aesEnvelopeRoundTrip() {
		byte[] plain = "hello-vrm-payload".getBytes();
		byte[] key = AvatarKeys.randomKey();
		byte[] env = AvatarEnvelope.wrap(plain, key);
		assertArrayEquals(plain, AvatarEnvelope.unwrap(env, key));
	}

	@Test
	void aesEnvelopeWrongKeyFails() {
		byte[] plain = "hello-vrm-payload".getBytes();
		byte[] env = AvatarEnvelope.wrap(plain, AvatarKeys.randomKey());
		assertThrows(IllegalStateException.class,
			() -> AvatarEnvelope.unwrap(env, AvatarKeys.randomKey()));
	}

	@Test
	void aesEnvelopeTamperedFails() {
		byte[] plain = "hello-vrm-payload".getBytes();
		byte[] key = AvatarKeys.randomKey();
		byte[] env = AvatarEnvelope.wrap(plain, key);
		env[env.length - 1] ^= 1;
		assertThrows(IllegalStateException.class, () -> AvatarEnvelope.unwrap(env, key));
	}

	@Test
	void binaryScramblerRoundTrip() {
		byte[] plain = new byte[] {1, 2, 3, 4, 5, 9, 8, 7};
		byte[] key = AvatarKeys.randomKey();
		byte[] scrambled = BinaryScrambler.scramble(plain, key);
		assertFalse(Arrays.equals(plain, scrambled));
		assertArrayEquals(plain, BinaryScrambler.restore(scrambled, key));
	}

	@Test
	void binaryScramblerWrongKeyDoesNotRestore() {
		byte[] plain = new byte[] {1, 2, 3, 4, 5, 9, 8, 7};
		byte[] scrambled = BinaryScrambler.scramble(plain, AvatarKeys.randomKey());
		byte[] wronglyRestored = BinaryScrambler.restore(scrambled, AvatarKeys.randomKey());
		assertFalse(Arrays.equals(plain, wronglyRestored));
	}
}
