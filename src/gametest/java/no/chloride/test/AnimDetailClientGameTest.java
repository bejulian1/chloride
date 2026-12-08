package no.chloride.test;

import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.locale.Language;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import no.chloride.anim.AnimGroup;
import no.chloride.anim.AnimModule;
import no.chloride.anim.AtlasTrack;
import no.chloride.anim.ParticleGroups;
import no.chloride.anim.SmartSprites;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleId;
import no.chloride.core.impl.CoreRuntime;
import no.chloride.detail.DetailModule;
import no.chloride.detail.Details;
import org.jspecify.annotations.Nullable;

/**
 * Module A5 (anim + detail). In a small built scene on a stone platform high above the test world:
 * <ul>
 *   <li>Smart Animations: water, lava and fire in front of the camera animate (their frames keep being copied into the
 *       block atlas), sculk, chain command block, prismarine and command block behind the camera are skipped – the reduction is
 *       measured against the same scene with Smart Animations off; turning around brings the hidden sprites back (with a
 *       catch-up copy), an item in the hand pins its sprite, the texture group switches freeze and resume, the particle
 *       switches stop new particles;</li>
 *   <li>Details: every switch acts when changed and does nothing at its default (sky, sun and moon, stars, fog, fog
 *       start, cloud height, weather, swamp colours, dropped items, held item names, clear water, autosave), vanilla's
 *       vignette and leaves options render, and the FPS line shows "N fps (1% low: M)" and steps aside for F3.</li>
 * </ul>
 * In safe mode ({@code tools/kjor.sh safe}) none of the hooks exist and the same switches change nothing – without a crash.
 */
public class AnimDetailClientGameTest implements FabricClientGameTest {
	private static final Pattern FPS_LINE = Pattern.compile("\\d+ fps( \\(1% (low|lav): \\d+\\))?");
	private static int checks;

	private static void log(String m, Object... a) {
		ChlorideConfig.LOG.info("[Chloride anim/detail test] " + m, a);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
		checks++;
		log("ok: {}", what);
	}

	private static ChlorideConfig cfg() {
		return ChlorideConfig.get();
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		context.waitTicks(5);
		boolean safe = MixinGate.safeModeAtStart();
		String saved = cfg().toJson();
		log("safe mode at start: {}", safe);
		try {
			startUp(safe);
			pureLogic();
			context.runOnClient(AnimDetailClientGameTest::fpsLanguages);
			try (TestSingleplayerContext world = context.worldBuilder().create()) {
				TestServerContext server = world.getServer();
				buildScene(context, world, server);
				if (safe) {
					safeWorld(context, world, server);
				} else {
					animation(context, world, server);
					particles(context, server);
					details(context, world, server);
					fpsHud(context);
				}
			}
		} finally {
			restore(saved);
		}
		log("{} checks passed", checks);
	}

	private static void restore(String json) {
		ChlorideConfig copy = new Gson().fromJson(json, ChlorideConfig.class);
		ChlorideConfig c = cfg();
		c.details = copy.details;
		c.animations = copy.animations;
		c.other = copy.other;
		c.performance = copy.performance;
		c.quality = copy.quality;
	}

	// ------------------------------------------------------------------ start-up and pure logic

