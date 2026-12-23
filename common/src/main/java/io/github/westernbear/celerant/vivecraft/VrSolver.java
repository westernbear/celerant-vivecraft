package io.github.westernbear.celerant.vivecraft;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import io.github.westernbear.celerant.vivecraft.VrFrame.Side;
import io.github.westernbear.celerant.vivecraft.VrFrame.Target;
import net.minecraft.world.phys.Vec3;

/**
 * Analytic retargeter. Rest lengths come from the avatar's raw skeleton profile reported by the
 * Celerant API; results are parent-rest-space quaternion deltas for
 * {@code VrmAvatarHandle.setTrackingPose} plus a model-space hips translation.
 *
 * <p>Every solved bone carries a world-space rotation delta {@code D} relative to its rest pose
 * (the avatar's rendered orientation is {@code D * restWorld}). The API applies a delta in the
 * bone's parent-rest space, so the value emitted for a bone is {@code D(parent)^-1 * D(bone)} where
 * {@code D(parent)} is the world delta of its actual glTF parent (undriven intermediates inherit the
 * nearest driven ancestor's delta). Joint positions are evaluated with the same forward kinematics
 * instead of reading posed scene-graph nodes.</p>
 */
final class VrSolver {
	private static final float EPS = 1e-6f;
	private static final String[] JOINTS = {"hips", "spine", "head",
		"leftUpperArm", "leftLowerArm", "leftHand", "rightUpperArm", "rightLowerArm", "rightHand",
		"leftUpperLeg", "leftLowerLeg", "leftFoot", "rightUpperLeg", "rightLowerLeg", "rightFoot"};
	private static final String[] DRIVEN = JOINTS;
	private static final Map<String, String[]> ANCESTORS = ancestors();

	record Skeleton(Map<String, Vector3f> rest, Vector3f eye) {
		Vector3f rest(String joint) {
			return rest.get(joint);
		}
	}

	record Result(Map<String, float[]> rotations, Map<String, float[]> translations,
			Map<String, Vector3f> joints) {}

	private VrSolver() {
	}

	/**
	 * Builds the solver skeleton from Celerant's canonical rest profile. Canonical model space
	 * maps to glTF space with the same basis flip Celerant applies when rendering (VRM 1 only).
	 */
	static Skeleton skeleton(Map<String, float[]> canonicalProfile, float[] canonicalEye, boolean vrm0) {
		if (canonicalProfile == null || canonicalProfile.isEmpty()) return null;
		Quaternionf basis = vrm0 ? new Quaternionf() : new Quaternionf().rotationY((float) Math.PI);
		LinkedHashMap<String, Vector3f> rest = new LinkedHashMap<>();
		for (String name : JOINTS) {
			float[] p = canonicalProfile.get(name);
			if (p == null || p.length < 3 || !Float.isFinite(p[0]) || !Float.isFinite(p[1])
				|| !Float.isFinite(p[2])) {
				return null;
			}
			Vector3f v = new Vector3f(p[0], p[1], p[2]).rotate(basis);
			if (!v.isFinite()) return null;
			rest.put(name, v);
		}
		Vector3f eye = null;
		if (canonicalEye != null && canonicalEye.length >= 3 && Float.isFinite(canonicalEye[0])
			&& Float.isFinite(canonicalEye[1]) && Float.isFinite(canonicalEye[2])) {
			eye = new Vector3f(canonicalEye[0], canonicalEye[1], canonicalEye[2]).rotate(basis);
		}
		return new Skeleton(rest, eye);
	}

	static Result solve(VrFrame frame, Skeleton sk, float walk, float speed) {
		return solve(frame, sk, walk, speed, null);
	}

