package io.github.westernbear.celerant.client.toon;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ToonShader {
	private static final System.Logger LOGGER = System.getLogger(ToonShader.class.getName());
	private static final AtomicBoolean WARNED = new AtomicBoolean();

	private static volatile boolean enabled = true;
	private static volatile ToonStyle style = ToonStyle.GENSHIN;
	private static volatile boolean immediateResolved;
	private static volatile Field bypassField;
	private static volatile Field renderingLevelField;

	private ToonShader() {
	}

	public static boolean isEnabled() {
		// Runtime test switch: the gametest toggles this property between captures.
		return enabled && !Boolean.getBoolean("celerant.testing.disableToonShader");
	}

	public static void setEnabled(boolean enabled) {
		ToonShader.enabled = enabled;
	}

	public static ToonStyle getStyle() {
		return style;
	}

	public static void setStyle(ToonStyle style) {
		ToonShader.style = style == null ? ToonStyle.GENSHIN : style;
	}

	public static void renderFinalPass() {
		if (!isEnabled()) {
			return;
		}
		boolean bypass = immediateBoolean("bypass", false);
		boolean renderingLevel = immediateBoolean("isRenderingLevel", false);
		try {
			setImmediateBoolean("bypass", true);
			setImmediateBoolean("isRenderingLevel", false);
			com.modularmods.mcgltf.ToonShader.renderFrame();
		} catch (RuntimeException | LinkageError exception) {
			if (WARNED.compareAndSet(false, true)) {
				LOGGER.log(System.Logger.Level.ERROR, "ToonShader final pass failed; the ShaderPack output is unchanged",
					exception);
			}
		} finally {
			setImmediateBoolean("isRenderingLevel", renderingLevel);
			setImmediateBoolean("bypass", bypass);
		}
	}

	private static Field immediateField(String name) {
		ensureImmediateFields();
		return "bypass".equals(name) ? bypassField : renderingLevelField;
	}

	private static boolean immediateBoolean(String field, boolean fallback) {
		Field resolved = immediateField(field);
		if (resolved == null) {
			return fallback;
		}
		try {
			return resolved.getBoolean(null);
		} catch (ReflectiveOperationException exception) {
			return fallback;
		}
	}

	private static void setImmediateBoolean(String field, boolean value) {
		Field resolved = immediateField(field);
		if (resolved == null) {
			// Iris not present — MCglTF ToonShader still runs without ImmediateState tweaks.
			return;
		}
		try {
			resolved.setBoolean(null, value);
		} catch (ReflectiveOperationException exception) {
		}
	}

	private static void ensureImmediateFields() {
		if (immediateResolved) {
			return;
		}
		synchronized (ToonShader.class) {
			if (immediateResolved) {
				return;
			}
			try {
				Class<?> state = Class.forName("net.irisshaders.iris.vertices.ImmediateState");
				bypassField = state.getField("bypass");
				renderingLevelField = state.getField("isRenderingLevel");
			} catch (ReflectiveOperationException | LinkageError exception) {
				bypassField = null;
				renderingLevelField = null;
			}
			immediateResolved = true;
		}
	}
}