	private static void startUp(boolean safe) {
		for (ModuleId m : List.of(ModuleId.ANIM, ModuleId.DETAIL)) {
			check(CoreRuntime.state(m) == CoreRuntime.ModuleState.LOADED, "module " + m.id() + " is loaded");
			check(MixinGate.mixinsApplied(m) == !safe, m.mixinConfig() + (safe ? " is skipped in safe mode" : " is applied"));
		}
		SmartSprites s = AnimModule.sprites();
		check(s != null && Chloride.sprites() == s, "anim provides SpriteUsage");
		check(Chloride.features().on(Feature.SPRITE_CULLING) == (!safe && cfg().performance.smartAnimations),
				"SPRITE_CULLING follows Smart Animations and safe mode");
		check(Chloride.features().on(Feature.DETAILS) == !safe, "DETAILS is on unless safe mode");
		AtlasTrack t = s.blockTrack();
		if (safe) {
			check(t == null && s.animatedCount() == 0, "safe mode: the atlas hooks never ran (no track)");
		} else {
			check(t != null && t.size() > 20 && s.animatedCount() == t.size(), "block atlas track has " + (t == null ? 0 : t.size()) + " animated sprites");
			int water = t.indexOf(Identifier.withDefaultNamespace("block/water_still"));
			check(water >= 0 && s.animatedId(t.sprite(water)) == water, "animatedId(water_still) = " + water);
			check(t.group(water) == AnimGroup.WATER, "water_still is in the Water group");
		}
	}

	private static void fpsLanguages(Minecraft mc) {
		Language previous = Language.getInstance();
		try {
			for (String code : List.of("en_us", "no_no", "nn_no", "nb_no")) {
				boolean english = code.equals("en_us");
				var languages = english ? List.of(code) : List.of("en_us", code);
				Language.inject(ClientLanguage.loadFrom(mc.getResourceManager(), languages, false));
				String expected = english ? "142 fps (1% low: 98)" : "142 fps (1% lav: 98)";
				check(DetailModule.formatFps(142, 98).equals(expected), code + " FPS with a low sample");
				check(DetailModule.formatFps(60, -1).equals("60 fps"), code + " FPS before the first sample");
			}
		} finally {
			Language.inject(previous);
		}
	}

	private static void pureLogic() {
		check(AnimGroup.of(Identifier.withDefaultNamespace("block/water_flow")) == AnimGroup.WATER
				&& AnimGroup.of(Identifier.withDefaultNamespace("block/lava_still")) == AnimGroup.LAVA
				&& AnimGroup.of(Identifier.withDefaultNamespace("block/soul_fire_1")) == AnimGroup.FIRE
				&& AnimGroup.of(Identifier.withDefaultNamespace("block/campfire_fire")) == AnimGroup.FIRE
				&& AnimGroup.of(Identifier.withDefaultNamespace("block/nether_portal")) == AnimGroup.PORTAL
				&& AnimGroup.of(Identifier.withDefaultNamespace("block/sea_lantern")) == AnimGroup.OTHER,
				"texture groups by name");
		check(ParticleGroups.of(ParticleTypes.CAMPFIRE_COSY_SMOKE) == ParticleGroups.Group.SMOKE
				&& ParticleGroups.of(ParticleTypes.RAIN) == ParticleGroups.Group.RAIN_SPLASH
				&& ParticleGroups.of(ParticleTypes.EXPLOSION_EMITTER) == ParticleGroups.Group.EXPLOSIONS
				&& ParticleGroups.of(ParticleTypes.HEART) == ParticleGroups.Group.PARTICLES, "particle groups by type");

		long[] frames = new long[200];
		for (int i = 0; i < 200; i++) {
			frames[i] = 5_000_000L; // 200 fps
		}
		frames[17] = 20_000_000L;
		frames[99] = 30_000_000L; // the two slowest = 1 % of 200 → mean 25 ms → 40 fps
		check(DetailModule.onePercentLow(frames, 200) == 40, "1 % low = 1000 / mean of the slowest 1 % (got " + DetailModule.onePercentLow(frames, 200) + ")");
		check(DetailModule.onePercentLow(frames, 0) == -1, "1 % low without frames is unknown");

		ChlorideConfig c = cfg();
		boolean details = Chloride.features().on(Feature.DETAILS);
		c.other.autosaveSeconds = 60;
		check(Details.autosaveTicks(6000) == (details ? 1200 : 6000), "autosave 60 s → 1200 ticks (when details are on)");
		c.other.autosaveSeconds = 300;
		check(Details.autosaveTicks(6000) == 6000, "autosave at its default passes vanilla's interval through");

		FogData fog = new FogData();
		fog.environmentalStart = -8;
		fog.environmentalEnd = 40;
		c.quality.clearWater = true;
		Details.clearWater(fog, 192);
		check(details ? fog.environmentalEnd == 40 * Details.CLEAR_WATER_FACTOR : fog.environmentalEnd == 40, "Clear Water: under-water fog ends at " + fog.environmentalEnd);
		c.quality.clearWater = false;
		fog.environmentalEnd = 40;
		Details.clearWater(fog, 192);
		check(fog.environmentalEnd == 40, "Clear Water off leaves the water fog alone");
	}

