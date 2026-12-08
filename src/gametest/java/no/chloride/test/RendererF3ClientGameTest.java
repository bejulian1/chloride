package no.chloride.test;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import no.chloride.ChlorideMod;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.MixinGate;
import no.chloride.ui.F3Renderer;

/**
 * The renderer on the F3 screen, and the terrain sharpness check from the 2026-12-07 playtest (screenshot 3: nearby
 * blocks looked like a bilinear blur with Lightshade on).
 * <ul>
 *   <li>pure logic: the renderer line for every state (multidraw, vanilla draw, shaders, modules off, safe mode);</li>
 *   <li>registration: both Chloride entries are in Minecraft's debug entry list (so F3 + F6 lists them), the renderer line
 *       joins the default and the performance profile, the details entry starts off;</li>
 *   <li>live: with F3 open the right column carries {@code Chloride <version> (...)} a few lines under vanilla's
 *       {@code Terrain Rendering} line and the left column does not; switched on, the details entry adds Chloride's
 *       counters;</li>
 *   <li>sharpness: with Julian's settings (Texture Filtering RGSS, Mipmap Levels 4, anisotropy bit 1, Chloride Mipmap Type
 *       nearest) a block face 1.5 blocks from the eye is drawn texel-sharp: inside the face nearly every pixel equals its
 *       right neighbour, as with nearest sampling. The same measure on a blurred copy of the picture drops far below the
 *       limit, so it does tell sharp from blurred. Run in safe mode too ({@code tools/kjor.sh safe}): vanilla's path is
 *       just as sharp.</li>
 * </ul>
 */
public class RendererF3ClientGameTest implements FabricClientGameTest {
	/** At least this share of horizontally neighbouring pixels inside the block face are identical (nearest sampling). */
	static final double SHARP_LIMIT = 0.80;
	/** A blurred copy must fall below this, or the measure cannot tell the two apart. */
	static final double BLURRED_LIMIT = 0.50;

	private static int checks;

	private static void log(String m, Object... a) {
		ChlorideConfig.LOG.info("[Chloride F3 test] " + m, a);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
		checks++;
		log("ok: {}", what);
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		context.waitTicks(5);
		boolean safe = MixinGate.safeModeAtStart();
		ChlorideConfig.MipmapType mipmapTypeBefore = ChlorideConfig.get().quality.mipmapType;
		log("safe mode at start: {}", safe);
		try {
			pureLogic();
			context.runOnClient(RendererF3ClientGameTest::registration);
			try (TestSingleplayerContext world = context.worldBuilder().create()) {
				TestServerContext server = world.getServer();
				scene(context, world, server);
				f3(context, safe);
				sharpness(context, safe);
			}
		} finally {
			ChlorideConfig.get().quality.mipmapType = mipmapTypeBefore;
			context.runOnClient(mc -> {
				mc.debugEntries.setOverlayVisible(false);
				mc.debugEntries.loadProfile(DebugScreenProfile.DEFAULT);
				mc.debugEntries.save();
				if (mc.gui.hud.isHidden()) {
					mc.gui.hud.toggle();
				}
			});
			context.restoreDefaultGameOptions();
		}
		log("{} checks passed", checks);
	}

	// ------------------------------------------------------------------ pure logic

	private static void pureLogic() {
		check(F3Renderer.headline("0.1.0+26.3", false, "block28", true, false, 7, 7).equals("Chloride 0.1.0+26.3 (block28, multidraw)"),
				"renderer line: Chloride draws");
		check(F3Renderer.headline("0.1.0+26.3", false, "block28", false, false, 7, 7).equals("Chloride 0.1.0+26.3 (block28, vanilla draw)"),
				"renderer line: vanilla prepared the frame");
		check(F3Renderer.headline("0.1.0+26.3", false, "block28", true, true, 7, 7).equals("Chloride 0.1.0+26.3 (block28, multidraw, shaders)"),
				"renderer line: a shader loader replaces the terrain programs");
		check(F3Renderer.headline("0.1.0+26.3", false, "block28", true, false, 6, 7).equals("Chloride 0.1.0+26.3 (block28, multidraw, 6/7 modules)"),
				"renderer line: a module switched off");
		check(F3Renderer.headline("0.1.0+26.3", true, "block28", true, true, 7, 7).equals("Chloride 0.1.0+26.3 (safe mode, vanilla renderer)"),
				"renderer line: safe mode wins over everything");
		check(ChlorideMod.fullVersion().equals("0.1.0+26.3"), "full version is 0.1.0+26.3 (got " + ChlorideMod.fullVersion() + ")");
		check(F3Renderer.ID.toString().equals("chloride:renderer_chloride") && F3Renderer.DETAILS_ID.toString().equals("chloride:renderer_chloride_details"),
				"entry ids");
		// vanilla deals groups out by entry path: memory, position | renderer_chloride, system → Chloride opens the right column
		check("position".compareTo(F3Renderer.ID.getPath()) < 0 && F3Renderer.ID.getPath().compareTo("system_specs") < 0,
				"the renderer entry sorts between vanilla's position and system entries");
	}

