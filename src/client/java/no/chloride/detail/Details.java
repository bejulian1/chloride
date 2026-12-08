package no.chloride.detail;

import java.util.concurrent.atomic.AtomicLongArray;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;

/**
 * The switches of the Details and Other screens that vanilla has no option for, as small independent questions asked by
 * the detail mixins. Every answer reads the setting first and passes straight through to vanilla when it is at its
 * default; only a changed setting asks {@link Feature#DETAILS} (safe mode, veto). Each hook that acted is counted, so
 * tests can prove that a switch does something and that the default does nothing.
 *
 * <p>Vanilla's own options (Clouds, Vignette, Leaves/"trees", Particles) are not repeated here: the Video Settings
 * screen writes them straight into {@code options.txt}.
 */
public final class Details {
	/** Points where a detail switch changed what vanilla does. */
	public enum Hook {
		SKY,
		SUN_MOON,
		STARS,
		FOG_OFF,
		FOG_START,
		CLEAR_WATER,
		CLOUD_HEIGHT,
		WEATHER,
		CAPES,
		SWAMP_COLORS,
		DROPPED_ITEMS,
		HELD_ITEM_NAME,
		AUTOSAVE,
		FPS_HUD,
		FPS_HUD_YIELD
	}

	/**
	 * Vanilla's default water colour, used for swamps when Swamp Colors is off. Opaque ARGB, like the colours the biome
	 * codec reads from data packs.
	 */
	public static final int DEFAULT_WATER_COLOR = 0xFF3F76E4;
	/** How much further you see under water with Clear Water. */
	public static final float CLEAR_WATER_FACTOR = 3.0F;

	private static final AtomicLongArray HITS = new AtomicLongArray(Hook.values().length);

	private Details() {
	}

	/** Detail switches may act now (not safe mode, not vetoed, module on). */
	public static boolean active() {
		return Chloride.features().on(Feature.DETAILS);
	}

	static ChlorideConfig.Details cfg() {
		return ChlorideConfig.get().details;
	}

	static boolean act(Hook h) {
		if (!active()) {
			return false;
		}
		HITS.incrementAndGet(h.ordinal());
		return true;
	}

	/** How often a hook changed vanilla's behaviour this session (tests). */
	public static long hits(Hook h) {
		return HITS.get(h.ordinal());
	}

	static void count(Hook h) {
		HITS.incrementAndGet(h.ordinal());
	}

	// ------------------------------------------------------------------ sky

	public static boolean hideSky() {
		return !cfg().sky && act(Hook.SKY);
	}

	public static boolean hideSunMoon() {
		return !cfg().sunMoon && act(Hook.SUN_MOON);
	}

	public static boolean hideStars() {
		return !cfg().stars && act(Hook.STARS);
	}

	// ------------------------------------------------------------------ fog

	/**
	 * End of {@code FogRenderer.setupFog}. Only the open-air fog is changed: under water, in lava or powder snow and with
	 * blindness or darkness the game's own fog stays, because it is part of the game, not of the view.
	 */
	public static void adjustFog(FogData fog, Camera camera) {
		ChlorideConfig.Details d = cfg();
		boolean fogOff = !d.fog;
		boolean fogStart = d.fog && d.fogStart != 80;
		if (!fogOff && !fogStart) {
			return;
		}
		if (!openAir(camera)) {
			return;
		}
		if (fogOff) {
			if (act(Hook.FOG_OFF)) {
				fog.environmentalStart = Float.MAX_VALUE;
				fog.environmentalEnd = Float.MAX_VALUE;
				fog.renderDistanceStart = Float.MAX_VALUE;
				fog.renderDistanceEnd = Float.MAX_VALUE;
			}
		} else if (act(Hook.FOG_START)) {
			float end = fog.renderDistanceEnd;
			if (end > 0 && end < Float.MAX_VALUE) {
				fog.renderDistanceStart = Math.min(end - 1.0F, end * d.fogStart / 100.0F);
			}
		}
	}

	private static boolean openAir(Camera camera) {
		FogType type = camera.getFluidInCamera();
		if (type != FogType.NONE && type != FogType.ATMOSPHERIC) {
			return false;
		}
		Entity e = camera.entity();
		return !(e instanceof LivingEntity living) || !(living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));
	}

	/** End of {@code WaterFogEnvironment.setupFog}: Clear Water lets you see further under water. */
	public static void clearWater(FogData fog, float renderDistanceBlocks) {
		if (!ChlorideConfig.get().quality.clearWater || !act(Hook.CLEAR_WATER)) {
			return;
		}
		float limit = Math.max(renderDistanceBlocks, 32.0F);
		fog.environmentalEnd = Math.min(limit, fog.environmentalEnd * CLEAR_WATER_FACTOR);
		fog.environmentalStart = Math.min(fog.environmentalStart, fog.environmentalEnd * 0.25F);
	}

	// ------------------------------------------------------------------ clouds, weather

	public static float cloudHeight(float vanillaBottomY) {
		int offset = cfg().cloudHeightOffset;
		return offset != 0 && act(Hook.CLOUD_HEIGHT) ? vanillaBottomY + offset : vanillaBottomY;
	}

	public static boolean hideWeather() {
		return !ChlorideConfig.get().other.weather && act(Hook.WEATHER);
	}

	// ------------------------------------------------------------------ entities and items

	public static boolean hideCapes() {
		return !cfg().showCapes && act(Hook.CAPES);
	}

	/**
	 * Swamp Colors off: swamps get the colours of their climate like any other biome. Any thread (chunk builders) and
	 * very hot, so it is not counted; {@link DetailModule} counts the switch when it orders the rebuild.
	 */
	public static boolean plainSwamps() {
		return !cfg().swampColors && active();
	}

	/** Dropped Items: Fast draws one model per item entity instead of a pile for bigger stacks. */
	public static boolean fastDroppedItems() {
		return cfg().droppedItems == ChlorideConfig.Quality2.FAST && act(Hook.DROPPED_ITEMS);
	}

	public static boolean hideHeldItemName() {
		return !cfg().heldItemTooltips && act(Hook.HELD_ITEM_NAME);
	}

	/** Autosave interval of the integrated server in ticks, from vanilla's (which is for 300 s). */
	public static int autosaveTicks(int vanillaTicks) {
		int seconds = ChlorideConfig.get().other.autosaveSeconds;
		if (seconds == 300 || !act(Hook.AUTOSAVE)) {
			return vanillaTicks;
		}
		return Math.max(100, (int) ((long) vanillaTicks * seconds / 300));
	}
}