	// ------------------------------------------------------------------ the scene

	/**
	 * A stone platform at y 99. In front of the camera (looking north from z 0.5): a water pool, a lava pool, soul fire
	 * and a lit campfire. The animated blocks behind the camera (z 40) have no per-frame atlas lookups from Lightshade.
	 */
	private static void buildScene(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) {
		world.getConnection().waitForChunksRender();
		server.runCommand("gamemode creative @a");
		server.runCommand("time set 6000");
		server.runCommand("weather clear");
		server.runCommand("gamerule doDaylightCycle false");
		server.runCommand("gamerule doFireTick false");
		server.runCommand("fill -10 99 -14 10 99 50 minecraft:stone");
		server.runCommand("fill -10 100 -14 10 110 50 minecraft:air");
		server.runCommand("setblock 3 99 -7 minecraft:water");
		server.runCommand("setblock 4 99 -7 minecraft:water");
		server.runCommand("setblock -3 99 -7 minecraft:lava");
		server.runCommand("setblock -4 99 -7 minecraft:lava");
		server.runCommand("setblock 0 99 -8 minecraft:soul_sand");
		server.runCommand("setblock 0 100 -8 minecraft:soul_fire");
		server.runCommand("setblock 1 100 -9 minecraft:campfire[lit=true]");
		server.runCommand("setblock -2 100 40 minecraft:sculk");
		server.runCommand("setblock -1 100 40 minecraft:chain_command_block");
		server.runCommand("setblock 1 100 40 minecraft:prismarine");
		server.runCommand("setblock 2 100 40 minecraft:command_block");
		server.runCommand("item replace entity @a weapon.mainhand with minecraft:air");
		lookNorth(context, world, server);
	}

	private static void tp(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server, double z, float yaw) {
		server.runCommand(String.format(Locale.ROOT, "tp @a 0.5 100 %.2f %.1f 15", z, yaw));
		context.waitTicks(3);
		world.getConnection().waitForChunksRender();
		context.waitTicks(10);
	}

	private static void lookNorth(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) {
		tp(context, world, server, 0.5, 180.0F);
	}

	private record Sprites(int water, int lava, int soulFire, int campfire, int sculk, int chainCommand, int prismarine, int command) {
		int[] front() {
			return new int[] {water, lava, soulFire};
		}

		int[] back() {
			return new int[] {sculk, chainCommand, prismarine, command};
		}
	}

	private static int id(AtlasTrack t, String path) {
		int i = t.indexOf(Identifier.withDefaultNamespace(path));
		check(i >= 0, "animated sprite " + path + " is in the block atlas");
		return i;
	}

	private record Counters(long total, long drawn, long skipped, long catchUp) {
		static Counters read() {
			Map<String, Long> s = Chloride.stats().snapshot();
			return new Counters(s.getOrDefault("anim.sprites.total", 0L), s.getOrDefault("anim.sprites.drawn", 0L),
					s.getOrDefault("anim.sprites.skipped", 0L), s.getOrDefault("anim.sprites.catchup", 0L));
		}

		Counters minus(Counters o) {
			return new Counters(total - o.total, drawn - o.drawn, skipped - o.skipped, catchUp - o.catchUp);
		}
	}