	private static void registration(Minecraft mc) {
		check(DebugScreenEntries.getEntry(F3Renderer.ID) != null, "the renderer entry is in Minecraft's debug entry list");
		check(DebugScreenEntries.getEntry(F3Renderer.DETAILS_ID) != null, "the details entry is in Minecraft's debug entry list");
		check(DebugScreenEntries.allEntries().containsKey(F3Renderer.ID), "F3 + F6 lists the renderer entry");
		mc.debugEntries.loadProfile(DebugScreenProfile.PERFORMANCE);
		check(mc.debugEntries.getStatus(F3Renderer.ID) == DebugScreenEntryStatus.IN_OVERLAY, "performance profile: renderer line shown with F3");
		mc.debugEntries.loadProfile(DebugScreenProfile.DEFAULT);
		check(mc.debugEntries.getStatus(F3Renderer.ID) == DebugScreenEntryStatus.IN_OVERLAY, "default profile: renderer line shown with F3");
		check(mc.debugEntries.getStatus(F3Renderer.DETAILS_ID) == DebugScreenEntryStatus.NEVER, "default profile: details entry off");
		check(mc.debugEntries.isUsingProfile(DebugScreenProfile.DEFAULT), "adding the line keeps the profile a built-in one");
		check(!mc.debugEntries.isCurrentlyEnabled(F3Renderer.ID), "not shown while F3 is closed");
	}

	// ------------------------------------------------------------------ scene

	/** A diamond ore block (lots of distinct texels) floating in open air 1.5 blocks in front of the eye. */
	private static void scene(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) {
		world.getConnection().waitForChunksRender();
		server.runCommand("gamemode creative @a");
		server.runCommand("time set 6000");
		server.runCommand("weather clear");
		server.runCommand("fill -6 99 -8 6 99 4 minecraft:stone");
		server.runCommand("fill -6 100 -8 6 108 4 minecraft:air");
		server.runCommand("setblock 0 101 -2 minecraft:diamond_ore");
		server.runCommand("item replace entity @a weapon.mainhand with minecraft:air");
		server.runCommand("kill @e[type=!player]");
		context.runOnClient(mc -> mc.options.cloudStatus().set(CloudStatus.OFF));
		server.runCommand("tp @a 0.5 100 0.5 180 0");
		context.waitTicks(5);
		world.getConnection().waitForChunksRender();
		context.waitTicks(10);
	}

	// ------------------------------------------------------------------ F3

	private static void f3(ClientGameTestContext context, boolean safe) {
		context.runOnClient(mc -> {
			if (mc.gui.hud.isHidden()) {
				mc.gui.hud.toggle();
			}
			mc.debugEntries.setOverlayVisible(true);
		});
		context.waitTicks(5);
		List<String> right = context.computeOnClient(mc -> F3Renderer.lastColumn(false));
		List<String> left = context.computeOnClient(mc -> F3Renderer.lastColumn(true));
		log("F3 right column: {}", right);
		String prefix = "Chloride " + ChlorideMod.fullVersion() + " (";
		int mine = indexOf(right, prefix);
		int terrain = indexOf(right, "Terrain Rendering: ");
		check(mine >= 0, "the right F3 column shows the renderer line (" + right + ")");
		check(indexOf(left, prefix) < 0, "the left F3 column does not");
		check(terrain >= 0 && terrain < mine && mine - terrain <= 4, "Chloride's line sits under vanilla's Terrain Rendering line (" + terrain + " → " + mine + ")");
		String line = right.get(mine);
		String expected = context.computeOnClient(mc -> F3Renderer.headline());
		check(line.equals(expected), "the line is the live headline: " + line);
		if (safe) {
			check(line.equals(prefix + "safe mode, vanilla renderer)"), "safe mode: the line says so");
		} else {
			check(line.startsWith(prefix + "block28, multidraw"), "Chloride draws the terrain with multi-draw: " + line);
			check(context.computeOnClient(mc -> Chloride.terrain().drawing()), "the draw plan drew the last frame");
		}
		context.takeScreenshot(TestScreenshotOptions.of(safe ? "chloride_f3_safe" : "chloride_f3"));

		context.runOnClient(mc -> mc.debugEntries.setStatus(F3Renderer.DETAILS_ID, DebugScreenEntryStatus.IN_OVERLAY));
		context.waitTicks(5);
		List<String> both = new ArrayList<>(context.computeOnClient(mc -> F3Renderer.lastColumn(true)));
		both.addAll(context.computeOnClient(mc -> F3Renderer.lastColumn(false)));
		List<String> expectedDetails = context.computeOnClient(mc -> {
			List<String> l = new ArrayList<>();
			Chloride.stats().appendDebug(l);
			return l;
		});
		log("F3 details: {}", expectedDetails);
		if (safe) {
			check(indexOf(both, "Chloride plan:") < 0, "safe mode: no draw plan counters");
		} else {
			check(indexOf(both, "Chloride plan:") >= 0, "the details entry adds the draw plan counters");
		}
		context.runOnClient(mc -> {
			mc.debugEntries.loadProfile(DebugScreenProfile.DEFAULT);
			mc.debugEntries.setOverlayVisible(false);
		});
		context.waitTicks(2);
	}

