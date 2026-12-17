package io.github.westernbear.celerant.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import io.github.westernbear.celerant.client.VrFrame.Devices;
import io.github.westernbear.celerant.client.VrFrame.Sample;
import io.github.westernbear.celerant.client.VrTrackingTest.Model;
import net.minecraft.world.phys.Vec3;

/**
 * Forward kinematics generates the input, independently of the inverse solver.
 * All distances are model units, not measurements from a real headset.
 */
class VrMotionTest {
	enum Motion { NOD_ROLL, TURN, BOW, TWIST, CHEST_TWIST, SIT, SQUAT, KNEEL, RAISE, CROSS, BACK, SHIFT, PRONE, SUPINE }
	static final float TOLERANCE = 0.0005f;
	private static final int STEPS = 120;

	@Test void fullBodyAndJointTracking() {
		for (int points : new int[]{10, 6}) {
			for (Motion motion : Motion.values()) {
				Model model = new Model();
				Metrics metrics = new Metrics();
				for (int i = 0; i <= STEPS; i++) {
					VrFrame f = generate(motion, i, points);
					model.rig.applyTracking(f, model.anchor, 0, 0);
					metrics.observe(model, f);
				}
				metrics.verify(motion, points);
			}
		}
	}

	@Test void estimatesStayFiniteAndReturnToRest() {
		for (Motion motion : Motion.values()) {
			var model = new Model();
			var metrics = new Metrics();
			for (int i = 0; i <= STEPS; i++) {
				VrFrame f = generate(motion, i, 3);
				assertNull(f.waist());
				model.rig.applyTracking(f, model.anchor, i * .1f, .25f);
				metrics.observe(model, f);
			}
			metrics.verify(motion, 3);
			model.rig.restore();
			VrTrackingTest.near(model.xyz("hips"), new Vector3f(0, .9f, 0));
		}
	}

	@Test void partialLossRecoveryAndReacquisition() {
		Model model = new Model();
		for (int i = 0; i <= STEPS; i++) {
			VrFrame frame = generate(Motion.SHIFT, i, 10);
			var left = frame.left();
			var right = frame.right();
			if (i == 29) {
				frame = new VrFrame(frame.origin(), frame.worldFromModel(), 1, frame.floor(), true,
					frame.head(), frame.waist(), new VrFrame.Side(left.hand(), null, null, left.foot()), right);
				assertEquals("6-point", frame.mode());
			}
			if (i == 30) frame = generate(Motion.SHIFT, i, 3);
			if (i == 31) {
				model.rig.restore(); // no head / hands: relinquish control to ordinary animation
				VrTrackingTest.near(model.xyz("rightFoot"), new Vector3f(.1f, .1f, 0));
				continue;
			}
			model.rig.applyTracking(frame, model.anchor, 0, 0);
			if (i >= 32) {
				assertEquals("10-point", frame.mode());
				VrTrackingTest.near(model.xyz("leftFoot"), left.foot().pos());
				VrTrackingTest.near(model.xyz("rightLowerLeg"), right.knee().pos());
			}
		}
	}

	static VrFrame generate(Motion motion, int frame, int points) {
		float t = (float)(Math.PI * 2 * frame / STEPS);
		float a = .5f - .5f * (float)Math.cos(t), wave = (float)Math.sin(t);
		float bend = switch (motion) {
			case BOW -> -1.18f * a;
			case SQUAT -> -.55f * a;
			case PRONE -> -1.571f * a;
			case SUPINE -> 1.571f * a;
			default -> 0;
		};
		Quaternionf waist = new Quaternionf().rotationY(motion == Motion.TWIST ? 2.1f * wave : .33f)
			.rotateX(bend * (motion == Motion.BOW || motion == Motion.SQUAT ? .25f : 1));
		Quaternionf chest = new Quaternionf(waist);
		if (motion == Motion.CHEST_TWIST) chest.rotateY(.87f * wave);
		if (motion == Motion.BOW || motion == Motion.SQUAT) chest.rotateX(.75f * bend);
		Quaternionf look = new Quaternionf(chest);
		if (motion == Motion.NOD_ROLL) look.rotateX(wave * .95f).rotateZ(.55f * a);
		if (motion == Motion.TURN) look.rotateY(1.5f * wave);
		float low = switch (motion) {
			case KNEEL, SQUAT -> .55f * a;
			case SIT -> .38f * a;
			case PRONE, SUPINE -> .7f * a;
			default -> 0;
		};
		Vector3f hip = new Vector3f(.1f * wave, .9f - low, .2f * a);
		Vector3f spine = offset(hip, waist, 0, .1f, 0);
		Vector3f eyes = offset(offset(spine, chest, 0, .5f, 0), look, 0, .1f, 0);
		Devices[] sides = new Devices[2];
		for (int s : new int[]{-1, 1}) {
			float lift = motion == Motion.SHIFT ? Math.max(0, s * wave) : 0;
			float thigh = switch (motion) {
				case KNEEL -> .2f * a;
				case SQUAT -> 1.25f * a;
				case SIT -> 1.5f * a;
				default -> 1.4f * lift;
			};
			float shin = switch (motion) {
				case KNEEL -> -1.65f * a;
				case SQUAT -> -1.25f * a;
				default -> -.1f * a;
			};
			Vector3f top = offset(hip, waist, s * .1f, 0, 0);
			Vector3f knee = offset(top, new Quaternionf(waist).rotateX(thigh), 0, -.4f, 0);
			Vector3f foot = offset(knee, new Quaternionf(waist).rotateX(shin), 0, -.4f, 0);
			Vector3f shoulder = offset(spine, chest, s * .2f, .35f, 0);
			float swing = switch (motion) {
				case RAISE -> 2.93f * a;
				case CROSS -> -.92f * a;
				default -> .15f;
			};
			float back = motion == Motion.BACK ? 1.23f * a : motion == Motion.CROSS ? -.88f * a : 0;
			Quaternionf upper = new Quaternionf(chest).rotateZ(s * swing).rotateX(-back - .36f);
			Quaternionf lower = new Quaternionf(chest).rotateZ(s * swing).rotateX(-back + .53f);
			Vector3f elbow = offset(shoulder, upper, 0, -.3f, 0);
			Vector3f hand = offset(elbow, lower, 0, -.3f, 0);
			sides[(s+1)/2] = new Devices(sample(hand, lower), points >= 10 ? sample(elbow, upper) : null,
				points >= 10 ? sample(knee, waist) : null, points >= 6 ? sample(foot, waist) : null);
		}
		return VrFrame.create(sample(eyes, look), sides[0], sides[1], points >= 6 ? sample(hip, waist) : null,
			true, 1, Math.max(.1f, eyes.y));
	}