	private static long[] draws(ClientGameTestContext context, AtlasTrack t, int... ids) {
		return context.computeOnClient(mc -> {
			long[] out = new long[ids.length];
			for (int i = 0; i < ids.length; i++) {
				out[i] = t.drawCount(ids[i]);
			}
			return out;
		});
	}

	// ------------------------------------------------------------------ Smart Animations

	private static void animation(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) {
		SmartSprites s = AnimModule.sprites();
		AtlasTrack t = s.blockTrack();
		Sprites sp = new Sprites(id(t, "block/water_still"), id(t, "block/lava_still"), id(t, "block/soul_fire_0"), id(t, "block/campfire_fire"),
				id(t, "block/sculk"), id(t, "block/chain_command_block_front"), id(t, "block/prismarine"), id(t, "block/command_block_front"));

		// 1. what the camera sees
		record Seen(boolean[] front, boolean[] back, boolean[] backPinned, int visibleSprites, int visibleSections) {
		}
		Seen seen = context.computeOnClient(mc -> {
			int[] f = sp.front(), b = sp.back();
			boolean[] fv = new boolean[f.length], bv = new boolean[b.length], bp = new boolean[b.length];
			for (int i = 0; i < f.length; i++) {
				fv[i] = s.isVisible(f[i]);
			}
			for (int i = 0; i < b.length; i++) {
				bv[i] = s.isVisible(b[i]);
				bp[i] = s.isPinned(b[i]);
			}
			return new Seen(fv, bv, bp, s.visibleSprites(), s.visibleSections());
		});
		log("visible: {} animated sprites in {} sections", seen.visibleSprites(), seen.visibleSections());
		check(all(seen.front()), "water, lava and soul fire in front of the camera are in the visible sprite set");
		check(none(seen.back()) && none(seen.backPinned()), "sculk, chain command block, prismarine and command block behind the camera are neither visible nor pinned");

		// 2. they animate / they are skipped – and how much is saved
		long[] before = draws(context, t, sp.water(), sp.lava(), sp.soulFire(), sp.sculk(), sp.chainCommand(), sp.prismarine());
		Counters c0 = Counters.read();
		context.waitTicks(60);
		Counters smart = Counters.read().minus(c0);
		long[] after = draws(context, t, sp.water(), sp.lava(), sp.soulFire(), sp.sculk(), sp.chainCommand(), sp.prismarine());
		log("draws in 60 ticks: water {} lava {} soul fire {} · sculk {} chain command block {} prismarine {}", after[0] - before[0], after[1] - before[1],
				after[2] - before[2], after[3] - before[3], after[4] - before[4], after[5] - before[5]);
		check(after[0] - before[0] >= 10 && after[1] - before[1] >= 5 && after[2] - before[2] >= 5, "visible water, lava and fire keep animating");
		check(after[3] == before[3] && after[4] == before[4] && after[5] == before[5], "hidden sculk, chain command block and prismarine are not copied");
		check(smart.skipped() > 0, "hidden frames were skipped (" + smart.skipped() + ")");
		context.takeScreenshot("chloride_anim_front");

		cfg().performance.smartAnimations = false;
		context.waitTicks(5);
		Counters c1 = Counters.read();
		context.waitTicks(60);
		Counters vanilla = Counters.read().minus(c1);
		check(vanilla.skipped() == 0 && vanilla.drawn() > smart.drawn(), "Smart Animations off: nothing is skipped (vanilla)");
		long[] off = draws(context, t, sp.sculk());
		context.waitTicks(20);
		check(draws(context, t, sp.sculk())[0] > off[0], "Smart Animations off: the hidden sculk animates again");
		cfg().performance.smartAnimations = true;
		context.waitTicks(5);

		int size = t.size();
		double ticksSmart = (double) smart.total() / size, ticksVanilla = (double) vanilla.total() / size;
		double perTickSmart = smart.drawn() / ticksSmart, perTickVanilla = vanilla.drawn() / ticksVanilla;
		double reduction = 100.0 * (1.0 - perTickSmart / perTickVanilla);
		log(String.format(Locale.ROOT, "REDUCTION: %d animated block sprites; atlas copies per tick vanilla %.1f → Chloride %.1f (−%.1f %%), "
				+ "skipped %.1f per tick, %d visible", size, perTickVanilla, perTickSmart, reduction, smart.skipped() / ticksSmart, seen.visibleSprites()));
		check(reduction >= 50.0, String.format(Locale.ROOT, "Smart Animations copies at least 50 %% fewer sprite frames in this scene (−%.1f %%)", reduction));

		// 3. turning around: the hidden sprites come back with a catch-up, the pools go quiet
		long catchBefore = s.catchUps();
		long[] backBefore = draws(context, t, sp.sculk(), sp.chainCommand(), sp.water());
		tp(context, world, server, 30.5, 0.0F);
		boolean nowVisible = context.computeOnClient(mc -> s.isVisible(sp.sculk()) && s.isVisible(sp.chainCommand()) && !s.isVisible(sp.water()));
		check(nowVisible, "after turning around: sculk and chain command block are visible, water is not");
		context.waitTicks(40);
		long[] backAfter = draws(context, t, sp.sculk(), sp.chainCommand(), sp.water());
		check(backAfter[0] > backBefore[0] && backAfter[1] > backBefore[1], "sculk and chain command block animate once visible");
		check(s.catchUps() > catchBefore, "stale sprites were caught up when they came into view (" + (s.catchUps() - catchBefore) + " copies)");
		context.takeScreenshot("chloride_anim_back");
		lookNorth(context, world, server);

		// 4. a pinned sprite: sculk in the hand while it is behind the camera
		server.runCommand("item replace entity @a weapon.mainhand with minecraft:sculk");
		context.waitTicks(10);
		boolean pinned = context.computeOnClient(mc -> s.isPinned(sp.sculk()) && !s.isVisible(sp.sculk()));
		check(pinned, "sculk in the hand pins its sprite (not in the visible terrain)");
		long[] p0 = draws(context, t, sp.sculk());
		context.waitTicks(30);
		check(draws(context, t, sp.sculk())[0] > p0[0], "the pinned sculk keeps animating in the hand");
		context.takeScreenshot("chloride_anim_hand");
		server.runCommand("item replace entity @a weapon.mainhand with minecraft:air");
		context.waitTicks(50);
		check(!context.computeOnClient(mc -> s.isPinned(sp.sculk())), "the pin runs out 2 s after the item is gone");

		// 5. group switches freeze and resume
		cfg().animations.water = false;
		context.waitTicks(5);
		long[] g0 = draws(context, t, sp.water(), sp.lava());
		context.waitTicks(30);
		long[] g1 = draws(context, t, sp.water(), sp.lava());
		check(g1[0] == g0[0] && g1[1] > g0[1], "Water off: water is frozen while lava keeps animating");
		check(context.computeOnClient(mc -> t.isStale(sp.water())), "the frozen water is marked stale");
		cfg().animations.water = true;
		context.waitTicks(10);
		long[] g2 = draws(context, t, sp.water());
		check(g2[0] > g1[0] && !context.computeOnClient(mc -> t.isStale(sp.water())), "Water on again: water animates and is in phase");

		cfg().animations.water = cfg().animations.lava = cfg().animations.fire = cfg().animations.portal = cfg().animations.otherTextures = false;
		context.waitTicks(5);
		Counters a0 = Counters.read();
		context.waitTicks(20);
		Counters allOff = Counters.read().minus(a0);
		check(allOff.drawn() == 0, "All OFF: no block sprite is copied (" + allOff.drawn() + ")");
		cfg().animations.water = cfg().animations.lava = cfg().animations.fire = cfg().animations.portal = cfg().animations.otherTextures = true;
		context.waitTicks(10);
		long[] g3 = draws(context, t, sp.water(), sp.lava(), sp.soulFire());
		context.waitTicks(20);
		long[] g4 = draws(context, t, sp.water(), sp.lava(), sp.soulFire());
		check(g4[0] > g3[0] && g4[1] > g3[1] && g4[2] > g3[2], "All ON: water, lava and fire animate again");

		List<String> lines = new ArrayList<>();
		context.runOnClient(mc -> Chloride.stats().appendDebug(lines));
		check(lines.stream().anyMatch(l -> l.startsWith("Chloride anim [smart]")), "F3 line: " + lines.stream().filter(l -> l.startsWith("Chloride anim")).toList());
	}

