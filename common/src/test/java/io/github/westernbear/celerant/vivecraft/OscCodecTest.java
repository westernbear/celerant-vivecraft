package io.github.westernbear.celerant.vivecraft;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class OscCodecTest {

	@Test void encodesDevicePoseFloats() {
		byte[] packet = OscCodec.encodeFloats("/celerantvivecraft/vr/head", 0.1F, 1.6F, -0.2F,
			0.0F, 0.0F, 0.0F, 1.0F);
		OscCodec.Decoded decoded = OscCodec.decode(packet, packet.length);
		assertNotNull(decoded);
		assertEquals("/celerantvivecraft/vr/head", decoded.address());
		assertEquals(7, decoded.values().size());
		assertEquals(1.6F, (Float) decoded.values().get(1), 1.0E-6F);
		assertEquals(1.0F, (Float) decoded.values().get(6), 1.0E-6F);
	}

	@Test void encodesVmcBonePacketWithLeadingString() {
		byte[] packet = OscCodec.encodeStringAndFloats("/VMC/Ext/Bone/Pos", "hips",
			0.0F, 0.9F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F);
		OscCodec.Decoded decoded = OscCodec.decode(packet, packet.length);
		assertNotNull(decoded);
		assertEquals("/VMC/Ext/Bone/Pos", decoded.address());
		assertEquals(8, decoded.values().size());
		assertEquals("hips", decoded.values().get(0));
		assertEquals(0.9F, (Float) decoded.values().get(2), 1.0E-6F);
		assertEquals(1.0F, (Float) decoded.values().get(7), 1.0E-6F);
	}

	@Test void heartbeatDecodes() {
		byte[] packet = OscCodec.encodeFloats("/celerantvivecraft/alive", 1.0F);
		OscCodec.Decoded decoded = OscCodec.decode(packet, packet.length);
		assertNotNull(decoded);
		assertEquals("/celerantvivecraft/alive", decoded.address());
		assertEquals(1, decoded.values().size());
	}

	@Test void rejectsMalformedPackets() {
		assertNull(OscCodec.decode(new byte[] {1, 2, 3}, 3));
		assertNull(OscCodec.decode(new byte[] {0, 0, 0, 0, 0, 0, 0, 0}, 8));
		byte[] missingFloat = OscCodec.encodeFloats("/x", 1.0F);
		assertNull(OscCodec.decode(missingFloat, missingFloat.length - 4));
	}
}