	static Vector3f offset(Vector3f base, Quaternionf q, float x, float y, float z) {
		return new Vector3f(x, y, z).rotate(q).add(base);
	}
	static Sample sample(Vector3f p, Quaternionf q) {
		return new Sample(new Vec3(p.x, p.y, p.z), q);
	}

	static class Metrics {
		final Map<String, Quaternionf> previous = new HashMap<>();
		float maxLength, maxEndpoint, maxPole, maxAngle, maxEye;
		String fastest;
		void observe(Model m, VrFrame f) {
			for (var entry : m.bones.entrySet()) {
				var matrix = new Matrix4f().set(entry.getValue().node().computeGlobalTransform(new float[16]));
				assertTrue(matrix.isFinite(), entry.getKey());
				Quaternionf q = new Quaternionf(f.worldFromModel()).mul(matrix.getUnnormalizedRotation(new Quaternionf())).normalize();
				var prior = previous.put(entry.getKey(), q);
				if (prior != null) {
					float change = (float)Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(prior.dot(q)))));
					if (change > maxAngle) {
						maxAngle = change;
						fastest = entry.getKey();
					}
				}
			}
			maxEye = Math.max(maxEye, new Vector3f(m.anchor.position()).length());
			if (f.waist() != null) maxEndpoint = Math.max(maxEndpoint, pos(m, "hips").distance(f.waist().pos()));
			for (String s : new String[]{"left","right"}) {
				var side = s.equals("left") ? f.left() : f.right();
				check(m, s+"UpperArm", s+"LowerArm", s+"Hand", .3f, side.hand(), side.elbow());
				check(m, s+"UpperLeg", s+"LowerLeg", s+"Foot", .4f, side.foot(), side.knee());
			}
		}
		void check(Model m, String start, String middle, String end, float length, VrFrame.Target target, VrFrame.Target pole) {
			Vector3f root = pos(m, start), mid = pos(m, middle), tip = pos(m, end);
			maxLength = Math.max(maxLength, Math.max(Math.abs(root.distance(mid) - length), Math.abs(mid.distance(tip) - length)));
			if (target != null) {
				float unreachable = Math.max(0, root.distance(target.pos()) - 2 * length);
				maxEndpoint = Math.max(maxEndpoint, Math.abs(tip.distance(target.pos()) - unreachable));
			}
			if (pole != null) maxPole = Math.max(maxPole, mid.distance(pole.pos()));
		}
		static Vector3f pos(Model m, String bone) { return new Vector3f(m.xyz(bone)); }
		void verify(Motion motion, int points) {
			String info = String.format(java.util.Locale.ROOT,
				"MOTION %d %s length=%.7f end=%.7f pole=%.7f eye=%.7f step=%.2f (%s)",
				points, motion, maxLength, maxEndpoint, maxPole, maxEye, maxAngle, fastest);
			System.out.println(info);
			assertTrue(maxLength < TOLERANCE && maxEndpoint < TOLERANCE && maxPole < TOLERANCE && maxEye < TOLERANCE, info);
			assertTrue(maxAngle < 45, info);
		}
	}
}