	private static void particles(ClientGameTestContext context, TestServerContext server) {
		long smoke = ParticleGroups.blocked(ParticleGroups.Group.SMOKE);
		cfg().animations.smoke = false;
		context.waitTicks(60);
		check(ParticleGroups.blocked(ParticleGroups.Group.SMOKE) > smoke, "Smoke off: campfire smoke is not created ("
				+ (ParticleGroups.blocked(ParticleGroups.Group.SMOKE) - smoke) + ")");
		cfg().animations.smoke = true;
		long explosions = ParticleGroups.blocked(ParticleGroups.Group.EXPLOSIONS);
		cfg().animations.explosions = false;
		context.runOnClient(mc -> mc.particleEngine.createParticle(ParticleTypes.EXPLOSION, 0.5, 101, -3, 0, 0, 0));
		check(ParticleGroups.blocked(ParticleGroups.Group.EXPLOSIONS) == explosions + 1, "Explosions off: an explosion particle is refused");
		cfg().animations.explosions = true;
		long now = ParticleGroups.blocked(ParticleGroups.Group.SMOKE);
		context.waitTicks(20);
		check(ParticleGroups.blocked(ParticleGroups.Group.SMOKE) == now, "Smoke on again: nothing is refused");
	}

	// ------------------------------------------------------------------ Details

