package no.chloride.test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.locale.Language;
import no.chloride.config.ChlorideConfig;
import no.chloride.ui.AnimationSettingsScreen;
import no.chloride.ui.ChlorideLayout;
import no.chloride.ui.ChlorideOptionsScreen;
import no.chloride.ui.ChlorideVideoSettingsScreen;
import no.chloride.ui.DetailSettingsScreen;
import no.chloride.ui.OtherSettingsScreen;
import no.chloride.ui.PerformanceSettingsScreen;
import no.chloride.ui.QualitySettingsScreen;
import no.chloride.ui.Shaders;
import no.chloride.ui.UiRebuilds;

/**
 * Module {@code ui} (docs/03 kap. 12): Options → Video Settings opens Chloride's screen; the main screen, the five
 * sub-screens and the Shaders info screen are opened in en_us and no_no at 1280×720 GUI 2 and 1024×768 GUI 3, every
 * button is checked for overlap, screen bounds, labels and tooltips, and a screenshot of each lands in
 * {@code <java.io.tmpdir>/chloride-ui-shots/}. Then the behaviour: Better Grass cycles Off → Fast → Fancy → Off by real mouse clicks
 * and {@code chloride.json} follows after Done, Esc goes back, Shaders... without a loader shows the info screen, All
 * ON/OFF, very small windows fall back to the list, and in a world every rebuild asked for while the screens are open is
 * collected into exactly one.
 */
public final class UiClientGameTest implements FabricClientGameTest {
	private static final Path SHOTS = Path.of(System.getProperty("java.io.tmpdir"), "chloride-ui-shots");
	private static int checks;
	private static int shots;

	private record Size(int width, int height, int scale) {
		String tag() {
			return width + "x" + height + "_gui" + scale;
		}
	}

	private record Page(String name, Function<Screen, Screen> make, int rows) {
	}

	private static final List<Size> SIZES = List.of(new Size(1280, 720, 2), new Size(1024, 768, 3));
	private static final List<Page> PAGES = List.of(
			new Page("main", ChlorideVideoSettingsScreen::new, 9),
			new Page("quality", QualitySettingsScreen::new, 6),
			new Page("details", DetailSettingsScreen::new, 9),
			new Page("performance", PerformanceSettingsScreen::new, 6),
			new Page("animations", AnimationSettingsScreen::new, 6),
			new Page("other", OtherSettingsScreen::new, 6));

	private static void log(String m, Object... a) {
		ChlorideConfig.LOG.info("[Chloride ui test] " + m, a);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
		checks++;
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		boolean safe = ChlorideConfig.safeModeActive();
		String mode = safe ? "_safe" : "";
		checks = 0;
		shots = 0;
		try {
			Files.createDirectories(SHOTS);
		} catch (IOException e) {
			throw new AssertionError("cannot create " + SHOTS, e);
		}
		String oldLang = context.computeOnClient(mc -> mc.options.languageCode);
		int oldW = context.computeOnClient(mc -> mc.getWindow().getWidth());
		int oldH = context.computeOnClient(mc -> mc.getWindow().getHeight());
		int oldScale = context.computeOnClient(mc -> mc.options.guiScale().get());
		ChlorideConfig.Mode oldGrass = ChlorideConfig.get().quality.betterGrass;
		boolean[] oldAnims = animations();
		try {
			replacement(context);
			for (String lang : List.of("en_us", "no_no")) {
				setLanguage(context, lang);
				for (Size s : SIZES) {
					resize(context, s);
					for (Page p : PAGES) {
						ChlorideOptionsScreen screen = open(context, p);
						checkLayout(context, screen, p, s);
						shot(context, lang + "_" + s.tag() + "_" + p.name() + mode);
					}
					context.setScreen(() -> new Shaders.InfoScreen(new ChlorideVideoSettingsScreen(new TitleScreen())));
					context.waitTicks(2);
					shot(context, lang + "_" + s.tag() + "_shaders_info" + mode);
				}
			}
			setLanguage(context, "en_us");
			resize(context, SIZES.getFirst());
			behaviour(context);
			listFallback(context, mode);
			inWorld(context, mode);
		} finally {
			context.runOnClient(mc -> {
				ChlorideConfig.get().quality.betterGrass = oldGrass;
				setAnimations(oldAnims);
				ChlorideConfig.save();
			});
			setLanguage(context, oldLang);
			context.getInput().resizeWindow(oldW, oldH);
			context.runOnClient(mc -> mc.options.guiScale().set(oldScale));
			context.setScreen(TitleScreen::new);
			context.waitTicks(2);
		}
		log("{} checks passed, {} screenshots in {}", checks, shots, SHOTS);
	}

