package io.github.westernbear.celerant.vivecraft;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import io.github.westernbear.celerant.vivecraft.VrFrame.Devices;
import io.github.westernbear.celerant.vivecraft.VrFrame.Sample;
import net.minecraft.world.phys.Vec3;

/**
 * Hardware-free replay benchmark in the style of the sparse VR tracking literature: forward
 * kinematics generates ground-truth motion, virtual HMD/controllers/trackers observe it with
 * sensor noise, and the solver is scored with MPJPE (cm), per-part errors, velocity error, and
 * foot skating while planted. AMASS/BONES-SEED replays use the same metrics through
 * scripts/vr_replay_bench.py; this suite keeps a runnable corpus in-repo.
 */
class VrReplayBenchTest {
	private static final float DT = 1.0F / 60.0F;
	private static final int STEPS = 120;
	/** HMD-Poser-style synthetic sensor noise: 5 mm position, 0.5 degree rotation (1 sigma). */
	private static final float POSITION_SIGMA = 0.005F;
	private static final float ROTATION_SIGMA = (float) Math.toRadians(0.5);
	private static final Map<String, String> TRUTH_TO_SOLVER = Map.ofEntries(
		Map.entry("hips", "hips"), Map.entry("spine", "spine"), Map.entry("head", "head"),
		Map.entry("leftHand", "leftHand"), Map.entry("rightHand", "rightHand"),
		Map.entry("leftFoot", "leftFoot"), Map.entry("rightFoot", "rightFoot"),
		Map.entry("leftKnee", "leftLowerLeg"), Map.entry("rightKnee", "rightLowerLeg"),
		Map.entry("leftElbow", "leftLowerArm"), Map.entry("rightElbow", "rightLowerArm"),
		Map.entry("leftShoulder", "leftUpperArm"), Map.entry("rightShoulder", "rightUpperArm"),
		Map.entry("leftHip", "leftUpperLeg"), Map.entry("rightHip", "rightUpperLeg"));
	private static final String[] UPPER = {"hips", "spine", "head", "leftHand", "rightHand",
		"leftElbow", "rightElbow", "leftShoulder", "rightShoulder"};
	private static final String[] LOWER = {"leftFoot", "rightFoot", "leftKnee", "rightKnee",
		"leftHip", "rightHip"};

	enum Motion { NOD_ROLL, TURN, BOW, TWIST, CHEST_TWIST, SIT, SQUAT, KNEEL, RAISE, CROSS, BACK, SHIFT, PRONE, SUPINE }

	record Pose(Sample head, Devices left, Devices right, Sample waist, Map<String, Vector3f> truth) {}

	static final class Metrics {
		final Map<String, Double> squared = new LinkedHashMap<>();
		final Map<String, Double> max = new LinkedHashMap<>();
		final Map<String, Double> velocity = new LinkedHashMap<>();
		double skateSpeed;
		int frames;
		Map<String, Vector3f> previousTruth;
		Map<String, Vector3f> previousSolved;

		void observe(Pose pose, VrSolver.Result result) {
			frames++;
			Map<String, Vector3f> solved = result.joints();
			for (var entry : TRUTH_TO_SOLVER.entrySet()) {
				Vector3f truth = pose.truth().get(entry.getKey());
				Vector3f joint = solved.get(entry.getValue());
				if (truth == null || joint == null) continue;
				double error = truth.distance(joint) * 100.0;
				squared.merge(entry.getKey(), error * error, Double::sum);
				max.merge(entry.getKey(), error, Double::max);
				if (previousTruth != null) {
					Vector3f priorTruth = previousTruth.get(entry.getKey());
					Vector3f priorSolved = previousSolved.get(entry.getValue());
					if (priorTruth != null && priorSolved != null) {
						double truthSpeed = priorTruth.distance(truth) / DT * 100.0;
						double solvedSpeed = priorSolved.distance(joint) / DT * 100.0;
						velocity.merge(entry.getKey(), Math.abs(solvedSpeed - truthSpeed), Double::sum);
					}
				}
			}
			// Foot skating: horizontal speed of the solved foot while the true foot is planted.
			for (String side : new String[] {"left", "right"}) {
				Vector3f truthFoot = pose.truth().get(side + "Foot");
				Vector3f solvedFoot = solved.get(side + "Foot");
				Vector3f priorSolved = previousSolved == null ? null : previousSolved.get(side + "Foot");
				Vector3f priorTruth = previousTruth == null ? null : previousTruth.get(side + "Foot");
				if (truthFoot != null && solvedFoot != null && priorSolved != null && priorTruth != null
					&& truthFoot.y < 0.12 && priorTruth.y < 0.12) {
					double dx = solvedFoot.x - priorSolved.x;
					double dz = solvedFoot.z - priorSolved.z;
					skateSpeed = Math.max(skateSpeed, Math.sqrt(dx * dx + dz * dz) / DT * 100.0);
				}
			}
			previousTruth = pose.truth();
			previousSolved = new HashMap<>(solved);
		}

