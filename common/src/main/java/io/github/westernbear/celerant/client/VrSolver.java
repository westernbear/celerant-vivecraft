package io.github.westernbear.celerant.client;

import java.util.Map;
import java.util.function.BiConsumer;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import io.github.westernbear.celerant.client.VrmRig.Bone;
import io.github.westernbear.celerant.client.VrFrame.Side;
import io.github.westernbear.celerant.client.VrFrame.Target;

/** Render-thread retargeter. Rest lengths come from this VRM, not Minecraft's player mesh. */
final class VrSolver {
	private static final float EPS = 1e-6f;
	private final BiConsumer<Bone, Quaternionf> rotate;
	private final float[] scratch = new float[16];
	private final Matrix4f matrix = new Matrix4f();
	private final Joint hips, spine, head;
	private final Chain leftArm, rightArm, leftLeg, rightLeg;

	VrSolver(Map<String, Bone> bones, BiConsumer<Bone, Quaternionf> rotate) {
		this.rotate = rotate;
		hips = new Joint(bones.get("hips"));
		spine = new Joint(bones.get("spine"));
		head = new Joint(bones.get("head"));
		leftArm = new Chain(bones, "left", true);
		rightArm = new Chain(bones, "right", true);
		leftLeg = new Chain(bones, "left", false);
		rightLeg = new Chain(bones, "right", false);
	}

	void apply(VrFrame frame, VrmRuntime.FirstPersonAnchor anchor, float walk, float speed) {
		Target waist = frame.waist();
		// In a low three-device pose there is no waist sensor. Use head tilt as a
		// gradual lean hint instead of folding both feet through an upright pelvis.
		Quaternionf pelvis = waist == null ? estimateTilt(frame) : waist.rotation();
		Quaternionf torso = new Quaternionf(pelvis);
		hips.orient(pelvis);
		if (waist != null) {
			hips.translate(waist.pos().sub(hips.rest, new Vector3f()));
		}
		head.orient(frame.head().rotation());
		// The HMD measures the eyes, not the head pivot. Evaluate the actual local eye
		// offset after applying the orientation, including any VRM helper ancestors.
		Vector3f eyes = anchor == null ? head.position() : new Vector3f(anchor.position());
		if (waist == null) {
			hips.translate(eyes.negate());
		} else {
			// Preserve measured waist and bone lengths. A proportion mismatch is resolved
			// by aiming the spine, not by stretching the neck to force the HMD position.
			Vector3f desired = head.position().sub(eyes).sub(spine.position());
			Vector3f axis = head.rest.sub(spine.rest, new Vector3f()).rotate(waist.rotation());
			torso = aim(axis, desired).mul(pelvis);
			twist(torso, frame, desired);
			spine.orient(torso);
			head.orient(frame.head().rotation());
		}
		float front = frame.vrm0() ? -1f : 1f;
		float stride = Float.isFinite(speed) ? Math.clamp(speed, 0f, 1f) : 0f;
		float phase = Float.isFinite(walk) ? walk * .6662f : 0f;
		solveSide(frame.left(), leftArm, leftLeg, -1, front, frame.floor(), phase, stride, torso, pelvis);
		solveSide(frame.right(), rightArm, rightLeg, 1, front, frame.floor(), phase, stride, torso, pelvis);
	}

	private Quaternionf estimateTilt(VrFrame frame) {
		float height = Math.max(head.rest.y, .1f);
		float low = Math.clamp((.8f + frame.floor() / height) / .6f, 0, 1);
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
		float yaw = (float)Math.atan2(-span.z, span.x);
		float facing = 2 * (float)Math.atan2(relative.y, relative.w);
		float confidence = Math.clamp(span.x / .18f, 0, 1)
			* Math.clamp(((float)Math.cos(yaw - facing) - .7f) / .3f, 0, 1);
		Quaternionf correction = new Quaternionf().rotationAxis(Math.clamp(yaw, -1.1f, 1.1f) * confidence,
			spineAxis.normalize());
		torso.premul(correction);
	}

	private void solveSide(Side side, Chain arm, Chain leg, int sign, float front,
			float floor, float phase, float stride, Quaternionf torso, Quaternionf pelvis) {
		Vector3f elbow = side.elbow() == null
			? new Vector3f(-sign * front * .65f, -1, -front * .65f).rotate(torso)
			: side.elbow().pos().sub(arm.root.position(), new Vector3f());
		arm.solve(side.hand().pos(), elbow, side.elbow() != null);
		// A T-pose hand extends sideways. Map that rest direction to the controller's -Z aim.
		Quaternionf wrist = aim(arm.lower, new Vector3f(0, 0, front));
		arm.end.orient(new Quaternionf(side.hand().rotation()).mul(wrist));

		Vector3f knee = side.knee() == null ? new Vector3f(0, 0, front).rotate(pelvis)
			: side.knee().pos().sub(leg.root.position(), new Vector3f());
		if (side.foot() != null) {
			leg.solve(side.foot().pos(), knee, side.knee() != null);
			leg.end.orient(side.foot().rotation());
		} else {
			// In three-point mode these are procedural foot targets, not tracker data.
			float step = sign * stride * (leg.upper.length() + leg.lower.length());
			Vector3f target = leg.end.rest.sub(hips.rest, new Vector3f()).rotate(pelvis).add(hips.position());
			target.y = Math.min(leg.root.position().y - .06f, floor + leg.end.rest.y
				+ Math.max(0, step * (float)Math.sin(phase)) * .12f);
			target.z += front * step * (float)Math.cos(phase) * .28f;
			leg.solve(target, knee, false);
			leg.end.orient(pelvis);
		}
	}

