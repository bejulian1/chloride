package no.chloride.test;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.FrameInfo;
import no.chloride.core.MeshMeta;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleId;
import no.chloride.core.SectionSlots;
import no.chloride.core.VisibleSet;
import no.chloride.core.impl.CoreRuntime;
import no.chloride.core.impl.Fallbacks;
import no.chloride.graph.BfsVisibility;
import no.chloride.graph.Culling;
import no.chloride.graph.GraphHooks;
import no.chloride.graph.GraphModule;
import no.chloride.graph.mixin.FrustumAccessor;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * A2 – graph (phase 2: Chloride's own visibility graph), in a real (normal-preset) world, headless:
 * <ul>
 * <li><b>0 holes</b>, judged without vanilla's list: from many positions and angles (level, up, down, a 180° turn,
 * walking, a carved tunnel and shaft, above and below the world, a teleport, exactly on a section corner) a ray-cast
 * fasit across the whole view must find every hit section in the set, and every section with geometry in the frustum
 * that is <em>not</em> in the set is probed with 64 more rays – none may reach it. The only excuse is a ray whose way
 * leads through a section vanilla never built;</li>
 * <li>the graph's picture of the world (uncompiled / air / compiled, connectivity, geometry, block entities) equals the
 * real section meshes; face masks follow docs/02 kap. 10.4; the order is front to back; {@code isSectionDrawn} agrees;</li>
 * <li>the cache and the version: a still camera costs nothing; turning never runs the search and moves the version
 * exactly when the drawn set changes; a new camera section runs one search;</li>
 * <li>the cut (phase 2.5): every frame of a turning or moving camera is cut to the view from the eye and to the fog at
 * the camera's position – against a per-section box fasit no section in the view is missing, none lies further outside
 * it than the margin and none is fully fogged; the set is no larger than phase 1's (vanilla's list, tightened);</li>
 * <li>block entities: the list handed to vanilla's extract holds exactly the sections vanilla's own loop would do
 * something for – chest, sign, banner, a chest floating in an otherwise empty section;</li>
 * <li>the switches (Chunk Culling off = vanilla's list unchanged), fog, render distance;</li>
 * <li>allocation and speed: 0 bytes per cached update, per frustum/fog pass and per full search; times in the log.</li>
 * </ul>
 * In safe mode ({@code tools/kjor.sh safe}) graph installs nothing and core's vanilla mirror answers.
 * {@code -Pchloride.graphBenchRd=N} sets the render distance of the last measurement (default 12).
 */
public final class GraphClientGameTest implements FabricClientGameTest {
	private static final long SEED = 2_026_120_6L;
	private static final int RENDER_DISTANCE = 6;
	private static final int SMALL_RENDER_DISTANCE = 3;
	/** Normal-world generation on a shared machine can lag the server by half a minute. */
	private static final int CHUNK_TIMEOUT = 20 * 60 * 5;
	private static final Direction[] DIRS = Direction.values();
	private static int checks;
	private static int retries;
	/** The server sends a round area (its view distance equals the client's render distance): see {@link #settle}. */
	private static boolean roundArea;

	private static void log(String m, Object... a) {
		ChlorideConfig.LOG.info("[Chloride graph test] " + m, a);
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
		checks = 0;
		retries = 0;
		roundArea = false;
		if (safe) {
			safeMode(context);
		} else {
			full(context);
		}
		log("{} checks passed", checks);
	}

	// ------------------------------------------------------------------ safe mode

	private static void safeMode(ClientGameTestContext context) {
		check(GraphModule.active() == null, "safe mode: graph installed no visibility engine");
		check(!MixinGate.mixinsApplied(ModuleId.GRAPH), "safe mode: graph's mixins are not in the game");
		check(Chloride.visibility() instanceof Fallbacks.VanillaVisibility, "safe mode: Chloride.visibility() is core's vanilla mirror");
		check(!Chloride.features().on(Feature.FOG_CULLING) && !Chloride.features().on(Feature.OWN_GRAPH), "safe mode: graph's features are off");
		Map<String, Long> before = Chloride.stats().snapshot();
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			context.waitTicks(10);
			int vanilla = context.computeOnClient(mc -> mc.levelRenderer.visibleSections().size());
			check(vanilla > 0, "safe mode: vanilla draws sections (" + vanilla + ")");
			boolean same = context.computeOnClient(mc -> GraphHooks.blockEntitySections(mc.levelRenderer.visibleSections()) == mc.levelRenderer.visibleSections());
			check(same, "safe mode: the block-entity hook hands vanilla's own list back");
		}
		Map<String, Long> after = Chloride.stats().snapshot();
		for (String id : List.of("graph.visible", "graph.recomputes", "graph.cache.hits", "graph.rebuilds", "graph.update.nanos.count", "graph.nanos.count")) {
			check(after.getOrDefault(id, 0L).equals(before.getOrDefault(id, 0L)), "safe mode: " + id + " did not move");
		}
	}

	// ------------------------------------------------------------------ the full run

	private static void full(ClientGameTestContext context) {
		BfsVisibility v = GraphModule.active();
		check(v != null && MixinGate.mixinsApplied(ModuleId.GRAPH), "graph is installed and its mixins are applied");
		check(Chloride.visibility() == v, "Chloride.visibility() is graph's BfsVisibility");
		check("graph".equals(CoreRuntime.services().get("Visibility")), "the service registry names graph as provider: " + CoreRuntime.services());
		pureGeometry();

		ChlorideConfig.Performance perf = ChlorideConfig.get().performance;
		boolean chunkCulling = perf.chunkCulling, fogCulling = perf.fogCulling;
		perf.chunkCulling = true;
		perf.fogCulling = true;
		context.runOnClient(mc -> {
			mc.options.renderDistance().set(RENDER_DISTANCE);
			mc.options.simulationDistance().set(5);
			mc.options.fov().set(70);
			mc.options.bobView().set(false);
		});
		List<Result> results = new ArrayList<>();
		Map<String, Long> statsBefore = Chloride.stats().snapshot();
		try (TestSingleplayerContext sp = context.worldBuilder().setUseConsistentSettings(false).adjustSettings(GraphClientGameTest::normalWorld).create()) {
			TestServerContext server = sp.getServer();
			server.runCommand("gamemode spectator @a");
			server.runCommand("time set 6000");
			server.runCommand("weather clear");
			BlockPos base = server.computeOnServer(srv -> {
				ServerLevel l = srv.overworld();
				BlockPos o = l.getRespawnData().pos();
				return new BlockPos(o.getX(), l.getHeight(Heightmap.Types.MOTION_BLOCKING, o.getX(), o.getZ()), o.getZ());
			});
			log("base position {}", base);
			double bx = base.getX() + 0.5, by = base.getY() + 24.0, bz = base.getZ() + 0.5;

			// -- positions and angles
			results.add(pose(context, sp, "spawn north", bx, by, bz, 180, 10));
			results.add(pose(context, sp, "spawn east down", bx, by, bz, -90, 35));
			results.add(pose(context, sp, "spawn west sky", bx, by, bz, 90, -25));
			results.add(pose(context, sp, "spawn south level", bx, by, bz, 0, 0));
			results.add(pose(context, sp, "straight down", bx, by, bz, 0, 89));
			results.add(pose(context, sp, "straight up", bx, base.getY() + 2.0, bz, 0, -89));
			results.add(pose(context, sp, "low over ground", bx + 40, base.getY() + 3.0, bz + 40, 45, 5));
			results.add(pose(context, sp, "up a slope", bx + 40, base.getY() + 3.0, bz + 40, -135, -30));
			results.add(pose(context, sp, "inside the ground", bx, 10.5, bz, 30, 0));
			results.add(pose(context, sp, "on a section corner", Math.floor(bx / 16) * 16, Math.floor(by / 16) * 16, Math.floor(bz / 16) * 16, 45, 20));
			results.add(pose(context, sp, "on a section corner, other way", Math.floor(bx / 16) * 16, Math.floor(by / 16) * 16, Math.floor(bz / 16) * 16, -135, -10));

			// -- a 180° turn: right in the very next frames, and again when vanilla has built what is now ahead
			place(context, sp, bx, by, bz, 180, 10);
			settle(context, sp);
			long fullBeforeTurn = context.computeOnClient(mc -> v.fullRebuilds());
			context.runOnClient(mc -> turn(mc.player, 180F, 0));
			context.waitTicks(2);
			results.add(compared(context, sp, "180° turn, at once"));
			check(context.computeOnClient(mc -> v.fullRebuilds()) == fullBeforeTurn, "a 180° turn does not run the search");
			settle(context, sp);
			results.add(compared(context, sp, "180° turn, settled"));

			// -- walking: 8 steps of 9.7 blocks, diagonal, each compared
			place(context, sp, bx, base.getY() + 6.0, bz, -45, 10);
			settle(context, sp);
			for (int i = 1; i <= 8; i++) {
				context.runOnClient(mc -> step(mc.player, 6.9, 0.4, -6.9));
				settle(context, sp);
				results.add(compared(context, sp, "walk step " + i));
			}

			// -- above the geometry, above the world, below the world
			results.add(pose(context, sp, "high above the ground", bx, base.getY() + 78.0, bz, 30, 60));
			results.add(pose(context, sp, "high above, level", bx, base.getY() + 78.0, bz, -120, 5));
			results.add(pose(context, sp, "above the build limit", bx, 335.0, bz, 0, 80));
			results.add(pose(context, sp, "below the world", bx, -74.0, bz, 60, -70));

			// -- teleport
			results.add(pose(context, sp, "teleport far away", bx + 400, by + 40, bz - 300, 135, 30));
			results.add(pose(context, sp, "teleport back", bx, by, bz, 180, 10));

			// -- under ground: a carved tunnel with a corner, then a shaft to the surface, then the shaft sealed
			cave(context, sp, v, base, results);

			// -- back to spawn for the cache and switch tests
			results.add(pose(context, sp, "home", bx, by, bz, 180, 10));
			cache(context, sp, v, bx, by, bz);
			if (BfsVisibility.guardBand()) {
				guardBand(context, v);
			} else {
				exactCut(context, v);
				turnedPicture(context, v);
			}
			blockChanges(context, sp, v, bx, by, bz);
			blockEntities(context, sp, v, perf, bx, by, bz);
			switches(context, sp, v, perf);
			fog(context, sp, v, bx, by, bz);
			place(context, sp, bx, by, bz, 180, 10);
			settle(context, sp);
			measure(context, v, "render distance " + RENDER_DISTANCE);
			renderDistance(context, sp, v);
			statsAndDebug(context, v, statsBefore);
			context.takeScreenshot("chloride_graph_world");

			// -- the render distance raised in the same session: every horizon section in view is built and drawn
			renderDistanceRise(context, sp, v, bx, base.getY() + 20.0, bz);

			// -- a larger render distance: 0 holes again, and the times that matter in flight
			int benchRd = Integer.getInteger("chloride.graphBenchRd", 12);
			context.runOnClient(mc -> {
				mc.options.renderDistance().set(benchRd);
				// the server sends each player min(its view distance, the distance the client last asked for): ask
				mc.options.broadcastOptions();
			});
			roundArea = true;
			results.add(pose(context, sp, "render distance " + benchRd + ", flight height", bx, base.getY() + 60.0, bz, 180, 25));
			results.add(pose(context, sp, "render distance " + benchRd + ", near the ground", bx, base.getY() + 4.0, bz, 60, 0));
			place(context, sp, bx, base.getY() + 60.0, bz, 180, 25);
			settle(context, sp);
			measure(context, v, "render distance " + benchRd);
		} finally {
			perf.chunkCulling = chunkCulling;
			perf.fogCulling = fogCulling;
		}

		int mine = 0, vanilla = 0, needed = 0, tighter = 0, extra = 0, extraSeen = 0, rays = 0, hits = 0, probed = 0, probeRays = 0, unbuilt = 0, own = 0, occluded = 0;
		int ownMine = 0, ownPhase1 = 0, ownVanilla = 0, fogCulled = 0;
		for (Result r : results) {
			if (r.mode == BfsVisibility.MODE_GRAPH) {
				ownMine += r.mine;
				ownPhase1 += r.phase1;
				ownVanilla += r.vanillaGeometry;
				fogCulled += r.fogCulled;
			}
			mine += r.mine;
			vanilla += r.vanillaGeometry;
			needed += r.needed;
			tighter += r.vanillaOnly;
			extra += r.extra;
			extraSeen += r.extraSeen;
			rays += r.rays;
			hits += r.rayNeeded;
			probed += r.probed;
			probeRays += r.probed * PROBE_RAYS;
			unbuilt += r.rayUnbuilt + r.probeUnbuilt;
			occluded += r.occluded;
			if (r.mode == BfsVisibility.MODE_GRAPH) {
				own++;
			}
		}
		log("SUMMARY: {} poses ({} answered by the own graph) · 0 holes: {} view rays hit {} drawn sections, {} sections outside the set probed with {} rays · "
				+ "Chloride draws {} sections where vanilla's list has {} with geometry ({} of them in the exact frustum; {} of those dropped as occluded, {} drawn that "
				+ "vanilla's list lacks, {} of which a ray does reach) · {} sections occluded in all · {} rays excused (way through unbuilt sections) · {} retries",
				results.size(), own, rays, hits, probed, probeRays, mine, vanilla, needed, tighter, extra, extraSeen, occluded, unbuilt, retries);
		log("SECTIONS DRAWN over the {} poses the own graph answered: Chloride {} · phase 1 (vanilla's list without empty and fully fogged sections) {} · vanilla {} "
				+ "→ {} % of phase 1, {} % of vanilla · {} sections in view dropped as fully fogged", own, ownMine, ownPhase1, ownVanilla,
				String.format(Locale.ROOT, "%.1f", 100.0 * ownMine / Math.max(1, ownPhase1)), String.format(Locale.ROOT, "%.1f", 100.0 * ownMine / Math.max(1, ownVanilla)),
				fogCulled);
		if (!BfsVisibility.guardBand()) {
			check(ownMine <= ownPhase1 && ownMine <= ownVanilla, "over all poses the own graph draws no more sections than phase 1 and than vanilla (" + ownMine + " ≤ "
					+ ownPhase1 + " ≤ " + ownVanilla + ")");
		}
	}

	private static void normalWorld(WorldCreationUiState state) {
		for (WorldCreationUiState.WorldTypeEntry entry : state.getNormalPresetList()) {
			if (entry.preset() != null && entry.preset().is(WorldPresets.NORMAL)) {
				state.setWorldType(entry);
			}
		}
		if (state.getWorldType().preset() == null || !state.getWorldType().preset().is(WorldPresets.NORMAL)) {
			state.getSettings().worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).get(WorldPresets.NORMAL)
					.ifPresent(h -> state.setWorldType(new WorldCreationUiState.WorldTypeEntry(h)));
		}
		state.setSeed(Long.toString(SEED));
		state.getGameRules().set(GameRules.ADVANCE_TIME, false, null);
		state.getGameRules().set(GameRules.ADVANCE_WEATHER, false, null);
		state.getGameRules().set(GameRules.SPAWN_MOBS, false, null);
	}

	// ------------------------------------------------------------------ pure geometry

	private static void pureGeometry() {
		byte inside = Culling.faceMask(8, 8, 8, 0, 0, 0);
		check(inside == MeshMeta.ALL_FACES, "camera inside a section: every bucket may face it");
		byte west = Culling.faceMask(-5, 8, 8, 0, 0, 0);
		check((west & (1 << MeshMeta.WEST)) != 0 && (west & (1 << MeshMeta.EAST)) == 0 && (west & (1 << MeshMeta.UNASSIGNED)) != 0,
				"camera west of a section: WEST bucket yes, EAST no, UNASSIGNED always");
		byte above = Culling.faceMask(8, 40, 8, 0, 0, 0);
		check((above & (1 << MeshMeta.UP)) != 0 && (above & (1 << MeshMeta.DOWN)) == 0, "camera above: UP yes, DOWN no");
		byte edge = Culling.faceMask(16, 8, 8, 0, 0, 0);
		check((edge & (1 << MeshMeta.WEST)) == 0 && (edge & (1 << MeshMeta.EAST)) != 0, "camera exactly on the +X border: WEST no (camX < ox+16 is false)");
		check(!Culling.fullyFogged(0, 0, 0, 11, 0, 0, 10), "a section 11 blocks away is not fogged at fog end 10 + margin 2");
		check(Culling.fullyFogged(0, 0, 0, 13, 0, 0, 10), "a section 13 blocks away is fogged at fog end 10 + margin 2");
		check(!Culling.fullyFogged(0, 70, 0, 0, 0, 0, 60), "54 blocks straight down is not fogged at 60");
		check(Culling.fullyFogged(0, 90, 0, 0, 0, 0, 60), "74 blocks straight down is fogged at 60 (cylindrical |y|)");
		double none = Culling.fogLimit(0), ten = Culling.fogLimit(10);
		check(none == Double.POSITIVE_INFINITY && Culling.fogLimit(Float.MAX_VALUE) > 1e30 && ten == 12.0, "fog limits: no fog is infinitely far, 10 → 12 with the margin");
		check(!Culling.fogged(0, 0, 0, 11, 0, 0, ten, none) && Culling.fogged(0, 0, 0, 13, 0, 0, ten, none), "render-distance fog: cylindrical, 11 no, 13 yes");
		// 10 blocks out and 10 up: cylindrical 10 (inside 12), spherical 14.1 (outside 12)
		check(!Culling.fogged(0, 0, 0, 10, 10, 0, ten, none) && Culling.fogged(0, 0, 0, 10, 10, 0, none, ten), "environmental fog is spherical: a diagonal section is dropped earlier");
		check(!Culling.fogged(0, 0, 0, 500, 500, 500, none, none), "no fog: nothing is dropped");
	}

	// ------------------------------------------------------------------ one pose = one full comparison

	private static final int PROBE_RAYS = 64;

	/**
	 * {@code phase1}: what phase 1 drew of the same frame – vanilla's list (cut to vanilla's backed-off frustum), without
	 * the sections that have no geometry or are fully fogged. {@code loose}: members of the own graph's set whose box,
	 * grown by the view margin, lies outside the exact cull frustum (-1 when the set was not cut to the eye's view).
	 */
	private record Result(String name, int mode, int mine, int vanilla, int vanillaGeometry, int phase1, int needed, int vanillaOnly, int extra, int extraSeen, int rays,
			int rayNeeded, int rayMissing, int rayUnbuilt, int rayOutOfRange, int probed, int probeVisible, int probeUnbuilt, int badMask, int duplicates, int noGeometry,
			int orderWrong, int drawnWrong, int mirrorWrong, int loose, int total, int occluded, int frustumCulled, int fogCulled, int version, String firstHole) {
		boolean clean() {
			return rayMissing == 0 && probeVisible == 0 && badMask == 0 && duplicates == 0 && noGeometry == 0 && orderWrong == 0 && drawnWrong == 0
					&& mirrorWrong == 0 && loose <= 0 && (mode == BfsVisibility.MODE_GRAPH || vanillaOnly == 0);
		}
	}

	private static void place(ClientGameTestContext context, TestSingleplayerContext sp, double x, double y, double z, float yaw, float pitch) {
		sp.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.3f %.3f %.3f %.2f %.2f", x, y, z, yaw, pitch));
		sp.getConnection().waitForClientboundPackets();
		context.runOnClient(mc -> {
			LocalPlayer p = mc.player;
			p.snapTo(x, y, z, yaw, pitch);
			p.setOldPosAndRot();
		});
	}

	private static void settle(ClientGameTestContext context, TestSingleplayerContext sp) {
		context.waitTicks(3);
		if (roundArea) {
			// Fabric's waitForChunksRender waits for the whole render-distance square; once the server's view distance
			// equals the client's the server sends a round area and it never returns. Wait for the chunk count to stand
			// still with an empty build queue instead.
			int last = -1, quiet = 0;
			for (int i = 0; i < CHUNK_TIMEOUT / 10 && quiet < 6; i++) {
				context.waitTicks(10);
				int now = context.computeOnClient(mc -> {
					int rd = mc.options.getEffectiveRenderDistance();
					int loaded = mc.level.getChunkSource().getLoadedChunksCount();
					// the round area the server sends holds a little more than π·rd² chunks
					return mc.levelRenderer.hasRenderedAllSections() && loaded >= (int) (Math.PI * rd * rd) ? loaded : -2 - loaded;
				});
				quiet = now == last && now >= 0 ? quiet + 1 : 0;
				last = now;
				if (i % 30 == 29) {
					log("waiting for the world: {} chunks loaded", now >= 0 ? now : -2 - now);
				}
			}
			check(quiet >= 6, "the world around the camera is loaded and built (" + last + " chunks)");
		} else {
			sp.getConnection().waitForChunksRender(CHUNK_TIMEOUT);
		}
		context.waitFor(mc -> mc.levelRenderer.hasRenderedAllSections(), CHUNK_TIMEOUT);
		context.waitTicks(4);
		vanillaSettled(context);
	}

	/**
	 * Graph starts vanilla's search over once new sections stop arriving ({@code BfsVisibility.refreshVanillaSearch});
	 * whatever that search finds is built after it. Waits until no such restart is pending and what it found is built –
	 * only then is the world as settled as a still camera expects it.
	 */
	private static void vanillaSettled(ClientGameTestContext context) {
		BfsVisibility v = GraphModule.active();
		if (v == null) {
			return;
		}
		for (int round = 0; round < 20; round++) {
			context.waitFor(mc -> !v.vanillaRefreshPending() && mc.levelRenderer.hasRenderedAllSections(), CHUNK_TIMEOUT);
			// vanilla's search runs on its background thread, its list is read, anything new it lists is built
			context.waitTicks(10);
			if (context.computeOnClient(mc -> !v.vanillaRefreshPending() && mc.levelRenderer.hasRenderedAllSections())) {
				return;
			}
		}
	}

	private static Result pose(ClientGameTestContext context, TestSingleplayerContext sp, String name, double x, double y, double z, float yaw, float pitch) {
		place(context, sp, x, y, z, yaw, pitch);
		settle(context, sp);
		return compared(context, sp, name);
	}

	/**
	 * Compares and asserts. Vanilla's own search runs on another thread and may mark a section empty or publish a mesh
	 * while the comparison reads the world; a comparison that is not clean is therefore repeated once after a short
	 * wait – a real hole stays, a race does not. Retries are counted and logged.
	 */
	private static Result compared(ClientGameTestContext context, TestSingleplayerContext sp, String name) {
		Result r = context.computeOnClient(mc -> compare(mc, name));
		if (!r.clean()) {
			log("pose {} not clean at first: {} – once more", name, r);
			retries++;
			context.waitTicks(6);
			r = context.computeOnClient(mc -> compare(mc, name));
		}
		log("pose {}: {}", name, r);
		assertClean(r);
		return r;
	}

	private static void assertClean(Result r) {
		String mode = r.mode == BfsVisibility.MODE_GRAPH ? "own graph" : r.mode == BfsVisibility.MODE_TIGHT ? "vanilla list, tightened" : "vanilla list";
		check(r.rayMissing == 0, r.name + " [" + mode + "]: 0 holes in the ray-cast fasit (" + r.rayNeeded + " hits on drawn sections by " + r.rays + " rays)"
				+ (r.rayMissing == 0 ? "" : " – first hole " + r.firstHole));
		check(r.probeVisible == 0, r.name + ": 0 of " + r.probed + " sections outside the set can be reached by a ray (" + PROBE_RAYS + " rays each)"
				+ (r.probeVisible == 0 ? "" : " – first hole " + r.firstHole));
		if (r.mode != BfsVisibility.MODE_GRAPH) {
			check(r.vanillaOnly == 0, r.name + ": 0 missing sections against vanilla's list ∩ exact frustum (" + r.needed + " needed)");
		}
		check(r.duplicates == 0 && r.noGeometry == 0, r.name + ": no duplicates, every member has geometry");
		check(r.badMask == 0, r.name + ": every face mask follows kap. 10.4 and has UNASSIGNED");
		check(r.orderWrong == 0, r.name + ": front to back – no section comes after one it can hide");
		check(r.drawnWrong == 0, r.name + ": isSectionDrawn agrees with the set");
		check(r.mirrorWrong == 0, r.name + ": the graph's picture of every section equals its real mesh");
		if (r.mode == BfsVisibility.MODE_GRAPH && !BfsVisibility.guardBand()) {
			check(r.loose == 0, r.name + ": the set is cut to the view from the eye – no member lies further outside the cull frustum than the margin of "
					+ BfsVisibility.VIEW_MARGIN + " block (" + r.loose + " do)");
		}
	}

	private static void forEachSection(Minecraft mc, Consumer<SectionRenderDispatcher.RenderSection> each) {
		ViewArea area = mc.levelRenderer.viewArea();
		int vd = area.getViewDistance();
		SectionPos center = area.getCameraSectionPos();
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		for (int y = mc.level.getMinSectionY(); y <= mc.level.getMaxSectionY(); y++) {
			for (int dz = -vd; dz <= vd; dz++) {
				for (int dx = -vd; dx <= vd; dx++) {
					int x = center.x() + dx, z = center.z() + dz;
					p.set(x * 16 + 8, y * 16 + 8, z * 16 + 8);
					SectionRenderDispatcher.RenderSection rs = area.getRenderSectionAt(p);
					if (rs != null && rs.getSectionNode() == SectionPos.asLong(x, y, z)) {
						each.accept(rs);
					}
				}
			}
		}
	}

	/** Render thread, between two frames: Chloride's current set against a ray-cast fasit, vanilla's list and the real meshes. */
	private static Result compare(Minecraft mc, String name) {
		BfsVisibility v = GraphModule.active();
		// Vanilla uploads and publishes meshes after prepareChunkRenders (and worker-thread publications arrive at the next
		// frame start), so a mesh may have become drawable since the last frame's update. Deliver those events and ask for
		// the set of this same frame: only the section events can move it, so a stale cache would show up here as a hole.
		CoreRuntime.SECTIONS.drain();
		v.update(v.lastCamera(), Chloride.frame());
		int mode = v.lastMode();
		boolean own = mode == BfsVisibility.MODE_GRAPH;
		VisibleSet set = v.current();
		SectionSlots slots = Chloride.slots();
		LevelRenderer lr = mc.levelRenderer;
		Camera camera = mc.gameRenderer.mainCamera();
		Frustum frustum = camera.getCullFrustum();
		Vec3 cam = camera.position();
		CameraRenderState state = v.lastCamera();
		FogData fog = state == null ? null : state.fogData;
		boolean fogOn = Chloride.features().on(Feature.FOG_CULLING) && fog != null && fog.color.w >= 1.0F;
		double envEnd = fog == null ? Double.MAX_VALUE : positiveOrMax(fog.environmentalEnd);
		double rdEnd = fog == null ? Double.MAX_VALUE : positiveOrMax(fog.renderDistanceEnd);
		int vd = mc.options.getEffectiveRenderDistance();
		int csx = Mth.floor(cam.x) >> 4, csy = Mth.floor(cam.y) >> 4, csz = Mth.floor(cam.z) >> 4;
		int minSy = mc.level.getMinSectionY(), maxSy = mc.level.getMaxSectionY();
		double reach = (vd + 2) * 16.0 * 1.5;

		// -- every section of the view area: the graph's picture against the real mesh
		Int2ObjectOpenHashMap<SectionRenderDispatcher.RenderSection> bySlot = new Int2ObjectOpenHashMap<>();
		int[] mirror = new int[1];
		boolean checkMirror = Chloride.features().on(Feature.OWN_GRAPH);
		String[] firstHole = {""};
		forEachSection(mc, rs -> {
			bySlot.put(rs.index, rs);
			if (checkMirror && !mirrorMatches(v, rs)) {
				if (mirror[0]++ == 0) {
					firstHole[0] = "mirror of " + SectionPos.of(rs.getSectionNode()) + " flags " + v.mirrorFlags(rs.index);
				}
			}
		});
		// -- the set itself: duplicates, masks, order
		IntOpenHashSet mine = new IntOpenHashSet();
		int duplicates = 0, badMask = 0, orderWrong = 0, drawnWrong = 0;
		int n = set.count();
		int[] s = set.slots();
		byte[] masks = set.faceMasks();
		int[] ox = new int[n], oy = new int[n], oz = new int[n];
		for (int i = 0; i < n; i++) {
			if (!mine.add(s[i])) {
				duplicates++;
			}
			long node = slots.nodeOf(s[i]);
			ox[i] = SectionPos.x(node) - csx;
			oy[i] = SectionPos.y(node) - csy;
			oz[i] = SectionPos.z(node) - csz;
			byte want = Culling.faceMask(cam.x, cam.y, cam.z, slots.originX(s[i]), slots.originY(s[i]), slots.originZ(s[i]));
			if (masks[i] != want || (masks[i] & (1 << MeshMeta.UNASSIGNED)) == 0) {
				badMask++;
			}
			SectionRenderDispatcher.RenderSection member = bySlot.get(s[i]);
			if (v.isSectionDrawn(node) != (member != null && member.getSectionMesh().hasRenderableLayers())) {
				drawnWrong++;
			}
		}
		if (own) {
			for (int i = 0; i < n; i++) {
				for (int j = i + 1; j < n; j++) {
					// j is drawn after i: it must not lie between the camera and i on every axis
					if (between(ox[j], ox[i]) && between(oy[j], oy[i]) && between(oz[j], oz[i])) {
						orderWrong++;
					}
				}
			}
		}

		int noGeometry = 0;
		if (mode != BfsVisibility.MODE_VANILLA) {
			for (int i = 0; i < n; i++) {
				SectionRenderDispatcher.RenderSection rs = bySlot.get(s[i]);
				if (rs == null || !rs.getSectionMesh().hasRenderableLayers()) {
					noGeometry++;
				}
			}
		}

		// -- vanilla's list
		ObjectArrayList<SectionRenderDispatcher.RenderSection> list = lr.visibleSections();
		IntOpenHashSet vanilla = new IntOpenHashSet();
		int vanillaGeometry = 0, needed = 0, vanillaOnly = 0, phase1 = 0;
		double[] limits = fogLimits(state, Chloride.frame());
		for (SectionRenderDispatcher.RenderSection rs : list) {
			vanilla.add(rs.index);
			boolean geometry = rs.getSectionMesh().hasRenderableLayers();
			if (geometry) {
				vanillaGeometry++;
				long node = rs.getSectionNode();
				if (!Culling.fogged(cam.x, cam.y, cam.z, SectionPos.sectionToBlockCoord(SectionPos.x(node)), SectionPos.sectionToBlockCoord(SectionPos.y(node)),
						SectionPos.sectionToBlockCoord(SectionPos.z(node)), limits[0], limits[1])) {
					phase1++;
				}
			}
			AABB box = rs.getBoundingBox();
			if (geometry && frustum.isVisible(box) && !(fogOn && fogged(cam, box, envEnd, rdEnd))) {
				needed++;
				if (!mine.contains(rs.index)) {
					vanillaOnly++;
					if (!own && firstHole[0].isEmpty()) {
						firstHole[0] = "vanilla draws " + SectionPos.of(rs.getSectionNode());
					}
				}
			}
			if (!mine.contains(rs.index) && v.isSectionDrawn(rs.getSectionNode())) {
				drawnWrong++;
			}
		}
		int extra = 0, extraSeen = 0;
		for (int slot : mine) {
			if (!vanilla.contains(slot)) {
				extra++;
				SectionRenderDispatcher.RenderSection rs = bySlot.get(slot);
				if (own && rs != null && probe(mc, cam, rs, reach) != 0) {
					extraSeen++; // vanilla's list has a hole here, or lags behind
				}
			}
		}

		// -- the ray-cast fasit across the cull frustum
		Vector4f[] corners = frustum.getFrustumPoints();
		int gw = 128, gh = 72, rays = 0, rayNeeded = 0, rayMissing = 0, rayUnbuilt = 0, rayOutOfRange = 0;
		for (int gy = 0; gy < gh; gy++) {
			for (int gx = 0; gx < gw; gx++) {
				float u = (gx + 0.5F) / gw, w = (gy + 0.5F) / gh;
				Vector3f near = bilerp(corners, 0, u, w);
				Vector3f far = bilerp(corners, 4, u, w);
				Vector3f dir = far.sub(near).normalize();
				Vec3 to = cam.add(dir.x * reach, dir.y * reach, dir.z * reach);
				BlockHitResult hit = mc.level.clip(new ClipContext(cam, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, CollisionContext.empty()));
				rays++;
				if (hit.getType() != HitResult.Type.BLOCK) {
					continue;
				}
				SectionRenderDispatcher.RenderSection rs = lr.viewArea().getRenderSectionAt(hit.getBlockPos());
				if (rs == null || rs.getSectionNode() != SectionPos.asLong(hit.getBlockPos()) || !rs.getSectionMesh().hasRenderableLayers()) {
					continue;
				}
				Vec3 at = hit.getLocation();
				if (fogOn && foggedPoint(cam, at, envEnd, rdEnd)) {
					continue;
				}
				if (!inRange(rs.getSectionNode(), csx, csy, csz, vd, minSy, maxSy)) {
					rayOutOfRange++; // beyond what the render distance draws (vanilla's rule)
					continue;
				}
				if (mine.contains(rs.index)) {
					rayNeeded++;
					continue;
				}
				if (!own && !vanilla.contains(rs.index)) {
					rayUnbuilt++; // the fallbacks answer from vanilla's list, which lags behind – not theirs to add
					continue;
				}
				if (!wayBuilt(mc, cam, at)) {
					rayUnbuilt++;
					continue;
				}
				rayNeeded++;
				rayMissing++;
				if (firstHole[0].isEmpty()) {
					firstHole[0] = "view ray hits " + SectionPos.of(rs.getSectionNode()) + " at " + at;
				}
			}
		}

		// -- every section with geometry in the frustum that the own graph left out: can any ray reach it?
		int[] probe = new int[3];
		if (own) {
			forEachSection(mc, rs -> {
				if (mine.contains(rs.index) || !rs.getSectionMesh().hasRenderableLayers()) {
					return;
				}
				AABB box = rs.getBoundingBox();
				if (!frustum.isVisible(box) || (fogOn && fogged(cam, box, envEnd, rdEnd)) || !inRange(rs.getSectionNode(), csx, csy, csz, vd, minSy, maxSy)) {
					return;
				}
				probe[0]++;
				int seen = probe(mc, cam, rs, reach);
				if (seen == 1) {
					probe[1]++;
					if (firstHole[0].isEmpty()) {
						firstHole[0] = "a ray reaches " + SectionPos.of(rs.getSectionNode()) + " (reachable=" + v.reachable(rs.index) + ")";
					}
				} else if (seen == 2) {
					probe[2]++;
				}
			});
		}
		// -- the cut: no member further outside the cull frustum than the margin
		int loose = -1;
		if (own && v.lastViewExact() && v.lastViewTurn() == 0) {
			loose = 0;
			double grow = v.lastViewMargin() + 0.25;
			for (int i = 0; i < n; i++) {
				int x0 = slots.originX(s[i]), y0 = slots.originY(s[i]), z0 = slots.originZ(s[i]);
				if (!frustum.isVisible(new AABB(x0 - grow, y0 - grow, z0 - grow, x0 + 16 + grow, y0 + 16 + grow, z0 + 16 + grow))) {
					loose++;
				}
			}
		}
		return new Result(name, mode, n, list.size(), vanillaGeometry, phase1, needed, vanillaOnly, extra, extraSeen, rays, rayNeeded, rayMissing, rayUnbuilt,
				rayOutOfRange, probe[0], probe[1], probe[2], badMask, duplicates, noGeometry, orderWrong, drawnWrong, mirror[0], loose, v.lastTotal(), v.lastOccluded(),
				v.lastFrustumCulled(), v.lastFogCulled(), set.version(), firstHole[0]);
	}

	/** The fog limits graph culls by for this camera: {cylindrical (render distance), spherical (environment)}, infinite when fog culling does not apply. */
	private static double[] fogLimits(CameraRenderState state, FrameInfo frame) {
		FogData fog = state == null ? null : state.fogData;
		if (state == null || !state.initialized || !Chloride.features().on(Feature.FOG_CULLING) || fog == null || !(frame.fogEndBlocks < Float.MAX_VALUE)
				|| !(fog.color.w >= 1.0F)) {
			return new double[] {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
		}
		return new double[] {Culling.fogLimit(fog.renderDistanceEnd), Culling.fogLimit(fog.environmentalEnd)};
	}

	/**
	 * A per-section box fasit of the own graph's current set for camera {@code c} (the camera of the last {@code update}):
	 * {@code needed} sections the search can see, with geometry, whose box touches the exact cull frustum and is not fully
	 * fogged – {@code missing} of them are not in the set (a hole); {@code loose} members lie further outside the frustum
	 * than the view margin, are fully fogged or are not such sections at all; {@code fogInView} sections in the frustum
	 * are fully fogged ({@code fogNear}: in the frustum grown by the margin – graph's own count lies between the two);
	 * {@code backedOff} is what the cut to vanilla's backed-off frustum (phase 1 and 2) would hold.
	 */
	private record Cut(int drawn, int needed, int missing, int loose, int fogInView, int fogNear, int backedOff) {
		boolean fogCountFits(int counted) {
			return counted >= fogInView && counted <= fogNear;
		}
	}

	private static Cut cut(BfsVisibility v, CameraRenderState c, FrameInfo frame) {
		SectionSlots slots = Chloride.slots();
		VisibleSet set = v.current();
		IntOpenHashSet mine = new IntOpenHashSet(set.slots(), 0, set.count());
		double[] limits = fogLimits(c, frame);
		Frustum eye = c.cullFrustum, backed = new Frustum(eye).offsetToFullyIncludeCameraCube(Culling.CAMERA_CUBE);
		double cx = c.pos.x, cy = c.pos.y, cz = c.pos.z;
		int needed = 0, missing = 0, loose = 0, fogInView = 0, fogNear = 0, backedOff = 0;
		double grow = v.lastViewMargin() + 0.25;
		for (int slot = 0, cap = slots.capacity(); slot < cap; slot++) {
			if (slots.nodeOf(slot) == SectionSlots.NO_NODE || !v.reachable(slot) || (v.mirrorFlags(slot) & 8) == 0) {
				continue;
			}
			int x0 = slots.originX(slot), y0 = slots.originY(slot), z0 = slots.originZ(slot);
			AABB box = new AABB(x0, y0, z0, x0 + 16, y0 + 16, z0 + 16);
			boolean fogged = Culling.fogged(cx, cy, cz, x0, y0, z0, limits[0], limits[1]);
			boolean inView = eye.isVisible(box);
			if (inView && fogged) {
				fogInView++;
			} else if (inView) {
				needed++;
				if (!mine.contains(slot)) {
					missing++;
				}
			}
			if (!fogged && backed.isVisible(box)) {
				backedOff++;
			}
			if (fogged && eye.isVisible(new AABB(x0 - grow, y0 - grow, z0 - grow, x0 + 16 + grow, y0 + 16 + grow, z0 + 16 + grow))) {
				fogNear++;
			}
		}
		for (int i = 0; i < set.count(); i++) {
			int slot = set.slots()[i];
			int x0 = slots.originX(slot), y0 = slots.originY(slot), z0 = slots.originZ(slot);
			if (!v.reachable(slot) || (v.mirrorFlags(slot) & 8) == 0 || Culling.fogged(cx, cy, cz, x0, y0, z0, limits[0], limits[1])
					|| !eye.isVisible(new AABB(x0 - grow, y0 - grow, z0 - grow, x0 + 16 + grow, y0 + 16 + grow, z0 + 16 + grow))) {
				loose++;
			}
		}
		return new Cut(set.count(), needed, missing, loose, fogInView, fogNear, backedOff);
	}

	/** {@code a} lies between 0 and {@code b} (inclusive) on one axis, i.e. not farther from the camera section and not on the other side. */
	private static boolean between(int a, int b) {
		return a == 0 || (Integer.signum(a) == Integer.signum(b) && Math.abs(a) <= Math.abs(b));
	}

	/** Vanilla's rule for what the render distance reaches from the camera section. */
	private static boolean inRange(long node, int csx, int csy, int csz, int vd, int minSy, int maxSy) {
		int x = SectionPos.x(node), y = SectionPos.y(node), z = SectionPos.z(node);
		if (!ChunkTrackingView.isInViewDistance(csx, csz, vd, x, z)) {
			return false;
		}
		return Math.abs(y - csy) <= vd || (csy > maxSy && y == maxSy) || (csy < minSy && y == minSy);
	}

	/** What the graph knows of the section against its real mesh. */
	private static boolean mirrorMatches(BfsVisibility v, SectionRenderDispatcher.RenderSection rs) {
		int f = v.mirrorFlags(rs.index);
		long c = v.mirrorConnectivity(rs.index);
		SectionMesh mesh = rs.getSectionMesh();
		if ((f & 1) == 0) {
			return false;
		}
		if (mesh == CompiledSectionMesh.UNCOMPILED) {
			return (f & (2 | 4)) == 0 && c == 0;
		}
		if (mesh == CompiledSectionMesh.EMPTY) {
			return (f & 2) != 0 && (f & (4 | 8 | 16)) == 0 && c == (1L << 36) - 1;
		}
		if ((f & 4) == 0 || ((f & 8) != 0) != mesh.hasRenderableLayers() || ((f & 16) != 0) != !mesh.getRenderableBlockEntities().isEmpty()) {
			return false;
		}
		for (Direction a : DIRS) {
			for (Direction b : DIRS) {
				if (mesh.facesCanSeeEachother(a, b) != ((c >>> (a.ordinal() * 6 + b.ordinal()) & 1) != 0)) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * 64 rays from the camera through a 4×4×4 lattice in the section: 1 when one of them hits a block of the section
	 * first and its way is built, 2 when only rays through unbuilt sections do, 0 when none reaches it.
	 */
	private static int probe(Minecraft mc, Vec3 cam, SectionRenderDispatcher.RenderSection rs, double reach) {
		long node = rs.getSectionNode();
		int bx = SectionPos.sectionToBlockCoord(SectionPos.x(node)), by = SectionPos.sectionToBlockCoord(SectionPos.y(node)),
				bz = SectionPos.sectionToBlockCoord(SectionPos.z(node));
		int result = 0;
		for (int i = 0; i < 4; i++) {
			for (int j = 0; j < 4; j++) {
				for (int k = 0; k < 4; k++) {
					Vec3 p = new Vec3(bx + 2 + i * 4, by + 2 + j * 4, bz + 2 + k * 4);
					Vec3 d = p.subtract(cam);
					double len = d.length();
					if (len < 1e-6) {
						continue;
					}
					Vec3 to = cam.add(d.scale((len + 24.0) / len));
					BlockHitResult hit = mc.level.clip(new ClipContext(cam, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, CollisionContext.empty()));
					if (hit.getType() != HitResult.Type.BLOCK || SectionPos.asLong(hit.getBlockPos()) != node) {
						continue;
					}
					if (wayBuilt(mc, cam, hit.getLocation())) {
						return 1;
					}
					result = 2;
				}
			}
		}
		return result;
	}

	/** Every section the segment crosses has been built or found empty by vanilla (outside the world counts as built). */
	private static boolean wayBuilt(Minecraft mc, Vec3 from, Vec3 to) {
		Vec3 d = to.subtract(from);
		double len = d.length();
		int steps = (int) Math.ceil(len / 0.25);
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		long last = Long.MIN_VALUE;
		ViewArea area = mc.levelRenderer.viewArea();
		for (int i = 0; i < steps; i++) {
			double t = i / (double) steps;
			p.set(Mth.floor(from.x + d.x * t), Mth.floor(from.y + d.y * t), Mth.floor(from.z + d.z * t));
			long node = SectionPos.asLong(p);
			if (node == last) {
				continue;
			}
			last = node;
			if (p.getY() < mc.level.getMinY() || p.getY() > mc.level.getMaxY()) {
				continue;
			}
			SectionRenderDispatcher.RenderSection rs = area.getRenderSectionAt(p);
			if (rs == null || rs.getSectionNode() != node || rs.getSectionMesh() == CompiledSectionMesh.UNCOMPILED) {
				return false;
			}
		}
		return true;
	}

	private static Vector3f bilerp(Vector4f[] c, int base, float u, float w) {
		Vector3f a = new Vector3f(c[base].x, c[base].y, c[base].z).lerp(new Vector3f(c[base + 1].x, c[base + 1].y, c[base + 1].z), u);
		Vector3f b = new Vector3f(c[base + 3].x, c[base + 3].y, c[base + 3].z).lerp(new Vector3f(c[base + 2].x, c[base + 2].y, c[base + 2].z), u);
		return a.lerp(b, w);
	}

	private static double positiveOrMax(float f) {
		return f > 0 && Float.isFinite(f) ? f : Double.MAX_VALUE;
	}

	/** The fog shader's rule, at the nearest point of the box: fully fogged by either fog term. */
	private static boolean fogged(Vec3 cam, AABB box, double envEnd, double rdEnd) {
		double dx = Math.max(0, Math.max(box.minX - cam.x, cam.x - box.maxX));
		double dy = Math.max(0, Math.max(box.minY - cam.y, cam.y - box.maxY));
		double dz = Math.max(0, Math.max(box.minZ - cam.z, cam.z - box.maxZ));
		double spherical = Math.sqrt(dx * dx + dy * dy + dz * dz);
		double cylindrical = Math.max(Math.sqrt(dx * dx + dz * dz), dy);
		return spherical >= envEnd || cylindrical >= rdEnd;
	}

	private static boolean foggedPoint(Vec3 cam, Vec3 p, double envEnd, double rdEnd) {
		double dx = p.x - cam.x, dy = p.y - cam.y, dz = p.z - cam.z;
		return Math.sqrt(dx * dx + dy * dy + dz * dz) >= envEnd || Math.max(Math.sqrt(dx * dx + dz * dz), Math.abs(dy)) >= rdEnd;
	}

	// ------------------------------------------------------------------ under ground

	private static void cave(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v, BlockPos base, List<Result> results) {
		TestServerContext server = sp.getServer();
		int x = base.getX(), z = base.getZ();
		// a tunnel 49 blocks east, a corner, 38 blocks south – sealed in rock
		server.runCommand("fill " + (x + 2) + " 20 " + (z + 1) + " " + (x + 50) + " 23 " + (z + 3) + " minecraft:air");
		server.runCommand("fill " + (x + 48) + " 20 " + (z + 3) + " " + (x + 50) + " 23 " + (z + 40) + " minecraft:air");
		Result tunnel = pose(context, sp, "tunnel, looking along it", x + 4.5, 21.5, z + 2.5, -90, 0);
		results.add(tunnel);
		check(tunnel.mode == BfsVisibility.MODE_GRAPH, "in the tunnel the own graph answers");
		check(tunnel.occluded > 0 && tunnel.mine < tunnel.total, "in the tunnel most of the world is occluded (" + tunnel.mine + " drawn, " + tunnel.occluded + " of "
				+ tunnel.total + " sections with geometry occluded)");
		results.add(pose(context, sp, "tunnel, at the corner", x + 49.5, 21.5, z + 2.5, 0, 0));
		results.add(pose(context, sp, "tunnel, looking back", x + 49.5, 21.5, z + 38.5, 180, 0));

		// a shaft from the end of the tunnel to the sky: the search must follow the new opening
		int top = base.getY() + 40;
		server.runCommand("fill " + (x + 48) + " 24 " + (z + 38) + " " + (x + 50) + " " + Math.min(top, 160) + " " + (z + 40) + " minecraft:air");
		Result open = pose(context, sp, "shaft, looking up", x + 49.5, 21.5, z + 39.5, 0, -85);
		results.add(open);
		results.add(pose(context, sp, "shaft, half-way up, looking down", x + 49.5, (21.5 + base.getY()) / 2, z + 39.5, 90, 80));

		// sealed again: connectivity is lost – the search runs again (at the latest 100 ms later) and forgets the sky
		server.runCommand("fill " + (x + 47) + " 30 " + (z + 37) + " " + (x + 51) + " 34 " + (z + 41) + " minecraft:stone");
		Result sealed = pose(context, sp, "shaft sealed, looking up", x + 49.5, 21.5, z + 39.5, 0, -85);
		results.add(sealed);
		log("shaft open: {} drawn of {} reachable – sealed: {} drawn", open.mine, open.total - open.occluded, sealed.mine);
		check(sealed.total - sealed.occluded < open.total - open.occluded, "sealing the shaft makes the search forget what lay beyond ("
				+ (sealed.total - sealed.occluded) + " < " + (open.total - open.occluded) + " reachable sections)");
	}

	// ------------------------------------------------------------------ cache and invalidation

	private record Counters(long recomputes, long hits, long guard, int version, long full, long incremental, long hash) {
		static Counters of(BfsVisibility v) {
			return new Counters(v.recomputes(), v.cacheHits(), v.guardHits(), v.current().version(), v.fullRebuilds(), v.incrementalRuns(),
					GraphClientGameTest.hash(v.current()));
		}
	}

	private static long hash(VisibleSet set) {
		long h = set.count();
		int[] s = set.slots();
		byte[] m = set.faceMasks();
		for (int i = 0; i < set.count(); i++) {
			h = h * 0x9E3779B97F4A7C15L + s[i] * 131L + m[i];
			h ^= h >>> 29;
		}
		return h;
	}

	private static void cache(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v, double x, double y, double z) {
		TestServerContext server = sp.getServer();
		server.runCommand("tick freeze");
		context.waitTicks(10);
		vanillaSettled(context);
		Counters a = context.computeOnClient(mc -> Counters.of(v));
		context.waitTicks(30);
		Counters b = context.computeOnClient(mc -> Counters.of(v));
		log("still camera over 30 ticks: {} → {}", a, b);
		check(b.recomputes() == a.recomputes() && b.full() == a.full() && b.incremental() == a.incremental(),
				"still camera: 0 recomputes and 0 searches over 30 ticks (" + (b.recomputes() - a.recomputes()) + ")");
		check(b.hits() - a.hits() >= 30, "still camera: every frame is a cache hit (" + (b.hits() - a.hits()) + " hits)");
		check(b.version() == a.version(), "still camera: the version does not move");

		// small turns: never a search, and the version only moves with the drawn set (how few passes they cost is
		// measured without the clock in guardBand)
		context.runOnClient(mc -> turn(mc.player, 0.5F, 0));
		context.waitTicks(1);
		for (int i = 0; i < 3; i++) {
			context.runOnClient(mc -> turn(mc.player, -0.4F, 0.3F));
			context.waitTicks(1);
		}
		Counters c2 = context.computeOnClient(mc -> Counters.of(v));
		log("four small turns: {} → {}", b, c2);
		check(c2.full() == b.full() && c2.recomputes() - b.recomputes() <= 5, "four small turns: 0 searches, at most a pass each (" + (c2.recomputes() - b.recomputes())
				+ " passes, " + (c2.guard() - b.guard()) + " frames answered by the guard band)");
		check(c2.hash() != b.hash() || c2.version() == b.version() || c2.recomputes() > b.recomputes(), "small turns: the version moves only with a pass");
		assertClean(context.computeOnClient(mc -> compare(mc, "after small turns")));

		// a 45° turn: new members → a new version, still no search
		context.runOnClient(mc -> turn(mc.player, 45F, 0));
		context.waitTicks(3);
		sp.getConnection().waitForChunksRender(CHUNK_TIMEOUT);
		context.waitTicks(3);
		Counters d = context.computeOnClient(mc -> Counters.of(v));
		check(d.recomputes() > c2.recomputes() && d.version() != c2.version() && d.full() == c2.full(), "a 45° turn changes the version without a search");
		assertClean(context.computeOnClient(mc -> compare(mc, "after 45° turn")));

		// all the way round in 5° steps: the search never runs; the version moves no more often than the pass ran
		Counters p0 = d, prev = d;
		int moved = 0, changed = 0;
		long panMine = 0, panPhase1 = 0, panVanilla = 0, panFog = 0;
		for (int i = 0; i < 72; i++) {
			context.runOnClient(mc -> turn(mc.player, 5F, 0));
			context.waitTicks(1);
			Counters now = context.computeOnClient(mc -> Counters.of(v));
			// the frame just drawn: Chloride's set against what phase 1 made of vanilla's list for the same camera
			int[] drawn = context.computeOnClient(mc -> drawnNow(mc, v));
			panMine += drawn[0];
			panPhase1 += drawn[1];
			panVanilla += drawn[2];
			panFog += drawn[3];
			if (now.hash() != prev.hash()) {
				changed++;
				check(now.version() != prev.version(), "pan step " + i + ": a changed set has a new version");
			}
			if (now.version() != prev.version()) {
				moved++;
			}
			prev = now;
		}
		log("360° pan in 72 steps of 5°: {} recomputes, {} guard hits, version moved in {} steps (set changed in {}), {} full + {} incremental searches",
				prev.recomputes() - p0.recomputes(), prev.guard() - p0.guard(), moved, changed, prev.full() - p0.full(), prev.incremental() - p0.incremental());
		check(prev.full() == p0.full(), "a 360° pan runs 0 full searches (" + (prev.full() - p0.full()) + ")");
		check(prev.version() - p0.version() <= prev.recomputes() - p0.recomputes(), "the version moves at most once per pass");
		log("PAN, sections drawn per frame over the 72 steps (render distance {}): Chloride {} · phase 1 {} · vanilla {} · fog-culled in view {}", RENDER_DISTANCE,
				String.format(Locale.ROOT, "%.1f", panMine / 72.0), String.format(Locale.ROOT, "%.1f", panPhase1 / 72.0), String.format(Locale.ROOT, "%.1f", panVanilla / 72.0),
				String.format(Locale.ROOT, "%.1f", panFog / 72.0));
		if (!BfsVisibility.guardBand()) {
			check(prev.recomputes() - p0.recomputes() >= 72, "every step of the pan is cut to its own view (" + (prev.recomputes() - p0.recomputes()) + " passes in 72 steps)");
			check(panMine <= panPhase1 && panMine <= panVanilla, "while panning the own graph draws no more sections than phase 1 and than vanilla (" + panMine + " ≤ "
					+ panPhase1 + " ≤ " + panVanilla + " over 72 frames)");
		}
		settle(context, sp);
		assertClean(context.computeOnClient(mc -> compare(mc, "after the pan")));

		// steps inside the same section: never a search
		Counters d2 = context.computeOnClient(mc -> Counters.of(v));
		context.runOnClient(mc -> step(mc.player, 0.25, 0, 0));
		context.waitTicks(1);
		context.runOnClient(mc -> step(mc.player, 0.25, 0, 0));
		context.waitTicks(1);
		Counters e = context.computeOnClient(mc -> Counters.of(v));
		log("two 0.25-block steps: {} → {}", d2, e);
		check(e.full() == d2.full(), "0.25-block steps inside a section run no search");
		assertClean(context.computeOnClient(mc -> compare(mc, "after 0.25-block steps")));

		// a new camera section: one search, new face masks
		context.runOnClient(mc -> step(mc.player, 16, 0, 0));
		context.waitTicks(3);
		Counters f = context.computeOnClient(mc -> Counters.of(v));
		check(f.full() > e.full() && f.version() != e.version(), "a new camera section runs the search and changes the version (" + (f.full() - e.full()) + " searches)");

		// back to the settled spot and standing still again: back to cache hits (the new spot may still be compiling
		// sections – each publication may legitimately change the set – so wait for a quiet 20-tick window)
		context.runOnClient(mc -> step(mc.player, -16.5, 0, 0));
		boolean quiet = false;
		Counters g = null, h = null;
		for (int i = 0; i < 10 && !quiet; i++) {
			context.waitTicks(5);
			g = context.computeOnClient(mc -> Counters.of(v));
			context.waitTicks(20);
			h = context.computeOnClient(mc -> Counters.of(v));
			quiet = h.recomputes() == g.recomputes() && h.version() == g.version() && h.hits() - g.hits() >= 20 && h.full() == g.full();
			log("still again, window {}: {} → {}", i, g, h);
		}
		check(quiet, "still again: a 20-tick window with 0 recomputes, 0 searches, only cache hits and a stable version");
		server.runCommand("tick unfreeze");
		place(context, sp, x, y, z, 180, 10);
		settle(context, sp);
	}

	/**
	 * The frame just drawn: {Chloride's set, phase 1's set (vanilla's list without the sections that have no geometry or
	 * are fully fogged), vanilla's sections with geometry, sections in view Chloride dropped as fully fogged}.
	 */
	private static int[] drawnNow(Minecraft mc, BfsVisibility v) {
		CameraRenderState state = v.lastCamera();
		double[] limits = fogLimits(state, Chloride.frame());
		int phase1 = 0, vanilla = 0;
		for (SectionRenderDispatcher.RenderSection rs : mc.levelRenderer.visibleSections()) {
			if (rs.getSectionMesh().hasRenderableLayers()) {
				vanilla++;
				long node = rs.getSectionNode();
				if (!Culling.fogged(state.pos.x, state.pos.y, state.pos.z, SectionPos.sectionToBlockCoord(SectionPos.x(node)),
						SectionPos.sectionToBlockCoord(SectionPos.y(node)), SectionPos.sectionToBlockCoord(SectionPos.z(node)), limits[0], limits[1])) {
					phase1++;
				}
			}
		}
		return new int[] {v.current().count(), phase1, vanilla, v.lastFogCulled()};
	}

	/**
	 * The cut, without the clock: camera states made here, {@code update} called back to back on the render thread. Every
	 * camera that turned or moved – inside one section, so the search never runs – gets its own set: against the
	 * per-section box fasit ({@link #cut}) nothing in its view is missing, nothing lies further outside than the margin,
	 * nothing is fully fogged. The same camera again costs no pass. Then a thick fog and a flight through it: the fog is
	 * measured from where the camera is in each frame.
	 */
	private static void exactCut(ClientGameTestContext context, BfsVisibility v) {
		record Exact(int cameras, int passes, int repeatPasses, int needed, int missing, int loose, int drawn, int backedOff, int setChanges, boolean versionExact,
				boolean viewExact, boolean noSearch, int fogFrames, int fogPasses, int fogNeeded, int fogMissing, int fogLoose, int fogDrawn, int fogInView,
				int fogInViewMin, int clearDrawn, long fogSearches) {
		}
		Exact e = context.computeOnClient(mc -> {
			CoreRuntime.SECTIONS.drain();
			CameraRenderState cam = v.lastCamera();
			FrameInfo frame = Chloride.frame();
			Matrix4f matrix = new Matrix4f(((FrustumAccessor) cam.cullFrustum).chloride$graphMatrix());
			double x = cam.pos.x, y = cam.pos.y, z = cam.pos.z;
			// the middle of the camera's section: a camera moved towards it stays in the section
			double mx = Math.floor(x / 16) * 16 + 8, my = Math.floor(y / 16) * 16 + 8, mz = Math.floor(z / 16) * 16 + 8;
			float[] yaws = {0.1F, 0.3F, -0.3F, 0.8F, -1.2F, 1.4F, 5, 0, 25, 0, 90, 180, -135, 0.05F, 0, 61};
			double[] towards = {0, 0, 0, 0, 0, 0, 0, 0.02, 0, 0.1, 0.3, 0, 0.6, 0.6, 0.95, 0.95};
			try {
				// one search now, so that none is due while the cameras turn
				v.invalidate();
				v.update(cam, frame);
				long full = v.fullRebuilds();
				int passes = 0, repeatPasses = 0, needed = 0, missing = 0, loose = 0, drawn = 0, backedOff = 0, setChanges = 0;
				boolean versionExact = true, viewExact = true;
				for (int i = 0; i < yaws.length; i++) {
					double t = towards[i];
					CameraRenderState c = synthetic(cam, matrix, (float) Math.toRadians(yaws[i]), x + (mx - x) * t, y + (my - y) * t, z + (mz - z) * t);
					long p0 = v.recomputes(), h0 = hash(v.current());
					int v0 = v.current().version();
					v.update(c, frame);
					passes += (int) (v.recomputes() - p0);
					boolean changed = hash(v.current()) != h0;
					setChanges += changed ? 1 : 0;
					versionExact &= changed == (v.current().version() != v0);
					viewExact &= v.lastViewExact() && v.lastViewTurn() == 0 && v.lastViewMargin() == BfsVisibility.VIEW_MARGIN && v.lastMode() == BfsVisibility.MODE_GRAPH;
					Cut k = cut(v, c, frame);
					needed += k.needed();
					missing += k.missing();
					loose += k.loose();
					drawn += k.drawn();
					backedOff += k.backedOff();
					// the same camera again: the set stands
					p0 = v.recomputes();
					v.update(c, frame);
					v.update(c, frame);
					repeatPasses += (int) (v.recomputes() - p0);
				}
				boolean noSearch = v.fullRebuilds() == full;

				// a fog that ends 40 blocks out (render distance: cylindrical) and 56 blocks out (environment: spherical),
				// and a flight of 40 frames of 0.6 blocks through it – into the next section, so the search runs too
				v.invalidateFrame();
				v.update(cam, frame);
				int clearDrawn = v.current().count();
				FogData thick = new FogData();
				thick.environmentalStart = 0;
				thick.renderDistanceStart = 0;
				thick.environmentalEnd = 56;
				thick.renderDistanceEnd = 40;
				thick.skyEnd = cam.fogData.skyEnd;
				thick.cloudEnd = cam.fogData.cloudEnd;
				thick.color.set(cam.fogData.color.x, cam.fogData.color.y, cam.fogData.color.z, 1.0F);
				long searches = v.fullRebuilds();
				int fogFrames = 0, fogPasses = 0, fogNeeded = 0, fogMissing = 0, fogLoose = 0, fogDrawn = 0, fogInView = 0, fogInViewMin = Integer.MAX_VALUE;
				for (int i = 0; i < 40; i++) {
					CameraRenderState c = synthetic(cam, matrix, (float) Math.toRadians(i * 7), x + i * 0.6, y, z + i * 0.3);
					c.fogData = thick;
					long p0 = v.recomputes();
					v.update(c, frame);
					fogPasses += (int) (v.recomputes() - p0);
					Cut k = cut(v, c, frame);
					fogFrames++;
					fogNeeded += k.needed();
					fogMissing += k.missing();
					fogLoose += k.loose() + (k.fogCountFits(v.lastFogCulled()) ? 0 : 1);
					fogDrawn += k.drawn();
					fogInView += v.lastFogCulled();
					fogInViewMin = Math.min(fogInViewMin, v.lastFogCulled());
				}
				return new Exact(yaws.length, passes, repeatPasses, needed, missing, loose, drawn, backedOff, setChanges, versionExact, viewExact, noSearch, fogFrames,
						fogPasses, fogNeeded, fogMissing, fogLoose, fogDrawn, fogInView, fogInViewMin, clearDrawn, v.fullRebuilds() - searches);
			} finally {
				v.invalidate();
			}
		});
		log("EXACT CUT: {}", e);
		check(e.viewExact(), "exact cut: the own graph answers every one of the " + e.cameras() + " cameras with the view from the eye, opened by nothing");
		check(e.passes() == e.cameras() && e.repeatPasses() == 0, "exact cut: every camera that turned or moved is cut again (" + e.passes() + " passes for " + e.cameras()
				+ " cameras), the same camera twice more costs no pass (" + e.repeatPasses() + ")");
		check(e.noSearch(), "exact cut: turning and moving inside the camera's section never runs the search");
		check(e.missing() == 0, "exact cut: 0 holes – all " + e.needed() + " sections the search sees whose box touches the cull frustum of their camera are in its set");
		check(e.loose() == 0, "exact cut: no member lies further outside the cull frustum than the margin, and none is fully fogged (" + e.drawn() + " members checked)");
		check(e.drawn() <= e.backedOff(), "exact cut: the sets hold no more than the cut to vanilla's backed-off frustum would (" + e.drawn() + " ≤ " + e.backedOff() + ": "
				+ String.format(Locale.ROOT, "%.1f", 100.0 * e.drawn() / Math.max(1, e.backedOff())) + " %)");
		check(e.versionExact() && e.setChanges() > 0, "exact cut: the version moves exactly when the set changes (" + e.setChanges() + " of " + e.cameras() + " cameras)");
		check(e.fogPasses() == e.fogFrames() && e.fogSearches() >= 1, "fog in motion: each of the " + e.fogFrames() + " flight frames is cut for its own camera position ("
				+ e.fogPasses() + " passes, " + e.fogSearches() + " searches)");
		check(e.fogMissing() == 0 && e.fogLoose() == 0, "fog in motion: 0 holes (" + e.fogNeeded() + " sections needed) and no member that is fully fogged at its frame's "
				+ "camera position; the count of fog-culled sections fits the fasit's in every frame");
		check(e.fogInViewMin() > 0 && e.fogDrawn() < e.clearDrawn() * e.fogFrames(), "fog in motion: every flight frame drops fully fogged sections that lie in view (at least "
				+ e.fogInViewMin() + ", " + String.format(Locale.ROOT, "%.1f", e.fogInView() / (double) e.fogFrames()) + " on average; "
				+ String.format(Locale.ROOT, "%.1f", e.fogDrawn() / (double) e.fogFrames()) + " drawn instead of " + e.clearDrawn() + " in clear air)");
	}

	/**
	 * What vanilla leaves out of the cull frustum: view bobbing and the damage tilt turn (and shift) the picture against
	 * it. Camera states that bob and are hit, made here; for each, the picture is turned by many rotations up to the
	 * bound – about every kind of axis, the eye shifted as far as bobbing shifts it – and every section whose box such a
	 * turned frustum touches must be in the set. A camera that neither bobs nor is hit gets the view opened by nothing.
	 */
	private static void turnedPicture(ClientGameTestContext context, BfsVisibility v) {
		record Turned(String name, boolean viewExact, float turn, float margin, double degrees, double shift, int drawn, int plain, int pictures, int needed, int missing,
				int loose) {
		}
		boolean bobView = context.computeOnClient(mc -> mc.options.bobView().get());
		context.runOnClient(mc -> mc.options.bobView().set(true));
		try {
			List<Turned> all = context.computeOnClient(mc -> {
				CoreRuntime.SECTIONS.drain();
				CameraRenderState cam = v.lastCamera();
				FrameInfo frame = Chloride.frame();
				Matrix4f matrix = new Matrix4f(((FrustumAccessor) cam.cullFrustum).chloride$graphMatrix());
				double x = cam.pos.x, y = cam.pos.y, z = cam.pos.z;
				double tilt = mc.options.damageTiltStrength().get();
				SectionSlots slots = Chloride.slots();
				// {bob, hurt time of 10 ticks (-1: not hit)} – 8.4 ticks left is the peak of the tilt
				String[] names = {"at rest", "walking (bob 0.1)", "walking slowly (bob 0.03)", "hit, tilt at its peak", "hit, tilt fading", "walking and hit"};
				float[][] cases = {{0, -1}, {0.1F, -1}, {0.03F, -1}, {0, 8.4F}, {0, 4.0F}, {0.1F, 8.4F}};
				List<Turned> out = new ArrayList<>();
				java.util.Random random = new java.util.Random(26_3);
				try {
					v.invalidate();
					v.update(cam, frame);
					int plain = v.current().count();
					for (int i = 0; i < cases.length; i++) {
						float bob = cases[i][0], hurtTime = cases[i][1];
						CameraRenderState c = synthetic(cam, matrix, 0.01F * (i + 1), x, y, z);
						c.entityRenderState.isPlayer = true;
						c.entityRenderState.isLiving = true;
						c.entityRenderState.bob = bob;
						c.entityRenderState.hurtTime = hurtTime;
						c.entityRenderState.hurtDuration = 10;
						v.update(c, frame);
						double hurt = hurtTime < 0 ? 0 : Math.abs(Math.sin(Math.pow(hurtTime / 10.0, 4) * Math.PI)) * 14.0 * tilt;
						double degrees = hurt + 8.0 * bob, shift = 1.2 * bob;
						IntOpenHashSet mine = new IntOpenHashSet(v.current().slots(), 0, v.current().count());
						double[] limits = fogLimits(c, frame);
						Matrix4f cull = new Matrix4f(((FrustumAccessor) c.cullFrustum).chloride$graphMatrix());
						int pictures = 0, needed = 0, missing = 0;
						for (int k = 0; k < 48; k++) {
							// the full turn about the picture's own axes and about random ones, and smaller turns
							Vector3f axis = switch (k % 6) {
								case 0 -> new Vector3f(1, 0, 0);
								case 1 -> new Vector3f(0, 1, 0);
								case 2 -> new Vector3f(0, 0, 1);
								default -> new Vector3f(random.nextFloat() - 0.5F, random.nextFloat() - 0.5F, random.nextFloat() - 0.5F);
							};
							if (axis.lengthSquared() < 1e-4F) {
								axis.set(0, 1, 0);
							}
							axis.normalize();
							double angle = Math.toRadians(degrees) * (k % 4 == 3 ? random.nextDouble() : 1.0) * (k % 2 == 0 ? 1 : -1);
							Vector3f move = new Vector3f(random.nextFloat() - 0.5F, random.nextFloat() - 0.5F, random.nextFloat() - 0.5F);
							if (move.lengthSquared() > 1e-6F) {
								move.normalize((float) shift);
							}
							Frustum picture = new Frustum(new Matrix4f().rotation((float) angle, axis), new Matrix4f(cull));
							picture.prepare(x + move.x, y + move.y, z + move.z);
							pictures++;
							for (int slot = 0, cap = slots.capacity(); slot < cap; slot++) {
								if (slots.nodeOf(slot) == SectionSlots.NO_NODE || !v.reachable(slot) || (v.mirrorFlags(slot) & 8) == 0) {
									continue;
								}
								int x0 = slots.originX(slot), y0 = slots.originY(slot), z0 = slots.originZ(slot);
								if (!Culling.fogged(x, y, z, x0, y0, z0, limits[0], limits[1]) && picture.isVisible(new AABB(x0, y0, z0, x0 + 16, y0 + 16, z0 + 16))) {
									needed++;
									if (!mine.contains(slot)) {
										missing++;
									}
								}
							}
						}
						Cut k = cut(v, c, frame);
						out.add(new Turned(names[i], v.lastViewExact(), v.lastViewTurn(), v.lastViewMargin(), degrees, shift, v.current().count(), plain, pictures, needed,
								missing, degrees == 0 ? k.loose() : 0));
					}
				} finally {
					v.invalidate();
				}
				return out;
			});
			for (Turned t : all) {
				log("TURNED PICTURE {}", t);
				double sine = Math.sin(Math.toRadians(t.degrees()));
				check(t.viewExact() && Math.abs(t.turn() - sine) <= 1e-4 + sine * 1e-3 && Math.abs(t.margin() - (BfsVisibility.VIEW_MARGIN + t.shift())) < 1e-3,
						t.name() + ": the view is opened by the turn vanilla leaves out of the cull frustum (" + String.format(Locale.ROOT, "%.2f", t.degrees())
								+ "°, margin " + t.margin() + " blocks)");
				check(t.missing() == 0, t.name() + ": 0 holes – all " + t.needed() + " sections that " + t.pictures() + " pictures turned up to "
						+ String.format(Locale.ROOT, "%.2f", t.degrees()) + "° can show are in the set (" + t.drawn() + " drawn, " + t.plain() + " at rest)");
				if (t.degrees() == 0) {
					check(t.turn() == 0 && t.loose() == 0, t.name() + ": a camera that neither bobs nor is hit is cut to the plain view, opened by nothing");
				} else {
					check(t.drawn() >= t.plain() * 0.9, t.name() + ": the opened view holds about what the plain one does, or more (" + t.drawn() + " against " + t.plain() + ")");
				}
			}
		} finally {
			context.runOnClient(mc -> mc.options.bobView().set(bobView));
		}
	}

	/**
	 * The guard band ({@code -Pchloride.graphGuard=true} only), without the clock: camera states made here, {@code update} called back to back on the render
	 * thread. A set cut for one camera must answer every camera that turned or moved a little (no pass, no version),
	 * must hold everything the exact cut for that other camera holds (so it can never open a hole), and must give way
	 * to a new cut when the camera leaves the band – and to the exact cut when the camera rests.
	 */
	private static void guardBand(ClientGameTestContext context, BfsVisibility v) {
		record Guard(int exactCount, int guardedCount, boolean hits, int missing, int checked, boolean bigTurnCuts, boolean farMoveCuts, boolean noSearch,
				boolean restCutsExact, boolean restOnce) {
		}
		Guard g = context.computeOnClient(mc -> {
			CoreRuntime.SECTIONS.drain();
			CameraRenderState cam = v.lastCamera();
			FrameInfo frame = Chloride.frame();
			Matrix4f matrix = new Matrix4f(((FrustumAccessor) cam.cullFrustum).chloride$graphMatrix());
			double x = cam.pos.x, y = cam.pos.y + 0.5, z = cam.pos.z;
			CameraRenderState home = synthetic(cam, matrix, 0, x, y, z);
			float[] yaws = {0.3F, -0.3F, 0.8F, -1.2F, 1.4F, 0, 0, 0, 0.5F};
			double[][] moves = {{0, 0, 0}, {0, 0, 0}, {0, 0, 0}, {0, 0, 0}, {0, 0, 0}, {0.25, 0.1, -0.25}, {-0.4, -0.2, 0.4}, {0.9, 0, 0}, {0.3, 0.3, 0.3}};
			long full = v.fullRebuilds();
			boolean hits = true;
			int missing = 0, checked = 0, guardedCount = 0, exactCount = 0;
			try {
				for (int i = 0; i < yaws.length; i++) {
					CameraRenderState near = synthetic(cam, matrix, (float) Math.toRadians(yaws[i]), x + moves[i][0], y + moves[i][1], z + moves[i][2]);
					v.invalidateFrame();
					v.update(home, frame); // cut for the home camera, with the band
					long passes = v.recomputes(), guard = v.guardHits();
					int version = v.current().version();
					v.update(near, frame);
					hits &= v.recomputes() == passes && v.guardHits() == guard + 1 && v.current().version() == version;
					IntOpenHashSet banded = new IntOpenHashSet(v.current().slots(), 0, v.current().count());
					guardedCount = banded.size();
					// the exact cut for the near camera: what a camera at rest gets
					Thread.sleep(230);
					v.update(near, frame);
					exactCount = v.current().count();
					// (the exact cut is itself taken from a backed-off eye; what counts is what the eye itself can see)
					for (int k = 0; k < v.current().count(); k++) {
						int slot = v.current().slots()[k];
						int bx0 = Chloride.slots().originX(slot), by0 = Chloride.slots().originY(slot), bz0 = Chloride.slots().originZ(slot);
						if (near.cullFrustum.isVisible(new AABB(bx0, by0, bz0, bx0 + 16, by0 + 16, bz0 + 16))) {
							checked++;
							if (!banded.contains(slot)) {
								missing++;
							}
						}
					}
				}
				// rest: exactly one more pass, then nothing
				v.invalidateFrame();
				v.update(home, frame);
				long passes = v.recomputes();
				int bandedCount = v.current().count();
				Thread.sleep(230);
				v.update(home, frame);
				boolean restCutsExact = v.recomputes() == passes + 1 && v.current().count() <= bandedCount;
				v.update(home, frame);
				v.update(home, frame);
				boolean restOnce = v.recomputes() == passes + 1;
				// out of the band
				v.invalidateFrame();
				v.update(home, frame);
				passes = v.recomputes();
				v.update(synthetic(cam, matrix, (float) Math.toRadians(25), x, y, z), frame);
				boolean bigTurn = v.recomputes() == passes + 1;
				v.invalidateFrame();
				v.update(home, frame);
				passes = v.recomputes();
				// 7 blocks along x, towards the middle of the camera's section (no new section, so no search)
				double far = Math.floorMod(Mth.floor(x), 16) < 8 ? 7 : -7;
				v.update(synthetic(cam, matrix, 0, x + far, y, z), frame);
				boolean farMove = v.recomputes() == passes + 1;
				boolean noSearch = v.fullRebuilds() == full;
				return new Guard(exactCount, guardedCount, hits, missing, checked, bigTurn, farMove, noSearch, restCutsExact, restOnce);
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			} finally {
				v.invalidate();
			}
		});
		log("GUARD BAND: {}", g);
		check(g.hits(), "guard band: nine cameras turned up to 1.4° or moved up to 0.9 blocks are each answered by the set of the first: 0 passes, same version");
		check(g.missing() == 0, "guard band: the banded set holds every section of the exact cut that each of those cameras can see (" + g.checked()
				+ " checked) – it cannot open a hole");
		check(g.bigTurnCuts() && g.farMoveCuts(), "guard band: a 25° turn and a 7-block step leave the band – the set is cut again");
		check(g.noSearch(), "guard band: none of this runs the search (same camera section)");
		check(g.restCutsExact() && g.restOnce(), "guard band: a camera at rest gets one last cut, to its exact frustum (" + g.exactCount() + " sections instead of "
				+ g.guardedCount() + " with the band), then nothing");
	}

	private static void turn(LocalPlayer p, float yaw, float pitch) {
		p.setYRot(p.getYRot() + yaw);
		p.setXRot(p.getXRot() + pitch);
		p.setOldPosAndRot();
	}

	private static void step(LocalPlayer p, double dx, double dy, double dz) {
		p.snapTo(p.getX() + dx, p.getY() + dy, p.getZ() + dz, p.getYRot(), p.getXRot());
		p.setOldPosAndRot();
	}

	// ------------------------------------------------------------------ block changes

	/** The centre height of a section above {@code y} that holds nothing but air, at block column (bx, bz). */
	private static int emptySectionY(TestServerContext server, int bx, double y, int bz) {
		return server.computeOnServer(srv -> {
			ServerLevel l = srv.overworld();
			int yy = (int) Math.floor(y) + 8;
			while (yy < l.getMaxY() - 16 && !l.getChunk(bx >> 4, bz >> 4).getSection(l.getSectionIndex(yy)).hasOnlyAir()) {
				yy += 16;
			}
			return (yy & ~15) + 8;
		});
	}

	private static void blockChanges(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v, double x, double y, double z) {
		TestServerContext server = sp.getServer();
		// a block in the open air straight ahead (yaw 180 = north, -Z), in a section that holds nothing but air
		int bx = (int) Math.floor(x), bz = (int) Math.floor(z) - 32;
		int by = emptySectionY(server, bx, y, bz);
		long node = SectionPos.asLong(new BlockPos(bx, by, bz));
		place(context, sp, x, by + 0.5, z, 180, 0);
		settle(context, sp);
		boolean before = context.computeOnClient(mc -> inSet(v, node));
		Counters c0 = context.computeOnClient(mc -> Counters.of(v));
		server.runCommand("setblock " + bx + " " + by + " " + bz + " minecraft:gold_block");
		settle(context, sp);
		boolean added = context.computeOnClient(mc -> inSet(v, node));
		Counters c1 = context.computeOnClient(mc -> Counters.of(v));
		log("block in the air at {} {} {}: in set before={} after={} · {} → {}", bx, by, bz, before, added, c0, c1);
		check(!before && added, "a block placed in an empty air section brings that section into the set");
		check(c1.recomputes() > c0.recomputes() && c1.version() != c0.version(), "the block change ran the pass and changed the version");
		check(context.computeOnClient(mc -> v.isSectionDrawn(node)), "isSectionDrawn sees the new section");
		assertClean(context.computeOnClient(mc -> compare(mc, "after setblock")));

		server.runCommand("setblock " + bx + " " + by + " " + bz + " minecraft:air");
		settle(context, sp);
		boolean removed = !context.computeOnClient(mc -> inSet(v, node));
		Counters c2 = context.computeOnClient(mc -> Counters.of(v));
		check(removed && c2.version() != c1.version(), "removing it empties the section and drops it from the set");
		check(!context.computeOnClient(mc -> v.isSectionDrawn(node)), "isSectionDrawn is false for the emptied section");

		// a change inside a section that stays drawn: same members → the version stays, the graph follows the new mesh
		BlockPos ground = server.computeOnServer(srv -> {
			ServerLevel l = srv.overworld();
			return new BlockPos(bx, l.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz), bz);
		});
		server.runCommand("setblock " + ground.getX() + " " + ground.getY() + " " + ground.getZ() + " minecraft:glowstone");
		settle(context, sp);
		assertClean(context.computeOnClient(mc -> compare(mc, "after ground change")));

		// isBoxVisible: ahead yes, behind no
		boolean ahead = context.computeOnClient(mc -> {
			Vec3 c = mc.gameRenderer.mainCamera().position();
			Vector3f f = new Vector3f(mc.gameRenderer.mainCamera().forwardVector());
			double px = c.x + f.x * 6, py = c.y + f.y * 6, pz = c.z + f.z * 6;
			return v.isBoxVisible(px - 0.5, py - 0.5, pz - 0.5, px + 0.5, py + 0.5, pz + 0.5);
		});
		boolean behind = context.computeOnClient(mc -> {
			Vec3 c = mc.gameRenderer.mainCamera().position();
			Vector3f f = new Vector3f(mc.gameRenderer.mainCamera().forwardVector());
			double px = c.x - f.x * 12, py = c.y - f.y * 12, pz = c.z - f.z * 12;
			return v.isBoxVisible(px - 0.5, py - 0.5, pz - 0.5, px + 0.5, py + 0.5, pz + 0.5);
		});
		check(ahead && !behind, "isBoxVisible: a box ahead is visible, a box behind the camera is not");
		server.runCommand("setblock " + ground.getX() + " " + ground.getY() + " " + ground.getZ() + " minecraft:air");
		place(context, sp, x, y, z, 180, 10);
		settle(context, sp);
	}

	private static boolean inSet(BfsVisibility v, long node) {
		int slot = Chloride.slots().slotOf(node);
		VisibleSet set = v.current();
		for (int i = 0; i < set.count(); i++) {
			if (set.slots()[i] == slot) {
				return slot != SectionSlots.NONE;
			}
		}
		return false;
	}

	// ------------------------------------------------------------------ block entities

	private record BlockEntities(boolean exact, int vanillaSections, int listed, int blockEntities, int listedBlockEntities, int placedFound, long rebuilds,
			boolean sameObject) {
	}

	/**
	 * Vanilla's loop does something for a section exactly when its mesh has block entities. The list graph hands it
	 * must hold exactly those sections of vanilla's visible list, in order – then not one block entity can be lost.
	 */
	private static BlockEntities blockEntityState(Minecraft mc, BfsVisibility v, long[] placed) {
		CoreRuntime.SECTIONS.drain();
		ObjectArrayList<SectionRenderDispatcher.RenderSection> all = mc.levelRenderer.visibleSections();
		List<SectionRenderDispatcher.RenderSection> want = new ArrayList<>();
		int blockEntities = 0;
		for (SectionRenderDispatcher.RenderSection rs : all) {
			int count = rs.getSectionMesh().getRenderableBlockEntities().size();
			if (count > 0) {
				want.add(rs);
				blockEntities += count;
			}
		}
		ObjectArrayList<SectionRenderDispatcher.RenderSection> got = GraphHooks.blockEntitySections(all);
		boolean exact = got.size() == want.size();
		int listedBlockEntities = 0, placedFound = 0;
		for (int i = 0; i < got.size(); i++) {
			exact &= i < want.size() && got.get(i) == want.get(i);
			listedBlockEntities += got.get(i).getSectionMesh().getRenderableBlockEntities().size();
			for (long node : placed) {
				if (got.get(i).getSectionNode() == node) {
					placedFound++;
				}
			}
		}
		return new BlockEntities(exact, all.size(), got.size(), blockEntities, listedBlockEntities, placedFound, v.blockEntityRebuilds(), got == all);
	}

	private static void blockEntities(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v, ChlorideConfig.Performance perf, double x,
			double y, double z) {
		TestServerContext server = sp.getServer();
		int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
		// ahead of the camera (yaw 180 = north, -Z): a chest, a sign and a banner on the ground in three different chunks,
		// and a chest floating in a section that holds nothing else
		// (each on a stone block of its own, so that water or leaves under it cannot make it pop off)
		BlockPos chestBase = top(server, bx, bz - 40), signBase = top(server, bx + 16, bz - 56), bannerBase = top(server, bx - 16, bz - 56);
		BlockPos chest = chestBase.above(), sign = signBase.above(), banner = bannerBase.above();
		int fy = emptySectionY(server, bx, y, bz - 40);
		BlockPos floating = new BlockPos(bx, fy, bz - 40);
		for (BlockPos p : List.of(chestBase, signBase, bannerBase)) {
			server.runCommand("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:stone");
		}
		place(context, sp, x, y, z, 180, 10);
		settle(context, sp);
		BlockEntities before = context.computeOnClient(mc -> blockEntityState(mc, v, new long[0]));
		check(before.exact() && !before.sameObject(), "block entities: the list equals vanilla's sections with block entities (" + before.listed() + " of "
				+ before.vanillaSections() + " visible sections, " + before.blockEntities() + " block entities)");

		server.runCommand("setblock " + chest.getX() + " " + chest.getY() + " " + chest.getZ() + " minecraft:chest");
		server.runCommand("setblock " + sign.getX() + " " + sign.getY() + " " + sign.getZ() + " minecraft:oak_sign");
		server.runCommand("setblock " + banner.getX() + " " + banner.getY() + " " + banner.getZ() + " minecraft:red_banner");
		server.runCommand("setblock " + floating.getX() + " " + floating.getY() + " " + floating.getZ() + " minecraft:chest");
		settle(context, sp);
		context.waitTicks(5);
		long[] placed = {SectionPos.asLong(chest), SectionPos.asLong(sign), SectionPos.asLong(banner), SectionPos.asLong(floating)};
		BlockEntities with = context.computeOnClient(mc -> blockEntityState(mc, v, placed));
		log("BLOCK ENTITIES: before {} · with chest, sign, banner and floating chest {}", before, with);
		check(with.exact(), "block entities: after placing four, the list still equals vanilla's sections with block entities, in order");
		check(with.listedBlockEntities() == with.blockEntities() && with.blockEntities() >= before.blockEntities() + 4,
				"block entities: all " + with.blockEntities() + " block entities of the visible sections are reached through the list (" + before.blockEntities() + " before)");
		check(with.placedFound() == 4, "block entities: the sections of the chest, the sign, the banner and the floating chest are all listed (" + with.placedFound() + "/4)");
		check(with.listed() < with.vanillaSections(), "block entities: vanilla's loop now visits " + with.listed() + " sections instead of " + with.vanillaSections());
		boolean floatingAlone = context.computeOnClient(mc -> {
			SectionRenderDispatcher.RenderSection rs = mc.levelRenderer.viewArea().getRenderSectionAt(floating);
			return rs != null && !rs.getSectionMesh().hasRenderableLayers() && !rs.getSectionMesh().getRenderableBlockEntities().isEmpty();
		});
		check(floatingAlone, "block entities: the floating chest's section has no terrain geometry at all and is listed all the same");
		assertClean(context.computeOnClient(mc -> compare(mc, "with block entities")));

		// a still camera does not rebuild the list
		context.waitTicks(30);
		BlockEntities still = context.computeOnClient(mc -> blockEntityState(mc, v, placed));
		check(still.rebuilds() == with.rebuilds() && still.exact(), "block entities: 30 ticks with a still camera rebuild the list 0 times");

		// turning away and back: vanilla's list changes, the list follows
		context.runOnClient(mc -> turn(mc.player, 120F, 0));
		settle(context, sp);
		BlockEntities away = context.computeOnClient(mc -> blockEntityState(mc, v, placed));
		check(away.exact() && away.listedBlockEntities() == away.blockEntities(), "block entities: after a 120° turn the list equals vanilla's again (" + away.listed()
				+ " sections, " + away.placedFound() + "/4 of the placed ones still in view)");
		context.runOnClient(mc -> turn(mc.player, -120F, 0));
		settle(context, sp);

		// removing the floating chest takes its section off the list
		server.runCommand("setblock " + floating.getX() + " " + floating.getY() + " " + floating.getZ() + " minecraft:air");
		settle(context, sp);
		context.waitTicks(5);
		BlockEntities without = context.computeOnClient(mc -> blockEntityState(mc, v, placed));
		check(without.exact() && without.placedFound() == 3 && without.blockEntities() == with.blockEntities() - 1,
				"block entities: removing the floating chest drops exactly its section (" + without.placedFound() + "/4 listed, " + without.blockEntities() + " block entities)");

		// Chunk Culling off: vanilla's own list, untouched
		perf.chunkCulling = false;
		context.waitTicks(3);
		BlockEntities off = context.computeOnClient(mc -> blockEntityState(mc, v, placed));
		check(off.sameObject(), "block entities: with Chunk Culling off vanilla walks its own list");
		perf.chunkCulling = true;
		context.waitTicks(3);
		for (BlockPos p : List.of(chest, sign, banner, chestBase, signBase, bannerBase)) {
			server.runCommand("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:air");
		}
		settle(context, sp);
		BlockEntities end = context.computeOnClient(mc -> blockEntityState(mc, v, placed));
		check(end.exact() && end.blockEntities() == before.blockEntities(), "block entities: all removed – back to " + before.blockEntities());
	}

	private static BlockPos top(TestServerContext server, int x, int z) {
		return server.computeOnServer(srv -> new BlockPos(x, srv.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z));
	}

	// ------------------------------------------------------------------ switches

	private static void switches(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v, ChlorideConfig.Performance perf) {
		Result on = context.computeOnClient(mc -> compare(mc, "before the switches"));
		assertClean(on);
		check(on.mode == BfsVisibility.MODE_GRAPH, "Chunk Culling on: the own graph answers");
		perf.chunkCulling = false;
		perf.fogCulling = false;
		context.waitTicks(3);
		record Mirror(int mine, int vanilla, boolean sameOrder, int mode) {
		}
		Mirror m = context.computeOnClient(mc -> {
			ObjectArrayList<SectionRenderDispatcher.RenderSection> list = mc.levelRenderer.visibleSections();
			VisibleSet set = v.current();
			boolean same = set.count() == list.size();
			for (int i = 0; same && i < list.size(); i++) {
				same = set.slots()[i] == list.get(i).index;
			}
			return new Mirror(set.count(), list.size(), same, v.lastMode());
		});
		log("Chunk Culling + Fog Culling off: {}", m);
		check(m.sameOrder() && m.mode() == BfsVisibility.MODE_VANILLA, "Chunk Culling and Fog Culling off: the set is vanilla's list, same order (" + m.mine() + "/" + m.vanilla() + ")");
		assertClean(context.computeOnClient(mc -> compare(mc, "switches off")));
		perf.chunkCulling = true;
		perf.fogCulling = true;
		context.waitTicks(3);
		Result back = context.computeOnClient(mc -> compare(mc, "switches back on"));
		assertClean(back);
		check(back.mode == BfsVisibility.MODE_GRAPH && back.mine() < m.mine(), "switching Chunk Culling back on: the own graph again, and a tighter set (" + back.mine() + " < " + m.mine() + ")");
	}

	// ------------------------------------------------------------------ fog

	private static void fog(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v, double x, double y, double z) {
		TestServerContext server = sp.getServer();
		place(context, sp, x, y, z, 180, 30);
		settle(context, sp);
		Result clearAir = context.computeOnClient(mc -> compare(mc, "clear air"));
		assertClean(clearAir);
		server.runCommand("effect give @a minecraft:blindness 60 0 true");
		context.waitTicks(40);
		record Fog(float end, float alpha, int fogCulled, int count) {
		}
		Result r = context.computeOnClient(mc -> compare(mc, "blindness"));
		Fog f = context.computeOnClient(mc -> new Fog(Chloride.frame().fogEndBlocks, v.lastCamera().fogData.color.w, v.lastFogCulled(), v.current().count()));
		log("blindness fog: {} (clear air: {} drawn, {} fog-culled)", f, clearAir.mine, clearAir.fogCulled);
		assertClean(r);
		check(f.end() < 64 && f.fogCulled() > 0 && f.count() < clearAir.mine, "blindness: sections behind the opaque fog are dropped (" + f.fogCulled() + " dropped, "
				+ f.count() + " drawn instead of " + clearAir.mine + ", fog end " + f.end() + ")");
		ChlorideConfig.get().performance.fogCulling = false;
		context.waitTicks(3);
		int off = context.computeOnClient(mc -> v.lastFogCulled());
		check(off == 0, "Fog Culling off: no section is dropped for fog");
		ChlorideConfig.get().performance.fogCulling = true;
		server.runCommand("effect clear @a");
		context.waitTicks(40);
		settle(context, sp);
		assertClean(context.computeOnClient(mc -> compare(mc, "fog cleared")));
	}

	// ------------------------------------------------------------------ allocation and speed

	private record Timing(long cachedBytes, double cachedNs, long panBytes, long panMedian, long panP99, int panVersions, int panChanges, long panSearches,
			long panPasses, long flightBytes, long flightMedian, long flightP99, long flightSearches, long flightPasses, int flightVersions, long passBytes,
			long passMedian, long passP99, long searchBytes, long searchMedian, long searchP99, int visible, int total, int occluded, boolean versionStable,
			boolean versionExact, Motion pan, Motion flight) {
	}

	/**
	 * Sampled frames of a movement against the per-section box fasit ({@link #cut}), summed: sections drawn, needed (in
	 * the exact cull frustum, not fully fogged), missing, loose, fog-culled in view (graph's count) and what the cut to
	 * vanilla's backed-off frustum would have drawn.
	 */
	private record Motion(int frames, int drawn, int needed, int missing, int loose, int fogCulled, int fogMisfits, int backedOff) {
		String per(int sum) {
			return String.format(Locale.ROOT, "%.1f", sum / (double) Math.max(1, frames));
		}

		String share() {
			return String.format(Locale.ROOT, "%.1f", 100.0 * drawn / Math.max(1, backedOff));
		}
	}

	private static Motion motion(BfsVisibility v, FrameInfo frame, CameraRenderState[] cameras, int every) {
		int frames = 0, drawn = 0, needed = 0, missing = 0, loose = 0, fog = 0, misfits = 0, backedOff = 0;
		for (int i = 0; i < cameras.length; i += every) {
			v.update(cameras[i], frame);
			Cut k = cut(v, cameras[i], frame);
			frames++;
			drawn += k.drawn();
			needed += k.needed();
			missing += k.missing();
			loose += k.loose();
			fog += v.lastFogCulled();
			misfits += k.fogCountFits(v.lastFogCulled()) ? 0 : 1;
			backedOff += k.backedOff();
		}
		return new Motion(frames, drawn, needed, missing, loose, fog, misfits, backedOff);
	}

	private static CameraRenderState synthetic(CameraRenderState real, Matrix4f matrix, float yaw, double x, double y, double z) {
		CameraRenderState s = new CameraRenderState();
		s.pos = new Vec3(x, y, z);
		s.initialized = true;
		s.smartCull = true;
		s.isFrustumCaptured = false;
		s.fogData = real.fogData;
		// projection × view of the real frame, turned around the vertical axis
		Frustum f = new Frustum(new Matrix4f().rotationY(yaw), new Matrix4f(matrix));
		f.prepare(x, y, z);
		s.cullFrustum = f;
		return s;
	}

	private static long percentile(long[] values, double q) {
		long[] copy = values.clone();
		Arrays.sort(copy);
		return copy[(int) Math.min(copy.length - 1, Math.max(0, Math.ceil(q * copy.length) - 1))];
	}

	/**
	 * Times and allocation of {@code update} at the current spot, on the render thread between two frames, with camera
	 * states made here: the still camera (cache), a 360° pan in 1° steps (the view and fog pass only), a flight of 64
	 * blocks and back at half a block per frame (the pass every frame, the search at each new section), and the full
	 * search alone. What the frames of the pan and the flight hold is checked against the box fasit on the side.
	 */
	private static void measure(ClientGameTestContext context, BfsVisibility v, String label) {
		Timing t = context.computeOnClient(mc -> {
			com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
			long tid = Thread.currentThread().threadId();
			CoreRuntime.SECTIONS.drain();
			CameraRenderState cam = v.lastCamera();
			FrameInfo frame = Chloride.frame();
			Matrix4f matrix = new Matrix4f(((FrustumAccessor) cam.cullFrustum).chloride$graphMatrix());
			double x = cam.pos.x, y = cam.pos.y, z = cam.pos.z;
			CameraRenderState[] pan = new CameraRenderState[360];
			for (int i = 0; i < pan.length; i++) {
				pan[i] = synthetic(cam, matrix, (float) Math.toRadians(i), x, y, z);
			}
			CameraRenderState[] flight = new CameraRenderState[256];
			for (int i = 0; i < flight.length; i++) {
				int k = i < 128 ? i : 255 - i;
				flight[i] = synthetic(cam, matrix, 0, x + k * 0.5, y, z + k * 0.25);
			}
			long[] panNs = new long[pan.length * 4], flightNs = new long[flight.length * 4], searchNs = new long[300], passNs = new long[pan.length * 4];

			// warm-up: JIT and table growth
			v.update(cam, frame);
			for (int round = 0; round < 6; round++) {
				for (CameraRenderState s : pan) {
					v.update(s, frame);
				}
				for (CameraRenderState s : flight) {
					v.update(s, frame);
				}
			}
			for (int i = 0; i < 300; i++) {
				v.invalidate();
				v.update(cam, frame);
			}
			for (int i = 0; i < 2000; i++) {
				v.invalidateFrame();
				v.update(pan[i % pan.length], frame);
			}
			v.invalidateFrame();
			v.update(cam, frame);
			try {
				Thread.sleep(230); // a camera at rest: the next update cuts to the exact frustum, and that set must then stay
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			v.update(cam, frame);
			int version = v.current().version();
			long probe0 = mx.getThreadAllocatedBytes(tid);
			long probe = mx.getThreadAllocatedBytes(tid) - probe0;

			// the still camera
			int n = 20_000;
			long b0 = mx.getThreadAllocatedBytes(tid);
			long t0 = System.nanoTime();
			for (int i = 0; i < n; i++) {
				v.update(cam, frame);
			}
			long t1 = System.nanoTime();
			long cachedBytes = mx.getThreadAllocatedBytes(tid) - b0 - probe;
			boolean versionStable = v.current().version() == version;
			int visible = v.current().count(), total = v.lastTotal(), occluded = v.lastOccluded();

			// the pan
			long searches = v.fullRebuilds() + v.incrementalRuns();
			long passes = v.recomputes();
			int versions = v.current().version();
			b0 = mx.getThreadAllocatedBytes(tid);
			for (int i = 0; i < panNs.length; i++) {
				CameraRenderState s = pan[i % pan.length];
				long a = System.nanoTime();
				v.update(s, frame);
				panNs[i] = System.nanoTime() - a;
			}
			long panBytes = mx.getThreadAllocatedBytes(tid) - b0 - probe;
			int panVersions = v.current().version() - versions;
			long panSearches = v.fullRebuilds() + v.incrementalRuns() - searches;
			long panPasses = v.recomputes() - passes;

			// the version moves exactly when the drawn set changes (one more round, not timed)
			boolean exact = true;
			int changes = 0;
			for (CameraRenderState s : pan) {
				long h0 = hash(v.current());
				int v0 = v.current().version();
				v.update(s, frame);
				boolean changed = hash(v.current()) != h0;
				if (changed) {
					changes++;
				}
				exact &= changed == (v.current().version() != v0);
			}

			// the flight
			searches = v.fullRebuilds();
			passes = v.recomputes();
			versions = v.current().version();
			b0 = mx.getThreadAllocatedBytes(tid);
			for (int i = 0; i < flightNs.length; i++) {
				CameraRenderState s = flight[i % flight.length];
				long a = System.nanoTime();
				v.update(s, frame);
				flightNs[i] = System.nanoTime() - a;
			}
			long flightBytes = mx.getThreadAllocatedBytes(tid) - b0 - probe;
			long flightSearches = v.fullRebuilds() - searches;
			long flightPasses = v.recomputes() - passes;
			int flightVersions = v.current().version() - versions;

			// what those frames hold: every 6th pan frame and every 4th flight frame against the box fasit (not timed)
			Motion panMotion = motion(v, frame, pan, 6), flightMotion = motion(v, frame, flight, 4);

			// the frustum and fog pass alone: every frame cut again, whatever the guard band says
			v.update(cam, frame);
			b0 = mx.getThreadAllocatedBytes(tid);
			for (int i = 0; i < passNs.length; i++) {
				CameraRenderState s = pan[i % pan.length];
				v.invalidateFrame();
				long a = System.nanoTime();
				v.update(s, frame);
				passNs[i] = System.nanoTime() - a;
			}
			long passBytes = mx.getThreadAllocatedBytes(tid) - b0 - probe;

			// the full search (and the pass after it)
			v.update(cam, frame);
			b0 = mx.getThreadAllocatedBytes(tid);
			for (int i = 0; i < searchNs.length; i++) {
				v.invalidate();
				long a = System.nanoTime();
				v.update(cam, frame);
				searchNs[i] = System.nanoTime() - a;
			}
			long searchBytes = mx.getThreadAllocatedBytes(tid) - b0 - probe;
			v.invalidate();
			return new Timing(Math.max(0, cachedBytes), (t1 - t0) / (double) n, Math.max(0, panBytes), percentile(panNs, 0.5), percentile(panNs, 0.99),
					panVersions, changes, panSearches, panPasses, Math.max(0, flightBytes), percentile(flightNs, 0.5), percentile(flightNs, 0.99), flightSearches,
					flightPasses, flightVersions, Math.max(0, passBytes), percentile(passNs, 0.5), percentile(passNs, 0.99), Math.max(0, searchBytes),
					percentile(searchNs, 0.5), percentile(searchNs, 0.99), visible, total, occluded, versionStable, exact, panMotion, flightMotion);
		});
		log("ALLOCATION/SPEED [{}]: {} drawn of {} sections with geometry ({} occluded) · still camera {} ns, {} B over 20000 · "
				+ "pan 1°/frame: median {} µs p99 {} µs per frame, {} passes and {} new versions in 1440 frames, {} searches, {} B · "
				+ "flight 0.5 block/frame: median {} µs p99 {} µs per frame, {} passes, {} new versions and {} searches in 1024 frames, {} B · "
				+ "frustum+fog pass alone: median {} µs p99 {} µs, {} B over 1440 · full search + pass: median {} µs p99 {} µs, {} B over 300",
				label, t.visible(), t.total(), t.occluded(), String.format(Locale.ROOT, "%.0f", t.cachedNs()), t.cachedBytes(), micros(t.panMedian()),
				micros(t.panP99()), t.panPasses(), t.panVersions(), t.panSearches(), t.panBytes(), micros(t.flightMedian()), micros(t.flightP99()),
				t.flightPasses(), t.flightVersions(), t.flightSearches(), t.flightBytes(), micros(t.passMedian()), micros(t.passP99()), t.passBytes(),
				micros(t.searchMedian()), micros(t.searchP99()), t.searchBytes());
		Motion pan = t.pan(), flight = t.flight();
		log("SECTIONS IN MOTION [{}]: pan {} drawn per frame ({} needed by the exact cull frustum, {} with vanilla's backed-off frustum → {} %), {} fog-culled in view · "
				+ "flight {} drawn per frame ({} needed, {} backed-off → {} %), {} fog-culled in view · {} + {} frames against the box fasit: {} + {} holes, {} + {} loose",
				label, pan.per(pan.drawn()), pan.per(pan.needed()), pan.per(pan.backedOff()), pan.share(), pan.per(pan.fogCulled()), flight.per(flight.drawn()),
				flight.per(flight.needed()), flight.per(flight.backedOff()), flight.share(), flight.per(flight.fogCulled()), pan.frames(), flight.frames(), pan.missing(),
				flight.missing(), pan.loose(), flight.loose());
		check(pan.missing() == 0 && flight.missing() == 0, label + ": 0 holes while panning and flying – every section the search sees whose box touches the frame's cull "
				+ "frustum is in the frame's set (" + pan.needed() + " + " + flight.needed() + " sections in " + pan.frames() + " + " + flight.frames() + " frames)");
		if (!BfsVisibility.guardBand()) {
			check(pan.loose() == 0 && flight.loose() == 0 && pan.fogMisfits() == 0 && flight.fogMisfits() == 0, label + ": while panning and flying every frame is cut to its "
					+ "own view and fog – no member further out than the margin, none fully fogged, the fog count fits the fasit");
			check(pan.drawn() <= pan.backedOff() && flight.drawn() <= flight.backedOff(), label + ": panning and flying draw no more than the cut to vanilla's backed-off "
					+ "frustum (" + pan.share() + " % / " + flight.share() + " %)");
		}
		check(t.cachedBytes() == 0, label + ": 0 bytes allocated by 20000 cached updates (got " + t.cachedBytes() + ")");
		check(t.panBytes() == 0, label + ": 0 bytes allocated by 1440 frames of panning (got " + t.panBytes() + ")");
		check(t.passBytes() == 0, label + ": 0 bytes allocated by 1440 frustum/fog passes (got " + t.passBytes() + ")");
		if (BfsVisibility.guardBand()) {
			check(t.panPasses() < 1440 / 2 && t.panVersions() <= t.panPasses(), label + ": guard band: panning 1° per frame cuts the set in fewer than half of the frames ("
					+ t.panPasses() + " of 1440) and never moves the version without a pass");
			check(t.flightPasses() < 1024 / 2, label + ": guard band: flying half a block per frame cuts the set in fewer than half of the frames (" + t.flightPasses()
					+ " of 1024)");
		} else {
			check(t.panPasses() >= 1440 - 1 && t.panVersions() < t.panPasses(), label + ": panning 1° per frame cuts every frame to its own view (" + t.panPasses()
					+ " of 1440) and moves the version only when the set changed (" + t.panVersions() + " new versions)");
			// (the flight turns round twice: the two frames at each turning point share one camera)
			check(t.flightPasses() >= 1024 - 8 && t.flightVersions() <= t.flightPasses(), label + ": flying half a block per frame cuts every frame for its own camera position ("
					+ t.flightPasses() + " of 1024, " + t.flightVersions() + " new versions)");
		}
		check(t.flightBytes() == 0, label + ": 0 bytes allocated by 1024 flight frames incl. " + t.flightSearches() + " searches (got " + t.flightBytes() + ")");
		check(t.searchBytes() == 0, label + ": 0 bytes allocated by 300 full searches (got " + t.searchBytes() + ")");
		check(t.versionStable(), label + ": recomputing an unchanged frame keeps the version");
		check(t.versionExact(), label + ": over a 360° pan the version moves exactly when the drawn set changes (" + t.panChanges() + " of 360 steps)");
		check(t.panSearches() == 0, label + ": panning runs 0 searches");
		check(t.flightSearches() >= 4 && t.flightSearches() <= 64, label + ": the flight searches once per new camera section (" + t.flightSearches() + " over 4 passes)");
		check(t.cachedNs() < 2_000, label + ": a cached update costs under 2 µs (" + t.cachedNs() + " ns)");
		check(t.passMedian() < 250_000, label + ": the frustum/fog pass stays under 250 µs median even on a loaded machine (" + micros(t.passMedian()) + " µs)");
		check(t.panMedian() < 50_000 && t.flightMedian() < 50_000, label + ": the median frame while panning and flying costs under 50 µs (" + micros(t.panMedian())
				+ " / " + micros(t.flightMedian()) + " µs)");
	}

	private static String micros(long nanos) {
		return String.format(Locale.ROOT, "%.1f", nanos / 1000.0);
	}

	// ------------------------------------------------------------------ render distance

	private static void renderDistance(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v) {
		Counters before = context.computeOnClient(mc -> Counters.of(v));
		int countBefore = context.computeOnClient(mc -> v.current().count());
		context.runOnClient(mc -> mc.options.renderDistance().set(SMALL_RENDER_DISTANCE));
		settle(context, sp);
		record Rd(int count, int farthest, Counters c) {
		}
		Rd rd = context.computeOnClient(mc -> {
			VisibleSet set = v.current();
			Vec3 cam = mc.gameRenderer.mainCamera().position();
			int camX = SectionPos.blockToSectionCoord(cam.x), camZ = SectionPos.blockToSectionCoord(cam.z);
			int far = 0;
			for (int i = 0; i < set.count(); i++) {
				long node = Chloride.slots().nodeOf(set.slots()[i]);
				far = Math.max(far, Math.max(Math.abs(SectionPos.x(node) - camX), Math.abs(SectionPos.z(node) - camZ)));
			}
			return new Rd(set.count(), far, Counters.of(v));
		});
		log("render distance {} → {}: {} → {} sections, farthest {} sections away · {} → {} · mode {}", RENDER_DISTANCE, SMALL_RENDER_DISTANCE, countBefore, rd.count(),
				rd.farthest(), before, rd.c(), context.computeOnClient(mc -> v.lastMode() + " · " + v.describeGraph()));
		check(rd.c().full() > before.full() && rd.c().version() != before.version(), "a render-distance change runs the search and changes the set");
		check(rd.farthest() <= SMALL_RENDER_DISTANCE + 1 && rd.count() < countBefore, "after render distance " + SMALL_RENDER_DISTANCE + " every section is within " + SMALL_RENDER_DISTANCE + " (+1) chunks and the set shrank (farthest " + rd.farthest() + ")");
		assertClean(context.computeOnClient(mc -> compare(mc, "small render distance")));
		context.runOnClient(mc -> mc.options.renderDistance().set(RENDER_DISTANCE));
		settle(context, sp);
		assertClean(context.computeOnClient(mc -> compare(mc, "render distance back")));
	}

	private static final int RISE_FROM = 8, RISE_TO = 16;

	/**
	 * docs/06 kap. 3: after the render distance was raised in the middle of a session, single sections at the horizon
	 * stayed unbuilt – and so undrawn – for good. Vanilla's incremental search drops a far section when the sections its
	 * line-of-sight walk crosses have no search node yet, and only looks again from a new camera section; the build queue
	 * finds unbuilt sections only in vanilla's list (graph starts vanilla's search over once a burst of new sections is
	 * built). {@link #compare} cannot see that hole (a ray that ends in an unbuilt section is excused: vanilla has nothing
	 * to draw there either), so this asks more: once the world has settled, no view ray in range and out of the fog may
	 * end in a section that was never built while its chunk and the chunks around it are loaded – and the comparison with
	 * vanilla stays clean. Twice: raised in place, and raised elsewhere with the camera back afterwards (the bench's way),
	 * at eight headings each.
	 */
	private static void renderDistanceRise(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v, double x, double y, double z) {
		boolean round = roundArea;
		roundArea = true;
		int rdBefore = context.computeOnClient(mc -> mc.options.renderDistance().get());
		long refreshesBefore = Chloride.stats().snapshot().getOrDefault("graph.vanillaRefreshes", 0L);
		try {
			setRenderDistance(context, RISE_FROM);
			place(context, sp, x, y, z, 180, 2);
			settle(context, sp);
			risePoses(context, sp, v, "render distance " + RISE_FROM, x, y, z);
			setRenderDistance(context, RISE_TO);
			settle(context, sp);
			risePoses(context, sp, v, "render distance " + RISE_FROM + " → " + RISE_TO + " in place", x, y, z);

			setRenderDistance(context, RISE_FROM);
			settle(context, sp);
			place(context, sp, x + 700, y + 10, z - 500, 45, 20);
			settle(context, sp);
			setRenderDistance(context, RISE_TO);
			context.waitTicks(40);
			place(context, sp, x, y, z, 180, 2);
			settle(context, sp);
			risePoses(context, sp, v, "render distance " + RISE_FROM + " → " + RISE_TO + " elsewhere, then back", x, y, z);
			// leave the session at the render distance it had before
			setRenderDistance(context, rdBefore);
			settle(context, sp);
		} finally {
			roundArea = round;
		}
		long refreshes = Chloride.stats().snapshot().getOrDefault("graph.vanillaRefreshes", 0L) - refreshesBefore;
		log("render distance rise: vanilla's search was started over {} times once new sections stopped arriving", refreshes);
		check(refreshes > 0, "render distance rise: vanilla's search was started over after the bursts of new sections (" + refreshes + ")");
	}

	private static void setRenderDistance(ClientGameTestContext context, int chunks) {
		context.runOnClient(mc -> {
			mc.options.renderDistance().set(chunks);
			// the server sends each player min(its view distance, the distance the client last asked for): ask
			mc.options.broadcastOptions();
		});
	}

	private static void risePoses(ClientGameTestContext context, TestSingleplayerContext sp, BfsVisibility v, String name, double x, double y, double z) {
		for (int yaw = 0; yaw < 360; yaw += 45) {
			int heading = yaw;
			context.runOnClient(mc -> {
				LocalPlayer p = mc.player;
				p.snapTo(x, y, z, heading, 2);
				p.setOldPosAndRot();
			});
			context.waitTicks(20);
			context.waitFor(mc -> mc.levelRenderer.hasRenderedAllSections(), CHUNK_TIMEOUT);
			context.waitTicks(20);
			String pose = name + ", heading " + heading;
			String[] holes = context.computeOnClient(mc -> unbuiltInView(mc, v));
			if (!holes[0].equals("0")) {
				// a build that is still on its way is no hole: it is there after a short wait, a hole stays
				log("pose {}: {} view rays end in unbuilt sections at first ({}) – once more", pose, holes[0], holes[1]);
				retries++;
				context.waitTicks(40);
				holes = context.computeOnClient(mc -> unbuiltInView(mc, v));
			}
			log("pose {}: {} view rays end in unbuilt sections {}", pose, holes[0], holes[1]);
			check(holes[0].equals("0"), pose + ": every section in view with its chunks loaded is built and drawn – 0 view rays end in an unbuilt section"
					+ (holes[0].equals("0") ? "" : " (" + holes[0] + ": " + holes[1] + ")"));
			Result r = context.computeOnClient(mc -> compare(mc, pose));
			log("pose {}: {}", pose, r);
			assertClean(r);
			// docs/06 kap. 8.3: building every unbuilt section the own graph reaches drew hidden caves (+11–42 % here)
			check(r.mine() <= r.vanilla() + r.vanilla() / 10 + 16, pose + ": the drawn set is no larger than vanilla's list (+10 %): " + r.mine() + " drawn, "
					+ r.vanilla() + " listed by vanilla");
		}
	}

	/**
	 * View rays (in range, out of the fog) that end in a section without a mesh whose chunk and the eight around it are
	 * loaded – vanilla builds such a section and so must Chloride. {count, the first few such sections}.
	 */
	private static String[] unbuiltInView(Minecraft mc, BfsVisibility v) {
		CoreRuntime.SECTIONS.drain();
		v.update(v.lastCamera(), Chloride.frame());
		Camera camera = mc.gameRenderer.mainCamera();
		Vec3 cam = camera.position();
		CameraRenderState state = v.lastCamera();
		FogData fog = state == null ? null : state.fogData;
		double envEnd = fog == null ? Double.MAX_VALUE : positiveOrMax(fog.environmentalEnd);
		double rdEnd = fog == null ? Double.MAX_VALUE : positiveOrMax(fog.renderDistanceEnd);
		int vd = mc.options.getEffectiveRenderDistance();
		int csx = Mth.floor(cam.x) >> 4, csy = Mth.floor(cam.y) >> 4, csz = Mth.floor(cam.z) >> 4;
		int minSy = mc.level.getMinSectionY(), maxSy = mc.level.getMaxSectionY();
		double reach = (vd + 2) * 16.0 * 1.5;
		Vector4f[] corners = camera.getCullFrustum().getFrustumPoints();
		int bad = 0;
		List<String> where = new ArrayList<>();
		java.util.Set<Long> seen = new java.util.HashSet<>();
		for (int gy = 0; gy < 108; gy++) {
			for (int gx = 0; gx < 192; gx++) {
				float u = (gx + 0.5F) / 192, w = (gy + 0.5F) / 108;
				Vector3f dir = bilerp(corners, 4, u, w).sub(bilerp(corners, 0, u, w)).normalize();
				Vec3 to = cam.add(dir.x * reach, dir.y * reach, dir.z * reach);
				BlockHitResult hit = mc.level.clip(new ClipContext(cam, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, CollisionContext.empty()));
				if (hit.getType() != HitResult.Type.BLOCK || foggedPoint(cam, hit.getLocation(), envEnd, rdEnd)) {
					continue;
				}
				long node = SectionPos.asLong(hit.getBlockPos());
				SectionRenderDispatcher.RenderSection rs = mc.levelRenderer.viewArea().getRenderSectionAt(hit.getBlockPos());
				if (rs == null || rs.getSectionNode() != node || rs.getSectionMesh() != CompiledSectionMesh.UNCOMPILED
						|| !inRange(node, csx, csy, csz, vd, minSy, maxSy)) {
					continue;
				}
				int sx = SectionPos.x(node), sz = SectionPos.z(node);
				boolean loaded = true;
				for (int dz = -1; dz <= 1 && loaded; dz++) {
					for (int dx = -1; dx <= 1 && loaded; dx++) {
						loaded = mc.level.hasChunk(sx + dx, sz + dz);
					}
				}
				if (!loaded) {
					continue; // vanilla does not build it yet either
				}
				bad++;
				if (seen.add(node) && where.size() < 6) {
					where.add(SectionPos.of(node) + " " + Math.max(Math.abs(sx - csx), Math.abs(sz - csz)) + " chunks away, listed by vanilla "
							+ mc.levelRenderer.visibleSections().contains(rs) + ", reachable " + v.reachable(rs.index));
				}
			}
		}
		return new String[] {Integer.toString(bad), where.toString()};
	}

	// ------------------------------------------------------------------ stats and F3

	private static void statsAndDebug(ClientGameTestContext context, BfsVisibility v, Map<String, Long> before) {
		Map<String, Long> after = Chloride.stats().snapshot();
		for (String id : List.of("graph.visible", "graph.rebuilds", "graph.occluded", "graph.fogCulled", "graph.fogculled", "graph.recomputes", "graph.cache.hits",
				"graph.versions", "graph.nanos.count", "graph.update.nanos.count")) {
			check(after.getOrDefault(id, 0L) > before.getOrDefault(id, 0L), "stats: " + id + " moved (" + before.getOrDefault(id, 0L) + " → " + after.get(id) + ")");
		}
		log("STATS: graph.nanos median {} ns p99 {} ns over the last 4096 frames · graph.rebuilds {} · graph.incremental {} · graph.occluded {} · graph.fogCulled {}",
				after.get("graph.nanos.median"), after.get("graph.nanos.p99"), after.get("graph.rebuilds"), after.get("graph.incremental"), after.get("graph.occluded"),
				after.get("graph.fogCulled"));
		List<String> lines = context.computeOnClient(mc -> {
			List<String> out = new ArrayList<>();
			Chloride.stats().appendDebug(out);
			return out;
		});
		String line = lines.stream().filter(l -> l.startsWith("Chloride graph")).findFirst().orElse("");
		log("F3: {}", line);
		check(line.contains("[own]") && line.contains("occluded -") && line.contains("frustum -") && line.contains("fog -") && line.contains("search"),
				"F3 shows graph's line with the own graph, occluded/frustum/fog counts and the searches: " + line);
	}
}
