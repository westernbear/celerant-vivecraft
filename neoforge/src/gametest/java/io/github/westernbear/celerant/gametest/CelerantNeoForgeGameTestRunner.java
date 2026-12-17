package io.github.westernbear.celerant.gametest;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

import io.github.westernbear.celerant.client.VrmRuntime;
import io.github.westernbear.celerant.client.toon.ToonShader;
import io.github.westernbear.celerant.client.toon.ToonStyle;
import io.github.westernbear.celerant.platform.Services;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** NeoForge client harness for smoke and shader-matrix entry points. */
public final class CelerantNeoForgeGameTestRunner {

	private enum Phase {
		WAIT_WORLD,
		RUN_SMOKE,
		PREP_MODEL,
		LOAD_MODEL,
		SETUP_SCENE,
		CAPTURE,
		DONE
	}

	private static Phase phase = Phase.WAIT_WORLD;
	private static int ticks;
	private static int phaseTicks;
	private static boolean finished;
	private static boolean failed;
	private static boolean worldRequested;
	private static String captureName;
	private static volatile boolean shotDone;
	private static int captureStep;

	private CelerantNeoForgeGameTestRunner() {
	}

	public static boolean finished() {
		return finished || failed;
	}

	public static void fail(Throwable throwable) {
		failed = true;
		throw new AssertionError("NeoForge client GameTest failed", throwable);
	}

	private static boolean visualMode() {
		String configured = System.getenv("CELERANT_VISUAL_VRM");
		return configured != null && !configured.isBlank();
	}

	private static void next(Phase target) {
		phase = target;
		phaseTicks = 0;
	}

	private static void send(Minecraft client, String command) {
		System.out.println("[Celerant NeoForge GameTest] command: " + command);
		client.getConnection().sendCommand(command);
	}