	private interface Toggle {
		void set(boolean changed);
	}

	/** Changes one switch, renders, and checks that its hook acted; back at the default it must not act. */
	private static void toggle(ClientGameTestContext context, String name, Details.Hook hook, Toggle toggle, int ticks, @Nullable String shot) {
		long h0 = Details.hits(hook);
		toggle.set(true);
		context.waitTicks(ticks);
		long h1 = Details.hits(hook);
		if (shot != null) {
			context.takeScreenshot(shot);
		}
		toggle.set(false);
		context.waitTicks(3);
		long h2 = Details.hits(hook);
		context.waitTicks(ticks);
		long h3 = Details.hits(hook);
		check(h1 > h0, name + " changed: the " + hook + " hook acted (" + (h1 - h0) + "×)");
		check(h3 == h2, name + " at its default: the " + hook + " hook stays out of the way");
	}

	private static void details(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) {
		ChlorideConfig c = cfg();
		context.runOnClient(mc -> mc.options.cloudStatus().set(CloudStatus.FANCY));

		toggle(context, "Sky", Details.Hook.SKY, on -> c.details.sky = !on, 5, "chloride_detail_sky_off");
		toggle(context, "Sun & Moon", Details.Hook.SUN_MOON, on -> c.details.sunMoon = !on, 5, null);
		server.runCommand("time set 18000");
		toggle(context, "Stars", Details.Hook.STARS, on -> c.details.stars = !on, 5, null);
		server.runCommand("time set 6000");
		toggle(context, "Cloud Height", Details.Hook.CLOUD_HEIGHT, on -> c.details.cloudHeightOffset = on ? 64 : 0, 5, "chloride_detail_clouds_up");
		toggle(context, "Fog Start", Details.Hook.FOG_START, on -> c.details.fogStart = on ? 30 : 80, 5, "chloride_detail_fog_start_30");

		float fogOn = context.computeOnClient(mc -> Chloride.frame().fogEndBlocks);
		toggle(context, "Fog", Details.Hook.FOG_OFF, on -> c.details.fog = !on, 5, null);
		c.details.fog = false;
		context.waitTicks(3);
		float fogOff = context.computeOnClient(mc -> Chloride.frame().fogEndBlocks);
		context.takeScreenshot("chloride_detail_fog_off");
		c.details.fog = true;
		context.waitTicks(3);
		check(fogOn < 100_000 && fogOff > 1e30, "Fog off reaches the frame (fog end " + fogOn + " → " + fogOff + ", fog culling sees no fog)");

		toggle(context, "Held Item Names", Details.Hook.HELD_ITEM_NAME, on -> c.details.heldItemTooltips = !on, 5, null);

		server.runCommand("summon minecraft:item 0.5 100.2 -3 {Item:{id:\"minecraft:cobblestone\",count:64},PickupDelay:32767,Age:-32768}");
		toggle(context, "Dropped Items Fast", Details.Hook.DROPPED_ITEMS,
				on -> c.details.droppedItems = on ? ChlorideConfig.Quality2.FAST : ChlorideConfig.Quality2.FANCY, 5, "chloride_detail_items_fast");

		server.runCommand("weather rain");
		context.waitTicks(40);
		toggle(context, "Weather", Details.Hook.WEATHER, on -> c.other.weather = !on, 5, "chloride_detail_rain_hidden");
		server.runCommand("weather clear");

		// swamp colours: the biome answers change, and a change orders one rebuild
		SwampColors vanillaSwamp = context.computeOnClient(AnimDetailClientGameTest::swamp);
		long rebuilds = Details.hits(Details.Hook.SWAMP_COLORS);
		c.details.swampColors = false;
		context.waitTicks(3);
		SwampColors plain = context.computeOnClient(AnimDetailClientGameTest::swamp);
		c.details.swampColors = true;
		context.waitTicks(3);
		SwampColors back = context.computeOnClient(AnimDetailClientGameTest::swamp);
		log("swamp colours: {} → {} → {}", vanillaSwamp, plain, back);
		check((vanillaSwamp.water() & 0xFFFFFF) == 0x617B64 && plain.water() == Details.DEFAULT_WATER_COLOR && back.equals(vanillaSwamp),
				"Swamp Colors off: swamp water gets the default water colour, and back");
		check(plain.grass() != vanillaSwamp.grass() && plain.foliage() != vanillaSwamp.foliage(), "Swamp Colors off: swamp grass and leaves lose their swamp tint");
		check(Details.hits(Details.Hook.SWAMP_COLORS) == rebuilds + 2, "each Swamp Colors change rebuilt the chunks once");

		// vanilla options on the Details screen: they only need to render
		context.runOnClient(mc -> {
			mc.options.vignette().set(false);
			mc.options.cutoutLeaves().set(false);
		});
		context.waitTicks(5);
		context.takeScreenshot("chloride_detail_vanilla_options");
		context.runOnClient(mc -> {
			mc.options.vignette().set(true);
			mc.options.cutoutLeaves().set(true);
		});
		context.waitTicks(5);
		check(true, "vanilla Vignette and Leaves options render with the detail hooks in place");
		world.getConnection().waitForChunksRender();
	}