	private static int indexOf(List<String> lines, String prefix) {
		for (int i = 0; i < lines.size(); i++) {
			if (lines.get(i).startsWith(prefix)) {
				return i;
			}
		}
		return -1;
	}

	// ------------------------------------------------------------------ sharpness

	private static void sharpness(ClientGameTestContext context, boolean safe) {
		ChlorideConfig.get().quality.mipmapType = ChlorideConfig.MipmapType.NEAREST;
		java.util.concurrent.CompletableFuture<?> reload = context.computeOnClient(mc -> {
			mc.options.textureFiltering().set(TextureFilteringMethod.RGSS);
			mc.options.maxAnisotropyBit().set(1);
			boolean levels = mc.options.mipmapLevels().get() != 4;
			mc.options.mipmapLevels().set(4);
			if (!mc.gui.hud.isHidden()) {
				mc.gui.hud.toggle();
			}
			if (!levels) {
				return null;
			}
			mc.updateMaxMipLevel(4);
			return mc.reloadResourcePacks();
		});
		if (reload != null) {
			context.waitFor(mc -> reload.isDone(), 2400);
		}
		context.waitTicks(10);
		String settings = context.computeOnClient(mc -> mc.options.textureFiltering().get() + ", mipmaps " + mc.options.mipmapLevels().get()
				+ ", anisotropy bit " + mc.options.maxAnisotropyBit().get() + ", " + com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().backendName()
				+ " on " + com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().name());
		log("sharpness settings: {} (texture reload: {})", settings, reload != null);

		Path file = context.takeScreenshot(TestScreenshotOptions.of(safe ? "chloride_sharp_rgss_safe" : "chloride_sharp_rgss"));
		int w;
		int h;
		int[] px;
		try (InputStream in = Files.newInputStream(file); NativeImage image = NativeImage.read(in)) {
			w = image.getWidth();
			h = image.getHeight();
			px = image.getPixelsABGR();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		// the face covers the middle of the screen: ±0.5 blocks across and −0.62 … +0.38 up at 1.5 blocks
		int x0 = w * 2 / 5, x1 = w * 3 / 5, y0 = h * 2 / 5, y1 = h * 3 / 5;
		double sharp = equalNeighbours(px, w, x0, x1, y0, y1);
		int colours = distinctColours(px, w, x0, x1, y0, y1);
		int[] blurred = boxBlurRows(px, w, h, Math.max(4, (y1 - y0) / 8));
		double blur = equalNeighbours(blurred, w, x0, x1, y0, y1);
		log(String.format(Locale.ROOT, "sharpness %dx%d region [%d..%d)x[%d..%d): %.3f identical neighbours, %d colours; blurred copy %.3f (%s)",
				w, h, x0, x1, y0, y1, sharp, colours, blur, file.getFileName()));
		check(colours >= 8, "the block face fills the measured region (" + colours + " colours)");
		check(blur < BLURRED_LIMIT, String.format(Locale.ROOT, "the measure sees a blurred copy as blurred (%.3f < %.2f)", blur, BLURRED_LIMIT));
		check(sharp >= SHARP_LIMIT, String.format(Locale.ROOT, "%s: the nearby block face is texel-sharp (%.3f ≥ %.2f identical neighbours)",
				settings, sharp, SHARP_LIMIT));
		context.runOnClient(mc -> {
			if (mc.gui.hud.isHidden()) {
				mc.gui.hud.toggle();
			}
		});
	}

	/** Share of horizontally neighbouring pixel pairs with exactly the same colour. */
	static double equalNeighbours(int[] px, int w, int x0, int x1, int y0, int y1) {
		long same = 0;
		long all = 0;
		for (int y = y0; y < y1; y++) {
			for (int x = x0; x + 1 < x1; x++) {
				same += (px[y * w + x] & 0xFFFFFF) == (px[y * w + x + 1] & 0xFFFFFF) ? 1 : 0;
				all++;
			}
		}
		return all == 0 ? 0 : (double) same / all;
	}

	static int distinctColours(int[] px, int w, int x0, int x1, int y0, int y1) {
		java.util.Set<Integer> seen = new java.util.HashSet<>();
		for (int y = y0; y < y1; y++) {
			for (int x = x0; x < x1; x++) {
				seen.add(px[y * w + x] & 0xFFFFFF);
			}
		}
		return seen.size();
	}

	/** A horizontal moving average over {@code radius} pixels each side: what a bilinear magnification does to texel edges. */
	static int[] boxBlurRows(int[] px, int w, int h, int radius) {
		int[] out = new int[px.length];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int r = 0;
				int g = 0;
				int b = 0;
				int n = 0;
				for (int k = Math.max(0, x - radius); k <= Math.min(w - 1, x + radius); k++) {
					int c = px[y * w + k];
					r += c & 0xFF;
					g += (c >> 8) & 0xFF;
					b += (c >> 16) & 0xFF;
					n++;
				}
				out[y * w + x] = 0xFF000000 | (b / n) << 16 | (g / n) << 8 | r / n;
			}
		}
		return out;
	}
}