	/** Law of cosines in the target/pole plane. Returns the joint relative to its root. */
	static Vector3f bend(Vector3f target, Vector3f pole, float upper, float lower) {
		float distance = target.length();
		Vector3f axis = distance > EPS ? new Vector3f(target).div(distance) : new Vector3f(0, -1, 0);
		float reach = Math.clamp(distance, Math.max(EPS, Math.abs(upper - lower)), upper + lower);
		float along = (upper * upper - lower * lower + reach * reach) / (2 * reach);
		float height = (float)Math.sqrt(Math.max(0, upper * upper - along * along));
		Vector3f normal = new Vector3f(pole).fma(-pole.dot(axis), axis);
		if (normal.lengthSquared() < EPS * EPS) {
			normal.set(Math.abs(axis.z) < .9f ? 0 : 1, 0, Math.abs(axis.z) < .9f ? 1 : 0);
			normal.fma(-normal.dot(axis), axis);
		}
		return axis.mul(along).fma(height, normal.normalize());
	}

	private static Quaternionf aim(Vector3f rest, Vector3f direction) {
		if (rest.lengthSquared() < EPS * EPS || direction.lengthSquared() < EPS * EPS) {
			return new Quaternionf();
		}
		return new Quaternionf().rotationTo(rest, direction).normalize();
	}

	private final class Chain {
		final Joint root, mid, end;
		final Vector3f upper, lower;
		Chain(Map<String, Bone> bones, String side, boolean arm) {
			String part = arm ? "Arm" : "Leg";
			root = new Joint(bones.get(side + "Upper" + part));
			mid = new Joint(bones.get(side + "Lower" + part));
			end = new Joint(bones.get(side + (arm ? "Hand" : "Foot")));
			upper = mid.rest.sub(root.rest, new Vector3f());
			lower = end.rest.sub(mid.rest, new Vector3f());
		}
		void solve(Vector3f target, Vector3f pole, boolean measured) {
			float a = upper.length(), b = lower.length();
			if (!(a > EPS && b > EPS)) return;
			Vector3f offset = target.sub(root.position(), new Vector3f());
			// A measured joint already on the two bone spheres remains well-defined
			// even when a straight arm makes the usual pole projection singular.
			Vector3f joint = measured && Math.abs(pole.length() - a) < EPS
					&& Math.abs(offset.distance(pole) - b) < EPS ? pole : bend(offset, pole, a, b);
			root.orient(aim(upper, joint));
			// Use the clamped end as well as the clamped joint for targets inside |a-b|.
			float length = offset.length();
			if (length < EPS) offset.set(0, -1, 0);
			offset.normalize(Math.clamp(length, Math.abs(a - b), a + b));
			mid.orient(aim(lower, offset.sub(joint)));
		}
	}

	private final class Joint {
		final Bone bone;
		final Vector3f rest;
		final Quaternionf parentRest;
		Joint(Bone bone) {
			this.bone = bone;
			rest = position();
			float[] q = bone.parentWorldRotation();
			parentRest = new Quaternionf(q[0], q[1], q[2], q[3]);
		}
		Vector3f position() {
			float[] m = bone.node().computeGlobalTransform(scratch);
			return new Vector3f(m[12], m[13], m[14]);
		}
		Matrix4f parent() {
			var p = bone.node().getParent();
			return p == null ? matrix.identity() : matrix.set(p.computeGlobalTransform(scratch));
		}
		void orient(Quaternionf desired) {
			// VrmRig accepts normalized parent-rest deltas. Cancel the *posed* ancestor
			// rotation, including unmapped helper nodes, before applying a model-space delta.
			Quaternionf current = parent().getUnnormalizedRotation(new Quaternionf()).normalize();
			rotate.accept(bone, new Quaternionf(parentRest).mul(current.conjugate()).mul(desired));
		}
		void translate(Vector3f delta) {
			parent().invert().transformDirection(delta);
			if (delta.isFinite()) bone.setTranslationDelta(new float[]{delta.x, delta.y, delta.z});
		}
	}
}
