package io.github.westernbear.celerant.client;

import java.io.IOException;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;
import com.modularmods.mcgltf.RenderedGltfModel;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import de.javagl.jgltf.model.impl.DefaultNodeModel;
import io.github.westernbear.celerant.client.toon.ToonShader;
import net.minecraft.client.renderer.texture.OverlayTexture;

class VrmSelfCheckTest {

	@Test
	void selfCheck() throws IOException {
		boolean toonEnabled = ToonShader.isEnabled();
		try {
			ToonShader.setEnabled(false);
			require(VrmRuntime.vrmOverlay() == OverlayTexture.NO_OVERLAY, "disabled toon overlay");
			ToonShader.setEnabled(true);
			require(VrmRuntime.vrmOverlay() == RenderedGltfModel.MTOON_OVERLAY_REQUEST, "enabled toon overlay");
		} finally {
			ToonShader.setEnabled(toonEnabled);
		}
		VrmRuntime.RawExpressions vrm0 = VrmRuntime.parseRawExpressions(JsonParser.parseString("""
			{"extensions":{"VRM":{"blendShapeMaster":{"blendShapeGroups":[
			{"name":"Joy","presetName":"joy","isBinary":true,"binds":[{"mesh":2,"index":1,"weight":75}]}
			]}}}}
			""").getAsJsonObject());
		VrmRuntime.RawExpressions vrm1 = VrmRuntime.parseRawExpressions(JsonParser.parseString("""
			{"extensions":{"VRMC_vrm":{"expressions":{"preset":{
			"happy":{"morphTargetBinds":[{"node":3,"index":0,"weight":0.5}]}
			}}}}}
			""").getAsJsonObject());
		Map<String, Integer> humanoid = VrmRuntime.parseHumanoid(JsonParser.parseString("""
			{"extensions":{"VRMC_vrm":{"humanoid":{"humanBones":{
			"hips":{"node":1},"head":{"node":2}
			}}}}}
			""").getAsJsonObject());
		VrmRuntime.RawFirstPerson vrm0View = VrmRuntime.parseFirstPerson(JsonParser.parseString("""
			{"extensions":{"VRM":{"firstPerson":{"firstPersonBone":2,
			"firstPersonBoneOffset":{"x":0.1,"y":0.2,"z":0.3},"meshAnnotations":[
			{"mesh":4,"firstPersonFlag":"ThirdPersonOnly"}
			]}}}}
			""").getAsJsonObject());
		VrmRuntime.RawFirstPerson vrm1View = VrmRuntime.parseFirstPerson(JsonParser.parseString("""
			{"extensions":{"VRMC_vrm":{"lookAt":{"offsetFromHeadBone":{"x":0.0,"y":0.06,"z":0.0}},
			"firstPerson":{"meshAnnotations":[
			{"node":3,"type":"firstPersonOnly"}
			]}}}}
			""").getAsJsonObject());
		require("0.x".equals(vrm0.version()), "VRM0 version");
		require(Math.abs(vrm0.expressions().get("joy").bindings().getFirst().weight() - 0.75F) < 1.0E-6F,
			"VRM0 weight conversion");
		require(vrm0.expressions().get("joy").binary(), "VRM0 binary expression");
		require(VrmRuntime.expressionWeight(true, 0.49F) == 0.0F && VrmRuntime.expressionWeight(true, 0.5F) == 1.0F,
			"binary expression threshold");
		require("1.0".equals(vrm1.version()), "VRM1 version");
		require(Math.abs(vrm1.expressions().get("happy").bindings().getFirst().weight() - 0.5F) < 1.0E-6F,
			"VRM1 weight");
		require(humanoid.get("hips") == 1 && humanoid.get("head") == 2, "VRM1 humanoid bones");
		require(!vrm0View.nodeIndexed() && vrm0View.firstPersonBone() == 2
			&& Math.abs(vrm0View.offset()[1] - 0.2F) < 1.0E-6F
			&& Math.abs(vrm0View.offset()[2] + 0.3F) < 1.0E-6F
			&& vrm0View.annotations().get(4) == VrmRuntime.ViewType.THIRD_PERSON_ONLY,
			"VRM0 first-person mesh annotation");
		require(vrm1View.nodeIndexed() && vrm1View.annotations().get(3) == VrmRuntime.ViewType.FIRST_PERSON_ONLY
			&& vrm1View.offset() != null && Math.abs(vrm1View.offset()[1] - 0.06F) < 1.0E-6F,
			"VRM1 first-person node annotation");
		DefaultNodeModel anchorBone = new DefaultNodeModel();
		anchorBone.setTranslation(new float[] {1.0F, 2.0F, 3.0F});
		VrmRuntime.FirstPersonAnchor dynamicAnchor = new VrmRuntime.FirstPersonAnchor(anchorBone, new float[] {1.0F, 0.0F, 0.0F});
		require(Math.abs(dynamicAnchor.position()[0] - 2.0F) < 1.0E-6F,
			"first-person anchor rest position");
		anchorBone.setRotation(new float[] {0.0F, 0.0F, 0.70710677F, 0.70710677F});
		float[] rotatedAnchor = dynamicAnchor.position();
		require(Math.abs(rotatedAnchor[0] - 1.0F) < 1.0E-5F
			&& Math.abs(rotatedAnchor[1] - 3.0F) < 1.0E-5F,
			"first-person anchor follows the current bone transform");
	}

