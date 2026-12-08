package no.chloride.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Chloride's own settings, stored in {@code config/chloride.json}.
 *
 * <p>Only settings that vanilla does not already have live here. Buttons on the Video Settings screen that mirror a
 * vanilla option (Graphics, GUI Scale, Render Distance, Brightness, Mipmap Levels, Biome Blend ...) read and write
 * vanilla's {@code options.txt} through {@code Options}, so the two files never disagree. See
 * {@code docs/03_ui_better_grass_spec.md} for the full key list, ranges and tooltips.
 *
 * <p>Loading never throws: a missing file gives the defaults (and writes them), a broken file is kept as
 * {@code chloride.json.broken} and replaced by the defaults, unknown enum values fall back to their default and numbers
 * are clamped to their range. Saving writes a temporary file first and moves it over the old one.
 *
 * <p>Safe mode ({@code "safeMode": true}, or {@code -Dchloride.safeMode=true} for one launch without touching the file)
 * turns every rendering change off while the settings screens keep working; ask {@link #featuresEnabled()} before
 * applying any feature.
 */
public final class ChlorideConfig {
	public static final Logger LOG = LoggerFactory.getLogger("Chloride");
	public static final int CURRENT_VERSION = 1;
	public static final String FILE_NAME = "chloride.json";
	/** {@code -Dchloride.safeMode=true}: safe mode for this launch only. */
	public static final String SAFE_MODE_PROPERTY = "chloride.safeMode";

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static volatile ChlorideConfig current = new ChlorideConfig();
	private static volatile Path currentPath;

	// ------------------------------------------------------------------ values

	/** Off / Fast / Fancy switches (Better Grass, Dynamic Lights, Connected Textures). */
	public enum Mode {
		@SerializedName("off") OFF,
		@SerializedName("fast") FAST,
		@SerializedName("fancy") FANCY
	}

	/** How Chloride samples between mipmap levels. */
	public enum MipmapType {
		@SerializedName("nearest") NEAREST,
		@SerializedName("bilinear") BILINEAR,
		@SerializedName("trilinear") TRILINEAR
	}

	/** Dropped items drawn as flat sprites (fast) or as 3D models (fancy, vanilla). */
	public enum Quality2 {
		@SerializedName("fast") FAST,
		@SerializedName("fancy") FANCY
	}

	public int configVersion = CURRENT_VERSION;
	/** Every rendering change off; the screens still work. */
	public boolean safeMode = false;

	public Ui ui = new Ui();
	public Lighting lighting = new Lighting();
	public Quality quality = new Quality();
	public Details details = new Details();
	public Performance performance = new Performance();
	public Animations animations = new Animations();
	public Other other = new Other();
	/** Developer switches per module; not on any screen (no lang keys, left out of {@link #flatten()}). */
	public Modules modules = new Modules();

	/** The settings screens themselves. */
	public static final class Ui {
		/** Options → Video Settings... opens Chloride's screen (false: vanilla's screen, Chloride's via Other...). */
		public boolean replaceVanillaScreen = true;
		/** Hover tooltips on every button. */
		public boolean showTooltips = true;
	}

	/** Main screen, left column (Smooth Lighting itself is vanilla's Ambient Occlusion). */
	public static final class Lighting {
		/** Strength of smooth-lighting corner shading, 0 (flat) to 100 (vanilla). */
		public int smoothLightingLevel = 100;
		/** Light from held and dropped torches, lanterns, glowstone ... */
		public Mode dynamicLights = Mode.OFF;
	}

	/** Quality... */
	public static final class Quality {
		/** Grass top texture on the sides of grass blocks; fancy only where the neighbour below continues the slope. */
		public Mode betterGrass = Mode.FANCY;
		/** Snow drawn under plants, fences and walls standing next to snow layers. */
		public boolean betterSnow = false;
		public MipmapType mipmapType = MipmapType.NEAREST;
		/** Water you can see further through. */
		public boolean clearWater = false;
		/** Glass and bookshelf textures that join with their neighbours (from a resource pack, later). */
		public Mode connectedTextures = Mode.OFF;
		/** Colour maps from resource packs (grass, foliage, water, sky, fog). */
		public boolean customColors = true;
		/** Grass, mycelium and podzol share Better Grass; dirt paths too when this is on. */
		public boolean betterGrassDirtPath = false;
	}

	/** Details... (clouds, sky and small extras that vanilla has no switch for). */
	public static final class Details {
		/** Cloud height offset from the dimension's normal cloud height, in blocks. */
		public int cloudHeightOffset = 0;
		public boolean sky = true;
		public boolean stars = true;
		public boolean sunMoon = true;
		/** Distance fog (the pack's shaders may still draw their own). */
		public boolean fog = true;
		/** Where the fog starts, in percent of the render distance. */
		public int fogStart = 80;
		/** Item name shown above the hotbar when switching items. */
		public boolean heldItemTooltips = true;
		public Quality2 droppedItems = Quality2.FANCY;
		public boolean showCapes = true;
		/** Swamp grass and water tint. */
		public boolean swampColors = true;
	}

	/** Performance... */
	public static final class Performance {
		/** Chunk builder threads; 0 = automatic (cores / 2, at least 1, at most 8). */
		public int chunkBuilderThreads = 0;
		/** Only animate textures that are actually on screen. */
		public boolean smartAnimations = true;
		/** Skip chunk sections hidden behind solid terrain. */
		public boolean chunkCulling = true;
		/** Skip chunk sections fully inside fog. */
		public boolean fogCulling = true;
		/** Skip block faces that point away from the camera. */
		public boolean faceCulling = true;
		/** Smaller vertex format for terrain (less video memory, faster uploads). */
		public boolean compactBuffers = true;
		/** Spread world-loading work on the integrated server over several ticks. */
		public boolean smoothWorld = true;
		/** Even out frame times by limiting chunk uploads per frame. */
		public boolean smoothFps = false;
		/** Chunk uploads allowed per frame when Smooth FPS is on. */
		public int maxUploadsPerFrame = 8;
	}

	/** Animations... (All ON / All OFF are buttons, not settings). */
	public static final class Animations {
		public boolean water = true;
		public boolean lava = true;
		public boolean fire = true;
		public boolean portal = true;
		/** Animated block textures not covered by a group (sea lanterns, prismarine, command blocks ...). */
		public boolean otherTextures = true;
		public boolean smoke = true;
		public boolean rainSplash = true;
		public boolean explosions = true;
		/** All other particles (block breaking, potions, redstone dust ...). */
		public boolean particles = true;
	}

	/** Other... */
	public static final class Other {
		public boolean showFps = false;
		/** Integrated-server autosave interval in seconds (vanilla: 300). */
		public int autosaveSeconds = 300;
		/** Rain and snow drawn at all. */
		public boolean weather = true;
		/** The F3 + Shift profiler pie chart and Chloride's frame-time graph. */
		public boolean debugProfiler = false;
	}

	/**
	 * One switch per Chloride module (see {@code no.chloride.core.ModuleId}). Off: the module's mixins are not applied
	 * (read at start-up), its entry class is not loaded and its features are off. {@code -Dchloride.module.<id>=false}
	 * does the same for one launch. For bisecting problems – not shown on any screen.
	 */
	public static final class Modules {
		public boolean core = true;
		public boolean compat = true;
		public boolean gpu = true;
		public boolean mesh = true;
		public boolean graph = true;
		public boolean anim = true;
		public boolean detail = true;
		public boolean ui = true;

		/** The switch for a module id ({@code core}, {@code gpu}, ...); unknown ids are on. */
		public boolean enabled(String id) {
			return switch (id) {
				case "core" -> core;
				case "compat" -> compat;
				case "gpu" -> gpu;
				case "mesh" -> mesh;
				case "graph" -> graph;
				case "anim" -> anim;
				case "detail" -> detail;
				case "ui" -> ui;
				default -> true;
			};
		}
	}

	// ------------------------------------------------------------------ access

	/** The settings in use. Never null. */
	public static ChlorideConfig get() {
		return current;
	}

	/** True unless safe mode is on (in the file or by {@code -Dchloride.safeMode=true}). */
	public static boolean featuresEnabled() {
		return !safeModeActive();
	}

	public static boolean safeModeActive() {
		return current.safeMode || Boolean.getBoolean(SAFE_MODE_PROPERTY);
	}

	/** Loads {@code <configDir>/chloride.json} as the settings in use (writing it when missing or repaired). */
	public static ChlorideConfig load(Path configDir) {
		Path file = configDir.resolve(FILE_NAME);
		ChlorideConfig c = read(file);
		currentPath = file;
		current = c;
		save();
		return c;
	}

	/** Writes the settings in use to the file they were loaded from. Logs and returns false on failure. */
	public static boolean save() {
		Path file = currentPath;
		if (file == null) {
			return false;
		}
		try {
			current.write(file);
			return true;
		} catch (IOException e) {
			LOG.error("Chloride: could not save {}", file, e);
			return false;
		}
	}

	/** Reset Video Settings: every Chloride setting back to its default (and saved). */
	public static void resetToDefaults() {
		current = new ChlorideConfig();
		save();
	}

	// ------------------------------------------------------------------ file

	/** Reads one file. Never throws; see the class comment for what happens to missing or broken files. */
	public static ChlorideConfig read(Path file) {
		if (!Files.isRegularFile(file)) {
			return new ChlorideConfig();
		}
		try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			ChlorideConfig c = GSON.fromJson(r, ChlorideConfig.class);
			if (c == null) {
				throw new JsonParseException("empty file");
			}
			c.sanitize();
			return c;
		} catch (IOException | JsonParseException | IllegalStateException e) {
			Path broken = file.resolveSibling(FILE_NAME + ".broken");
			LOG.warn("Chloride: {} could not be read ({}); kept as {} and using the defaults", file, e.getMessage(), broken.getFileName());
			try {
				Files.copy(file, broken, StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException copyFailed) {
				LOG.warn("Chloride: could not keep a copy of the broken config", copyFailed);
			}
			return new ChlorideConfig();
		}
	}

	/** Writes this config atomically (temporary file + move). */
	public void write(Path file) throws IOException {
		Path dir = file.toAbsolutePath().getParent();
		if (dir != null) {
			Files.createDirectories(dir);
		}
		Path tmp = file.resolveSibling(FILE_NAME + ".tmp");
		try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
			GSON.toJson(this, w);
			w.write('\n');
		}
		try {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/** Repairs what Gson leaves behind: null sections, unknown enum values (null) and numbers out of range. */
	public ChlorideConfig sanitize() {
		if (configVersion <= 0 || configVersion > CURRENT_VERSION) {
			configVersion = CURRENT_VERSION;
		}
		if (ui == null) ui = new Ui();
		if (lighting == null) lighting = new Lighting();
		if (quality == null) quality = new Quality();
		if (details == null) details = new Details();
		if (performance == null) performance = new Performance();
		if (animations == null) animations = new Animations();
		if (other == null) other = new Other();
		if (modules == null) modules = new Modules();

		lighting.smoothLightingLevel = clamp(lighting.smoothLightingLevel, 0, 100);
		if (lighting.dynamicLights == null) lighting.dynamicLights = Mode.OFF;

		if (quality.betterGrass == null) quality.betterGrass = Mode.FANCY;
		if (quality.mipmapType == null) quality.mipmapType = MipmapType.NEAREST;
		if (quality.connectedTextures == null) quality.connectedTextures = Mode.OFF;

		details.cloudHeightOffset = clamp(details.cloudHeightOffset, -64, 128);
		details.fogStart = clamp(details.fogStart, 10, 100);
		if (details.droppedItems == null) details.droppedItems = Quality2.FANCY;

		performance.chunkBuilderThreads = clamp(performance.chunkBuilderThreads, 0, 32);
		performance.maxUploadsPerFrame = clamp(performance.maxUploadsPerFrame, 1, 64);

		other.autosaveSeconds = clamp(other.autosaveSeconds, 30, 1800);
		return this;
	}

	/** Chunk builder threads actually used (resolves 0 = automatic). */
	public int chunkBuilderThreadsResolved() {
		if (performance.chunkBuilderThreads > 0) {
			return performance.chunkBuilderThreads;
		}
		return clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 8);
	}

	/**
	 * Every setting as {@code section.key → value} ({@code safeMode} and {@code configVersion} without a section).
	 * The lang files have {@code chloride.option.<path>} and {@code chloride.option.<path>.tooltip} for each one. The
	 * developer section {@code modules} is left out.
	 */
	public Map<String, JsonElement> flatten() {
		Map<String, JsonElement> out = new LinkedHashMap<>();
		JsonObject tree = GSON.toJsonTree(this).getAsJsonObject();
		tree.remove("modules");
		flatten("", tree, out);
		return out;
	}

	private static void flatten(String prefix, JsonObject o, Map<String, JsonElement> out) {
		for (Map.Entry<String, JsonElement> e : o.entrySet()) {
			String key = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
			if (e.getValue().isJsonObject()) {
				flatten(key, e.getValue().getAsJsonObject(), out);
			} else {
				out.put(key, e.getValue());
			}
		}
	}

	/** The JSON text this config writes (for logs and tests). */
	public String toJson() {
		return GSON.toJson(this);
	}

	private static int clamp(int v, int lo, int hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}