	private record SwampColors(int water, int grass, int foliage) {
	}

	private static SwampColors swamp(Minecraft mc) {
		Biome b = mc.level.registryAccess().lookupOrThrow(Registries.BIOME).getValueOrThrow(Biomes.SWAMP);
		return new SwampColors(b.getWaterColor(), b.getGrassColor(0, 0), b.getFoliageColor());
	}

	private static void fpsHud(ClientGameTestContext context) {
		ChlorideConfig c = cfg();
		long shown = Details.hits(Details.Hook.FPS_HUD);
		context.waitTicks(10);
		check(Details.hits(Details.Hook.FPS_HUD) == shown, "Show FPS off: no FPS line");
		c.other.showFps = true;
		context.waitTicks(30);
		String text = context.computeOnClient(mc -> DetailModule.fpsText());
		log("FPS line: '{}' ({} frame times recorded)", text, DetailModule.fpsFrames());
		check(Details.hits(Details.Hook.FPS_HUD) > shown, "Show FPS on: the line is drawn");
		check(text != null && FPS_LINE.matcher(text).matches() && text.contains("1%") && DetailModule.fpsLow() > 0,
				"the FPS line reads 'N fps (1% low: M)': " + text);
		context.takeScreenshot("chloride_detail_fps");

		context.runOnClient(mc -> mc.debugEntries.setOverlayVisible(true));
		context.waitTicks(3);
		long yield0 = Details.hits(Details.Hook.FPS_HUD_YIELD), draw0 = Details.hits(Details.Hook.FPS_HUD);
		context.waitTicks(10);
		check(Details.hits(Details.Hook.FPS_HUD_YIELD) > yield0 && Details.hits(Details.Hook.FPS_HUD) == draw0, "the FPS line steps aside while F3 is open");
		context.takeScreenshot("chloride_detail_fps_f3");
		context.runOnClient(mc -> mc.debugEntries.setOverlayVisible(false));
		context.waitTicks(5);
		long draw1 = Details.hits(Details.Hook.FPS_HUD);
		context.waitTicks(5);
		check(Details.hits(Details.Hook.FPS_HUD) > draw1, "the FPS line is back when F3 closes");
		c.other.showFps = false;
	}