	// ------------------------------------------------------------------ opening

	/** Options → Video Settings... goes through the mixin and lands on Chloride's screen with Options as parent. */
	private static void replacement(ClientGameTestContext context) {
		context.setScreen(() -> new OptionsScreen(new TitleScreen(), Minecraft.getInstance().options));
		context.waitTicks(2);
		context.clickScreenButton("options.video");
		context.waitForScreen(ChlorideVideoSettingsScreen.class);
		boolean parentIsOptions = context.computeOnClient(mc -> mc.gui.screen() instanceof ChlorideVideoSettingsScreen
				&& ((ChlorideOptionsScreen) mc.gui.screen()).geometry() != null);
		check(parentIsOptions, "Options → Video Settings... opens ChlorideVideoSettingsScreen");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitForScreen(OptionsScreen.class);
		check(true, "Esc on the Chloride screen goes back to Options");
		// the switch: off → vanilla's own screen
		context.runOnClient(mc -> ChlorideConfig.get().ui.replaceVanillaScreen = false);
		context.clickScreenButton("options.video");
		context.waitForScreen(VideoSettingsScreen.class);
		check(true, "ui.replaceVanillaScreen = false leaves vanilla's Video Settings screen in place");
		context.runOnClient(mc -> ChlorideConfig.get().ui.replaceVanillaScreen = true);
		context.setScreen(TitleScreen::new);
		context.waitTicks(1);
	}

	private static ChlorideOptionsScreen open(ClientGameTestContext context, Page p) {
		context.setScreen(() -> p.make().apply(new ChlorideVideoSettingsScreen(new TitleScreen())));
		context.waitTicks(2);
		return context.computeOnClient(mc -> (ChlorideOptionsScreen) mc.gui.screen());
	}

	// ------------------------------------------------------------------ layout

	private static void checkLayout(ClientGameTestContext context, ChlorideOptionsScreen screen, Page p, Size s) {
		List<String> problems = context.computeOnClient(mc -> {
			List<String> out = new ArrayList<>();
			int w = screen.width;
			int h = screen.height;
			if (w != mc.getWindow().getGuiScaledWidth() || h != mc.getWindow().getGuiScaledHeight()) {
				out.add("screen size " + w + "x" + h + " is not the window's scaled size");
			}
			ChlorideLayout g = screen.geometry();
			if (g == null || g.listMode()) {
				out.add("expected the grid at " + w + "x" + h + ", got " + g);
				return out;
			}
			if (screen.rowCount() != p.rows()) {
				out.add("rows " + screen.rowCount() + " != " + p.rows());
			}
			List<int[]> rects = new ArrayList<>();
			List<String> names = new ArrayList<>();
			for (ChlorideOptionsScreen.Entry e : screen.entries()) {
				AbstractWidget wd = e.widget();
				if (wd == null) {
					out.add(e.id() + " has no widget");
					continue;
				}
				rects.add(new int[] {wd.getX(), wd.getY(), wd.getWidth(), wd.getHeight()});
				names.add(e.id());
				String label = wd.getMessage().getString();
				if (label.contains("chloride.") || label.contains("options.")) {
					out.add(e.id() + " label is an untranslated key: " + label);
				}
				String tip = e.tooltipText().getString();
				if (tip.isBlank() || tip.startsWith("chloride.")) {
					out.add(e.id() + " has no tooltip text: " + tip);
				}
				if (!e.id().startsWith("vanilla.") && mc.font.width(wd.getMessage()) > wd.getWidth() - 8) {
					out.add(e.id() + " label is wider than its button: " + label + " (" + mc.font.width(wd.getMessage()) + " px)");
				}
			}
			AbstractWidget done = screen.doneButton();
			if (done == null) {
				out.add("no Done button");
			} else {
				rects.add(new int[] {done.getX(), done.getY(), done.getWidth(), done.getHeight()});
				names.add("done");
			}
			int[] left = g.leftTextRect();
			int[] right = g.rightTextRect();
			for (int i = 0; i < rects.size(); i++) {
				int[] a = rects.get(i);
				if (a[0] < 0 || a[1] < 0 || a[0] + a[2] > w || a[1] + a[3] > h) {
					out.add(names.get(i) + " is outside the screen: " + str(a));
				}
				if (a[1] < g.titleY + 9) {
					out.add(names.get(i) + " overlaps the title");
				}
				for (int j = i + 1; j < rects.size(); j++) {
					if (overlap(a, rects.get(j))) {
						out.add(names.get(i) + " " + str(a) + " overlaps " + names.get(j) + " " + str(rects.get(j)));
					}
				}
				if (overlap(a, left) || overlap(a, right)) {
					out.add(names.get(i) + " overlaps a version text");
				}
			}
			if (overlap(left, right)) {
				out.add("the version texts overlap");
			}
			// the worked examples of docs/03 kap. 5.2 (main screen)
			if (p.rows() == 9 && w == 640 && h == 360 && (g.pitch != 24 || g.blockTop != 48 || g.doneY != 333)) {
				out.add("640x360 should be pitch 24, top 48, Done y 333: " + g);
			}
			if (p.rows() == 9 && w == 341 && h == 256 && (g.pitch != 24 || g.blockTop != 17 || g.doneY != 233 || g.doneWidth > 200)) {
				out.add("341x256 should be pitch 24, top 17, Done y 233: " + g);
			}
			log("{} {} {}: {} – {} buttons", p.name(), s.tag(), mc.options.languageCode, g, rects.size());
			return out;
		});
		check(problems.isEmpty(), p.name() + " at " + s.tag() + " lays out cleanly: " + problems);
	}