	static Result solve(VrFrame frame, Skeleton sk, float walk, float speed, VrGait gait) {
		Map<String, Quaternionf> d = new HashMap<>();
		Vector3f hipsDelta = new Vector3f();
		Target waist = frame.waist();
		Quaternionf pelvis = waist == null ? estimateTilt(frame, sk) : new Quaternionf(waist.rotation());
		d.put("hips", new Quaternionf(pelvis));
		if (waist != null) {
			hipsDelta.set(waist.pos()).sub(sk.rest("hips"));
		}
		Quaternionf headRot = new Quaternionf(frame.head().rotation());
		d.put("head", headRot);
		Quaternionf torso = new Quaternionf(pelvis);
		Vector3f eyeVec = sk.eye() == null ? new Vector3f()
			: new Vector3f(sk.eye()).sub(sk.rest("head")).rotate(headRot);
		if (waist == null) {
			// No waist sensor: translate the pelvis so the eye anchor lands on the headset target.
			Vector3f headPos = position(sk, d, hipsDelta, "head");
			Vector3f eyes = sk.eye() == null ? headPos : new Vector3f(headPos).add(eyeVec);
			hipsDelta.add(frame.head().pos()).sub(eyes);
		} else {
			// Preserve measured waist and bone lengths. Aim the spine so the eyes reach the headset.
			Vector3f desired = new Vector3f(frame.head().pos()).sub(eyeVec)
				.sub(position(sk, d, hipsDelta, "spine"));
			Vector3f axis = new Vector3f(sk.rest("head")).sub(sk.rest("spine")).rotate(pelvis);
			torso = aim(axis, desired).mul(pelvis);
			twist(torso, frame, desired);
			d.put("spine", new Quaternionf(torso));
		}
		float front = frame.vrm0() ? -1f : 1f;
		float stride = Float.isFinite(speed) ? Math.clamp(speed, 0f, 1f) : 0f;
		float phase = Float.isFinite(walk) ? walk * .6662f : 0f;
		solveSide(frame, frame.left(), "left", -1, front, frame.floor(), phase, stride, torso, pelvis, sk, d,
			hipsDelta, gait);
		solveSide(frame, frame.right(), "right", 1, front, frame.floor(), phase, stride, torso, pelvis, sk, d,
			hipsDelta, gait);
		LinkedHashMap<String, float[]> rotations = new LinkedHashMap<>();
		for (String bone : DRIVEN) {
			Quaternionf delta = d.get(bone);
			if (delta == null) continue;
			Quaternionf parent = parentDelta(bone, d);
			Quaternionf local = new Quaternionf(parent).conjugate().mul(delta).normalize();
			if (!local.isFinite()) continue;
			rotations.put(bone, new float[] {local.x, local.y, local.z, local.w});
		}
		LinkedHashMap<String, float[]> translations = new LinkedHashMap<>();
		if (hipsDelta.lengthSquared() > 1e-12f && hipsDelta.isFinite()) {
			translations.put("hips", new float[] {hipsDelta.x, hipsDelta.y, hipsDelta.z});
		}
		LinkedHashMap<String, Vector3f> joints = new LinkedHashMap<>();
		for (String joint : JOINTS) {
			joints.put(joint, position(sk, d, hipsDelta, joint));
		}
		return new Result(rotations, translations, joints);
	}

	private static Quaternionf estimateTilt(VrFrame frame, Skeleton sk) {
		float height = Math.max(sk.rest("head").y, .1f);
		// In the feet-origin frame the crouch signal is the headset height relative to the
		// avatar's standing head height (previously expressed as floor distance from the HMD).
		float low = Math.clamp((.8f - frame.head().pos().y / height) / .6f, 0, 1);
		Vector3f up = new Vector3f(0, 1, 0);
		Quaternionf lean = aim(up, new Vector3f(up).rotate(frame.head().rotation()));
		return new Quaternionf().slerp(lean, low * low * (3 - 2 * low));
	}

	// Waist and headset do not specify chest roll about the spine. Let the arm span
	// supply that twist only when it agrees with the direction the headset faces.
	private static void twist(Quaternionf torso, VrFrame f, Vector3f spineAxis) {
		if (spineAxis.lengthSquared() < EPS) return;
		boolean elbows = f.left().elbow() != null && f.right().elbow() != null;
		Vector3f a = (elbows ? f.left().elbow() : f.left().hand()).pos();
		Vector3f b = (elbows ? f.right().elbow() : f.right().hand()).pos();
		Vector3f span = b.sub(a, new Vector3f()).mul(f.vrm0() ? 1 : -1);
		Quaternionf inverse = torso.conjugate(new Quaternionf());
		span.rotate(inverse);
		Quaternionf relative = inverse.mul(f.head().rotation());
		float yaw = (float) Math.atan2(-span.z, span.x);
		float facing = 2 * (float) Math.atan2(relative.y, relative.w);
		float confidence = Math.clamp(span.x / .18f, 0, 1)
			* Math.clamp(((float) Math.cos(yaw - facing) - .7f) / .3f, 0, 1);
		Quaternionf correction = new Quaternionf().rotationAxis(Math.clamp(yaw, -1.1f, 1.1f) * confidence,
			spineAxis.normalize());
		torso.premul(correction);
	}

