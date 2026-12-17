package io.github.westernbear.celerant.client.toon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ToonStyleProfileTest {
	@TempDir
	Path tempDir;

	@Test
	void genshinStyleIsNoOp() throws IOException {
		Path profile = profile();
		String before = Files.readString(profile, StandardCharsets.UTF_8);

		ToonStyleProfile.apply(profile, ToonStyle.GENSHIN);

		assertEquals(before, Files.readString(profile, StandardCharsets.UTF_8));
	}

	@Test
	void zenlessZoneZeroTunesExistingShaderFieldsWithoutRewritingMaterialData() throws IOException {
		Path profile = profile();

		ToonStyleProfile.apply(profile, ToonStyle.ZENLESS_ZONE_ZERO);
		JsonObject root = read(profile);
		JsonObject material = root.getAsJsonArray("materials").get(0).getAsJsonObject();

		assertEquals("zenless-zone-zero", root.get("celerantStyle").getAsString());
		// Tighter bands than the authored baseline (shadowSmoothness=0.30); ZZZ raises the Y light-direction weight above the authored 0.55.
		assertTrue(root.getAsJsonArray("lightDirectionMultiplier").get(1).getAsDouble() > 0.55);
		assertTrue(material.get("shadowSmoothness").getAsDouble() < 0.30);
		assertTrue(material.get("shadowOffset").getAsDouble() > 0.01);
		assertTrue(material.get("rimIntensity").getAsDouble() > 0.50);
		assertTrue(material.get("rimPower").getAsDouble() < 5.0);
		assertTrue(material.get("blushIntensity").getAsDouble() < 0.45);
		assertEquals(1.0, root.getAsJsonArray("lightDirectionMultiplier").get(0).getAsDouble());
		assertEquals(1.0, material.get("faceShadowStrength").getAsDouble());
		assertEquals(1.0, material.get("baseColorFactor").getAsJsonArray().get(0).getAsDouble());
		assertEquals("face.png", material.get("faceLightMap").getAsString());
		assertEquals("shadow.png", material.get("faceShadow").getAsString());
		assertEquals("authored-ramp.png", material.get("rampTexture").getAsString());
		assertEquals("authored-normal.png", material.get("normalTexture").getAsString());
		assertEquals("unknown-value", material.get("unknownFutureField").getAsString());
		assertEquals("unknown-root", root.get("unknownRootField").getAsString());
		assertEquals(2, root.get("version").getAsInt());

		JsonObject hairMetal = root.getAsJsonArray("materials").get(1).getAsJsonObject();
		assertTrue(hairMetal.get("metalSpecular").getAsDouble() > 0.90);
		assertTrue(hairMetal.get("specularShininess").getAsDouble() > 5.0);
		assertTrue(hairMetal.get("rimIntensity").getAsDouble()
			> material.get("rimIntensity").getAsDouble());
	}

	@Test
	void endfieldSoftensBandsAndStrengthensRimWithoutClippingAlbedo() throws IOException {
		Path profile = profile();

		ToonStyleProfile.apply(profile, ToonStyle.ENDFIELD);
		JsonObject root = read(profile);
		JsonObject material = root.getAsJsonArray("materials").get(0).getAsJsonObject();

		assertEquals("endfield", root.get("celerantStyle").getAsString());
		// Softer bands than the authored baseline (0.55 / 0.30), stronger but bounded rim (baseline 0.45 / 5.0 / 0.90).
		assertTrue(root.getAsJsonArray("lightDirectionMultiplier").get(1).getAsDouble() > 0.55);
		assertTrue(material.get("shadowSmoothness").getAsDouble() > 0.30);
		assertTrue(material.get("rimIntensity").getAsDouble() > 0.55);
		assertTrue(material.get("rimPower").getAsDouble() < 5.0);
		assertTrue(material.get("outlineWidth").getAsDouble() < 0.90);
		assertTrue(material.get("faceShadowStrength").getAsDouble() < 1.0);
		assertTrue(material.has("faceShadowOffset"));
		assertTrue(material.get("faceShadowOffset").getAsDouble() < 0.0);
		assertEquals(1.0, material.get("baseColorFactor").getAsJsonArray().get(0).getAsDouble());
		assertEquals(1.0, root.get("baseColorScale").getAsDouble());
		JsonObject hairMetal = root.getAsJsonArray("materials").get(1).getAsJsonObject();
		assertTrue(hairMetal.get("metalSpecular").getAsDouble() < 0.90);
	}

	@Test
	void switchingStylesRestoresTheRecordedBaseline() throws IOException {
		Path direct = profile();
		Path switched = tempDir.resolve("switched.vrm.toon.json");
		Files.copy(direct, switched);

		ToonStyleProfile.apply(direct, ToonStyle.ZENLESS_ZONE_ZERO);
		ToonStyleProfile.apply(switched, ToonStyle.ENDFIELD);
		ToonStyleProfile.apply(switched, ToonStyle.ZENLESS_ZONE_ZERO);

		// Switching styles must not compound: ENDFIELD -> ZZZ equals applying ZZZ directly.
		assertEquals(read(direct).getAsJsonArray("materials"), read(switched).getAsJsonArray("materials"));
		assertEquals(read(direct).getAsJsonArray("lightDirectionMultiplier"),
			read(switched).getAsJsonArray("lightDirectionMultiplier"));
		assertTrue(read(switched).has("celerantStyleBase"));

		ToonStyleProfile.apply(switched, ToonStyle.GENSHIN);
		JsonObject root = read(switched);
		JsonObject material = root.getAsJsonArray("materials").get(0).getAsJsonObject();

		assertFalse(root.has("celerantStyle"));
		assertFalse(root.has("celerantStyleBase"));
		assertEquals(0.55, root.getAsJsonArray("lightDirectionMultiplier").get(1).getAsDouble());
		assertEquals(0.0, material.get("shadowOffset").getAsDouble());
		assertEquals(0.30, material.get("shadowSmoothness").getAsDouble());
		assertEquals(5.0, material.get("rimPower").getAsDouble());
		assertFalse(material.has("faceShadowOffset"));
		assertEquals("authored-ramp.png", material.get("rampTexture").getAsString());
	}

	@Test
	void styleParsingAcceptsIdsAliasesAndFallsBackToGenshin() {
		assertEquals(ToonStyle.GENSHIN, ToonStyle.fromSetting(null));
		assertEquals(ToonStyle.GENSHIN, ToonStyle.fromSetting(" "));
		assertEquals(ToonStyle.GENSHIN, ToonStyle.fromSetting("not-a-style"));
		assertEquals(ToonStyle.ZENLESS_ZONE_ZERO, ToonStyle.fromSetting("zenless-zone-zero"));
		assertEquals(ToonStyle.ZENLESS_ZONE_ZERO, ToonStyle.fromSetting("ZZZ"));
		assertEquals(ToonStyle.GENSHIN, ToonStyle.fromSetting("명조"));
		assertEquals(ToonStyle.ENDFIELD, ToonStyle.fromSetting("endfield"));
		assertEquals(ToonStyle.ENDFIELD, ToonStyle.fromSetting("Arknights Endfield"));
		assertEquals(ToonStyle.ENDFIELD, ToonStyle.fromSetting("엔드필드"));
	}

	private Path profile() throws IOException {
		Path path = tempDir.resolve("model.vrm.toon.json");
		Files.writeString(path, """
			{
			  "version": 2,
			  "unknownRootField": "unknown-root",
			  "lightDirectionMultiplier": [1.0, 0.55, 1.0],
			  "smoothNormals": "generate",
			  "smoothNormalAngle": 180.0,
			  "baseColorScale": 1.0,
			  "head": {"forward": [0.0, 0.0, -1.0], "right": [1.0, 0.0, 0.0]},
			  "materials": [{
			    "index": 0,
			    "face": true,
			    "directionalFaceSdf": true,
			    "faceLightMap": "face.png",
			    "faceShadow": "shadow.png",
			    "rampTexture": "authored-ramp.png",
			    "normalTexture": "authored-normal.png",
			    "lightMap": "authored-light.png",
			    "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
			    "shadeColor": [1.0, 1.0, 1.0, 1.0],
			    "outlineColor": [0.1, 0.1, 0.1, 1.0],
			    "rimColor": [1.0, 1.0, 1.0, 1.0],
			    "shadowOffset": 0.0,
			    "shadowSmoothness": 0.30,
			    "rimOffset": 4.0,
			    "rimThreshold": 0.15,
			    "rimIntensity": 0.45,
			    "rimPower": 5.0,
			    "outlineWidth": 0.90,
			    "blushIntensity": 0.45,
			    "faceShadowStrength": 1.0,
			    "unknownFutureField": "unknown-value"
			  }, {
			    "index": 1,
			    "metallic": true,
			    "rampTexture": "authored-ramp-hair.png",
			    "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
			    "shadowOffset": 0.0,
			    "shadowSmoothness": 0.30,
			    "rimIntensity": 0.45,
			    "rimPower": 5.0,
			    "outlineWidth": 0.90,
			    "metalSpecular": 0.90,
			    "specularShininess": 5.0
			  }]
			}
			""", StandardCharsets.UTF_8);
		return path;
	}

	private static JsonObject read(Path path) throws IOException {
		return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
	}
}
