package io.github.westernbear.celerant.client.toon;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Applies non-destructive style tuning to a generated MCglTF v2 ToonShader profile.
 *
 * <p>Only numeric values on fields already understood by MCglTF are changed. Albedo,
 * authored ramps/textures, material type, face SDF, outlines' colors, unknown fields,
 * and every non-profile file are preserved. {@link ToonStyle#GENSHIN} restores the recorded baseline.</p>
 */
public final class ToonStyleProfile {
	/** Numeric material fields a style may change; recorded before the first application. */
	private static final List<String> MATERIAL_KEYS = List.of(
		"shadowOffset", "shadowSmoothness", "rimOffset", "rimThreshold", "rimIntensity", "rimPower",
		"outlineWidth", "blushIntensity", "faceShadowStrength", "faceShadowOffset", "nonMetalSpecular", "metalSpecular",
		"specularShininess");

	private ToonStyleProfile() {
	}

	public static void apply(Path profile, ToonStyle style) throws IOException {
		ToonStyle target = style == null ? ToonStyle.GENSHIN : style;

		JsonObject root;
		try (Reader reader = Files.newBufferedReader(profile, StandardCharsets.UTF_8)) {
			JsonElement parsed = JsonParser.parseReader(reader);
			if (!parsed.isJsonObject()) {
				throw new IOException("Toon profile root must be a JSON object");
			}
			root = parsed.getAsJsonObject();
		}

		boolean hasBase = root.has("celerantStyleBase");
		if (target == ToonStyle.GENSHIN && !hasBase) {
			return;
		}
		// A profile styled by an earlier build has no baseline to restore, so
		// re-applying the same style would compound its multipliers.
		if (target != ToonStyle.GENSHIN && !hasBase && root.has("celerantStyle")
			&& target.id().equals(root.get("celerantStyle").getAsString())) {
			return;
		}

		restoreBase(root);
		if (target == ToonStyle.GENSHIN) {
			root.remove("celerantStyle");
			root.remove("celerantStyleBase");
		} else {
			if (!hasBase) {
				recordBase(root);
			}
			applyRoot(root, target);
			applyMaterials(root, target);
			root.addProperty("celerantStyle", target.id());
		}

		Files.writeString(profile, root.toString() + System.lineSeparator(), StandardCharsets.UTF_8);
	}

	private static void applyMaterials(JsonObject root, ToonStyle style) {
		JsonElement materials = root.get("materials");
		if (materials != null && materials.isJsonArray()) {
			JsonArray array = materials.getAsJsonArray();
			for (JsonElement element : array) {
				if (element.isJsonObject()) {
					applyMaterial(element.getAsJsonObject(), style);
				}
			}
		}
	}

	private static void recordBase(JsonObject root) {
		JsonObject base = new JsonObject();
		copyKey(root, base, "lightDirectionMultiplier");
		JsonArray baseMaterials = new JsonArray();
		JsonElement materials = root.get("materials");
		if (materials != null && materials.isJsonArray()) {
			for (JsonElement element : materials.getAsJsonArray()) {
				JsonObject entry = new JsonObject();
				if (element.isJsonObject()) {
					JsonObject material = element.getAsJsonObject();
					for (String key : MATERIAL_KEYS) {
						copyKey(material, entry, key);
					}
				}
				baseMaterials.add(entry);
			}
		}
		base.add("materials", baseMaterials);
		root.add("celerantStyleBase", base);
	}

	private static void restoreBase(JsonObject root) {
		JsonElement element = root.get("celerantStyleBase");
		if (element == null || !element.isJsonObject()) {
			return;
		}
		JsonObject base = element.getAsJsonObject();
		restoreKey(root, base, "lightDirectionMultiplier");
		JsonElement materials = root.get("materials");
		JsonElement baseMaterials = base.get("materials");
		if (materials != null && materials.isJsonArray()
			&& baseMaterials != null && baseMaterials.isJsonArray()) {
			JsonArray array = materials.getAsJsonArray();
			JsonArray recorded = baseMaterials.getAsJsonArray();
			for (int index = 0; index < array.size() && index < recorded.size(); index++) {
				if (!array.get(index).isJsonObject() || !recorded.get(index).isJsonObject()) {
					continue;
				}
				JsonObject material = array.get(index).getAsJsonObject();
				JsonObject baseMaterial = recorded.get(index).getAsJsonObject();
				for (String key : MATERIAL_KEYS) {
				restoreKey(material, baseMaterial, key);
				}
			}
		}
	}

	private static void copyKey(JsonObject source, JsonObject target, String key) {
		if (source.has(key)) {
			target.add(key, source.get(key).deepCopy());
		}
	}

	private static void restoreKey(JsonObject target, JsonObject base, String key) {
		if (base.has(key)) {
			target.add(key, base.get(key).deepCopy());
		} else {
			target.remove(key);
		}
	}

	private static void applyRoot(JsonObject root, ToonStyle style) {
		switch (style) {
			case ZENLESS_ZONE_ZERO -> root.add("lightDirectionMultiplier", numberArray(1.0, 0.70, 1.0));
			case ENDFIELD -> root.add("lightDirectionMultiplier", numberArray(1.0, 0.90, 1.0));
			default -> {
			}
		}
	}

	private static void applyMaterial(JsonObject material, ToonStyle style) {
		boolean face = bool(material, "face");
		boolean metal = bool(material, "metallic");
		boolean hair = isHair(material);

		switch (style) {
			case ZENLESS_ZONE_ZERO -> {
				// ZZZ is the punchier hybrid: tighter terminator bands pushed toward
				// the lit side, strong matcap gloss on metal/leather, clear rim.
				setNumber(material, "shadowOffset", number(material, "shadowOffset", 0.0) + 0.05);
				setNumber(material, "shadowSmoothness", number(material, "shadowSmoothness", 0.30) * 0.72);
				setNumber(material, "rimOffset", number(material, "rimOffset", 4.0));
				setNumber(material, "rimThreshold", number(material, "rimThreshold", 0.15));
				setNumber(material, "rimIntensity", number(material, "rimIntensity", 0.45) * 1.25 + 0.05);
				setNumber(material, "rimPower", number(material, "rimPower", 5.0) * 0.80);
				setNumber(material, "outlineWidth", number(material, "outlineWidth", 0.90) * 1.08);
				if (face) {
					setNumber(material, "blushIntensity", number(material, "blushIntensity", 0.45) * 0.65);
					setNumber(material, "faceShadowStrength", number(material, "faceShadowStrength", 1.0));
				}
				if (hair) {
					setNumber(material, "rimIntensity", number(material, "rimIntensity", 0.60) * 1.20);
					setNumber(material, "nonMetalSpecular", number(material, "nonMetalSpecular", 0.80) * 1.25);
				}
				if (metal || hasNumber(material, "metalSpecular")) {
					setNumber(material, "metalSpecular", number(material, "metalSpecular", 0.90) * 1.30);
				}
				scaleNumber(material, "specularShininess", 1.20);
			}
			case ENDFIELD -> {
				// Endfield is the softer PBR-leaning hybrid: wide terminator bands,
				// thin outlines, strong bounded rim, subdued face shadow.
				setNumber(material, "shadowOffset", number(material, "shadowOffset", 0.0));
				setNumber(material, "shadowSmoothness", number(material, "shadowSmoothness", 0.30) * 1.45 + 0.06);
				setNumber(material, "rimOffset", number(material, "rimOffset", 4.0));
				setNumber(material, "rimThreshold", number(material, "rimThreshold", 0.15) * 0.85);
				setNumber(material, "rimIntensity", number(material, "rimIntensity", 0.45) * 1.35 + 0.10);
				setNumber(material, "rimPower", number(material, "rimPower", 5.0) * 0.70);
				setNumber(material, "outlineWidth", number(material, "outlineWidth", 0.90) * 0.70);
				if (face) {
					setNumber(material, "blushIntensity", number(material, "blushIntensity", 0.45) * 0.60);
					setNumber(material, "faceShadowStrength", number(material, "faceShadowStrength", 1.0) * 0.58);
					if (!hasNumber(material, "faceShadowOffset")) {
						material.addProperty("faceShadowOffset", -0.18);
					}
				}
				if (hair) {
					setNumber(material, "rimIntensity", number(material, "rimIntensity", 0.60) * 1.15);
				}
				scaleNumber(material, "nonMetalSpecular", 0.80);
				if (metal || hasNumber(material, "metalSpecular")) {
					scaleNumber(material, "metalSpecular", 0.85);
				}
			}
			default -> {
			}
		}
	}

	private static boolean isHair(JsonObject material) {
		// MCglTF v2 uses per-material ramps; generated hair profiles are explicit in
		// the source model, but unknown material metadata must not be guessed. Hair
		// tuning is intentionally conservative and only applies when the profile says so.
		JsonElement ramp = material.get("rampTexture");
		return ramp != null && ramp.isJsonPrimitive()
			&& ramp.getAsString().toLowerCase(Locale.ROOT).contains("ramp-hair");
	}

	private static JsonArray numberArray(double... values) {
		JsonArray array = new JsonArray();
		for (double value : values) {
			array.add(value);
		}
		return array;
	}

	private static void scaleNumber(JsonObject object, String key, double multiplier) {
		if (hasNumber(object, key)) {
			setNumber(object, key, object.get(key).getAsDouble() * multiplier);
		}
	}

	private static void setNumber(JsonObject object, String key, double value) {
		if (Double.isFinite(value)) {
			object.addProperty(key, clamp(value));
		}
	}

	private static double number(JsonObject object, String key, double fallback) {
		return hasNumber(object, key) ? object.get(key).getAsDouble() : fallback;
	}

	private static boolean hasNumber(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber();
	}

	private static boolean bool(JsonObject object, String key) {
		JsonElement value = object.get(key);
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
			&& value.getAsBoolean();
	}

	private static double clamp(double value) {
		// Keep generated profiles in conservative ranges accepted by MCglTF.
		if (!Double.isFinite(value)) {
			return 0.0;
		}
		return Math.max(0.0, Math.min(16.0, value));
	}

}