	private static void solveSide(VrFrame frame, Side side, String prefix, int sign, float front, float floor,
			float phase, float stride, Quaternionf torso, Quaternionf pelvis, Skeleton sk,
			Map<String, Quaternionf> d, Vector3f hipsDelta, VrGait gait) {
		String upperArm = prefix + "UpperArm";
		String lowerArm = prefix + "LowerArm";
		String hand = prefix + "Hand";
		Vector3f armRoot = position(sk, d, hipsDelta, upperArm);
		Vector3f elbow = side.elbow() == null
			? new Vector3f(-sign * front * .65f, -1, -front * .65f).rotate(torso)
			: side.elbow().pos().sub(armRoot, new Vector3f());
		solveChain(sk, d, hipsDelta, upperArm, lowerArm, hand, side.hand().pos(), elbow,
			side.elbow() != null);
		// A T-pose hand extends sideways. Map that rest direction to the controller's -Z aim.
		Vector3f lower = new Vector3f(sk.rest(hand)).sub(sk.rest(lowerArm));
		Quaternionf wrist = aim(lower, new Vector3f(0, 0, front));
		d.put(hand, new Quaternionf(side.hand().rotation()).mul(wrist));

		String upperLeg = prefix + "UpperLeg";
		String lowerLeg = prefix + "LowerLeg";
		String foot = prefix + "Foot";
		Vector3f legRoot = position(sk, d, hipsDelta, upperLeg);
		Vector3f knee = side.knee() == null ? new Vector3f(0, 0, front).rotate(pelvis)
			: side.knee().pos().sub(legRoot, new Vector3f());
		if (side.foot() != null) {
			solveChain(sk, d, hipsDelta, upperLeg, lowerLeg, foot, side.foot().pos(), knee,
				side.knee() != null);
			d.put(foot, new Quaternionf(side.foot().rotation()));
		} else {
			// In three-point mode these are procedural foot targets, not tracker data.
			Vector3f hipsPos = new Vector3f(sk.rest("hips")).add(hipsDelta);
			float legLength = new Vector3f(sk.rest(lowerLeg)).sub(sk.rest(upperLeg)).length()
				+ new Vector3f(sk.rest(foot)).sub(sk.rest(lowerLeg)).length();
			float step = sign * stride * legLength;
			Vector3f target = gait != null
				? plantedTarget(frame, sk, gait, prefix, sign, front, floor, phase, stride, pelvis,
					hipsPos, legRoot, upperLeg, lowerLeg, foot)
				: steppedTarget(sk, hipsPos, foot, pelvis, legRoot, floor, step, phase, front);
			solveChain(sk, d, hipsDelta, upperLeg, lowerLeg, foot, target, knee, false);
			d.put(foot, new Quaternionf(pelvis));
		}
	}

	/** Legacy step formula: a sinusoidal swing whose stance phase slides (used without gait state). */
	private static Vector3f steppedTarget(Skeleton sk, Vector3f hipsPos, String foot, Quaternionf pelvis,
			Vector3f legRoot, float floor, float step, float phase, float front) {
		Vector3f target = new Vector3f(sk.rest(foot)).sub(sk.rest("hips")).rotate(pelvis).add(hipsPos);
		target.y = Math.min(legRoot.y - .06f,
			floor + sk.rest(foot).y + Math.max(0, step * (float) Math.sin(phase)) * .12f);
		target.z += front * step * (float) Math.cos(phase) * .28f;
		return target;
	}