	private static boolean overlap(int[] a, int[] b) {
		return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
	}

	private static String str(int[] r) {
		return "[" + r[0] + "," + r[1] + " " + r[2] + "x" + r[3] + "]";
	}

	// ------------------------------------------------------------------ behaviour

	private static void behaviour(ClientGameTestContext context) {
		Path file = FabricLoader.getInstance().getConfigDir().resolve(ChlorideConfig.FILE_NAME);
		// Better Grass Off → Fast → Fancy → Off by mouse clicks on the real button
		context.setScreen(() -> new ChlorideVideoSettingsScreen(new TitleScreen()));
		context.waitTicks(2);
		click(context, "button.quality");
		context.waitForScreen(QualitySettingsScreen.class);
		context.runOnClient(mc -> ChlorideConfig.get().quality.betterGrass = ChlorideConfig.Mode.OFF);
		context.waitTicks(2);
		String offLabel = label(context, "quality.betterGrass");
		check(offLabel.endsWith(Language.getInstance().getOrDefault("chloride.value.off")), "Better Grass button follows the config (" + offLabel + ")");
		ChlorideConfig.Mode[] expect = {ChlorideConfig.Mode.FAST, ChlorideConfig.Mode.FANCY, ChlorideConfig.Mode.OFF};
		for (ChlorideConfig.Mode m : expect) {
			click(context, "quality.betterGrass");
			ChlorideConfig.Mode now = context.computeOnClient(mc -> ChlorideConfig.get().quality.betterGrass);
			check(now == m, "a click on Better Grass gives " + m + " (got " + now + ")");
		}
		boolean pathInactive = context.computeOnClient(mc -> {
			AbstractWidget w = ((ChlorideOptionsScreen) mc.gui.screen()).entry("quality.betterGrassDirtPath").widget();
			return w != null && !w.active;
		});
		check(pathInactive, "Grass on Paths is greyed out while Better Grass is Off");
		click(context, "quality.betterGrass");
		click(context, "quality.betterGrass");
		check(context.computeOnClient(mc -> ChlorideConfig.get().quality.betterGrass) == ChlorideConfig.Mode.FANCY, "two more clicks: Fancy");
		// Esc → main screen, Done → saved to disk
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitForScreen(ChlorideVideoSettingsScreen.class);
		check(true, "Esc on Quality goes back to the main screen");
		click(context, "done");
		context.waitForScreen(TitleScreen.class);
		String disk = read(file);
		check(disk.contains("\"betterGrass\": \"fancy\""), "chloride.json on disk follows after Done");

		// Shaders...
		context.setScreen(() -> new ChlorideVideoSettingsScreen(new TitleScreen()));
		context.waitTicks(2);
		boolean loader = context.computeOnClient(mc -> Shaders.available());
		click(context, "button.shaders");
		if (!loader) {
			context.waitForScreen(Shaders.InfoScreen.class);
			check(true, "Shaders... without a shader loader opens the info screen");
			context.clickScreenButton("gui.done");
			context.waitForScreen(ChlorideVideoSettingsScreen.class);
			check(true, "Done on the info screen goes back to Video Settings");
		} else {
			String opened = context.computeOnClient(mc -> String.valueOf(mc.gui.screen()));
			log("a shader loader is installed – Shaders... opened {}", opened);
			context.setScreen(() -> new ChlorideVideoSettingsScreen(new TitleScreen()));
		}

		// every sub-screen opens from its button and Done comes back
		for (String[] sub : new String[][] {{"button.quality", "quality"}, {"button.details", "details"}, {"button.performance", "performance"},
				{"button.animations", "animations"}, {"button.other", "other"}}) {
			context.setScreen(() -> new ChlorideVideoSettingsScreen(new TitleScreen()));
			context.waitTicks(2);
			click(context, sub[0]);
			context.waitTicks(2);
			boolean isSub = context.computeOnClient(mc -> mc.gui.screen() instanceof ChlorideOptionsScreen s && !(s instanceof ChlorideVideoSettingsScreen));
			check(isSub, sub[1] + "... opens its screen");
			click(context, "done");
			context.waitForScreen(ChlorideVideoSettingsScreen.class);
			check(true, "Done on " + sub[1] + " goes back to the main screen");
		}

		// All OFF / All ON
		context.setScreen(() -> new AnimationSettingsScreen(new ChlorideVideoSettingsScreen(new TitleScreen())));
		context.waitTicks(2);
		click(context, "button.all_off");
		check(allAnimations(false), "All OFF switches the nine groups off");
		String lavaOff = label(context, "animations.lava");
		check(lavaOff.endsWith(Language.getInstance().getOrDefault("chloride.value.off")), "the buttons follow All OFF at once (" + lavaOff + ")");
		click(context, "button.all_on");
		check(allAnimations(true), "All ON switches the nine groups on");

		// inactive buttons explain why
		context.setScreen(() -> new ChlorideVideoSettingsScreen(new TitleScreen()));
		context.waitTicks(2);
		String why = context.computeOnClient(mc -> ((ChlorideOptionsScreen) mc.gui.screen()).entry("lighting.dynamicLights").tooltipText().getString());
		check(why.contains(Language.getInstance().getOrDefault("chloride.option.unavailable")), "Dynamic Lights is marked as coming later: " + why);
		context.setScreen(TitleScreen::new);
		context.waitTicks(1);
	}

