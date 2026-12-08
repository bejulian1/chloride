package no.chloride.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.locale.Language;
import no.chloride.ChlorideMod;
import no.chloride.config.ChlorideConfig;

/**
 * The client, headless (Xvfb): Chloride starts, logs its version, writes {@code config/chloride.json}; the config
 * survives a save/load round trip, a broken file, unknown enum values and numbers out of range; safe mode can be read;
 * every setting has a name and a tooltip in the game's language, and en_us/no_no have exactly the same keys.
 */
public class ChlorideClientTest implements FabricClientGameTest {
	private static int checks;

	private static void log(String m, Object... a) {
		ChlorideConfig.LOG.info("[Chloride client test] " + m, a);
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
		FabricLoader loader = FabricLoader.getInstance();
		context.waitTicks(5);

		// -- start-up
		check(ChlorideMod.isInitialized(), "the client entrypoint ran");
		check(ChlorideMod.version().equals("0.1.0"), "version without the Minecraft suffix is 0.1.0 (got " + ChlorideMod.version() + ")");
		log("companions: {}", ChlorideMod.describeCompanions());
		for (ChlorideMod.Companion c : ChlorideMod.Companion.values()) {
			check(ChlorideMod.isLoaded(c) == loader.isModLoaded(c.modId), "companion detection matches the loader for " + c.displayName);
		}
		Path file = loader.getConfigDir().resolve(ChlorideConfig.FILE_NAME);
		check(Files.isRegularFile(file), "config/chloride.json was written at start-up");
		check(!ChlorideConfig.safeModeActive() || Boolean.getBoolean(ChlorideConfig.SAFE_MODE_PROPERTY) || ChlorideConfig.get().safeMode,
				"safe mode is only on when asked for");
		check(ChlorideConfig.featuresEnabled() == !ChlorideConfig.safeModeActive(), "featuresEnabled() is the opposite of safe mode");

		// -- config file handling, in a scratch folder next to the real one
		Path dir = loader.getGameDir().resolve("chloride-test");
		try {
			Files.createDirectories(dir);
			roundTrip(dir);
			brokenFile(dir);
			repairs(dir);
		} catch (IOException e) {
			throw new AssertionError("config test failed with I/O", e);
		}

		// -- language
		languageParity(loader);
		List<String> missing = context.computeOnClient(c -> {
			Language lang = Language.getInstance();
			List<String> out = new ArrayList<>();
			for (String key : ChlorideConfig.get().flatten().keySet()) {
				if (key.equals("configVersion")) {
					continue;
				}
				for (String k : List.of("chloride.option." + key, "chloride.option." + key + ".tooltip")) {
					if (!lang.has(k)) {
						out.add(k);
					}
				}
			}
			for (String k : List.of("chloride.screen.video", "chloride.version", "chloride.button.shaders", "chloride.value.fancy")) {
				if (!lang.has(k)) {
					out.add(k);
				}
			}
			return out;
		});
		check(missing.isEmpty(), "every setting has a name and a tooltip in the game's language (missing: " + missing + ")");

		context.takeScreenshot("chloride_title");
		log("{} checks passed", checks);
	}

	private static void roundTrip(Path dir) throws IOException {
		Path f = dir.resolve(ChlorideConfig.FILE_NAME);
		ChlorideConfig c = new ChlorideConfig();
		c.quality.betterGrass = ChlorideConfig.Mode.FAST;
		c.quality.betterSnow = true;
		c.quality.mipmapType = ChlorideConfig.MipmapType.TRILINEAR;
		c.lighting.smoothLightingLevel = 42;
		c.performance.chunkBuilderThreads = 3;
		c.animations.lava = false;
		c.other.autosaveSeconds = 120;
		c.safeMode = true;
		c.write(f);
		String text = Files.readString(f, StandardCharsets.UTF_8);
		check(text.contains("\"betterGrass\": \"fast\"") && text.contains("\"mipmapType\": \"trilinear\""), "enums are written in lower case");
		check(!Files.exists(dir.resolve(ChlorideConfig.FILE_NAME + ".tmp")), "the temporary file is gone after saving");
		ChlorideConfig back = ChlorideConfig.read(f);
		check(back.toJson().equals(c.toJson()), "save + load gives the same settings back");
		check(new ChlorideConfig().toJson().equals(ChlorideConfig.read(dir.resolve("missing.json")).toJson()), "a missing file gives the defaults");
	}