	/**
	 * World-space planting for the procedural gait. A stance foot holds the world position it
	 * landed on; a swing foot eases from that anchor forward by one stride and lands ahead of it.
	 * When the anchor drifts too far from the pelvis (teleport, tracking reacquisition) it is
	 * re-planted at the pelvis-relative rest position.
	 */
	private static Vector3f plantedTarget(VrFrame frame, Skeleton sk, VrGait gait, String prefix,
			int sign, float front, float floor, float phase, float stride, Quaternionf pelvis,
			Vector3f hipsPos, Vector3f legRoot, String upperLeg, String lowerLeg, String foot) {
		float legLength = new Vector3f(sk.rest(lowerLeg)).sub(sk.rest(upperLeg)).length()
			+ new Vector3f(sk.rest(foot)).sub(sk.rest(lowerLeg)).length();
		float step = Math.abs(sign * stride) * legLength;
		float phaseSide = phase + (sign < 0 ? 0.0F : (float) Math.PI);
		float cycle = ((phaseSide % ((float) (Math.PI * 2))) + (float) (Math.PI * 2))
			% (float) (Math.PI * 2);
		float u = cycle / (float) (Math.PI * 2);
		boolean swing = u < 0.5F;
		Vec3 pelvisWorld = frame.toWorld(hipsPos);
		Vec3 anchor = gait.anchor(prefix);
		if (anchor == null || VrGait.distanceXZ(anchor, pelvisWorld) > legLength * frame.scale() * 1.2F) {
			anchor = restAnchor(frame, sk, pelvis, hipsPos, foot, floor);
			gait.anchor(prefix, anchor);
		}
		if (!swing) {
			Vector3f model = frame.toModel(new Vec3(anchor.x, pelvisWorld.y, anchor.z));
			model.y = floor + sk.rest(foot).y;
			return model;
		}
		float progress = u * 2.0F;
		float ease = progress * progress * (3.0F - 2.0F * progress);
		float strideWorld = step * 0.56F * frame.scale();
		Vec3 forward = forwardWorld(frame, front, hipsPos);
		double x = anchor.x + forward.x * strideWorld * ease;
		double z = anchor.z + forward.z * strideWorld * ease;
		Vector3f model = frame.toModel(new Vec3(x, pelvisWorld.y, z));
		model.y = Math.min(legRoot.y - .06f,
			floor + sk.rest(foot).y + Math.max(0, step * (float) Math.sin(Math.PI * progress)) * .12f);
		if (progress >= 1.0F - 1.0E-3F) {
			gait.anchor(prefix, new Vec3(x, pelvisWorld.y, z));
		}
		return model;
	}

	/** Avatar forward direction on the ground plane in world space. */
	private static Vec3 forwardWorld(VrFrame frame, float front, Vector3f hipsPos) {
		Vec3 base = frame.toWorld(hipsPos);
		Vec3 ahead = frame.toWorld(new Vector3f(hipsPos).add(0, 0, front));
		double x = ahead.x - base.x;
		double z = ahead.z - base.z;
		double length = Math.sqrt(x * x + z * z);
		return length > 1.0E-6 ? new Vec3(x / length, 0, z / length) : new Vec3(0, 0, 1);
	}

	private static Vec3 restAnchor(VrFrame frame, Skeleton sk, Quaternionf pelvis, Vector3f hipsPos,
			String foot, float floor) {
		Vector3f rest = new Vector3f(sk.rest(foot)).sub(sk.rest("hips")).rotate(pelvis).add(hipsPos);
		rest.y = floor + sk.rest(foot).y;
		Vec3 world = frame.toWorld(rest);
		return new Vec3(world.x, world.y, world.z);
	}

	/** Law of cosines in the target/pole plane. Returns the joint relative to its root. */
	static Vector3f bend(Vector3f target, Vector3f pole, float upper, float lower) {
		float distance = target.length();
		Vector3f axis = distance > EPS ? new Vector3f(target).div(distance) : new Vector3f(0, -1, 0);
		float reach = Math.clamp(distance, Math.max(EPS, Math.abs(upper - lower)), upper + lower);
		float along = (upper * upper - lower * lower + reach * reach) / (2 * reach);
		float height = (float) Math.sqrt(Math.max(0, upper * upper - along * along));
		Vector3f normal = new Vector3f(pole).fma(-pole.dot(axis), axis);
		if (normal.lengthSquared() < EPS * EPS) {
			normal.set(Math.abs(axis.z) < .9f ? 0 : 1, 0, Math.abs(axis.z) < .9f ? 1 : 0);
			normal.fma(-normal.dot(axis), axis);
		}
		return axis.mul(along).fma(height, normal.normalize());
	}

