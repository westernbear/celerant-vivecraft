package io.github.westernbear.celerant.vivecraft;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Minimal OSC 1.0 encoder/decoder for the localhost sidecar link (no external dependency). */
final class OscCodec {
	record Decoded(String address, List<Object> values) {}

	private OscCodec() {
	}

	static byte[] encodeFloats(String address, float... floats) {
		StringBuilder tags = new StringBuilder(",");
		for (int i = 0; i < floats.length; i++) tags.append('f');
		return join(pad(address), pad(tags.toString()), floats);
	}

	static byte[] encodeStringAndFloats(String address, String text, float... floats) {
		StringBuilder tags = new StringBuilder(",s");
		for (int i = 0; i < floats.length; i++) tags.append('f');
		byte[] head = pad(address);
		byte[] tagBytes = pad(tags.toString());
		byte[] stringBytes = pad(text);
		byte[] body = floatBytes(floats);
		return join(head, tagBytes, stringBytes, body);
	}

	private static byte[] join(byte[]... parts) {
		int length = 0;
		for (byte[] part : parts) length += part.length;
		byte[] out = new byte[length];
		int offset = 0;
		for (byte[] part : parts) {
			System.arraycopy(part, 0, out, offset, part.length);
			offset += part.length;
		}
		return out;
	}

	private static byte[] join(byte[] head, byte[] tags, float[] floats) {
		return join(head, tags, floatBytes(floats));
	}

	private static byte[] floatBytes(float[] floats) {
		byte[] body = new byte[floats.length * 4];
		for (int i = 0; i < floats.length; i++) {
			int bits = Float.floatToIntBits(floats[i]);
			body[i * 4] = (byte) (bits >>> 24);
			body[i * 4 + 1] = (byte) (bits >>> 16);
			body[i * 4 + 2] = (byte) (bits >>> 8);
			body[i * 4 + 3] = (byte) bits;
		}
		return body;
	}

	private static byte[] pad(String text) {
		byte[] raw = text.getBytes(StandardCharsets.UTF_8);
		int padded = (raw.length + 4) & ~3;
		byte[] out = new byte[padded];
		System.arraycopy(raw, 0, out, 0, raw.length);
		return out;
	}

	static Decoded decode(byte[] data, int length) {
		if (data == null || length < 8) return null;
		try {
			int[] cursor = {0};
			String address = readString(data, length, cursor);
			String tags = readString(data, length, cursor);
			if (tags.isEmpty() || tags.charAt(0) != ',') return null;
			List<Object> values = new ArrayList<>();
			for (int i = 1; i < tags.length(); i++) {
				switch (tags.charAt(i)) {
					case 'f' -> {
						if (cursor[0] + 4 > length) return null;
						int bits = (data[cursor[0]] & 0xFF) << 24 | (data[cursor[0] + 1] & 0xFF) << 16
							| (data[cursor[0] + 2] & 0xFF) << 8 | (data[cursor[0] + 3] & 0xFF);
						values.add(Float.intBitsToFloat(bits));
						cursor[0] += 4;
					}
					case 'i' -> {
						if (cursor[0] + 4 > length) return null;
						int value = (data[cursor[0]] & 0xFF) << 24 | (data[cursor[0] + 1] & 0xFF) << 16
							| (data[cursor[0] + 2] & 0xFF) << 8 | (data[cursor[0] + 3] & 0xFF);
						values.add(value);
						cursor[0] += 4;
					}
					case 's' -> values.add(readString(data, length, cursor));
					default -> {
						return null;
					}
				}
			}
			return new Decoded(address, values);
		} catch (RuntimeException failure) {
			return null;
		}
	}

	private static String readString(byte[] data, int length, int[] cursor) {
		int end = cursor[0];
		while (end < length && data[end] != 0) end++;
		if (end >= length) throw new IllegalArgumentException("unterminated string");
		String text = new String(data, cursor[0], end - cursor[0], StandardCharsets.UTF_8);
		cursor[0] = (end + 4) & ~3;
		return text;
	}
}