		double mpjpe(String[] joints) {
			double sum = 0;
			int count = 0;
			for (String joint : joints) {
				Double value = squared.get(joint);
				if (value != null) {
					sum += value;
					count++;
				}
			}
			return count == 0 ? Double.NaN : Math.sqrt(sum / count / frames);
		}

		double maxError(String[] joints) {
			double value = 0;
			for (String joint : joints) value = Math.max(value, max.getOrDefault(joint, 0.0));
			return value;
		}

		double velocityError(String[] joints) {
			double sum = 0;
			int count = 0;
			for (String joint : joints) {
				Double value = velocity.get(joint);
				if (value != null) {
					sum += value;
					count++;
				}
			}
			return count == 0 ? Double.NaN : sum / count / frames;
		}
	}

	@Test void replayBenchmark() {
		VrSolver.Skeleton skeleton = VrTrackingTest.skeleton();
		for (int points : new int[] {10, 6, 3}) {
			Metrics raw = replay(skeleton, points, false);
			Metrics filtered = replay(skeleton, points, true);
			System.out.printf(java.util.Locale.ROOT,
				"BENCH %d-point raw: upper=%.2f lower=%.2f feet=%.2f max=%.2f vel=%.1f skate=%.1f | "
					+ "filtered: upper=%.2f lower=%.2f feet=%.2f max=%.2f vel=%.1f skate=%.1f%n",
				points,
				raw.mpjpe(UPPER), raw.mpjpe(LOWER), raw.mpjpe(new String[] {"leftFoot", "rightFoot"}),
				raw.maxError(UPPER), raw.velocityError(UPPER), raw.skateSpeed,
				filtered.mpjpe(UPPER), filtered.mpjpe(LOWER),
				filtered.mpjpe(new String[] {"leftFoot", "rightFoot"}),
				filtered.maxError(UPPER), filtered.velocityError(UPPER), filtered.skateSpeed);
			assertTrue(raw.mpjpe(UPPER) < 15.0, "upper MPJPE " + raw.mpjpe(UPPER));
			assertTrue(filtered.mpjpe(UPPER) < 15.0, "filtered upper MPJPE " + filtered.mpjpe(UPPER));
			if (points >= 6) {
				assertTrue(raw.mpjpe(new String[] {"leftFoot", "rightFoot"}) < 8.0,
					"tracked feet MPJPE " + raw.mpjpe(new String[] {"leftFoot", "rightFoot"}));
				assertTrue(filtered.mpjpe(new String[] {"leftFoot", "rightFoot"}) < 8.0,
					"filtered tracked feet MPJPE");
			}
			assertTrue(filtered.velocityError(UPPER) <= raw.velocityError(UPPER) * 1.05,
				"filter must not increase velocity error");
		}
	}

	private static Metrics replay(VrSolver.Skeleton skeleton, int points, boolean filter) {
		Metrics metrics = new Metrics();
		Random random = new Random(1234);
		Map<String, OneEuroFilter.Device> filters = new HashMap<>();
		for (Motion motion : Motion.values()) {
			for (int i = 0; i <= STEPS; i++) {
				Pose clean = pose(motion, i, points);
				Pose noisy = noise(clean, random);
				Pose observed = noisy;
				if (filter) {
					observed = filter(noisy, filters);
				}
				VrFrame frame = VrFrame.create(observed.head(), observed.left(), observed.right(),
					observed.waist(), true, 1, Vec3.ZERO, 180.0F);
				if (frame == null) {
					fail("frame dropped for " + motion + " at " + i);
				}
				VrSolver.Result result = VrSolver.solve(frame, skeleton, 0, 0);
				metrics.observe(clean, result);
			}
			metrics.previousTruth = null;
			metrics.previousSolved = null;
		}
		return metrics;
	}