	private static void solveChain(Skeleton sk, Map<String, Quaternionf> d, Vector3f hipsDelta,
			String root, String mid, String end, Vector3f target, Vector3f pole, boolean measured) {
		Vector3f upper = new Vector3f(sk.rest(mid)).sub(sk.rest(root));
		Vector3f lower = new Vector3f(sk.rest(end)).sub(sk.rest(mid));
		float a = upper.length(), b = lower.length();
		if (!(a > EPS && b > EPS)) return;
		Vector3f rootPos = position(sk, d, hipsDelta, root);
		Vector3f offset = target.sub(rootPos, new Vector3f());
		// A measured joint already on the two-bone spheres remains well-defined even when a
		// straight arm makes the usual pole projection singular.
		Vector3f joint = measured && Math.abs(pole.length() - a) < EPS
			&& Math.abs(offset.distance(pole) - b) < EPS ? pole : bend(offset, pole, a, b);
		d.put(root, aim(upper, joint));
		// Use the clamped end as well as the clamped joint for targets inside |a-b|.
		float length = offset.length();
		if (length < EPS) offset.set(0, -1, 0);
		offset.normalize(Math.clamp(length, Math.abs(a - b), a + b));
		d.put(mid, aim(lower, offset.sub(joint)));
	}

	private static Quaternionf aim(Vector3f rest, Vector3f direction) {
		if (rest.lengthSquared() < EPS * EPS || direction.lengthSquared() < EPS * EPS) {
			return new Quaternionf();
		}
		return new Quaternionf().rotationTo(rest, direction).normalize();
	}

	/** World delta of a joint: explicit when solved, inherited from the nearest driven ancestor. */
	private static Quaternionf deltaOf(String joint, Map<String, Quaternionf> d) {
		Quaternionf explicit = d.get(joint);
		if (explicit != null) return explicit;
		if ("spine".equals(joint)) return d.get("hips");
		return new Quaternionf();
	}

	/** World delta of the bone's actual glTF parent, used to convert to a parent-rest-space delta. */
	private static Quaternionf parentDelta(String bone, Map<String, Quaternionf> d) {
		if ("hips".equals(bone)) return new Quaternionf();
		if ("spine".equals(bone)) return deltaOf("hips", d);
		if ("head".equals(bone) || bone.endsWith("UpperArm")) return deltaOf("spine", d);
		if (bone.endsWith("UpperLeg")) return deltaOf("hips", d);
		if (bone.endsWith("LowerArm")) return deltaOf(bone.replace("LowerArm", "UpperArm"), d);
		if (bone.endsWith("Hand")) return deltaOf(bone.replace("Hand", "LowerArm"), d);
		if (bone.endsWith("LowerLeg")) return deltaOf(bone.replace("LowerLeg", "UpperLeg"), d);
		if (bone.endsWith("Foot")) return deltaOf(bone.replace("Foot", "LowerLeg"), d);
		return new Quaternionf();
	}

	private static Vector3f position(Skeleton sk, Map<String, Quaternionf> d, Vector3f hipsDelta,
			String joint) {
		Vector3f position = new Vector3f(sk.rest("hips")).add(hipsDelta);
		String[] ancestors = ANCESTORS.get(joint);
		if (ancestors == null) return position;
		String previous = "hips";
		for (String next : ancestors) {
			if ("hips".equals(next)) continue;
			Vector3f segment = new Vector3f(sk.rest(next)).sub(sk.rest(previous));
			segment.rotate(deltaOf(previous, d));
			position.add(segment);
			previous = next;
		}
		return position;
	}

	private static Map<String, String[]> ancestors() {
		Map<String, String[]> paths = new HashMap<>();
		paths.put("hips", new String[] {"hips"});
		paths.put("spine", new String[] {"hips", "spine"});
		paths.put("head", new String[] {"hips", "spine", "head"});
		for (String side : new String[] {"left", "right"}) {
			paths.put(side + "UpperArm", new String[] {"hips", "spine", side + "UpperArm"});
			paths.put(side + "LowerArm", new String[] {"hips", "spine", side + "UpperArm", side + "LowerArm"});
			paths.put(side + "Hand", new String[] {"hips", "spine", side + "UpperArm", side + "LowerArm", side + "Hand"});
			paths.put(side + "UpperLeg", new String[] {"hips", side + "UpperLeg"});
			paths.put(side + "LowerLeg", new String[] {"hips", side + "UpperLeg", side + "LowerLeg"});
			paths.put(side + "Foot", new String[] {"hips", side + "UpperLeg", side + "LowerLeg", side + "Foot"});
		}
		return Map.copyOf(paths);
	}
}