	private static void require(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	@Test
	void rigSelfCheck() {
		Quaternionf parent = new Quaternionf().rotationZ(0.61F);
		Quaternionf delta = new Quaternionf().rotationX(-0.43F);
		Quaternionf rest = new Quaternionf().rotationY(0.27F);
		Quaternionf local = retarget(parent, delta, rest);
		Quaternionf recovered = new Quaternionf(parent).mul(local)
			.mul(new Quaternionf(rest).conjugate()).mul(new Quaternionf(parent).conjugate()).normalize();
		if (Math.abs(recovered.dot(delta)) < 0.99999F) {
			throw new AssertionError("normalized humanoid retarget self-check failed");
		}

		DefaultNodeModel parentNode = new DefaultNodeModel();
		parentNode.setRotation(new float[] {parent.x, parent.y, parent.z, parent.w});
		parentNode.setScale(new float[] {2.0F, 2.0F, 2.0F});
		DefaultNodeModel boneNode = new DefaultNodeModel();
		Vector3f boneTranslation = new Vector3f(0.2F, 0.8F, -0.3F);
		boneNode.setMatrix(new Matrix4f().translationRotateScale(
			boneTranslation, rest, new Vector3f(1.0F, 1.0F, 1.0F)).get(new float[16]));
		parentNode.addChild(boneNode);
		VrmRig.Bone bone = VrmRig.Bone.capture(boneNode);
		if (!bone.valid()) {
			throw new AssertionError("matrix-backed humanoid transform self-check failed");
		}
		bone.activate();
		if (boneNode.getMatrix() != null) {
			throw new AssertionError("matrix-backed humanoid node was not converted to TRS");
		}
		Quaternionf capturedLocal = retarget(
			quaternion(bone.parentWorldRotation()), delta, quaternion(bone.rotation())).normalize();
		boneNode.setRotation(new float[] {capturedLocal.x, capturedLocal.y, capturedLocal.z, capturedLocal.w});
		Quaternionf actualWorld = new Matrix4f().set(boneNode.computeGlobalTransform(new float[16]))
			.getUnnormalizedRotation(new Quaternionf()).normalize();
		Quaternionf expectedWorld = new Quaternionf(delta).mul(parent).mul(rest).normalize();
		if (Math.abs(actualWorld.dot(expectedWorld)) < 0.9999F) {
			throw new AssertionError("normalized humanoid node transform self-check failed");
		}

		boneNode.setRotation(new float[] {rest.x, rest.y, rest.z, rest.w});
		float[] before = boneNode.computeGlobalTransform(new float[16]);
		float[] moved = bone.translation().clone();
		float[] crouch = bone.crouchTranslation();
		moved[0] += crouch[0];
		moved[1] += crouch[1];
		moved[2] += crouch[2];
		boneNode.setTranslation(moved);
		float[] after = boneNode.computeGlobalTransform(new float[16]);
		if (Math.abs(after[12] - before[12]) > 1.0E-5F
			|| Math.abs((after[13] - before[13]) + 0.18F) > 1.0E-5F
			|| Math.abs(after[14] - before[14]) > 1.0E-5F) {
			throw new AssertionError("normalized hips translation self-check failed");
		}

		DefaultNodeModel leftEye = new DefaultNodeModel();
		DefaultNodeModel rightEye = new DefaultNodeModel();
		VrmRig gazeRig = new VrmRig(
			Map.of("leftEye", VrmRig.Bone.capture(leftEye), "rightEye", VrmRig.Bone.capture(rightEye)), null);
		gazeRig.applyGaze(0.20F, 0.10F, 2.0F);
		if (gazeRig.rotation("leftEye") == null || gazeRig.rotation("rightEye") == null
			|| Math.abs(gazeRig.rotation("leftEye")[3]) >= 1.0F || Math.abs(gazeRig.rotation("rightEye")[3]) >= 1.0F) {
			throw new AssertionError("bounded gaze self-check failed");
		}
		gazeRig.restore();
		if (Math.abs(leftEye.getRotation()[3]) != 1.0F || Math.abs(rightEye.getRotation()[3]) != 1.0F) {
			throw new AssertionError("gaze restore self-check failed");
		}

		DefaultNodeModel leftElbow = new DefaultNodeModel();
		leftElbow.setTranslation(new float[] {1.0F, -1.0F, 0.0F});
		DefaultNodeModel rightElbow = new DefaultNodeModel();
		rightElbow.setTranslation(new float[] {-1.0F, -1.0F, 0.0F});
		VrmRig arms = new VrmRig(Map.of(
			"leftUpperArm", VrmRig.Bone.capture(new DefaultNodeModel()),
			"rightUpperArm", VrmRig.Bone.capture(new DefaultNodeModel()),
			"leftLowerArm", VrmRig.Bone.capture(leftElbow),
			"rightLowerArm", VrmRig.Bone.capture(rightElbow)), null);
		arms.applyLocoOnly(Map.of(), false);
		float expectedRoll = (float) Math.sin(Math.PI / 8.0);
		if (Math.abs(arms.rotation("leftUpperArm")[2] + expectedRoll) > 1.0E-5F
			|| Math.abs(arms.rotation("rightUpperArm")[2] - expectedRoll) > 1.0E-5F) {
			throw new AssertionError("L3 neutral pose did not lower the arms");
		}
	}

	private static Quaternionf retarget(Quaternionf parentWorldRest, Quaternionf normalizedDelta,
			Quaternionf boneRest) {
		return new Quaternionf(parentWorldRest).conjugate()
			.mul(normalizedDelta).mul(parentWorldRest).mul(boneRest);
	}

	private static Quaternionf quaternion(float[] value) {
		return new Quaternionf(value[0], value[1], value[2], value[3]);
	}

}
