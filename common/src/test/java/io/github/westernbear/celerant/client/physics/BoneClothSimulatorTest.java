package io.github.westernbear.celerant.client.physics;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.javagl.jgltf.model.NodeModel;
import de.javagl.jgltf.model.impl.DefaultNodeModel;

class BoneClothSimulatorTest {

	@Test
	void culledGraphIsNotStepped() {
		DefaultNodeModel head = new DefaultNodeModel();
		DefaultNodeModel tip = new DefaultNodeModel();
		BoneClothSimulator sim = new BoneClothSimulator(List.of(graph(head, tip, 10.0F)));
		float[] headBefore = rotationOf(head);
		float[] tipBefore = rotationOf(tip);

		Set<NodeModel> culled = Collections.newSetFromMap(new IdentityHashMap<>());
		culled.add(head);
		culled.add(tip);
		for (int i = 0; i < 10; i++) {
			sim.step(1.0F / 60.0F, culled);
		}

		assertTrue(java.util.Arrays.equals(headBefore, rotationOf(head)));
		assertTrue(java.util.Arrays.equals(tipBefore, rotationOf(tip)));
	}

	@Test
	void partiallyCulledGraphStillSteps() {
		DefaultNodeModel head = new DefaultNodeModel();
		DefaultNodeModel tip = new DefaultNodeModel();
		BoneClothSimulator sim = new BoneClothSimulator(List.of(graph(head, tip, 10.0F)));

		Set<NodeModel> culled = Collections.newSetFromMap(new IdentityHashMap<>());
		culled.add(head);
		for (int i = 0; i < 30; i++) {
			sim.step(1.0F / 60.0F, culled);
		}

		assertFalse(java.util.Arrays.equals(new float[] {0.0F, 0.0F, 0.0F, 1.0F}, rotationOf(tip)),
			"graph with only some joints culled must still step");
	}

	@Test
	void unculledGraphMovesUnderGravity() {
		DefaultNodeModel head = new DefaultNodeModel();
		DefaultNodeModel tip = new DefaultNodeModel();
		BoneClothSimulator sim = new BoneClothSimulator(List.of(graph(head, tip, 10.0F)));

		for (int i = 0; i < 30; i++) {
			sim.step(1.0F / 60.0F, Collections.emptySet());
		}

		float[] tipAfter = rotationOf(tip);
		assertFalse(java.util.Arrays.equals(new float[] {0.0F, 0.0F, 0.0F, 1.0F}, tipAfter),
			"tip joint must deflect under sideways gravity");
		for (float component : tipAfter) {
			assertTrue(Float.isFinite(component), "deflected rotation must stay finite");
		}
	}

	private static float[] rotationOf(DefaultNodeModel node) {
		float[] rotation = node.getRotation();
		return rotation == null ? new float[] {0.0F, 0.0F, 0.0F, 1.0F} : rotation.clone();
	}

	private static BoneClothGraph graph(DefaultNodeModel head, DefaultNodeModel tip, float gravityPower) {
		head.addChild(tip);
		tip.setTranslation(new float[] {0.0F, 0.1F, 0.0F});
		head.setRotation(new float[] {0.0F, 0.0F, 0.0F, 1.0F});
		return BoneClothGraph.build(
			List.<NodeModel>of(head, tip),
			new float[] {1.0F},
			new float[] {0.4F},
			new float[] {gravityPower},
			new float[][] {{1.0F, 0.0F, 0.0F}},
			new float[] {0.02F},
			List.of(),
			null,
			Set.of());
	}
}