	/**
	 * Very small screens (docs/03 kap. 5.1: w < 320 or not even pitch 22 fits) use vanilla's scrolling list. Vanilla caps
	 * the GUI scale so a real window never gets that small, so the screen is given 256×192 directly.
	 */
	private static void listFallback(ClientGameTestContext context, String mode) {
		check(ChlorideLayout.compute(256, 192, 9, 70, 70).listMode(), "the layout engine picks the list for 256x192");
		check(!ChlorideLayout.compute(320, 240, 9, 70, 70).listMode(), "320x240 (the smallest real GUI size) still fits the grid");
		ChlorideOptionsScreen screen = open(context, PAGES.getFirst());
		boolean list = context.computeOnClient(mc -> {
			screen.resize(256, 192);
			ChlorideLayout g = screen.geometry();
			boolean ok = g != null && g.listMode() && screen.entries().size() == 18 && screen.doneButton() != null
					&& screen.children().stream().anyMatch(c -> c instanceof net.minecraft.client.gui.components.OptionsList);
			screen.resize(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
			return ok && screen.geometry() != null && !screen.geometry().listMode();
		});
		check(list, "a 256x192 screen falls back to the scrolling list with every button, and back to the grid after");
	}

	// ------------------------------------------------------------------ in a world

	private static void inWorld(ClientGameTestContext context, String mode) {
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			context.waitTicks(40);
			int before = UiRebuilds.flushCount();
			int oldBlend = context.computeOnClient(mc -> mc.options.biomeBlendRadius().get());
			context.runOnClient(mc -> mc.gui.setScreen(new VideoSettingsScreen(new PauseScreen(true), mc, mc.options)));
			context.waitForScreen(ChlorideVideoSettingsScreen.class);
			check(true, "in a world, vanilla's Video Settings is swapped for Chloride's too");
			context.waitTicks(5);
			shot(context, "en_us_1280x720_gui2_main_ingame" + mode);
			click(context, "button.quality");
			context.waitForScreen(QualitySettingsScreen.class);
			click(context, "quality.betterGrass");
			click(context, "quality.betterGrass");
			click(context, "quality.clearWater");
			click(context, "quality.clearWater");
			context.runOnClient(mc -> mc.options.biomeBlendRadius().set(oldBlend == 7 ? 6 : oldBlend + 1));
			context.runOnClient(mc -> mc.options.biomeBlendRadius().set(oldBlend));
			context.waitTicks(3);
			int deferred = context.computeOnClient(mc -> UiRebuilds.deferredCount());
			check(UiRebuilds.flushCount() == before, "no rebuild while the settings screens are open");
			check(deferred >= 2, "vanilla's Biome Blend rebuilds were collected (" + deferred + ")");
			check(UiRebuilds.pending(), "a rebuild is pending");
			shot(context, "en_us_1280x720_gui2_quality_ingame" + mode);
			click(context, "done");
			context.waitForScreen(ChlorideVideoSettingsScreen.class);
			check(UiRebuilds.flushCount() == before, "going back to the main screen does not rebuild yet");
			click(context, "done");
			context.waitForScreen(PauseScreen.class);
			context.waitTicks(2);
			check(UiRebuilds.flushCount() == before + 1, "leaving the screens rebuilds exactly once (" + (UiRebuilds.flushCount() - before) + ")");
			check(!UiRebuilds.pending(), "nothing is left pending");
			context.setScreen(() -> null);
			context.waitTicks(2);
		}
	}