	private static void brokenFile(Path dir) throws IOException {
		Path f = dir.resolve(ChlorideConfig.FILE_NAME);
		Files.deleteIfExists(dir.resolve(ChlorideConfig.FILE_NAME + ".broken"));
		Files.writeString(f, "{ \"quality\": { \"betterGrass\": ", StandardCharsets.UTF_8);
		ChlorideConfig c = ChlorideConfig.read(f);
		check(c.toJson().equals(new ChlorideConfig().toJson()), "a broken file gives the defaults");
		check(Files.isRegularFile(dir.resolve(ChlorideConfig.FILE_NAME + ".broken")), "a broken file is kept as chloride.json.broken");
	}

	private static void repairs(Path dir) throws IOException {
		Path f = dir.resolve(ChlorideConfig.FILE_NAME);
		Files.writeString(f, """
				{
				  "configVersion": 99,
				  "quality": { "betterGrass": "ultra", "clearWater": true },
				  "lighting": { "smoothLightingLevel": 250 },
				  "details": null,
				  "performance": { "chunkBuilderThreads": -4, "maxUploadsPerFrame": 0 },
				  "other": { "autosaveSeconds": 5 },
				  "somethingNew": { "x": 1 }
				}
				""", StandardCharsets.UTF_8);
		ChlorideConfig c = ChlorideConfig.read(f);
		check(c.configVersion == ChlorideConfig.CURRENT_VERSION, "an unknown config version is reset");
		check(c.quality.betterGrass == ChlorideConfig.Mode.FANCY, "an unknown enum value falls back to the default");
		check(c.quality.clearWater, "valid values next to a bad one are kept");
		check(c.lighting.smoothLightingLevel == 100, "numbers above the range are clamped");
		check(c.details != null && c.details.fogStart == 80, "a null section is replaced by its defaults");
		check(c.performance.chunkBuilderThreads == 0 && c.performance.maxUploadsPerFrame == 1, "numbers below the range are clamped");
		check(c.other.autosaveSeconds == 30, "autosave is at least 30 seconds");
		check(c.animations != null && c.animations.water, "a missing section keeps its defaults");
		check(c.chunkBuilderThreadsResolved() >= 1 && c.chunkBuilderThreadsResolved() <= 8, "automatic chunk builder threads are 1–8");
	}

	private static void languageParity(FabricLoader loader) {
		ModContainer mod = loader.getModContainer(ChlorideMod.MOD_ID).orElseThrow();
		JsonObject en = langFile(mod, "en_us");
		JsonObject no = langFile(mod, "no_no");
		Set<String> enKeys = en.keySet();
		Set<String> noKeys = no.keySet();
		check(enKeys.equals(noKeys), "en_us and no_no have exactly the same keys (" + enKeys.size() + ")");
		List<String> noTooltip = new ArrayList<>();
		for (String k : enKeys) {
			if (k.startsWith("chloride.option.") && !k.endsWith(".tooltip") && !k.startsWith("chloride.option.needs.") && !k.equals("chloride.option.unavailable")
					&& !enKeys.contains(k + ".tooltip")) {
				noTooltip.add(k);
			}
		}
		check(noTooltip.isEmpty(), "every chloride.option.* name has a .tooltip (missing: " + noTooltip + ")");
	}

	private static JsonObject langFile(ModContainer mod, String code) {
		Path p = mod.findPath("assets/chloride/lang/" + code + ".json").orElseThrow(() -> new AssertionError("no " + code + ".json"));
		try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
			return JsonParser.parseReader(r).getAsJsonObject();
		} catch (IOException e) {
			throw new AssertionError("could not read " + code + ".json", e);
		}
	}
}