	// --- virtual sensor model -------------------------------------------------------------

	private static Pose noise(Pose clean, Random random) {
		return new Pose(noisy(clean.head(), random), noisyDevices(clean.left(), random),
			noisyDevices(clean.right(), random), noisy(clean.waist(), random), clean.truth());
	}

	private static Devices noisyDevices(Devices devices, Random random) {
		if (devices == null) return null;
		return new Devices(noisy(devices.hand(), random), noisy(devices.elbow(), random),
			noisy(devices.knee(), random), noisy(devices.foot(), random));
	}

	private static Sample noisy(Sample sample, Random random) {
		if (sample == null) return null;
		Vec3 pos = sample.pos().add(gaussian(random) * POSITION_SIGMA,
			gaussian(random) * POSITION_SIGMA, gaussian(random) * POSITION_SIGMA);
		Quaternionf rot = new Quaternionf(sample.rotation())
			.mul(new Quaternionf().rotationXYZ((float) (gaussian(random) * ROTATION_SIGMA),
				(float) (gaussian(random) * ROTATION_SIGMA), (float) (gaussian(random) * ROTATION_SIGMA)));
		return new Sample(pos, rot);
	}

	private static double gaussian(Random random) {
		return random.nextGaussian();
	}

	private static Pose filter(Pose pose, Map<String, OneEuroFilter.Device> filters) {
		return new Pose(filterDevice("head", pose.head(), filters),
			filterSide("left", pose.left(), filters), filterSide("right", pose.right(), filters),
			filterDevice("waist", pose.waist(), filters), pose.truth());
	}

	private static Devices filterSide(String prefix, Devices devices, Map<String, OneEuroFilter.Device> filters) {
		if (devices == null) return null;
		return new Devices(filterDevice(prefix + "_hand", devices.hand(), filters),
			filterDevice(prefix + "_elbow", devices.elbow(), filters),
			filterDevice(prefix + "_knee", devices.knee(), filters),
			filterDevice(prefix + "_foot", devices.foot(), filters));
	}

	private static Sample filterDevice(String name, Sample sample, Map<String, OneEuroFilter.Device> filters) {
		if (sample == null) return null;
		return filters.computeIfAbsent(name, ignored -> OneEuroFilter.vrDevice())
			.filter(sample, DT);
	}

	// --- ground-truth corpus (mirrors VrMotionTest.generate, plus joint positions) ---------

	static Pose pose(Motion motion, int frame, int points) {
		float t = (float) (Math.PI * 2 * frame / STEPS);
		float a = .5f - .5f * (float) Math.cos(t), wave = (float) Math.sin(t);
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
		Vector3f headJoint = offset(spine, chest, 0, .5f, 0);
		Vector3f eyes = offset(headJoint, look, 0, .1f, 0);
		Map<String, Vector3f> truth = new LinkedHashMap<>();
		truth.put("hips", hip);
		truth.put("spine", spine);
		truth.put("head", headJoint);
		Devices[] sides = new Devices[2];
		for (int s : new int[] {-1, 1}) {
			String side = s < 0 ? "left" : "right";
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
			truth.put(side + "Shoulder", shoulder);
			truth.put(side + "Elbow", elbow);
			truth.put(side + "Hand", hand);
			truth.put(side + "Hip", top);
			truth.put(side + "Knee", knee);
			truth.put(side + "Foot", foot);
			sides[(s + 1) / 2] = new Devices(sample(hand, lower), points >= 10 ? sample(elbow, upper) : null,
				points >= 10 ? sample(knee, waist) : null, points >= 6 ? sample(foot, waist) : null);
		}
		return new Pose(sample(eyes, look), sides[0], sides[1], points >= 6 ? sample(hip, waist) : null,
			truth);
	}

	static Vector3f offset(Vector3f base, Quaternionf q, float x, float y, float z) {
		return new Vector3f(x, y, z).rotate(q).add(base);
	}

	static Sample sample(Vector3f p, Quaternionf q) {
		return new Sample(new Vec3(p.x, p.y, p.z), q);
	}
}