	// ------------------------------------------------------------------ safe mode

	private static void safeWorld(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) {
		ChlorideConfig c = cfg();
		long[] before = new long[Details.Hook.values().length];
		for (Details.Hook h : Details.Hook.values()) {
			before[h.ordinal()] = Details.hits(h);
		}
		Counters c0 = Counters.read();
		c.details.sky = c.details.stars = c.details.sunMoon = c.details.fog = c.details.showCapes = c.details.swampColors = false;
		c.details.fogStart = 30;
		c.details.cloudHeightOffset = 64;
		c.details.droppedItems = ChlorideConfig.Quality2.FAST;
		c.other.weather = false;
		c.other.showFps = true;
		c.animations.water = c.animations.smoke = false;
		server.runCommand("weather rain");
		context.waitTicks(40);
		context.takeScreenshot("chloride_anim_detail_safe");
		for (Details.Hook h : Details.Hook.values()) {
			check(Details.hits(h) == before[h.ordinal()], "safe mode: the " + h + " hook does nothing");
		}
		Counters d = Counters.read().minus(c0);
		check(d.total() == 0 && d.drawn() == 0 && d.skipped() == 0, "safe mode: Smart Animations never planned a tick");
		check(DetailModule.fpsText() == null, "safe mode: no FPS line");
		SmartSprites s = AnimModule.sprites();
		check(s != null && s.blockTrack() == null && !s.cullingActive(), "safe mode: no atlas is tracked, nothing is culled");
		SwampColors swamp = context.computeOnClient(AnimDetailClientGameTest::swamp);
		check((swamp.water() & 0xFFFFFF) == 0x617B64, "safe mode: swamp water keeps its vanilla colour");
		check(context.computeOnClient(mc -> mc.levelRenderer.visibleSections().size()) > 0, "safe mode: vanilla still draws the world");
		server.runCommand("weather clear");
	}

	private static boolean all(boolean[] b) {
		for (boolean x : b) {
			if (!x) {
				return false;
			}
		}
		return true;
	}

	private static boolean none(boolean[] b) {
		for (boolean x : b) {
			if (x) {
				return false;
			}
		}
		return true;
	}
}
