package io.github.westernbear.celerant.client;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.world.phys.Vec3;

/**
 * Snapshot relative to the center of the headset, never relative to an eye or the
 * vanilla render entity (Vivecraft temporarily moves that entity during extraction).
 * Device coordinates come in as Minecraft world-space doubles. Solver targets are
 * in glTF model units. A new snapshot owns all of its vectors and quaternions.
 */
record VrFrame(Vec3 origin, Quaternionf worldFromModel, float scale, float floor,
		boolean vrm0, Target head, Target waist, Side left, Side right) {
	record Sample(Vec3 pos, Quaternionf rotation) {}
	record Devices(Sample hand, Sample elbow, Sample knee, Sample foot) {}
	record Target(Vector3f pos, Quaternionf rotation) {}
	record Side(Target hand, Target elbow, Target knee, Target foot) {}

	static VrFrame create(Sample head, Devices left, Devices right, Sample waist,
			boolean vrm0, float scale, float eyeHeight) {
		if (!valid(head) || left == null || right == null || !valid(left.hand) || !valid(right.hand)
				|| !Float.isFinite(scale) || scale <= 0 || !Float.isFinite(eyeHeight) || eyeHeight <= 0) {
			return null;
		}
		boolean full = valid(waist) && valid(left.foot) && valid(right.foot);
		// OpenVR neutral is -Z. In Celerant VRM 1 faces +Z and VRM 0 faces -Z.
		Quaternionf basis = vrm0 ? new Quaternionf() : new Quaternionf().rotationY((float) Math.PI);
		Quaternionf worldFromModel = heading(head, left.hand, right.hand, full ? waist : null).mul(basis);
		Space space = new Space(head.pos, worldFromModel.conjugate(new Quaternionf()), basis, scale);
		Side l = space.side(left, full);
		Side r = space.side(right, full);
		Target hips = full ? space.target(waist) : null;
		Target hmd = space.target(head);
		if (hmd == null || l.hand == null || r.hand == null || !Float.isFinite(eyeHeight / scale)) return null;
		if (hips == null || l.foot == null || r.foot == null) {
			hips = null;
			l = new Side(l.hand, null, null, null);
			r = new Side(r.hand, null, null, null);
		}
		return new VrFrame(head.pos, worldFromModel, scale, -eyeHeight / scale, vrm0,
			hmd, hips, l, r);
	}

	String mode() {
		if (waist == null) return "3-point (legs estimated)";
		return left.knee != null && right.knee != null && left.elbow != null && right.elbow != null
			? "10-point" : "6-point";
	}

	private static boolean valid(Sample s) {
		return s != null && s.pos != null && Double.isFinite(s.pos.x) && Double.isFinite(s.pos.y)
			&& Double.isFinite(s.pos.z) && s.rotation != null && s.rotation.isFinite()
			&& s.rotation.lengthSquared() > 1e-6f && Float.isFinite(s.rotation.lengthSquared());
	}

	private static Quaternionf heading(Sample head, Sample left, Sample right, Sample waist) {
		// Extract the twist about gravity. Projecting a device's forward vector onto
		// the floor changes its sign when the wearer looks straight down or lies flat.
		Quaternionf q = new Quaternionf((waist != null ? waist : head).rotation).normalize();
		float yaw = q.y * q.y + q.w * q.w > 1e-7f ? 2f * (float)Math.atan2(q.y, q.w) : 0;
		Vector3f forward = new Vector3f(0, 0, -1).rotateY(yaw);
		if (waist == null) {
			// Fade the shoulder estimate out as hands converge or cross.
			Vector3f span = new Vector3f((float)(right.pos.z - left.pos.z), 0,
				(float)(left.pos.x - right.pos.x));
			float length = span.length();
			if (Float.isFinite(length) && length > 1e-6f) {
				float weight = Math.clamp(span.dot(forward) / .2f, 0, 1);
				forward.fma(weight / length, span);
			}
		}
		return new Quaternionf().rotationY((float) Math.atan2(-forward.x, -forward.z));
	}

	private record Space(Vec3 origin, Quaternionf inverse, Quaternionf basis, float scale) {
		Target target(Sample s) {
			if (!valid(s)) return null;
			Vec3 d = s.pos.subtract(origin);
			Vector3f p = new Vector3f((float)d.x, (float)d.y, (float)d.z).div(scale).rotate(inverse);
			if (!p.isFinite() || !Float.isFinite(p.lengthSquared())) return null;
			Quaternionf q = new Quaternionf(inverse).mul(s.rotation).mul(basis).normalize();
			return q.isFinite() ? new Target(p, q) : null;
		}
		Side side(Devices s, boolean full) {
			return new Side(target(s.hand), full ? target(s.elbow) : null,
				full ? target(s.knee) : null, full ? target(s.foot) : null);
		}
	}
}