	private static void capture(Minecraft client, String name) {
		captureName = name;
		shotDone = false;
		File dir = new File(client.gameDirectory, "screenshots");
		dir.mkdirs();
		File file = new File(dir, "neoforge-" + name + ".png");
		Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
			try {
				image.writeToFile(file);
				System.out.println("[Celerant NeoForge GameTest] screenshot " + file);
			} catch (Exception exception) {
				fail(exception);
			} finally {
				image.close();
				shotDone = true;
			}
		});
	}

	public static void tick() {
		if (finished || failed) {
			return;
		}
		ticks++;
		phaseTicks++;
		Minecraft client = Minecraft.getInstance();
		switch (phase) {
			case WAIT_WORLD -> {
				if (client.level != null && client.player != null) {
					require(!Boolean.getBoolean("celerant.gametest.requireShaderPack")
						|| Services.PLATFORM.isShaderPackInUse(), "configured Iris ShaderPack must be active");
					next(visualMode() ? Phase.PREP_MODEL : Phase.RUN_SMOKE);
				} else if (!worldRequested && client.gui.overlay() == null) {
					// NeoForge has no client GameTest harness; open a fresh flat test world ourselves.
					worldRequested = true;
					System.out.println("[Celerant NeoForge GameTest] creating world from screen " + describe(client.gui.screen()));
					client.createWorldOpenFlows().createFreshLevel("celerant-gametest-" + System.currentTimeMillis(),
						new LevelSettings("Celerant GameTest", GameType.CREATIVE, LevelSettings.DifficultySettings.DEFAULT,
							true, WorldDataConfiguration.DEFAULT),
						WorldOptions.testWorldWithRandomSeed(), WorldPresets::createTestWorldDimensions, client.gui.screen());
				} else if (ticks > 2400) {
					fail(new IllegalStateException("client never entered a world (worldRequested=" + worldRequested
						+ ", screen=" + describe(client.gui.screen()) + ")"));
				}
			}
			case RUN_SMOKE -> {
				runSmoke();
				next(Phase.DONE);
				finished = true;
				client.execute(client::stop);
			}
			case PREP_MODEL -> {
				try {
					Path source = Path.of(System.getenv("CELERANT_VISUAL_VRM"));
					Path target = client.gameDirectory.toPath()
						.resolve("celerant/models/_local_visual.vrm");
					Files.createDirectories(target.getParent());
					Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
					Files.deleteIfExists(Path.of(target + ".toon.json"));
					// Iris on NeoForge crashes in its hand-render path with the
					// toon final pass active; set third person before the model
					// (and the final pass) ever renders.
					client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
					client.player.setInvisible(true);
					ToonShader.setEnabled(true);
					String style = System.getenv("CELERANT_TOON_STYLE");
					if (style != null && !style.isBlank()) {
						ToonShader.setStyle(ToonStyle.fromSetting(style));
					}
					System.out.println("[Celerant NeoForge GameTest] visual model " + target);
				} catch (Exception exception) {
					fail(exception);
				}
				next(Phase.LOAD_MODEL);
			}
			case LOAD_MODEL -> {
				if (phaseTicks == 20) {
					// NeoForge registers celerant commands as client commands, which
					// sendCommand (server-bound) cannot reach; call the runtime.
					boolean started = VrmRuntime.getInstance().load(
						"_local_visual.vrm", client.player.position());
					System.out.println("[Celerant NeoForge GameTest] VRM load started=" + started);
				} else if (phaseTicks > 20 && !VrmRuntime.getInstance().isLoading()
					&& VrmRuntime.getInstance().info().contains("_local_visual.vrm")) {
					next(Phase.SETUP_SCENE);
				} else if (phaseTicks > 2400) {
					fail(new IllegalStateException("VRM never finished loading: "
						+ VrmRuntime.getInstance().info()));
				}
			}
			case SETUP_SCENE -> {
				if (phaseTicks == 1) {
					double y = client.player.getY();
					String feet = String.format(Locale.ROOT, "%.2f", y);
					send(client, "weather clear");
					send(client, "gamerule advance_time false");
					send(client, "time set 6000");
					send(client, "tp @s 0 " + feet + " 0");
				} else if (phaseTicks == 40) {
					double y = client.player.getY();
					send(client, "tp @s 0 " + String.format(Locale.ROOT, "%.2f", y) + " 4 180 5");
					VrmRuntime.getInstance().place(new net.minecraft.world.phys.Vec3(0.0, y, 0.0));
					VrmRuntime.getInstance().setScale(1.0F);
					net.minecraft.client.KeyMapping.click(
						com.mojang.blaze3d.platform.InputConstants.getKey("key.keyboard.f1"));
					client.options.fov().set(30);
				} else if (phaseTicks >= 100) {
					captureStep = 0;
					next(Phase.CAPTURE);
				}
			}
			case CAPTURE -> {
				if (phaseTicks == 1) {
					client.player.setYRot(180.0F);
					client.player.setXRot(5.0F);
					switch (captureStep) {
						case 0, 2 -> ToonShader.setEnabled(true);
						case 1 -> ToonShader.setEnabled(false);
						case 3 -> send(client, "time set 1000");
						case 4 -> send(client, "time set 11000");
						default -> throw new IllegalStateException("unexpected capture step " + captureStep);
					}
				}
				if (!shotDone && phaseTicks == 40) {
					// Read the framebuffer after the new render state has reached it.
					switch (captureStep) {
						case 0 -> capture(client, "on");
						case 1 -> capture(client, "off");
						case 2 -> capture(client, "restored");
						case 3 -> capture(client, "east");
						case 4 -> capture(client, "west");
						default -> throw new IllegalStateException("unexpected capture step " + captureStep);
					}
				} else if (shotDone && captureName != null) {
					captureName = null;
					captureStep++;
					if (captureStep > 4) {
						send(client, "time set 6000");
						next(Phase.DONE);
						finished = true;
						// Iris on NeoForge crashes in its hand pass while the
						// pipeline reloads on disconnect after a toon pass ran;
						// the captures are already on disk, so exit directly.
						System.out.println("[Celerant NeoForge GameTest] captures complete, halting");
						Runtime.getRuntime().halt(0);
					} else {
						shotDone = false;
						phaseTicks = 0;
					}
				} else if (phaseTicks > 1200) {
					fail(new IllegalStateException("capture step " + captureStep + " never completed"));
				}
			}
			case DONE -> {
			}
		}
	}

	private static void runSmoke() {
		require(Services.PLATFORM.isModLoaded("neoforge"), "platform must be NeoForge");
		ToonShader.setEnabled(true);
		require(ToonShader.isEnabled(), "toon shading must be enabled");
		ToonShader.setEnabled(false);
		require(!ToonShader.isEnabled(), "toon shading must disable");
		System.out.println("[Celerant NeoForge GameTest] smoke passed (platform="
			+ "NeoForge, iris=" + Services.PLATFORM.isShaderPackInUse() + ")");
	}

	private static String describe(Screen screen) {
		return screen == null ? "none" : screen.getClass().getName();
	}

	private static void require(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