	// ------------------------------------------------------------------ helpers

	/** A real left click in the middle of the entry's widget ("done" for the Done button). */
	private static void click(ClientGameTestContext context, String id) {
		double[] at = context.computeOnClient(mc -> {
			ChlorideOptionsScreen s = (ChlorideOptionsScreen) mc.gui.screen();
			AbstractWidget w = id.equals("done") ? s.doneButton() : s.entry(id) == null ? null : s.entry(id).widget();
			if (w == null) {
				throw new AssertionError("no button " + id + " on " + s.getClass().getSimpleName());
			}
			double scale = mc.getWindow().getGuiScale();
			return new double[] {(w.getX() + w.getWidth() / 2.0) * scale, (w.getY() + w.getHeight() / 2.0) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(1);
	}

	private static String label(ClientGameTestContext context, String id) {
		return context.computeOnClient(mc -> ((ChlorideOptionsScreen) mc.gui.screen()).entry(id).widget().getMessage().getString());
	}

	private static void setLanguage(ClientGameTestContext context, String code) {
		context.runOnClient(mc -> {
			mc.options.languageCode = code;
			mc.getLanguageManager().setSelected(code);
			mc.getLanguageManager().onResourceManagerReload(mc.getResourceManager());
		});
		context.waitTicks(1);
		String video = context.computeOnClient(mc -> Language.getInstance().getOrDefault("chloride.screen.video"));
		check(code.equals("no_no") ? video.equals("Grafikkinnstillinger") : !code.equals("en_us") || video.equals("Video Settings"),
				"language " + code + " is active (" + video + ")");
	}

	private static void resize(ClientGameTestContext context, Size s) {
		context.getInput().resizeWindow(s.width(), s.height());
		context.runOnClient(mc -> {
			mc.options.guiScale().set(s.scale());
			mc.resizeGui();
		});
		context.waitTicks(2);
		int[] got = context.computeOnClient(mc -> new int[] {mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.getWindow().getGuiScale()});
		check(got[0] == s.width() && got[1] == s.height() && got[2] == s.scale(),
				"window is " + s.tag() + " (got " + got[0] + "x" + got[1] + " gui " + got[2] + ")");
	}

	private static void shot(ClientGameTestContext context, String name) {
		context.waitTicks(1);
		context.takeScreenshot(TestScreenshotOptions.of(name).withDestinationDir(SHOTS).disableCounterPrefix());
		shots++;
	}

	private static String read(Path file) {
		try {
			return Files.readString(file, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new AssertionError("cannot read " + file, e);
		}
	}

	private static boolean[] animations() {
		ChlorideConfig.Animations a = ChlorideConfig.get().animations;
		return new boolean[] {a.water, a.lava, a.fire, a.portal, a.otherTextures, a.smoke, a.rainSplash, a.explosions, a.particles};
	}

	private static void setAnimations(boolean[] v) {
		ChlorideConfig.Animations a = ChlorideConfig.get().animations;
		a.water = v[0];
		a.lava = v[1];
		a.fire = v[2];
		a.portal = v[3];
		a.otherTextures = v[4];
		a.smoke = v[5];
		a.rainSplash = v[6];
		a.explosions = v[7];
		a.particles = v[8];
	}

	private static boolean allAnimations(boolean on) {
		for (boolean b : animations()) {
			if (b != on) {
				return false;
			}
		}
		return true;
	}
}
