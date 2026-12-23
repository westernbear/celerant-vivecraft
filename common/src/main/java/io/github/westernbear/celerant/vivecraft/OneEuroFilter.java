package io.github.westernbear.celerant.vivecraft;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.world.phys.Vec3;

/**
 * One Euro filter (Casiez et al., CHI 2012) for VR device samples. The adaptive cutoff removes
 * jitter at rest while keeping fast motions sharp; it is applied to the raw world-space device
 * samples before they are converted into model-space solver targets.
 */
final class OneEuroFilter {
	private final float minCutoff;
	private final float beta;
	private final float derivativeCutoff;
	private float xPrevious;
	private float derivativePrevious;
	private boolean initialized;

	OneEuroFilter(float minCutoff, float beta) {
		this(minCutoff, beta, 1.0F);
	}

	OneEuroFilter(float minCutoff, float beta, float derivativeCutoff) {
		this.minCutoff = minCutoff;
		this.beta = beta;
		this.derivativeCutoff = derivativeCutoff;
	}

	private static float alpha(float cutoff, float dt) {
		float tau = 1.0F / (2.0F * (float) Math.PI * cutoff);
		return 1.0F / (1.0F + tau / dt);
	}

	float filter(float value, float dt) {
		if (!(dt > 1.0E-4F)) return value;
		if (!initialized) {
			initialized = true;
			xPrevious = value;
			derivativePrevious = 0.0F;
			return value;
		}
		float derivative = (value - xPrevious) / dt;
		float smoothedDerivative = derivativePrevious + alpha(derivativeCutoff, dt) * (derivative - derivativePrevious);
		float cutoff = minCutoff + beta * Math.abs(smoothedDerivative);
		float result = xPrevious + alpha(cutoff, dt) * (value - xPrevious);
		xPrevious = result;
		derivativePrevious = smoothedDerivative;
		return result;
	}

	boolean initialized() {
		return initialized;
	}

	void reset() {
		initialized = false;
		derivativePrevious = 0.0F;
	}

	/** Default One Euro parameters for VR device samples (position and rotation). */
	static Device vrDevice() {
		return new Device(2.0F, 1.5F);
	}

	/** Filters one device sample: position per-axis, rotation by adaptive slerp. */
	static final class Device {
		private final OneEuroFilter x;
		private final OneEuroFilter y;
		private final OneEuroFilter z;
		private Quaternionf rotation;
		private float angleSpeed;
		private final float minCutoff;
		private final float beta;

		Device(float minCutoff, float beta) {
			this.minCutoff = minCutoff;
			this.beta = beta;
			x = new OneEuroFilter(minCutoff, beta);
			y = new OneEuroFilter(minCutoff, beta);
			z = new OneEuroFilter(minCutoff, beta);
		}

		Quaternionf filter(Quaternionf measurement, float dt) {
			if (!(dt > 1.0E-4F)) {
				return new Quaternionf(rotation == null ? measurement : rotation);
			}
			if (rotation == null) {
				rotation = new Quaternionf(measurement);
				angleSpeed = 0.0F;
				return new Quaternionf(rotation);
			}
			Quaternionf delta = new Quaternionf(rotation).conjugate().mul(measurement);
			float change = (float) (2.0 * Math.acos(Math.min(1.0, Math.abs(delta.w()))));
			float speed = change / dt;
			float smoothedSpeed = angleSpeed + alpha(1.0F, dt) * (speed - angleSpeed);
			float cutoff = minCutoff + beta * Math.abs(smoothedSpeed);
			float blend = alpha(cutoff, dt);
			rotation = new Quaternionf(rotation).slerp(measurement, blend).normalize();
			angleSpeed = smoothedSpeed;
			return new Quaternionf(rotation);
		}

		VrFrame.Sample filter(VrFrame.Sample sample, float dt) {
			Vec3 position = new Vec3(x.filter((float) sample.pos().x, dt),
				y.filter((float) sample.pos().y, dt),
				z.filter((float) sample.pos().z, dt));
			Quaternionf quaternion = filter(sample.rotation(), dt);
			return new VrFrame.Sample(position, quaternion);
		}

		void reset() {
			x.reset();
			y.reset();
			z.reset();
			rotation = null;
			angleSpeed = 0.0F;
		}
	}
}
