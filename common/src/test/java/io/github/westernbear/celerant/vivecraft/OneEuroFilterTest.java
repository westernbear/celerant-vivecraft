package io.github.westernbear.celerant.vivecraft;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;

import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import net.minecraft.world.phys.Vec3;

class OneEuroFilterTest {
	private static final float DT = 1.0F / 60.0F;

	@Test void reducesPositionNoiseAtRest() {
		OneEuroFilter filter = new OneEuroFilter(1.0F, 0.05F);
		Random random = new Random(7);
		double noisyError = 0;
		double filteredError = 0;
		for (int i = 0; i < 600; i++) {
			float noisy = 0.5F + (float) (random.nextGaussian() * 0.01);
			float output = filter.filter(noisy, DT);
			if (i > 60) {
				noisyError += (noisy - 0.5) * (noisy - 0.5);
				filteredError += (output - 0.5) * (output - 0.5);
			}
		}
		assertTrue(filteredError < noisyError * 0.25,
			"filtered " + filteredError + " vs noisy " + noisyError);
	}

	@Test void keepsFastMotionResponsive() {
		OneEuroFilter filter = new OneEuroFilter(1.0F, 0.5F);
		float last = 0;
		for (int i = 0; i <= 120; i++) {
			last = filter.filter(i * 0.02F, DT);
		}
		// After a 2.4 m ramp the filter tracks the endpoint closely.
		assertTrue(last > 2.0F, "filtered endpoint " + last);
	}

	@Test void deviceFilterReducesRotationNoise() {
		OneEuroFilter.Device device = new OneEuroFilter.Device(1.0F, 0.05F);
		Random random = new Random(11);
		Quaternionf clean = new Quaternionf().rotationY(0.4F);
		double noisyError = 0;
		double filteredError = 0;
		Vec3 position = new Vec3(0.2, 1.2, -0.3);
		for (int i = 0; i < 600; i++) {
			Quaternionf noisy = new Quaternionf(clean)
				.mul(new Quaternionf().rotationXYZ((float) (random.nextGaussian() * 0.01),
					(float) (random.nextGaussian() * 0.01), 0));
			VrFrame.Sample sample = new VrFrame.Sample(position, noisy);
			VrFrame.Sample output = device.filter(sample, DT);
			if (i > 60) {
				noisyError += angle(noisy, clean) * angle(noisy, clean);
				filteredError += angle(output.rotation(), clean) * angle(output.rotation(), clean);
			}
		}
		assertTrue(filteredError < noisyError * 0.3,
			"filtered " + filteredError + " vs noisy " + noisyError);
	}

	private static double angle(Quaternionf a, Quaternionf b) {
		Quaternionf delta = new Quaternionf(a).conjugate().mul(b);
		return 2.0 * Math.acos(Math.min(1.0, Math.abs(delta.w())));
	}
}
