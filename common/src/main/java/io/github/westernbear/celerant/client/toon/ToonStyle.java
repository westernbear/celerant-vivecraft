package io.github.westernbear.celerant.client.toon;

import java.util.Locale;

/**
 * Optional finishing styles applied to a newly derived ToonShader profile.
 *
 * <p>The Genshin-compatible shader and generated material data remain the baseline;
 * these styles only tune existing shader parameters and never rewrite textures,
 * material identity, ShaderPack data, or unknown profile fields.</p>
 */
public enum ToonStyle {
	/** Keep the original UnityGenshinToonShader-compatible profile unchanged. */
	GENSHIN("genshin"),
	/** Slightly tighter readable bands, stronger hair/metal response, clearer rim. */
	ZENLESS_ZONE_ZERO("zenless-zone-zero"),
	/** Softer toon bands, preserved albedo, subtle matcap, stronger bounded rim. */
	ENDFIELD("endfield");

	private final String id;

	ToonStyle(String id) {
		this.id = id;
	}

	public String id() {
		return id;
	}

	public static ToonStyle fromSetting(String value) {
		if (value == null || value.isBlank()) {
			return GENSHIN;
		}
		String normalized = value.trim().toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
		return switch (normalized) {
			case "zenless-zone-zero", "zzz", "zenless" -> ZENLESS_ZONE_ZERO;
			case "endfield", "arknights-endfield", "엔드필드" -> ENDFIELD;
			default -> GENSHIN;
		};
	}
}
