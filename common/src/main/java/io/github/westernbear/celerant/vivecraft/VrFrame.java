package io.github.westernbear.celerant.vivecraft;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.world.phys.Vec3;

/**
 * Snapshot in the rendered avatar's glTF model space. Celerant renders the local avatar at the
 * interpolated entity position (feet) and applies the vanilla {@code R_y(180 - bodyRot)} yaw plus
 * the VRM 1 180-degree basis flip, so a canonical model-space point maps to world as
 * {@code world = playerPos + scale * R_y(180 - bodyRot) * canonical}. Device coordinates arrive in
 * Minecraft world space; solver targets are glTF model units relative to the model origin.
 */
record VrFrame(float scale, boolean vrm0, float floor, Vec3 origin, Quaternionf worldToGltf,
		Target head, Target waist, Side left, Side right) {
	record Sample(Vec3 pos, Quaternionf rotation) {}
	record Devices(Sample hand, Sample elbow, Sample knee, Sample foot) {}
	record Target(Vector3f pos, Quaternionf rotation) {}
	record Side(Target hand, Target elbow, Target knee, Target foot) {}

	private static final float DEG = (float) (Math.PI / 180.0);

	static VrFrame create(Sample head, Devices left, Devices right, Sample waist,
			boolean vrm0, float scale, Vec3 playerPos, float bodyRotDegrees) {
		if (!valid(head) || left == null || right == null || !valid(left.hand) || !valid(right.hand)
				|| !Float.isFinite(scale) || scale <= 0 || playerPos == null
				|| !Double.isFinite(playerPos.x) || !Double.isFinite(playerPos.y) || !Double.isFinite(playerPos.z)
				|| !Float.isFinite(bodyRotDegrees)) {
			return null;
		}
		boolean full = valid(waist) && valid(left.foot) && valid(right.foot);
		// glTF model -> world = R_y(180 - bodyRot) * [R_y(180) for VRM 1]; the basis flip cancels in
		// canonical space, so world -> glTF is F * R_y(bodyRot - 180) with F the VRM 1 flip.
		Quaternionf basis = vrm0 ? new Quaternionf() : new Quaternionf().rotationY((float) Math.PI);
		Quaternionf worldToGltf = new Quaternionf(basis)
			.mul(new Quaternionf().rotationY((bodyRotDegrees - 180.0F) * DEG));
		Space space = new Space(playerPos, worldToGltf, basis, scale);
		Side l = space.side(left, full);
		Side r = space.side(right, full);
		Target hips = full ? space.target(waist) : null;
		Target hmd = space.target(head);
		if (hmd == null || l.hand == null || r.hand == null) return null;
		if (hips == null || l.foot == null || r.foot == null) {
			hips = null;
			l = new Side(l.hand, null, null, null);
			r = new Side(r.hand, null, null, null);
		}
		return new VrFrame(scale, vrm0, 0.0F, playerPos, worldToGltf, hmd, hips, l, r);
	}

	String mode() {
		if (waist == null) return "3-point (legs estimated)";
		return left.knee != null && right.knee != null && left.elbow != null && right.elbow != null
			? "10-point" : "6-point";
	}

	/** Converts a world position into glTF model space. */
	Vector3f toModel(Vec3 world) {
		Vec3 d = world.subtract(origin);
		Vector3f p = new Vector3f((float) d.x, (float) d.y, (float) d.z).div(scale).rotate(worldToGltf);
		return p.isFinite() ? p : new Vector3f();
	}

	/** Converts a glTF model position into world space. */
	Vec3 toWorld(Vector3f gltf) {
		Quaternionf gltfFromWorld = worldToGltf.conjugate(new Quaternionf());
		Vector3f p = new Vector3f(gltf).rotate(gltfFromWorld).mul(scale);
		return new Vec3(p.x + origin.x, p.y + origin.y, p.z + origin.z);
	}

	private static boolean valid(Sample s) {
		return s != null && s.pos != null && Double.isFinite(s.pos.x) && Double.isFinite(s.pos.y)
			&& Double.isFinite(s.pos.z) && s.rotation != null && s.rotation.isFinite()
			&& s.rotation.lengthSquared() > 1e-6f && Float.isFinite(s.rotation.lengthSquared());
	}

	private record Space(Vec3 origin, Quaternionf worldToGltf, Quaternionf basis, float scale) {
		Target target(Sample s) {
			if (!valid(s)) return null;
			Vec3 d = s.pos.subtract(origin);
			Vector3f p = new Vector3f((float) d.x, (float) d.y, (float) d.z).div(scale).rotate(worldToGltf);
			if (!p.isFinite() || !Float.isFinite(p.lengthSquared())) return null;
			Quaternionf q = new Quaternionf(worldToGltf).mul(s.rotation).mul(basis).normalize();
			return q.isFinite() ? new Target(p, q) : null;
		}

		Side side(Devices s, boolean full) {
			return new Side(target(s.hand), full ? target(s.elbow) : null,
				full ? target(s.knee) : null, full ? target(s.foot) : null);
		}
	}
}
