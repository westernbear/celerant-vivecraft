package io.github.westernbear.celerant.loco;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

class LocoParamExtractorTest {
	@Test
	void extractsMagnitudeAndFlags() {
		LocoParams p = LocoParamExtractor.from(0.3F, 0.0F, 0.4F, true, false, true, 1.0F);
		assertEquals(0.5F, p.velocityMagnitude(), 1e-5);
		assertTrue(p.grounded());
		assertTrue(p.sprinting());
		assertFalse(p.inAir());
		assertFalse(p.crouching());
	}

	@Test
	void roundTripBytes() {
		LocoParams p = new LocoParams(0.1F, -0.2F, 0.3F, 0.37F, true, true, true, true, 0.55F, 3.5F);
		LocoParams q = LocoParams.fromBytes(p.toBytes());
		assertEquals(p, q);
	}

	@Test
	void shortDataFallsBackToIdle() {
		assertEquals(LocoParams.IDLE, LocoParams.fromBytes(new byte[] {1, 2, 3}));
		assertEquals(LocoParams.IDLE, LocoParams.fromBytes(null));
	}
}

class LocoLayerMixerTest {
	@Test
	void idleBreathingProducesSpineDelta() {
		LocoParams idle = LocoParamExtractor.from(0, 0, 0, true, false, false, 1.0F);

		Map<String, float[]> breathingOff = LocoLayerMixer.mix(idle, true, false, false);
		assertFalse(breathingOff.containsKey("spine"));

		Map<String, float[]> deltas = LocoLayerMixer.mix(idle, true, true, true);
		assertTrue(deltas.containsKey("spine"));
		assertTrue(Math.abs(deltas.get("spine")[0]) > 0.01F,
			"breathing must produce a non-trivial spine delta at t=1");
		assertTrue(deltas.containsKey("chest"));
	}

	@Test
	void walkProducesLegSwing() {
		LocoParams walk = LocoParamExtractor.from(0.15F, 0, 0, true, false, false, 2.0F);
		Map<String, float[]> deltas = LocoLayerMixer.mix(walk, true, false, false);
		assertTrue(deltas.containsKey("leftUpperLeg"));
		assertTrue(deltas.containsKey("rightUpperLeg"));
		float left = deltas.get("leftUpperLeg")[0];
		float right = deltas.get("rightUpperLeg")[0];
		assertTrue(Math.abs(left) > 0.05F, "walk swing must be non-trivial at t=2");
		assertTrue(left * right < 0.0F, "leg swings must oppose each other");
		assertTrue(left < 0.0F, "left leg swing phase at t=2 must be backward");
	}

	@Test
	void swayProducesHipsDelta() {
		LocoParams idle = LocoParamExtractor.from(0, 0, 0, true, false, false, 1.0F);
		assertFalse(LocoLayerMixer.mix(idle, true, false, false).containsKey("hips"));
		Map<String, float[]> deltas = LocoLayerMixer.mix(idle, true, false, true);
		assertTrue(deltas.containsKey("hips"));
		assertTrue(Math.abs(deltas.get("hips")[1]) > 0.001F,
			"sway must produce a non-trivial hips delta at t=1");
	}
}
