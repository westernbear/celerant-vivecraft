package io.github.westernbear.celerant.client.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class SpringBoneColliderTest {

	@Test
	void sphereColliderPushesParticleOut() {
		SpringBoneCollider sphere = SpringBoneCollider.sphere(0.0F, 0.0F, 0.0F, 0.5F);
		Matrix4f identity = new Matrix4f();
		Vector3f pos = new Vector3f();
		Vector3f normal = new Vector3f();
		assertTrue(sphere.pushOut(identity, 0.1F, 0.0F, 0.0F, 0.0F, pos, normal));
		assertEquals(0.5F, pos.length(), 1.0E-4F);
		assertEquals(1.0F, normal.x, 1.0E-4F);
		assertEquals(0.0F, normal.y, 1.0E-4F);
		assertEquals(0.0F, normal.z, 1.0E-4F);
	}

	@Test
	void sphereColliderIgnoresParticleOutside() {
		SpringBoneCollider sphere = SpringBoneCollider.sphere(0.0F, 0.0F, 0.0F, 0.5F);
		Vector3f pos = new Vector3f();
		Vector3f normal = new Vector3f();
		assertFalse(sphere.pushOut(new Matrix4f(), 2.0F, 0.0F, 0.0F, 0.0F, pos, normal));
		assertEquals(0.0F, pos.length(), 1.0E-4F);
	}

	@Test
	void capsuleColliderPushesParticleOutToSegmentSurface() {
		SpringBoneCollider capsule = SpringBoneCollider.capsule(
			0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 0.0F, 0.25F);
		Vector3f pos = new Vector3f();
		Vector3f normal = new Vector3f();
		assertTrue(capsule.pushOut(new Matrix4f(), 0.5F, 0.1F, 0.0F, 0.0F, pos, normal));
		assertEquals(0.5F, pos.x, 1.0E-4F);
		assertEquals(0.25F, pos.y, 1.0E-4F);
		assertEquals(1.0F, normal.y, 1.0E-4F);
	}
}
