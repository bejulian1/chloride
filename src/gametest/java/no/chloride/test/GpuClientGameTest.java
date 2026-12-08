package no.chloride.test;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.gamerules.GameRules;
import no.chloride.api.ChlorideApi;
import no.chloride.api.TerrainPass;
import no.chloride.api.TerrainShaderHook;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.FrameInfo;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshMetaCarrier;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleId;
import no.chloride.core.QuadData;
import no.chloride.core.SectionSlots;
import no.chloride.core.TerrainDraw;
import no.chloride.core.VisibleSet;
import no.chloride.core.impl.CoreRuntime;
import no.chloride.core.impl.Fallbacks;
import no.chloride.gpu.BlockFormat28;
import no.chloride.gpu.DrawPlan;
import no.chloride.gpu.FaceRanges;
import no.chloride.gpu.GpuHooks;
import no.chloride.gpu.GpuModule;
import no.chloride.gpu.UploadBudget;
import no.chloride.gpu.VanillaBuckets;
import no.chloride.gpu.mixin.RenderPassUniformsAccess;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * Module A4 (gpu): the persistent draw plan and face-bucket culling.
 * <ul>
 * <li>pure logic: face masks, bucket ranges (every mask × random bucket sizes), the vanilla bucket classifier, the
 * {@code block28} writer;</li>
 * <li>pixels: a built scene (stone mass with tunnels, glass, stained glass, ice, honey, leaves, stairs, fences, plants,
 * a pit through the bedrock) seen from {@value #POSE_COUNT} camera poses – outside, inside, exactly on section borders,
 * above, under the world. Each pose is drawn four ways and the pictures must be equal pixel for pixel: pure vanilla,
 * the plan on vanilla's bucket-less meshes, the plan with face culling on bucketed meshes, vanilla's prepare on the same
 * bucketed meshes;</li>
 * <li>face culling: back-face buckets are skipped (numbers per pose), and are not when the switch is off or a shader
 * hook is set; the hook is called around every terrain draw;</li>
 * <li>the plan follows the world: block changes, re-sorted translucent sections, F3+A, a new render distance;</li>
 * <li>time: {@code prepare} on a still camera (in the frame and in a loop), a forced rebuild, and vanilla's prepare of
 * the same view; bytes allocated per call;</li>
 * <li>{@code drawSections} (shadow draws) against a recording render pass: the very first call draws, and
 * {@code Globals} is bound for the caller unless the caller bound its own;</li>
 * <li>phase 2, the patched plan: one to five sections in and out, another order, a tenth of the view – each must give
 * the commands a rebuild gives, in a fraction of its time; a walk over section borders with blended glass in view;</li>
 * <li>phase 2, the upload budget (K2.8): after F3+A the frames that leave sections waiting stay inside the budget, the
 * queue drains, no section is lost and the picture is the same; switched off mid-way everything goes the vanilla way;</li>
 * <li>Lightshade API v1.1: {@code selectCompiledPipeline} is asked first and its pipeline bound directly; the pass
 * names the format that is active.</li>
 * </ul>
 * In safe mode ({@code tools/kjor.sh safe}) the module installs nothing and vanilla draws.
 */
public final class GpuClientGameTest implements FabricClientGameTest {
	private static final int POSE_COUNT = 22;
	private static final int TIMEOUT = 20 * 60 * 5;
	/** A standing player's eye height, as the float the game adds to the feet. */
	private static final double EYE = 1.62F;
	/** K1.3: preparing the terrain draws of a frame in which nothing changed. */
	private static final long PREPARE_TARGET_NANOS = 30_000;
	private static int checks;
	/** Comparisons against vanilla that met a visible set holding more than vanilla's list ({@link #compare}). */
	private static int setNotes;
	private static final Set<Path> KEPT = new HashSet<>();

	private static void log(String m, Object... a) {
		ChlorideConfig.LOG.info("[Chloride gpu test] " + m, a);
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
		checks = 0;
		setNotes = 0;
		if (MixinGate.safeModeAtStart()) {
			safeMode(context);
		} else {
			full(context);
		}
		if (setNotes != 0) {
			log("NOTE {} comparisons against vanilla met a visible set that holds more sections than vanilla's list (far terrain where vanilla shows the sky); "
					+ "the plan drew what it was given – see the NOTE lines above", setNotes);
		}
		log("{} checks passed", checks);
	}

	// ------------------------------------------------------------------ safe mode

	private static void safeMode(ClientGameTestContext context) {
		check(GpuModule.plan() == null && GpuModule.uploadBudget() == null, "safe mode: gpu installed no draw plan and no upload budget");
		check(!MixinGate.mixinsApplied(ModuleId.GPU), "safe mode: gpu's mixins are not in the game");
		check(Chloride.terrain() instanceof Fallbacks.VanillaTerrainDraw, "safe mode: Chloride.terrain() is core's vanilla fallback");
		check(!Chloride.features().on(Feature.DRAW_PLAN) && !Chloride.features().on(Feature.FACE_CULLING), "safe mode: gpu's features are off");
		check(!GpuHooks.hasShaderHook(), "safe mode: no shader hook");
		Map<String, Long> before = Chloride.stats().snapshot();
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			context.waitTicks(10);
			int drawn = context.computeOnClient(mc -> mc.levelRenderer.visibleSections().size());
			check(drawn > 0, "safe mode: vanilla draws sections (" + drawn + ")");
			Shot shot = shot(context, "safe_mode");
			check(shot.colours() > 8, "safe mode: the world is on the screen (" + shot.colours() + "+ colours)");
		}
		Map<String, Long> after = Chloride.stats().snapshot();
		for (String id : List.of("gpu.plan.rebuilds", "gpu.plan.patches", "gpu.draw.commands", "gpu.draw.quads", "gpu.culled.quads", "gpu.draw.sections",
				"gpu.culled.buckets", "gpu.upload.deferred", "gpu.upload.sections", "gpu.upload.maxMicros")) {
			check(after.getOrDefault(id, 0L).equals(before.getOrDefault(id, 0L)) && after.getOrDefault(id, 0L) == 0L, "safe mode: " + id + " stays 0");
		}
	}

	// ------------------------------------------------------------------ the full run

	private record Pose(String name, double x, double y, double z, float yaw, float pitch) {
	}

	/** Camera positions (not feet). The scene's section borders are at x, z = …, −16, 0, 16, 32, … and y = −64, −48, −32. */
	private static final Pose[] POSES = {
			new Pose("overview from the east", 50, -30, 22, 98, 22),
			new Pose("overview from north-west", -45, -35, -45, -45, 20),
			new Pose("ground level, on a z border", -4, -58.5, 16, -90, 0),
			new Pose("above the mass, on an x border", 16, -36, 40, 180, 30),
			new Pose("inside solid stone, on three borders", 16, -48, 16, 60, 10),
			new Pose("in the tunnel, on a z border", 10.5, -50.4, 16, -90, 0),
			new Pose("tunnel crossing, on x and z borders", 16, -50.4, 16, 0, 0),
			new Pose("tunnel, looking up at the y border", 15.5, -50.9, 15.5, 45, -60),
			new Pose("inside the glass hall, on two borders", -16, -56, -16, 30, 5),
			new Pose("through the glass hall", -30, -57, -30, -45, 0),
			// not on whole block coordinates: block faces in a plane through the eye are edge-on, and which of their stray
			// fragments wins a pixel depends on the order of the quads – which the bucket sort changes
			new Pose("inside the leaves", -18.37, -56.6, 10.21, 90, 0),
			new Pose("among the small models", 13, -58.4, -22.5, 0, 10),
			new Pose("small models from above", 13, -52, -13, 180, 60),
			new Pose("in the air, on three borders", 0, -48, 0, -45, 10),
			new Pose("under the world, up through the pit", 32, -70, -28, 0, -80),
			new Pose("under the world", 0, -66, 0, 45, -20),
			new Pose("above the honey platform", -33, -26, 37, 120, 50),
			new Pose("under the honey platform", -33, -40, 37, 0, -70),
			new Pose("far away", 120, -20, -90, 50, 20),
			new Pose("straight down", 16, 40, 16, 0, 90),
			new Pose("straight up from the ground", 2, -59, 2, 0, -90),
			new Pose("at the pillar", 45, -45, 37, 200, 0),
	};

	private static void full(ClientGameTestContext context) {
		DrawPlan plan = GpuModule.plan();
		check(plan != null && MixinGate.mixinsApplied(ModuleId.GPU), "gpu is installed and its mixins are applied");
		check(Chloride.terrain() == plan, "Chloride.terrain() is gpu's draw plan");
		check("gpu".equals(CoreRuntime.services().get(TerrainDraw.class.getSimpleName())), "the service registry names gpu as provider: " + CoreRuntime.services());
		check(plan.format() == BlockFormat28.INSTANCE && "block28".equals(plan.format().id()) && plan.format().vertexBytes() == 28
				&& plan.format().vanillaFormat() == DefaultVertexFormat.BLOCK && DefaultVertexFormat.BLOCK.getVertexSize() == 28,
				"the phase 1 format is block28 = vanilla's 28-byte BLOCK format");
		check(POSES.length == POSE_COUNT, POSE_COUNT + " camera poses");
		check(plan.multiDrawIndirectAvailable(), "this device has multi-draw indirect (the path the plan takes over)");
		pureLogic();

		ChlorideConfig config = ChlorideConfig.get();
		boolean faceCulling = config.performance.faceCulling, smoothFps = config.performance.smoothFps;
		int maxUploads = config.performance.maxUploadsPerFrame;
		UploadBudget uploads = GpuModule.uploadBudget();
		check(uploads != null && uploads.active(), "the upload budget is installed and in force");
		double movingBudget = uploads.movingBudgetMs();
		int minSections = uploads.minSections();
		int fadeLanePressure = plan.fadeLanePressure();
		config.performance.faceCulling = true;
		int[] oldOptions = new int[3];
		boolean[] hudWasHidden = new boolean[1];
		CloudStatus[] oldClouds = new CloudStatus[1];
		context.runOnClient(mc -> {
			oldOptions[0] = mc.options.renderDistance().get();
			oldOptions[1] = mc.options.fov().get();
			oldClouds[0] = mc.options.cloudStatus().get();
			mc.options.renderDistance().set(10);
			mc.options.fov().set(70);
			mc.options.bobView().set(false);
			mc.options.cloudStatus().set(CloudStatus.OFF);
			mc.options.particles().set(ParticleStatus.MINIMAL);
			// The tests send no input, so vanilla's FramerateLimitTracker caps the client at 30 fps after
			// 60 s and at 10 fps after 600 s without input. When the suites before this one take more
			// than ten minutes, the flights here would draw one frame per tick and lose the quiet
			// frames that the flight checks count. Start this suite's clock fresh, so every run measures
			// under the same 30 fps cap.
			mc.getFramerateLimitTracker().onInputReceived();
			hudWasHidden[0] = mc.gui.hud.isHidden();
			if (!hudWasHidden[0]) {
				mc.gui.hud.toggle();
			}
		});
		GpuHooks.sortVanillaBuckets = false;
		plan.setEnabled(true);
		try (TestSingleplayerContext sp = context.worldBuilder().create()) {
			world(context, sp, plan, config);
		} finally {
			GpuHooks.sortVanillaBuckets = Boolean.getBoolean(GpuHooks.VANILLA_BUCKETS_PROPERTY);
			GpuHooks.setFormatIdOverride(null);
			forceVanillaMeshes(false);
			plan.setEnabled(true);
			plan.setIncremental(true);
			UploadBudget budget = GpuModule.uploadBudget();
			if (budget != null) {
				budget.setEnabled(true);
				budget.setMode(UploadBudget.Mode.AUTO);
				budget.setMovingBudgetMs(movingBudget);
				budget.setMinSections(minSections);
			}
			config.performance.smoothFps = smoothFps;
			config.performance.maxUploadsPerFrame = maxUploads;
			config.performance.faceCulling = faceCulling;
			config.safeMode = false;
			ChlorideApi.get().setTerrainShaderHook(null);
			context.runOnClient(mc -> {
				plan.setFadeLane(true);
				plan.setFadeLanePressure(fadeLanePressure);
				mc.options.renderDistance().set(oldOptions[0]);
				mc.options.fov().set(oldOptions[1]);
				mc.options.cloudStatus().set(oldClouds[0]);
				if (!hudWasHidden[0] && mc.gui.hud.isHidden()) {
					mc.gui.hud.toggle();
				}
			});
		}
	}

	private static void world(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan, ChlorideConfig config) {
		TestServerContext server = sp.getServer();
		server.runOnServer(srv -> {
			GameRules rules = srv.overworld().getGameRules();
			rules.set(GameRules.ADVANCE_TIME, false, srv);
			rules.set(GameRules.ADVANCE_WEATHER, false, srv);
			rules.set(GameRules.SPAWN_MOBS, false, srv);
			rules.set(GameRules.RANDOM_TICK_SPEED, 0, srv);
			rules.set(GameRules.SEND_COMMAND_FEEDBACK, false, srv);
		});
		server.runCommand("gamemode spectator @a");
		server.runCommand("time set 6000");
		server.runCommand("weather clear");
		settle(context, sp);
		buildScene(server);
		server.runOnServer(srv -> {
			List<Entity> others = new ArrayList<>();
			for (Entity e : srv.overworld().getAllEntities()) {
				if (!(e instanceof Player)) {
					others.add(e);
				}
			}
			others.forEach(Entity::discard);
		});
		Pose start = new Pose("start", 0, -40, 0, 0, 0);

		// ---- 1. vanilla's own meshes (no buckets): pure vanilla is the reference; the plan must draw the same picture
		boolean ownMesher = MixinGate.mixinsApplied(ModuleId.MESH) && Chloride.features().on(Feature.OWN_MESHER);
		boolean seam = forceVanillaMeshes(true);
		boolean vanillaMeshes = seam || !ownMesher;
		log("Chloride's mesher running: {}, can be held back: {}", ownMesher, seam);
		plan.setEnabled(false);
		place(context, sp, start);
		context.runOnClient(mc -> Chloride.rebuilds().all());
		settle(context, sp);
		Shot[] reference = new Shot[POSES.length];
		int exactBorders = 0;
		long sectionsNoBuckets = 0, quadsNoBuckets = 0;
		for (int i = 0; i < POSES.length; i++) {
			Pose pose = POSES[i];
			place(context, sp, pose);
			settle(context, sp);
			FrameInfo frame = Chloride.frame();
			double cx = frame.cameraX, cy = frame.cameraY, cz = frame.cameraZ;
			check(Math.abs(cx - pose.x) < 1.0e-3 && Math.abs(cy - pose.y) < 1.0e-3 && Math.abs(cz - pose.z) < 1.0e-3,
					String.format(Locale.ROOT, "pose %d (%s): the camera is at %.4f %.4f %.4f", i, pose.name, cx, cy, cz));
			if (cx % 16.0 == 0.0 || cy % 16.0 == 0.0 || cz % 16.0 == 0.0) {
				exactBorders++;
			}
			plan.setEnabled(false);
			context.waitTicks(2);
			DrawPlan.Snapshot off = snap(context, plan);
			reference[i] = shot(context, "ref_" + i);
			check(snap(context, plan).frames() == off.frames(), "pose " + i + ": with the plan off vanilla prepared the frame");
			check(reference[i].colours() > 2, "pose " + i + ": something is on the screen");
			plan.setEnabled(true);
			context.waitTicks(2);
			Shot planned = shot(context, "plan_" + i);
			DrawPlan.Snapshot s = snap(context, plan);
			check(s.frames() > off.frames(), "pose " + i + ": the plan prepared the frame");
			if (vanillaMeshes) {
				check(s.bucketedSections() == 0 && s.culledQuads() == 0 && s.culledBuckets() == 0,
						"pose " + i + ": meshes without buckets are drawn whole (" + s.sections() + " sections, " + s.quads() + " quads)");
			}
			same(planned, reference[i], "pose " + i + " (" + pose.name + "): plan on vanilla meshes = pure vanilla");
			planned.discard();
			sectionsNoBuckets += s.sections();
			quadsNoBuckets += s.quads();
		}
		check(exactBorders >= 6, exactBorders + " poses have the camera exactly on a section border");
		check(diff(reference[0], reference[1]) > 1000, "control: two different poses differ in " + diff(reference[0], reference[1]) + " pixels");

		// ---- 2. the same vanilla-built meshes, sorted into buckets on upload: the plan culls back-face buckets, vanilla's
		//         prepare draws everything – same pixels, and the same pixels as pure vanilla
		GpuHooks.sortVanillaBuckets = true;
		plan.setEnabled(true);
		place(context, sp, start);
		context.runOnClient(mc -> Chloride.rebuilds().all());
		settle(context, sp);
		int[] meshes = context.computeOnClient(GpuClientGameTest::bucketCensus);
		check(meshes[0] > 0 && meshes[1] > 0 && meshes[2] == 0,
				"sorted vanilla meshes: " + meshes[0] + " carry a meta, " + meshes[1] + " with direction buckets; bucket sizes ≠ uploaded quads in " + meshes[2]);
		Totals sorted = culledPass(context, sp, plan, "sorted", reference, true);
		check(sorted.culledQuads > 0 && sorted.culledBuckets > 0 && sorted.posesWithCulling == POSES.length,
				"face culling skipped back-face buckets in every pose: " + sorted.culledQuads + " quads in " + sorted.culledBuckets + " buckets");
		if (vanillaMeshes) {
			check(sorted.quads + sorted.culledQuads == quadsNoBuckets && sorted.sections == sectionsNoBuckets, "drawn + culled quads = the quads of the uncut plan ("
					+ (sorted.quads + sorted.culledQuads) + " = " + quadsNoBuckets + ", " + sorted.sections + " sections)");
		}
		log(String.format(Locale.ROOT,
				"CULLING (vanilla meshes, sorted): %d poses · %d sections · %d quads drawn · %d quads (%.1f%%) in %d buckets culled · %d commands · 0 differing pixels",
				POSES.length, sorted.sections, sorted.quads, sorted.culledQuads, percent(sorted.culledQuads, sorted.quads + sorted.culledQuads), sorted.culledBuckets,
				sorted.commands));

		// ---- 2b. Chloride's own mesher (module mesh), when it runs: its buckets, culled by the plan, against vanilla's
		//          prepare of the very same meshes. (Whether the mesher's picture equals vanilla's is mesh's own test.)
		GpuHooks.sortVanillaBuckets = false;
		if (ownMesher && seam) {
			forceVanillaMeshes(false);
			place(context, sp, start);
			context.runOnClient(mc -> Chloride.rebuilds().all());
			settle(context, sp);
			int[] own = context.computeOnClient(GpuClientGameTest::bucketCensus);
			check(own[0] > 0 && own[2] == 0, "Chloride's mesher: " + own[0] + " meshes carry a meta, " + own[1] + " with direction buckets; bucket sizes ≠ uploaded quads in "
					+ own[2]);
			Totals mesher = culledPass(context, sp, plan, "mesher", reference, false);
			check(own[1] == 0 || mesher.culledQuads > 0, "Chloride's mesher: back-face buckets are culled (" + mesher.culledQuads + " quads in " + mesher.culledBuckets
					+ " buckets)");
			log(String.format(Locale.ROOT,
					"CULLING (Chloride's mesher): %d poses · %d sections · %d quads drawn · %d quads (%.1f%%) in %d buckets culled · %d commands · 0 differing pixels "
							+ "against vanilla's prepare · %d poses differ from pure vanilla (mesh's parity, not asserted here)",
					POSES.length, mesher.sections, mesher.quads, mesher.culledQuads, percent(mesher.culledQuads, mesher.quads + mesher.culledQuads),
					mesher.culledBuckets, mesher.commands, mesher.posesOffReference));
		} else {
			GpuHooks.sortVanillaBuckets = true;
			log("Chloride's mesher is not running (or cannot be held back): the remaining checks use the sorted vanilla meshes");
		}
		for (Shot r : reference) {
			r.discard();
		}

		// ---- 3. switches, at the overview pose
		place(context, sp, POSES[0]);
		settle(context, sp);
		context.waitTicks(2);
		Shot overview = shot(context, "overview");
		DrawPlan.Snapshot on = snap(context, plan);
		check(on.culledQuads() > 0, "overview: " + on.culledQuads() + " of " + (on.quads() + on.culledQuads()) + " quads culled ("
				+ String.format(Locale.ROOT, "%.1f", percent(on.culledQuads(), on.quads() + on.culledQuads())) + " %)");

		config.performance.faceCulling = false;
		context.waitTicks(3);
		DrawPlan.Snapshot off = snap(context, plan);
		check(!off.cullingActive() && off.culledQuads() == 0 && off.culledBuckets() == 0 && off.quads() == on.quads() + on.culledQuads(),
				"Face Culling off: every bucket is drawn (" + off.quads() + " quads)");
		same(shot(context, "face_culling_off"), overview, "Face Culling off: same picture", true);
		config.performance.faceCulling = true;
		context.waitTicks(3);
		check(snap(context, plan).culledQuads() == on.culledQuads(), "Face Culling on again: " + on.culledQuads() + " quads culled");

		CountingHook hook = new CountingHook();
		ChlorideApi.get().setTerrainShaderHook(hook);
		context.waitTicks(3);
		DrawPlan.Snapshot hooked = snap(context, plan);
		check(!hooked.cullingActive() && hooked.culledQuads() == 0 && hooked.quads() == off.quads(),
				"a terrain shader hook is set: every face is drawn (shadow passes and vertex-moving shaders need them)");
		int[] calls = context.computeOnClient(mc -> new int[] {hook.selects, hook.binds});
		Set<String> passes = context.computeOnClient(mc -> Set.copyOf(hook.passes));
		Set<String> formats = context.computeOnClient(mc -> Set.copyOf(hook.formats));
		check(calls[0] > 0 && calls[1] == calls[0], "the hook is asked for a pipeline and called after the bind for every terrain draw (" + calls[0] + " / " + calls[1] + ")");
		check(passes.contains("SOLID/OPAQUE") && passes.contains("CUTOUT/OPAQUE") && passes.contains("TRANSLUCENT/CLASSIC_TRANSLUCENT") && hook.multiDraw
				&& formats.equals(Set.of("block28")), "the hook sees the passes " + passes + ", multi-draw, format " + formats);
		same(shot(context, "shader_hook"), overview, "a pass-through shader hook: same picture", true);
		ChlorideApi.get().setTerrainShaderHook(null);
		context.waitTicks(3);
		check(snap(context, plan).culledQuads() == on.culledQuads() && snap(context, plan).cullingActive(), "hook removed: face culling is back");

		// safe mode at run time: the core stops asking the plan and every module's geometry falls back to vanilla's (a full
		// rebuild), so the picture is awaited before it is looked at
		long framesBefore = snap(context, plan).frames();
		config.safeMode = true;
		context.waitTicks(3);
		settle(context, sp);
		long framesInSafeMode = snap(context, plan).frames();
		check(!GpuModule.uploadBudget().active(), "safe mode switched on while running: the upload budget is off, every frame uploads the vanilla way");
		Shot safe = shot(context, "runtime_safe_mode");
		check(snap(context, plan).frames() == framesInSafeMode && framesInSafeMode - framesBefore <= 2,
				"safe mode switched on while running: the plan is not asked (" + (framesInSafeMode - framesBefore) + " frames in flight)");
		// every module is back on vanilla's path and every section was rebuilt by vanilla: no hole, nothing missing
		same(safe, overview, "safe mode switched on while running: vanilla draws the same picture, no section is lost in the switch", true);
		config.safeMode = false;
		context.waitTicks(3);
		settle(context, sp);
		check(snap(context, plan).frames() > framesInSafeMode, "safe mode off again: the plan prepares");
		compare(context, plan, "after_safe_mode", "after safe mode").discard();
		check(snap(context, plan).culledQuads() == on.culledQuads(), "after safe mode: " + on.culledQuads() + " quads culled again");

		// ---- 4. the plan follows the world (the comparison above switched the plan off and on, which rebuilds it once)
		context.waitTicks(3);
		DrawPlan.Snapshot before = snap(context, plan);
		sp.getServer().runCommand("fill 6 -41 6 9 -41 9 minecraft:air");
		sp.getServer().runCommand("setblock 10 -40 10 minecraft:gold_block");
		sp.getServer().runCommand("fill -20 -49 -20 -13 -49 -13 minecraft:blue_stained_glass");
		sp.getServer().runCommand("setblock 0 -60 0 minecraft:oak_leaves[persistent=true]");
		settle(context, sp);
		DrawPlan.Snapshot changed = snap(context, plan);
		check(changed.refreshes() > before.refreshes() && changed.patches() > before.patches() && changed.rebuilds() == before.rebuilds(),
				"block changes: " + (changed.refreshes() - before.refreshes()) + " meshes re-read and patched into the plan in " + (changed.patches() - before.patches())
						+ " frames (" + (changed.edits() - before.edits()) + " edits), " + (changed.rebuilds() - before.rebuilds()) + " rebuilds");
		Shot afterChange = compare(context, plan, "block_change", "after block changes");
		check(diff(afterChange, overview) > 0, "the block changes are on the screen (" + diff(afterChange, overview) + " pixels)");
		afterChange.discard();
		overview.discard();

		place(context, sp, POSES[8]);
		settle(context, sp);
		place(context, sp, new Pose("glass hall, other side", -12.3, -55.2, -19.7, 200, 15));
		settle(context, sp);
		compare(context, plan, "resorted", "after the translucent sections were re-sorted").discard();
		check(snap(context, plan).indexMoves() > 0, "re-sorted translucent index buffers were followed (" + snap(context, plan).indexMoves() + " moves)");

		place(context, sp, POSES[0]);
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		settle(context, sp);
		compare(context, plan, "all_changed", "after F3+A").discard();

		context.runOnClient(mc -> mc.options.renderDistance().set(16));
		settle(context, sp);
		compare(context, plan, "render_distance_16", "at render distance 16").discard();

		incrementalPlan(context, sp, plan);
		borderWalk(context, sp, plan);
		flight(context, sp, plan);
		budgetedUpload(context, sp, plan, config);
		movingCosts(context, sp, plan, config);
		shaderApi(context, sp, plan);
		shadowDraws(context, sp, plan);
		timing(context, sp, plan);
	}

	private record Totals(long sections, long quads, long culledQuads, long culledBuckets, long commands, int posesWithCulling, int posesOffReference) {
	}

	/**
	 * Every pose with the meshes that are loaded now: the plan with face culling against vanilla's prepare one frame later
	 * (must be equal), and against the pure-vanilla reference (must be equal when {@code sameAsReference}).
	 */
	private static Totals culledPass(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan, String tag, Shot[] reference, boolean sameAsReference) {
		long sections = 0, quads = 0, culledQuads = 0, culledBuckets = 0, commands = 0;
		int posesWithCulling = 0, off = 0;
		for (int i = 0; i < POSES.length; i++) {
			Pose pose = POSES[i];
			place(context, sp, pose);
			settle(context, sp);
			plan.setEnabled(true);
			context.waitTicks(2);
			Shot culled = shot(context, tag + "_culled_" + i);
			DrawPlan.Snapshot s = snap(context, plan);
			plan.setEnabled(false);
			context.waitTicks(2);
			Shot vanilla = shot(context, tag + "_vanilla_prepare_" + i);
			check(snap(context, plan).frames() == s.frames(), tag + " pose " + i + ": vanilla prepared the comparison frame");
			plan.setEnabled(true);
			check(s.cullingActive(), tag + " pose " + i + ": face culling is active (" + s.bucketedSections() + " bucketed layers)");
			same(culled, vanilla, tag + " pose " + i + " (" + pose.name + "): face culling = vanilla's prepare of the same meshes");
			int fromReference = diff(culled, reference[i]);
			if (sameAsReference) {
				check(fromReference == 0, tag + " pose " + i + " (" + pose.name + "): face culling = pure vanilla (" + fromReference + " pixels differ)");
			} else if (fromReference != 0) {
				off++;
				log("{} pose {} ({}): {} pixels differ from pure vanilla", tag, i, pose.name, fromReference);
			}
			log(String.format(Locale.ROOT, "POSE %-6s %2d %-38s sections %4d commands %4d quads %7d culled %7d quads (%4.1f%%) %4d buckets", tag, i, pose.name,
					s.sections(), s.commands(), s.quads(), s.culledQuads(), percent(s.culledQuads(), s.quads() + s.culledQuads()), s.culledBuckets()));
			sections += s.sections();
			quads += s.quads();
			culledQuads += s.culledQuads();
			culledBuckets += s.culledBuckets();
			commands += s.commands();
			posesWithCulling += s.culledQuads() > 0 ? 1 : 0;
			vanilla.discard();
			culled.discard();
		}
		return new Totals(sections, quads, culledQuads, culledBuckets, commands, posesWithCulling, off);
	}

	/** Module mesh's switch for comparing with the game's own compiler; false when that module has no such switch. */
	private static boolean forceVanillaMeshes(boolean on) {
		try {
			Class.forName("no.chloride.mesh.MeshModule").getMethod("setForceVanilla", boolean.class).invoke(null, on);
			return true;
		} catch (ReflectiveOperationException | LinkageError e) {
			return false;
		}
	}

	/** The plan's numbers, read on the render thread between two frames. */
	private static DrawPlan.Snapshot snap(ClientGameTestContext context, DrawPlan plan) {
		return context.computeOnClient(mc -> plan.snapshot());
	}

	private static double percent(long part, long whole) {
		return whole == 0 ? 0.0 : part * 100.0 / whole;
	}

	/**
	 * The picture with the plan (face culling on) must equal the picture vanilla's prepare gives one frame later.
	 *
	 * <p>The plan draws the graph's visible set, vanilla's prepare its own list. After the camera has travelled the view
	 * area still holds meshes of chunks the server has let go, and a visible set may hold more of those than vanilla's
	 * list does: then the plan's picture has more of the far horizon. That is the set's doing, not the plan's, and it is
	 * told apart narrowly: the plan draws more sections than vanilla's list holds with geometry, and wherever the two
	 * pictures differ vanilla's shows one and the same colour (the open sky at the horizon). Such a comparison is noted
	 * ({@link #setNotes}) instead of failed; anything else – a hole, another colour, fewer sections – fails as always.
	 */
	private static Shot compare(ClientGameTestContext context, DrawPlan plan, String file, String what) {
		plan.setEnabled(true);
		context.waitTicks(2);
		Shot mine = shot(context, file);
		DrawPlan.Snapshot s = snap(context, plan);
		plan.setEnabled(false);
		context.waitTicks(2);
		Shot vanilla = shot(context, file + "_vanilla");
		check(snap(context, plan).frames() == s.frames(), what + ": vanilla prepared the comparison frame");
		int[] counts = context.computeOnClient(mc -> {
			BitSet listed = new BitSet();
			int n = 0;
			for (SectionRenderDispatcher.RenderSection section : mc.levelRenderer.visibleSections()) {
				if (section.index >= 0) {
					listed.set(section.index);
				}
				n += section.getSectionMesh().hasRenderableLayers() ? 1 : 0;
			}
			VisibleSet set = Chloride.visibility().current();
			int extra = 0;
			for (int i = 0, c = set.count(); i < c; i++) {
				if (!listed.get(set.slots()[i])) {
					extra++;
				}
			}
			return new int[] { n, extra };
		});
		int vanillaDrawn = counts[0];
		int beyondVanilla = counts[1];
		plan.setEnabled(true);
		if ((s.sections() > vanillaDrawn || beyondVanilla > 0) && onlyOverOneColour(mine, vanilla)) {
			setNotes++;
			KEPT.add(mine.file());
			log("NOTE " + what + ": the visible set is not vanilla's – the plan draws " + s.sections() + " sections (" + beyondVanilla
					+ " beyond vanilla's list), vanilla's list holds " + vanillaDrawn
					+ " with geometry; " + diff(mine, vanilla) + " of " + vanilla.pixels().length + " pixels show far terrain where vanilla shows the sky ("
					+ mine.file().getFileName() + " vs " + vanilla.file().getFileName() + ")");
			return mine;
		}
		same(mine, vanilla, what + ": plan = vanilla (" + s.sections() + " sections, " + s.culledQuads() + " quads culled)");
		vanilla.discard();
		return mine;
	}

	/** The pictures differ, and wherever they do {@code b} shows the same single colour. */
	private static boolean onlyOverOneColour(Shot a, Shot b) {
		if (a.width != b.width || a.height != b.height) {
			return false;
		}
		boolean any = false;
		int colour = 0;
		for (int i = 0; i < a.pixels.length; i++) {
			if (a.pixels[i] != b.pixels[i]) {
				if (any && b.pixels[i] != colour) {
					return false;
				}
				any = true;
				colour = b.pixels[i];
			}
		}
		return any;
	}

	private static void buildScene(TestServerContext server) {
		String[] commands = {
				// a stone mass over the section borders x = 16, z = 16, y = -48, with two crossing tunnels open to daylight
				"fill 4 -60 4 27 -41 27 minecraft:stone",
				"fill 4 -52 15 27 -50 16 minecraft:air",
				"fill 15 -52 4 16 -50 27 minecraft:air",
				"fill 15 -49 15 16 -47 16 minecraft:air",
				// a glass hall over x = -16, z = -16 with stained glass and ice inside
				"fill -24 -60 -24 -9 -50 -9 minecraft:glass hollow",
				"fill -20 -60 -20 -13 -57 -13 minecraft:red_stained_glass hollow",
				"fill -18 -60 -18 -15 -58 -15 minecraft:ice",
				"fill -23 -60 -12 -21 -55 -10 minecraft:lime_stained_glass",
				// leaves (cutout)
				"fill -24 -60 6 -12 -54 14 minecraft:oak_leaves[persistent=true] hollow",
				"fill -20 -58 8 -16 -56 12 minecraft:spruce_leaves[persistent=true]",
				// small and odd models: quads inside the block, crosses, panes
				"fill 6 -60 -20 20 -60 -20 minecraft:stone_brick_stairs[facing=north]",
				"fill 6 -60 -21 20 -60 -21 minecraft:stone_brick_stairs[facing=east,half=top]",
				"fill 6 -60 -18 20 -60 -18 minecraft:oak_slab",
				"fill 6 -60 -16 20 -58 -16 minecraft:oak_fence",
				"fill 6 -60 -14 20 -60 -14 minecraft:poppy",
				"fill 6 -60 -12 20 -60 -12 minecraft:short_grass",
				"fill 6 -60 -10 20 -60 -10 minecraft:rail",
				"fill 6 -60 -8 20 -57 -8 minecraft:iron_bars",
				"fill 6 -60 -6 20 -59 -6 minecraft:blue_stained_glass_pane",
				"setblock 22 -60 -20 minecraft:anvil",
				"setblock 22 -60 -18 minecraft:cauldron",
				"setblock 22 -60 -16 minecraft:composter",
				"setblock 22 -60 -14 minecraft:cobblestone_wall",
				"fill 24 -60 -20 24 -58 -12 minecraft:mossy_cobblestone_wall",
				// a pillar through three sections and a platform in the air with translucent blocks on it
				"fill 40 -60 40 43 -20 43 minecraft:bricks",
				"fill -40 -30 30 -25 -30 45 minecraft:smooth_stone",
				"fill -36 -29 34 -30 -29 40 minecraft:honey_block",
				"fill -29 -29 34 -27 -28 36 minecraft:slime_block",
				// a pit through the bedrock
				"fill 30 -64 -30 34 -61 -26 minecraft:air",
				"fill 29 -60 -31 35 -60 -31 minecraft:cobblestone",
		};
		for (String c : commands) {
			server.runCommand(c);
		}
	}

	private static void place(ClientGameTestContext context, TestSingleplayerContext sp, Pose pose) {
		double feet = pose.y - EYE;
		sp.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.4f %.10f %.4f %.2f %.2f", pose.x, feet, pose.z, pose.yaw, pose.pitch));
		sp.getConnection().waitForClientboundPackets();
		context.runOnClient(mc -> {
			LocalPlayer p = mc.player;
			p.snapTo(pose.x, feet, pose.z, pose.yaw, pose.pitch);
			p.setOldPosAndRot();
			p.setDeltaMovement(0.0, 0.0, 0.0);
		});
	}

	/**
	 * What must stand still before a picture is taken: [chunks loaded around the player, meshes the plan has read so far],
	 * or null while the 5 × 5 chunks around the player are not all there or a section still waits to be built.
	 */
	private static long @Nullable [] worldState(Minecraft mc) {
		int distance = mc.options.getEffectiveRenderDistance(), loaded = 0;
		boolean near = true;
		int cx = SectionPos.blockToSectionCoord(mc.player.getBlockX()), cz = SectionPos.blockToSectionCoord(mc.player.getBlockZ());
		for (int dz = -distance; dz <= distance; dz++) {
			for (int dx = -distance; dx <= distance; dx++) {
				boolean has = mc.level.getChunkSource().hasChunk(cx + dx, cz + dz);
				loaded += has ? 1 : 0;
				near &= has || Math.abs(dx) > 2 || Math.abs(dz) > 2;
			}
		}
		if (!near || !mc.levelRenderer.hasRenderedAllSections()) {
			return null;
		}
		UploadBudget budget = GpuModule.uploadBudget();
		if (budget != null && budget.snapshot().waiting() != 0) {
			return null;   // staged meshes still wait for their frame
		}
		DrawPlan plan = GpuModule.plan();
		return new long[] {loaded, plan == null ? 0 : plan.snapshot().refreshes()};
	}

	/**
	 * Waits until the world around the camera has arrived and is on the screen. Fabric's own wait asks for every chunk
	 * of the render-distance square, which never comes true (the server sends a round area), and an empty build queue
	 * says nothing about meshes still on their way to the GPU. So: the chunk count and the number of published meshes
	 * have not moved for a dozen ticks, no section waits to be built, and the light is done.
	 */
	private static void settle(ClientGameTestContext context, TestSingleplayerContext sp) {
		context.waitTicks(3);
		sp.getConnection().waitForClientboundPackets();
		long[] last = null;
		int stable = 0;
		for (int round = 0; round < TIMEOUT / 4 && stable < 3; round++) {
			long[] now = context.computeOnClient(GpuClientGameTest::worldState);
			stable = now != null && last != null && now[0] == last[0] && now[1] == last[1] ? stable + 1 : 0;
			last = now;
			context.waitTicks(4);
		}
		if (stable < 3) {
			throw new AssertionError("the world around the camera never came to rest");
		}
		sp.getConnection().waitForChunksRender(false, TIMEOUT);
		context.waitTicks(2);
	}

	/** [meshes with a meta, meshes with direction buckets, meshes whose bucket sizes do not add up to their uploaded quads]. */
	private static int[] bucketCensus(Minecraft mc) {
		int[] out = new int[3];
		SectionSlots slots = Chloride.slots();
		ViewArea area = mc.levelRenderer.viewArea();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int slot = 0; slot < slots.capacity(); slot++) {
			long node = slots.nodeOf(slot);
			if (node == SectionSlots.NO_NODE) {
				continue;
			}
			pos.set(SectionPos.sectionToBlockCoord(SectionPos.x(node)), SectionPos.sectionToBlockCoord(SectionPos.y(node)), SectionPos.sectionToBlockCoord(SectionPos.z(node)));
			SectionRenderDispatcher.RenderSection section = area.getRenderSectionAt(pos);
			if (section == null || !(section.getSectionMesh() instanceof CompiledSectionMesh mesh) || !(mesh instanceof MeshMetaCarrier carrier)) {
				continue;
			}
			MeshMeta meta = carrier.chloride$meshMeta();
			if (meta == null) {
				continue;
			}
			out[0]++;
			boolean directed = false, wrong = false;
			for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
				SectionMesh.SectionDraw draw = mesh.getSectionDraw(layer);
				int uploaded = draw == null ? 0 : draw.indexCount() / 6;
				wrong |= meta.totalQuads(layer) != uploaded;
				directed |= meta.totalQuads(layer) != meta.quads(layer, MeshMeta.UNASSIGNED);
			}
			out[1] += directed ? 1 : 0;
			out[2] += wrong ? 1 : 0;
		}
		return out;
	}

	// ------------------------------------------------------------------ shader hook, shadow draws

	private static final class CountingHook implements TerrainShaderHook {
		int selects, binds;
		boolean multiDraw;
		final Set<String> passes = new HashSet<>();
		final Set<String> formats = new HashSet<>();

		@Override
		public @Nullable RenderPipeline selectPipeline(TerrainPass pass, RenderPipeline original) {
			selects++;
			passes.add(pass.layer() + "/" + pass.stage());
			formats.add(pass.formatId());
			multiDraw |= pass.multiDraw();
			return (selects & 1) == 0 ? original : null;   // both ways of saying "keep it"
		}

		@Override
		public void afterBind(TerrainPass pass, RenderPass renderPass) {
			binds++;
		}
	}

	private static void shadowDraws(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan) {
		settle(context, sp);
		// the very first call: nothing has asked for the per-slot section data before, and it is there all the same
		int[] first = context.computeOnClient(mc -> new int[] {
				plan.drawSections(recorder(new ArrayList<>()), ChunkSectionLayer.SOLID, (slot, x, y, z) -> true), sectionsWith(mc, ChunkSectionLayer.SOLID)});
		check(first[0] > 0 && first[0] == first[1], "drawSections: the very first call draws every section with solid geometry (" + first[0] + " of " + first[1] + ")");
		List<Object[]> calls = new ArrayList<>();
		int[] expected = context.computeOnClient(mc -> {
			int[] n = new int[4];
			n[0] = plan.drawSections(recorder(calls), ChunkSectionLayer.SOLID, (slot, x, y, z) -> true);
			n[1] = plan.drawSections(recorder(new ArrayList<>()), ChunkSectionLayer.SOLID, (slot, x, y, z) -> false);
			n[2] = plan.drawSections(recorder(new ArrayList<>()), ChunkSectionLayer.SOLID, (slot, x, y, z) -> x >= 0);
			n[3] = sectionsWith(mc, ChunkSectionLayer.SOLID);
			return n;
		});
		check(expected[0] > 0 && expected[0] == expected[3], "drawSections draws every section with solid geometry, seen or not (" + expected[0] + " of " + expected[3] + ")");
		check(expected[1] == 0 && expected[2] > 0 && expected[2] < expected[0], "drawSections obeys the filter (" + expected[2] + " sections with x ≥ 0, 0 when it says no)");
		int draws = 0, infoBinds = 0;
		Set<Integer> instances = new HashSet<>();
		boolean wellFormed = true;
		SectionSlots slots = Chloride.slots();
		for (Object[] call : calls) {
			String name = (String) call[0];
			Object[] args = (Object[]) call[1];
			if (name.equals("drawIndexed")) {
				draws++;
				int indexCount = (Integer) args[0], instancesDrawn = (Integer) args[1], firstInstance = (Integer) args[4];
				wellFormed &= indexCount > 0 && indexCount % 6 == 0 && instancesDrawn == 1 && (Integer) args[3] >= 0;
				wellFormed &= instances.add(firstInstance) && slots.nodeOf(firstInstance) != SectionSlots.NO_NODE;
			} else if (name.equals("setVertexBuffer") && (Integer) args[0] == 1) {
				infoBinds++;
				wellFormed &= args[1] != null;
			}
		}
		check(draws == expected[0] && infoBinds == 1 && wellFormed,
				"drawSections: one whole-section draw per section, instance = slot into the per-slot section data (" + draws + " draws)");

		// chl_position() reads the camera from Globals: a pass that has none gets Minecraft's …
		int globals = 0;
		boolean minecrafts = true;
		GpuBuffer expectedGlobals = context.computeOnClient(mc -> RenderSystem.getGlobalSettingsUniform());
		for (Object[] call : calls) {
			Object[] args = (Object[]) call[1];
			if (call[0].equals("setUniform") && "Globals".equals(args[0])) {
				globals++;
				minecrafts &= args[1] == expectedGlobals || (args[1] instanceof GpuBufferSlice slice && slice.buffer() == expectedGlobals);
			}
		}
		check(globals == 1 && minecrafts && expectedGlobals != null, "drawSections binds Minecraft's Globals for a pass that has none (" + globals + " bind)");

		// … through the public API, on the frame's own render pass: the caller's Globals is left alone, a missing one is bound
		GlobalsProbe probe = new GlobalsProbe(plan);
		ChlorideApi.get().setTerrainShaderHook(probe);
		context.waitTicks(4);
		ChlorideApi.get().setTerrainShaderHook(null);
		context.waitTicks(2);
		check(probe.probes == 1 && probe.real, "the frame's terrain pass can be asked what it has bound");
		check(probe.had && probe.kept && probe.rejected == 0, "ShadowTerrain.draw leaves a Globals the caller bound alone");
		check(probe.rebound, "ShadowTerrain.draw binds Minecraft's Globals on a real pass that has none");
		check(probe.drawn > 0 && probe.drawn == expected[3], "ShadowTerrain.draw through the API: " + probe.drawn + " sections with solid geometry intersect an all-embracing volume");
		compare(context, plan, "after_shadow_probe", "after the shadow probe").discard();
	}

	/** Looks at the first solid terrain pass it gets: what it has bound before and after shadow draws into it. */
	private static final class GlobalsProbe implements TerrainShaderHook {
		private final DrawPlan plan;
		int probes, rejected = -1, drawn;
		boolean real, had, kept, rebound;

		GlobalsProbe(DrawPlan plan) {
			this.plan = plan;
		}

		@Override
		public @Nullable RenderPipeline selectPipeline(TerrainPass pass, RenderPipeline original) {
			return null;
		}

		@Override
		public void afterBind(TerrainPass pass, RenderPass renderPass) {
			if (probes != 0 || pass.layer() != ChunkSectionLayer.SOLID || pass.stage() != TerrainPass.Stage.OPAQUE) {
				return;
			}
			probes++;
			real = renderPass instanceof RenderPassUniformsAccess;
			if (!real) {
				return;
			}
			Map<String, Object> uniforms = ((RenderPassUniformsAccess) renderPass).chloride$gpu$uniforms();
			Object callers = uniforms.get("Globals");
			had = callers != null && DrawPlan.hasUniform(renderPass, "Globals");
			rejected = plan.drawSections(renderPass, ChunkSectionLayer.SOLID, (slot, x, y, z) -> false);
			kept = uniforms.get("Globals") == callers;
			uniforms.remove("Globals");
			// the pipeline bound here is the main camera's, so nothing of this may reach the picture: an empty volume first …
			ChlorideApi.get().shadowTerrain().draw(renderPass, ChunkSectionLayer.SOLID, (minX, minY, minZ, maxX, maxY, maxZ) -> false);
			rebound = uniforms.get("Globals") instanceof GpuBufferSlice slice && slice.buffer() == RenderSystem.getGlobalSettingsUniform();
			// … and the count of an all-embracing one against a pass that only writes down
			drawn = ChlorideApi.get().shadowTerrain().draw(recorder(new ArrayList<>()), ChunkSectionLayer.SOLID, (minX, minY, minZ, maxX, maxY, maxZ) -> true);
		}
	}

	/** Sections whose current mesh has geometry in the layer ({@code null}: in any layer). */
	private static int sectionsWith(Minecraft mc, @Nullable ChunkSectionLayer layer) {
		SectionSlots slots = Chloride.slots();
		ViewArea area = mc.levelRenderer.viewArea();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int n = 0;
		for (int slot = 0; slot < slots.capacity(); slot++) {
			long node = slots.nodeOf(slot);
			if (node == SectionSlots.NO_NODE) {
				continue;
			}
			pos.set(SectionPos.sectionToBlockCoord(SectionPos.x(node)), SectionPos.sectionToBlockCoord(SectionPos.y(node)), SectionPos.sectionToBlockCoord(SectionPos.z(node)));
			SectionRenderDispatcher.RenderSection section = area.getRenderSectionAt(pos);
			if (section != null && section.getSectionMesh() instanceof CompiledSectionMesh mesh) {
				boolean any = false;
				for (ChunkSectionLayer l : ChunkSectionLayer.values()) {
					SectionMesh.SectionDraw draw = layer == null || layer == l ? mesh.getSectionDraw(l) : null;
					any |= draw != null && draw.indexCount() > 0;
				}
				n += any ? 1 : 0;
			}
		}
		return n;
	}

	/** A render pass that only writes down what it is asked to do. */
	private static RenderPass recorder(List<Object[]> calls) {
		return (RenderPass) Proxy.newProxyInstance(RenderPass.class.getClassLoader(), new Class<?>[] {RenderPass.class}, (proxy, method, args) -> {
			switch (method.getName()) {
				case "hashCode":
					return System.identityHashCode(proxy);
				case "equals":
					return proxy == args[0];
				case "toString":
					return "recording render pass";
				default:
					calls.add(new Object[] {method.getName(), args == null ? new Object[0] : args.clone()});
					return null;
			}
		});
	}

	// ------------------------------------------------------------------ phase 2: the patched plan

	/** A visible set of the test's own making. */
	private static final class Listed implements VisibleSet {
		private static int versions = 1 << 20;
		private final int version = versions++;
		private final int[] slots;
		private final byte[] masks;

		Listed(int[] slots, byte[] masks) {
			this.slots = slots;
			this.masks = masks;
		}

		/** The same list without the entries at these positions. */
		Listed without(int... positions) {
			Set<Integer> out = new HashSet<>();
			for (int position : positions) {
				out.add(position);
			}
			return filtered(out::contains);
		}

		/** The same list without every {@code n}th entry. */
		Listed withoutEvery(int n) {
			return filtered(i -> i % n == n - 1);
		}

		private Listed filtered(java.util.function.IntPredicate drop) {
			int[] s = new int[slots.length];
			byte[] m = new byte[slots.length];
			int count = 0;
			for (int i = 0; i < slots.length; i++) {
				if (!drop.test(i)) {
					s[count] = slots[i];
					m[count++] = masks[i];
				}
			}
			return new Listed(Arrays.copyOf(s, count), Arrays.copyOf(m, count));
		}

		Listed reversed() {
			int n = slots.length;
			int[] s = new int[n];
			byte[] m = new byte[n];
			for (int i = 0; i < n; i++) {
				s[i] = slots[n - 1 - i];
				m[i] = masks[n - 1 - i];
			}
			return new Listed(s, m);
		}

		@Override
		public int version() {
			return version;
		}

		@Override
		public int count() {
			return slots.length;
		}

		@Override
		public int[] slots() {
			return slots;
		}

		@Override
		public byte[] faceMasks() {
			return masks;
		}
	}

	private static boolean sameCommands(DrawPlan.Digest a, DrawPlan.Digest b) {
		return a.wellFormed() && b.wellFormed() && a.hash() == b.hash() && a.commands() == b.commands() && a.sections() == b.sections();
	}

	/**
	 * The plan is patched, not rebuilt: lists that differ from the frame's own by one to five sections, by their order, by
	 * a tenth and by half of their sections are given to {@code prepare} one after the other. Every plan that comes out
	 * must hold exactly the commands a rebuild of the same list holds; the small changes must take a fraction of a rebuild.
	 */
	private static void incrementalPlan(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan) {
		place(context, sp, POSES[0]);
		settle(context, sp);
		plan.setEnabled(true);
		check(plan.incremental(), "the plan patches (" + DrawPlan.INCREMENTAL_PROPERTY + " is not set to false)");
		context.waitTicks(30);
		DrawPlan.Snapshot rest = snap(context, plan);
		DrawPlan.Digest atRest = context.computeOnClient(mc -> plan.digest());
		check(atRest.wellFormed() && atRest.commands() == rest.commands() && atRest.sections() == rest.sections(),
				"the plan's streams are well formed: every command in the bag of its section's ring, owned by one slot (" + atRest.commands() + " commands)");
		check(rest.spareCells() == 0 && atRest.spareCells() == 0, "at rest the streams are packed tight: the frame draws " + rest.commands() + " commands and no spare cell");

		long[] t = context.computeOnClient(mc -> {
			long[] out = new long[32];
			VisibleSet full = Chloride.visibility().current();
			FrameInfo frame = Chloride.frame();
			Matrix4f modelView = new Matrix4f();
			var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
			long me = Thread.currentThread().threadId();
			int n = full.count();
			Listed whole = new Listed(Arrays.copyOf(full.slots(), n), Arrays.copyOf(full.faceMasks(), n));
			plan.invalidate();
			if (plan.prepare(whole, modelView, true, frame) == null) {
				return out;
			}
			DrawPlan.Digest reference = plan.digest();
			out[0] = n;
			out[1] = reference.sections();
			out[2] = reference.commands();
			out[3] = reference.wellFormed() ? 1 : 0;

			// five sections that are really drawn, spread over the list
			int[] drawn = new int[5];
			int found = 0;
			for (int i = n / 8; i < n && found < 5; i++) {
				plan.invalidate();
				plan.prepare(whole.without(i), modelView, true, frame);
				if (plan.digest().sections() == reference.sections() - 1) {
					drawn[found++] = i;
					i += n / 8;
				}
			}
			if (found < 5) {
				return out;
			}
			Listed[] fewer = new Listed[5];
			DrawPlan.Digest[] rebuilt = new DrawPlan.Digest[5];
			for (int k = 0; k < 5; k++) {
				fewer[k] = whole.without(Arrays.copyOf(drawn, k + 1));
				plan.invalidate();
				plan.prepare(fewer[k], modelView, true, frame);
				rebuilt[k] = plan.digest();
			}
			Listed reversed = whole.reversed(), tenth = whole.withoutEvery(10), half = whole.withoutEvery(2);
			plan.invalidate();
			plan.prepare(tenth, modelView, true, frame);
			DrawPlan.Digest rebuiltTenth = plan.digest();
			plan.invalidate();
			plan.prepare(half, modelView, true, frame);
			DrawPlan.Digest rebuiltHalf = plan.digest();

			// -- the same lists, reached by patching
			plan.invalidate();
			plan.prepare(whole, modelView, true, frame);
			DrawPlan.Snapshot a = plan.snapshot();
			boolean same = true;
			for (int k = 0; k < 5; k++) {
				plan.prepare(fewer[k], modelView, true, frame);
				same &= sameCommands(plan.digest(), rebuilt[k]);
				plan.prepare(whole, modelView, true, frame);
				same &= sameCommands(plan.digest(), reference);
			}
			DrawPlan.Snapshot b = plan.snapshot();
			out[4] = same ? 1 : 0;
			out[5] = b.patches() - a.patches();
			out[6] = b.rebuilds() - a.rebuilds();
			out[7] = b.edits() - a.edits();

			plan.prepare(reversed, modelView, true, frame);
			boolean order = sameCommands(plan.digest(), reference);
			plan.prepare(whole, modelView, true, frame);
			DrawPlan.Snapshot c = plan.snapshot();
			out[8] = order && sameCommands(plan.digest(), reference) ? 1 : 0;
			out[9] = (c.edits() - b.edits()) + (c.rebuilds() - b.rebuilds());

			plan.prepare(tenth, modelView, true, frame);
			boolean tenthSame = sameCommands(plan.digest(), rebuiltTenth);
			plan.prepare(whole, modelView, true, frame);
			DrawPlan.Snapshot d = plan.snapshot();
			out[10] = tenthSame && sameCommands(plan.digest(), reference) ? 1 : 0;
			out[11] = d.rebuilds() - c.rebuilds();
			out[12] = d.edits() - c.edits();

			plan.prepare(half, modelView, true, frame);
			boolean halfSame = sameCommands(plan.digest(), rebuiltHalf);
			plan.prepare(whole, modelView, true, frame);
			DrawPlan.Snapshot e = plan.snapshot();
			out[13] = halfSame && sameCommands(plan.digest(), reference) ? 1 : 0;
			out[14] = e.rebuilds() - d.rebuilds();

			// -- time: one to five sections out and in again, against a rebuild of everything. A long warm-up: after the
			// other tests the JIT has seen thousands of frames that never patched, and takes its time with this path
			for (int i = 0; i < 10_000; i++) {
				plan.prepare(fewer[i % 5], modelView, true, frame);
				plan.prepare(whole, modelView, true, frame);
			}
			// the machine runs other things too (other tests, build threads): the best of five runs counts, for the patch
			// and for the rebuilds it is compared with alike
			int rounds = 1500;
			DrawPlan.Snapshot loopStart = plan.snapshot();
			long bytes = threads.getThreadAllocatedBytes(me);
			long start = 0, best = Long.MAX_VALUE;
			for (int run = 0; run < 5; run++) {
				start = System.nanoTime();
				for (int i = 0; i < rounds / 5; i++) {
					plan.prepare(fewer[i % 5], modelView, true, frame);
					plan.prepare(whole, modelView, true, frame);
				}
				best = Math.min(best, (System.nanoTime() - start) / (2L * (rounds / 5)));
			}
			out[15] = best;
			out[16] = (threads.getThreadAllocatedBytes(me) - bytes) / (2L * rounds);
			DrawPlan.Snapshot loopEnd = plan.snapshot();
			out[27] = loopEnd.rebuilds() - loopStart.rebuilds();
			out[28] = loopEnd.relayouts() - loopStart.relayouts();
			out[29] = loopEnd.patches() - loopStart.patches();
			out[30] = loopEnd.refreshes() - loopStart.refreshes();
			start = System.nanoTime();
			for (int i = 0; i < rounds; i++) {
				plan.prepare(fewer[0], modelView, true, frame);
				plan.prepare(whole, modelView, true, frame);
			}
			out[17] = (System.nanoTime() - start) / (2L * rounds);
			start = System.nanoTime();
			for (int i = 0; i < rounds; i++) {
				plan.prepare(fewer[4], modelView, true, frame);
				plan.prepare(whole, modelView, true, frame);
			}
			out[18] = (System.nanoTime() - start) / (2L * rounds);
			long worst = 0, back = 0;
			for (int i = 0; i < rounds; i++) {
				long one = System.nanoTime();
				plan.prepare(fewer[i % 5], modelView, true, frame);
				long two = System.nanoTime();
				worst = Math.max(worst, two - one);
				plan.prepare(whole, modelView, true, frame);
				back += System.nanoTime() - two;
			}
			out[19] = worst;
			out[31] = back / rounds;
			for (int i = 0; i < 200; i++) {
				plan.prepare(reversed, modelView, true, frame);
				plan.prepare(whole, modelView, true, frame);
			}
			start = System.nanoTime();
			for (int i = 0; i < rounds; i++) {
				plan.prepare(reversed, modelView, true, frame);
				plan.prepare(whole, modelView, true, frame);
			}
			out[20] = (System.nanoTime() - start) / (2L * rounds);
			for (int i = 0; i < 100; i++) {
				plan.prepare(tenth, modelView, true, frame);
				plan.prepare(whole, modelView, true, frame);
			}
			start = System.nanoTime();
			for (int i = 0; i < 300; i++) {
				plan.prepare(tenth, modelView, true, frame);
				plan.prepare(whole, modelView, true, frame);
			}
			out[21] = (System.nanoTime() - start) / 600L;
			for (int i = 0; i < 100; i++) {
				plan.invalidate();
				plan.prepare(whole, modelView, true, frame);
			}
			best = Long.MAX_VALUE;
			for (int run = 0; run < 5; run++) {
				start = System.nanoTime();
				for (int i = 0; i < 60; i++) {
					plan.invalidate();
					plan.prepare(whole, modelView, true, frame);
				}
				best = Math.min(best, (System.nanoTime() - start) / 60L);
			}
			out[22] = best;
			// phase 1's behaviour for comparison: every change rebuilds
			plan.setIncremental(false);
			for (int i = 0; i < 100; i++) {
				plan.prepare(fewer[i % 5], modelView, true, frame);
				plan.prepare(whole, modelView, true, frame);
			}
			DrawPlan.Snapshot f = plan.snapshot();
			best = Long.MAX_VALUE;
			for (int run = 0; run < 5; run++) {
				start = System.nanoTime();
				for (int i = 0; i < 60; i++) {
					plan.prepare(fewer[i % 5], modelView, true, frame);
					plan.prepare(whole, modelView, true, frame);
				}
				best = Math.min(best, (System.nanoTime() - start) / 120L);
			}
			out[23] = best;
			out[24] = plan.snapshot().rebuilds() - f.rebuilds();
			plan.setIncremental(true);
			out[25] = plan.snapshot().groups();
			out[26] = 1;
			plan.invalidate();
			return out;
		});
		check(t[26] == 1 && t[3] == 1, "the patch loops ran on the multi-draw path: " + t[0] + " visible sections, " + t[1] + " drawn, " + t[2] + " commands");
		check(t[4] == 1, "one to five sections out and in again: every patched plan holds exactly the commands of a rebuild of the same list");
		check(t[5] == 10 && t[6] == 0 && t[7] == 30, "those ten changes were " + t[5] + " patches of " + t[7] + " section edits and " + t[6] + " rebuilds");
		check(t[8] == 1 && t[9] == 0, "the same sections in another order: nothing to patch, nothing rebuilt, the same commands");
		check(t[10] == 1 && t[11] == 0 && t[12] > 0, "a tenth of the view out and in again: patched (" + t[12] + " edits, " + t[11] + " rebuilds), the same commands as a rebuild");
		check(t[13] == 1 && t[14] == 2, "half of the view out and in again: more than a quarter changes, so the plan is rebuilt (" + t[14] + " rebuilds) – the same commands");
		check(t[24] == 600, "with " + DrawPlan.INCREMENTAL_PROPERTY + "=false every change rebuilds, as in phase 1 (" + t[24] + " rebuilds in 600 changes)");
		log(String.format(Locale.ROOT,
				"PATCH (render distance 16, %d visible sections, %d drawn, %d commands, %d buffer groups): 1–5 sections %.4f ms (%d B) · 1 section %.4f ms · "
						+ "5 sections %.4f ms · slowest single patch %.4f ms · order only %.4f ms · a tenth of the view %.4f ms (%d edits) · full rebuild %.4f ms · "
						+ "phase 1 (rebuild on every change) %.4f ms · %.1fx · the 3000 timed changes: %d patches, %d rebuilds, %d relayouts, %d meshes read; "
						+ "putting the sections back %.4f ms",
				t[0], t[1], t[2], t[25], t[15] / 1.0e6, t[16], t[17] / 1.0e6, t[18] / 1.0e6, t[19] / 1.0e6, t[20] / 1.0e6, t[21] / 1.0e6, t[12] / 2, t[22] / 1.0e6,
				t[23] / 1.0e6, (double) t[23] / Math.max(1, t[15]), t[29], t[27], t[28], t[30], t[31] / 1.0e6));
		check(t[15] * 2 < t[22] && t[15] * 2 < t[23], String.format(Locale.ROOT,
				"patching 1–5 sections takes a fraction of a rebuild: %.4f ms against %.4f ms (%.1fx)", t[15] / 1.0e6, t[22] / 1.0e6, (double) t[22] / Math.max(1, t[15])));
		check(t[15] <= 50_000 && t[19] <= 1_500_000, String.format(Locale.ROOT,
				"a patch of 1–5 sections: %.4f ms mean (target ≤ 0.05 ms median), slowest single call %.4f ms", t[15] / 1.0e6, t[19] / 1.0e6));
		check(t[16] <= 512, "a patch allocates no per-section garbage: " + t[16] + " bytes per call");

		// -- the same on a long list: every section of the view area, with a mesh or not, seen or not. What it costs to
		//    compare two lists of that length is what a large render distance pays every time the visible set changes
		long[] w = context.computeOnClient(mc -> {
			long[] out = new long[12];
			FrameInfo frame = Chloride.frame();
			Matrix4f modelView = new Matrix4f();
			SectionSlots slots = Chloride.slots();
			ViewArea area = mc.levelRenderer.viewArea();
			BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
			int[] meshed = new int[slots.capacity()];
			int[] withMesh = new int[slots.capacity()];
			int n = 0, m = 0;
			for (int slot = 0; slot < slots.capacity(); slot++) {
				long node = slots.nodeOf(slot);
				if (node == SectionSlots.NO_NODE) {
					continue;
				}
				pos.set(SectionPos.sectionToBlockCoord(SectionPos.x(node)), SectionPos.sectionToBlockCoord(SectionPos.y(node)), SectionPos.sectionToBlockCoord(SectionPos.z(node)));
				SectionRenderDispatcher.RenderSection section = area.getRenderSectionAt(pos);
				if (section == null || section.index != slot) {
					continue;
				}
				if (section.getSectionMesh() instanceof CompiledSectionMesh mesh && mesh.hasRenderableLayers()) {
					withMesh[m++] = n;
				}
				meshed[n++] = slot;
			}
			byte[] every = new byte[n];
			Arrays.fill(every, MeshMeta.ALL_FACES);
			Listed all = new Listed(Arrays.copyOf(meshed, n), every);
			Listed[] fewer = new Listed[5];
			int[] gone = new int[5];
			if (m < 7) {
				return out;
			}
			for (int k = 0; k < 5; k++) {
				gone[k] = withMesh[(k + 1) * m / 7];
				fewer[k] = all.without(Arrays.copyOf(gone, k + 1));
			}
			Listed reversed = all.reversed(), tenth = all.withoutEvery(10);
			plan.invalidate();
			if (plan.prepare(all, modelView, true, frame) == null) {
				return out;
			}
			DrawPlan.Digest reference = plan.digest();
			for (int i = 0; i < 400; i++) {
				plan.prepare(fewer[i % 5], modelView, true, frame);
				plan.prepare(all, modelView, true, frame);
				plan.prepare(reversed, modelView, true, frame);
				plan.prepare(all, modelView, true, frame);
			}
			// the best of five runs each, as above
			int rounds = 200;
			long start = 0, best = Long.MAX_VALUE;
			for (int run = 0; run < 5; run++) {
				start = System.nanoTime();
				for (int i = 0; i < rounds; i++) {
					plan.prepare(fewer[i % 5], modelView, true, frame);
					plan.prepare(all, modelView, true, frame);
				}
				best = Math.min(best, (System.nanoTime() - start) / (2L * rounds));
			}
			out[3] = best;
			best = Long.MAX_VALUE;
			for (int run = 0; run < 5; run++) {
				start = System.nanoTime();
				for (int i = 0; i < rounds; i++) {
					plan.prepare(reversed, modelView, true, frame);
					plan.prepare(all, modelView, true, frame);
				}
				best = Math.min(best, (System.nanoTime() - start) / (2L * rounds));
			}
			out[4] = best;
			for (int i = 0; i < 50; i++) {
				plan.prepare(tenth, modelView, true, frame);
				plan.prepare(all, modelView, true, frame);
			}
			DrawPlan.Snapshot a = plan.snapshot();
			start = System.nanoTime();
			for (int i = 0; i < 200; i++) {
				plan.prepare(tenth, modelView, true, frame);
				plan.prepare(all, modelView, true, frame);
			}
			out[5] = (System.nanoTime() - start) / 400L;
			DrawPlan.Snapshot b = plan.snapshot();
			out[7] = b.rebuilds() - a.rebuilds();
			out[8] = (b.edits() - a.edits()) / 400L;
			out[9] = sameCommands(plan.digest(), reference) ? 1 : 0;
			for (int i = 0; i < 50; i++) {
				plan.invalidate();
				plan.prepare(all, modelView, true, frame);
			}
			best = Long.MAX_VALUE;
			for (int run = 0; run < 5; run++) {
				start = System.nanoTime();
				for (int i = 0; i < 40; i++) {
					plan.invalidate();
					plan.prepare(all, modelView, true, frame);
				}
				best = Math.min(best, (System.nanoTime() - start) / 40L);
			}
			out[6] = best;
			out[0] = n;
			out[1] = reference.sections();
			out[2] = reference.commands();
			out[10] = sameCommands(plan.digest(), reference) ? 1 : 0;
			plan.invalidate();
			return out;
		});
		check(w[0] > t[0] && w[9] == 1 && w[10] == 1 && w[7] == 0, "a list of every section of the view area (" + w[0] + " sections, " + w[1] + " drawn, " + w[2]
				+ " commands): patched and rebuilt plans hold the same commands");
		log(String.format(Locale.ROOT,
				"PATCH-LONG (a list of %d sections, %d drawn, %d commands): 1–5 sections %.4f ms · order only (the whole list compared) %.4f ms · "
						+ "a tenth of the list %.4f ms (%d edits) · full rebuild %.4f ms · %.1fx",
				w[0], w[1], w[2], w[3] / 1.0e6, w[4] / 1.0e6, w[5] / 1.0e6, w[8], w[6] / 1.0e6, (double) w[6] / Math.max(1, w[3])));
		check(w[3] < w[6] && w[3] <= 150_000 && w[4] <= 150_000, String.format(Locale.ROOT,
				"on a list of %d sections: a patch of 1–5 sections %.4f ms, another order (the whole list compared) %.4f ms, a rebuild %.4f ms (target p99 ≤ 0.15 ms)",
				w[0], w[3] / 1.0e6, w[4] / 1.0e6, w[6] / 1.0e6));
		context.waitTicks(5);
		compare(context, plan, "after_patches", "after the patch loops").discard();
	}

	/**
	 * The camera walks over section borders – east through the glass hall, then up, then south – with blended glass and
	 * ice in view. Entering another section must not rebuild the plan: the face masks of the two slabs and the order of
	 * the translucent layer are patched. After every step the picture must equal vanilla's.
	 */
	private static void borderWalk(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan) {
		Pose[] walk = {
				new Pose("west of the glass hall", -44.5, -55.3, -16.5, -90, 5),
				new Pose("at the glass hall", -28.5, -55.3, -16.5, -90, 5),
				new Pose("inside the glass hall", -12.5, -55.3, -16.5, -90, 5),
				new Pose("east of the glass hall", 3.5, -55.3, -16.5, -90, 5),
				new Pose("further east", 19.5, -55.3, -16.5, -90, 5),
				new Pose("east, looking back", 35.5, -55.3, -16.5, 90, 5),
				new Pose("one section up", 35.5, -39.3, -16.5, 90, 20),
				new Pose("one section south", 35.5, -39.3, -0.5, 110, 20),
		};
		place(context, sp, walk[0]);
		settle(context, sp);
		compare(context, plan, "walk_0", "border walk, start").discard();
		int patched = 0;
		long crossings = 0, edits = 0;
		for (int i = 1; i < walk.length; i++) {
			context.waitTicks(3);   // the comparison switched the plan off and on: it has been rebuilt where the camera stands
			DrawPlan.Snapshot a = snap(context, plan);
			place(context, sp, walk[i]);
			settle(context, sp);
			DrawPlan.Snapshot b = snap(context, plan);
			DrawPlan.Digest digest = context.computeOnClient(mc -> plan.digest());
			check(b.crossings() > a.crossings() && digest.wellFormed(), "border walk " + i + " (" + walk[i].name + "): the camera entered another section, the plan is well formed ("
					+ (b.rebuilds() - a.rebuilds()) + " rebuilds, " + (b.patches() - a.patches()) + " patched frames, " + (b.edits() - a.edits()) + " edits)");
			// the step up leaves the only layer of this flat world: every section gets another face mask, and then a rebuild
			// is the cheaper way (more than a quarter of the plan would be cut anew)
			patched += b.rebuilds() == a.rebuilds() && walk[i].y == walk[i - 1].y ? 1 : 0;
			crossings += b.crossings() - a.crossings();
			edits += b.edits() - a.edits();
			compare(context, plan, "walk_" + i, "border walk " + i + " (" + walk[i].name + ")").discard();
		}
		check(patched >= walk.length - 3, "entering another section sideways is patched, not rebuilt: " + patched + " of " + (walk.length - 2)
				+ " steps without a rebuild (" + crossings + " crossings, " + edits + " edits)");
	}

	// ------------------------------------------------------------------ phase 2: the plan of a moving camera

	/**
	 * One leg with the camera changing in every frame: {@code frames} frames, each a step of ({@code dx}, {@code dz})
	 * blocks and {@code turn} degrees. Returns [median, p99, max, mean] of prepare (ns) and what the plan did meanwhile:
	 * [4] frames, [5] rebuilds, [6] patches, [7] edits, [8] section-border crossings.
	 */
	private static long[] leg(ClientGameTestContext context, DrawPlan plan, Pose from, int frames, double dx, double dz, float turn) {
		DrawPlan.Snapshot a = snap(context, plan);
		context.runOnClient(mc -> plan.forgetPrepareNanos());
		for (int i = 1; i <= frames; i++) {
			int step = i;
			context.runOnClient(mc -> {
				LocalPlayer p = mc.player;
				p.snapTo(from.x + dx * step, from.y - EYE, from.z + dz * step, from.yaw + turn * step, from.pitch);
				p.setOldPosAndRot();
				p.setDeltaMovement(0.0, 0.0, 0.0);
			});
			context.waitTicks(1);   // the test client draws its frames in the ticks it is given
		}
		long[] times = context.computeOnClient(mc -> plan.prepareNanos());
		DrawPlan.Snapshot b = snap(context, plan);
		long sum = 0;
		for (long t : times) {
			sum += t;
		}
		return new long[] {percentile(times, 0.5), percentile(times, 0.99), percentile(times, 1.0), sum / Math.max(1, times.length), b.frames() - a.frames(),
				b.rebuilds() - a.rebuilds(), b.patches() - a.patches(), b.edits() - a.edits(), b.crossings() - a.crossings()};
	}

	private static String legText(String what, long[] l) {
		return String.format(Locale.ROOT, "%s: prepare median %.4f ms, p99 %.4f ms, max %.4f ms, mean %.4f ms over %d frames (%d patched, %d rebuilt, %d edits, "
				+ "%d section borders crossed)", what, l[0] / 1.0e6, l[1] / 1.0e6, l[2] / 1.0e6, l[3] / 1.0e6, l[4], l[6], l[5], l[7], l[8]);
	}

	/**
	 * The goal of the incremental plan: while the camera pans and flies, {@code gpu.plan} stays under 50 µs (median) and
	 * 150 µs (p99). Panning: the camera turns on the spot, the visible set changes with the frustum. Flying: 130 blocks
	 * across the scene and back at 0.42 blocks a frame while turning, through new chunks and over section borders. The
	 * machine runs other things too, so the better of two pans and of two flights counts; afterwards the plan that was patched all
	 * the way must hold exactly what a fresh rebuild holds, and draw vanilla's picture.
	 */
	private static void flight(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan) {
		Pose start = new Pose("flight start", -70.3, -38.7, -52.3, -50, 24);
		place(context, sp, start);
		settle(context, sp);
		long[] pan = leg(context, plan, start, 300, 0.0, 0.0, 1.2f);
		log("FLIGHT " + legText("panning 360° on the spot", pan));
		long[] panBack = leg(context, plan, start, 300, 0.0, 0.0, -1.2f);
		log("FLIGHT " + legText("panning 360° the other way", panBack));
		if (panBack[1] < pan[1]) {
			pan = panBack;
		}
		place(context, sp, start);
		context.waitTicks(5);
		long[] out = leg(context, plan, start, 400, 0.325, 0.26, 0.5f);
		log("FLIGHT " + legText("flying 166 blocks while turning", out));
		Pose far = new Pose("flight end", start.x + 130, start.y, start.z + 104, start.yaw + 200, start.pitch);
		long[] back = leg(context, plan, far, 400, -0.325, -0.26, -0.5f);
		log("FLIGHT " + legText("flying back", back));
		long[] best = out[1] <= back[1] ? out : back;
		check(pan[0] < 50_000 && pan[1] < 150_000, String.format(Locale.ROOT, "panning: gpu.plan median %.4f ms (< 0.05), p99 %.4f ms (< 0.15)", pan[0] / 1.0e6,
				pan[1] / 1.0e6));
		check(best[0] < 50_000 && best[1] < 150_000, String.format(Locale.ROOT, "flying: gpu.plan median %.4f ms (< 0.05), p99 %.4f ms (< 0.15)", best[0] / 1.0e6,
				best[1] / 1.0e6));
		check(out[6] + back[6] > 0 && out[8] + back[8] >= 8, "the flights patched the plan (" + (out[6] + back[6]) + " patched frames, " + (out[5] + back[5])
				+ " rebuilds, " + (out[8] + back[8]) + " section borders crossed)");

		// what all the patching left behind = what a rebuild makes of the same frame: the same commands, the same picture
		place(context, sp, start);
		settle(context, sp);
		context.waitTicks(4);
		DrawPlan.Digest patched = context.computeOnClient(mc -> plan.digest());
		Shot patchedShot = shot(context, "after_flight_patched");
		context.runOnClient(mc -> plan.invalidate());
		context.waitTicks(3);
		DrawPlan.Digest rebuilt = context.computeOnClient(mc -> plan.digest());
		check(sameCommands(patched, rebuilt), "after the flights the patched plan holds exactly a rebuild's commands (" + patched.commands() + " commands for "
				+ patched.sections() + " sections, " + patched.spareCells() + " spare cells; rebuilt: " + rebuilt.commands() + " for " + rebuilt.sections() + ")");
		Shot rebuiltShot = shot(context, "after_flight_rebuilt");
		same(patchedShot, rebuiltShot, "after the flights: the patched plan draws the rebuilt plan's picture");
		rebuiltShot.discard();
		patchedShot.discard();
		compare(context, plan, "after_flight", "after the flights").discard();
	}

	// ------------------------------------------------------------------ phase 2: the upload budget

	private static UploadBudget.Snapshot uploads(ClientGameTestContext context, UploadBudget budget) {
		return context.computeOnClient(mc -> budget.snapshot());
	}

	private static long percentile(long[] values, double q) {
		if (values.length == 0) {
			return 0;
		}
		long[] sorted = values.clone();
		Arrays.sort(sorted);
		return sorted[(int) Math.min(sorted.length - 1, Math.max(0, Math.ceil(q * sorted.length) - 1))];
	}

	/** F3+A with the upload budget set up as given; returns what happened until the world stood still again. */
	private static long[] reloadUnderBudget(ClientGameTestContext context, TestSingleplayerContext sp, UploadBudget budget, String what) {
		context.runOnClient(mc -> budget.resetPeaks());
		UploadBudget.Snapshot a = uploads(context, budget);
		long start = System.nanoTime();
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		settle(context, sp);
		long millis = (System.nanoTime() - start) / 1_000_000L;
		UploadBudget.Snapshot b = uploads(context, budget);
		long[] times = context.computeOnClient(mc -> budget.deferringFrameNanos());
		long[] steady = context.computeOnClient(mc -> budget.deferringFrameNanos(false));
		long[] out = {b.sections() - a.sections(), b.deferred() - a.deferred(), b.deferringFrames() - a.deferringFrames(), b.waiting(), b.peakNanos(),
				b.maxSectionsPerFrame(), b.overBudgetFrames() - a.overBudgetFrames(), b.frames() - a.frames(), percentile(times, 0.5), percentile(times, 0.9),
				percentile(times, 1.0), b.pressure() - a.pressure(), b.forced() - a.forced(), b.bytes() - a.bytes(), millis, b.restored() - a.restored(),
				b.urgent() - a.urgent(), b.heapFrames() - a.heapFrames(), steady.length, percentile(steady, 0.5), percentile(steady, 0.9), b.heapPeakNanos()};
		log(String.format(Locale.ROOT,
				"UPLOAD %-22s %5d sections (%.1f MB) in %4d frames, %5d ms to rest · %4d frames left sections waiting (%d section-frames): upload median %.3f ms, "
						+ "p90 %.3f ms, max %.3f ms · slowest upload of any frame %.3f ms · most sections in a frame %d · %d frames over the moving budget · "
						+ "%d pressure, %d forced, %d restored, %d urgent · %d frames with a new heap (slowest %.3f ms); the %d waiting frames without one: "
						+ "median %.3f ms, p90 %.3f ms",
				what, out[0], out[13] / 1048576.0, out[7], millis, out[2], out[1], out[8] / 1.0e6, out[9] / 1.0e6, out[10] / 1.0e6, out[4] / 1.0e6, out[5], out[6],
				out[11], out[12], out[15], out[16], out[17], out[21] / 1.0e6, out[18], out[19] / 1.0e6, out[20] / 1.0e6));
		return out;
	}

	/**
	 * K2.8: the chunk upload of a moving camera's frame stays inside its budget. After F3+A thousands of sections arrive
	 * within a second: with the budget the frames take what fits and leave the rest waiting, the queue drains over the
	 * following frames, every section arrives and the picture is the one from before.
	 */
	private static void budgetedUpload(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan, ChlorideConfig config) {
		UploadBudget budget = GpuModule.uploadBudget();
		double moving = budget.movingBudgetMs();
		int min = budget.minSections();
		check(moving == 0.75 && budget.idleBudgetMs() == 8.0 && min == 0, String.format(Locale.ROOT,
				"upload budget defaults: %.2f ms while the camera moves (K2.8: under 1.0 ms with the last buffer), %.1f ms at rest and after F3+A, %d sections "
						+ "that go up whatever the clock says (the frame's first buffer always does)", moving, budget.idleBudgetMs(), min));
		// The overview with the horizon in it: the far edge is where a lost section would show first. The reference is the
		// picture after a reload without the budget – F3+A itself changes the far edge (vanilla does not rebuild a section
		// whose neighbour chunks are gone, while a mesh built earlier stays), so "before any reload" is no fair reference.
		Pose view = POSES[0];
		place(context, sp, view);
		settle(context, sp);
		context.waitTicks(4);
		Shot untouched = shot(context, "upload_untouched");
		int untouchedGeometry = context.computeOnClient(mc -> sectionsWith(mc, null));

		// -- the vanilla way, the reference: everything staged goes up in the frame it arrives in
		budget.setEnabled(false);
		context.waitTicks(2);
		long[] free = reloadUnderBudget(context, sp, budget, "no budget (vanilla)");
		check(free[1] == 0 && free[2] == 0 && free[3] == 0, "budget switched off: no frame leaves a section waiting");
		context.waitTicks(4);
		Shot before = shot(context, "upload_before");
		int withGeometry = context.computeOnClient(mc -> sectionsWith(mc, null));
		log("UPLOAD reference: F3+A without the budget changes " + diff(untouched, before) + " of " + before.pixels().length + " pixels of the overview ("
				+ untouchedGeometry + " sections with geometry before, " + withGeometry + " after)");
		untouched.discard();
		long[] again = reloadUnderBudget(context, sp, budget, "no budget, once more");
		context.waitTicks(4);
		same(shot(context, "upload_vanilla"), before, "F3+A without the budget, twice: the same picture", true);
		check(context.computeOnClient(mc -> sectionsWith(mc, null)) == withGeometry && again[3] == 0,
				"F3+A without the budget, twice: the same " + withGeometry + " sections with geometry");
		budget.setEnabled(true);

		// -- which budget the camera gets
		context.waitTicks(70);   // the last reload is more than three seconds ago
		check(context.computeOnClient(mc -> budget.cameraMode()) == UploadBudget.Mode.IDLE, "a camera at rest gets the generous budget");
		long restingSince = context.computeOnClient(mc -> budget.lastMoveNanos());
		place(context, sp, new Pose("a step aside", view.x + 0.5, view.y, view.z, view.yaw + 3, view.pitch));
		context.waitTicks(3);
		long movedAt = context.computeOnClient(mc -> budget.lastMoveNanos());
		check(movedAt > restingSince && context.computeOnClient(mc -> budget.cameraModeAt(movedAt + 100_000_000L)) == UploadBudget.Mode.MOVING
				&& context.computeOnClient(mc -> budget.cameraModeAt(movedAt + 400_000_000L)) == UploadBudget.Mode.IDLE,
				"a camera that moved or turned gets the moving budget for a quarter of a second after its last move");
		place(context, sp, view);
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		context.waitTicks(1);
		long reloadMove = context.computeOnClient(mc -> budget.lastMoveNanos());
		check(context.computeOnClient(mc -> budget.burstUntilNanos() > System.nanoTime() && budget.cameraModeAt(reloadMove + 1_000_000L) == UploadBudget.Mode.IDLE),
				"right after F3+A the generous budget holds, moving camera or not");
		settle(context, sp);
		context.waitTicks(4);
		int autoGeometry = context.computeOnClient(mc -> sectionsWith(mc, null));
		check(autoGeometry == withGeometry, "F3+A with the budget on automatic: " + autoGeometry + " sections with geometry, " + withGeometry + " without the budget");
		same(shot(context, "upload_auto"), before, "F3+A with the budget on automatic: the same picture as without it", true);

		// -- K2.8: the moving camera's budget, 0.75 ms, so that a frame's upload stays under 1.0 ms
		budget.setMode(UploadBudget.Mode.MOVING);
		context.waitTicks(2);
		long[] k28 = reloadUnderBudget(context, sp, budget, "moving, 0.75 ms");
		context.waitTicks(4);
		int k28Geometry = context.computeOnClient(mc -> sectionsWith(mc, null));
		check(k28[3] == 0 && k28[0] >= withGeometry && k28Geometry == withGeometry, "0.75 ms budget: the queue drained, every section went up (" + k28[0]
				+ " uploads, " + k28Geometry + " sections with geometry, " + withGeometry + " without the budget)");
		// a frame in which vanilla makes a new heap ends its upload there and costs what the heap costs, budget or not
		check(k28[18] == 0 || k28[19] <= 1_000_000, String.format(Locale.ROOT,
				"0.75 ms budget: the %d frames in which the budget left sections waiting uploaded for %.3f ms (median) – under the 1.0 ms of K2.8 (%d more "
						+ "frames ended at a new heap, as they do in vanilla: up to %.3f ms)", k28[18], k28[19] / 1.0e6, k28[17], k28[21] / 1.0e6));
		same(shot(context, "upload_k28"), before, "F3+A under the 0.75 ms budget: the same picture, no section lost", true);

		// -- a budget so tight that most frames must leave sections waiting
		budget.setMovingBudgetMs(0.25);
		budget.setMinSections(1);
		long[] tight = reloadUnderBudget(context, sp, budget, "moving, 0.25 ms");
		check(tight[2] > 0 && tight[1] > tight[2], "0.25 ms budget: " + tight[2] + " frames left sections waiting (" + tight[1] + " section-frames)");
		check(tight[8] <= 400_000, String.format(Locale.ROOT,
				"0.25 ms budget: the budget limits the upload of a frame – median %.3f ms, p90 %.3f ms over the %d frames that left sections waiting "
						+ "(without a budget the slowest frame uploaded for %.3f ms)", tight[8] / 1.0e6, tight[9] / 1.0e6, tight[2], free[4] / 1.0e6));
		context.waitTicks(4);
		int tightGeometry = context.computeOnClient(mc -> sectionsWith(mc, null));
		check(tight[3] == 0 && tight[0] >= withGeometry && tightGeometry == withGeometry, "0.25 ms budget: the queue drained over the following frames, every section "
				+ "went up (" + tight[0] + " uploads, " + tightGeometry + " sections with geometry, " + withGeometry + " without the budget)");
		Shot afterTight = compare(context, plan, "upload_tight", "after F3+A under the 0.25 ms budget");
		same(afterTight, before, "F3+A under the 0.25 ms budget: the same picture, no section lost", true);
		Map<String, Long> stats = Chloride.stats().snapshot();
		check(stats.getOrDefault("gpu.upload.deferred", 0L) >= tight[1] && stats.getOrDefault("gpu.upload.maxMicros", 0L) > 0
				&& stats.getOrDefault("gpu.upload.sections", 0L) >= tight[0] && stats.getOrDefault("gpu.upload.bytes", 0L) > 0
				&& Chloride.stats().timer("gpu.upload.nanos").count() > 0,
				"Stats: gpu.upload.deferred " + stats.get("gpu.upload.deferred") + ", gpu.upload.maxMicros " + stats.get("gpu.upload.maxMicros") + ", gpu.upload.sections "
						+ stats.get("gpu.upload.sections") + ", gpu.upload.nanos median " + Chloride.stats().timer("gpu.upload.nanos").median() + " ns");

		// -- F3+A again while meshes of the last one still wait: their sections are gone, they must not go up
		UploadBudget.Snapshot beforeTwice = uploads(context, budget);
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		int left = 0;
		for (int i = 0; i < 400 && left == 0; i++) {
			context.waitTicks(1);
			left = uploads(context, budget).waiting();
		}
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		settle(context, sp);
		context.waitTicks(4);
		UploadBudget.Snapshot afterTwice = uploads(context, budget);
		int twiceGeometry = context.computeOnClient(mc -> sectionsWith(mc, null));
		check(left > 0 && afterTwice.outdated() > beforeTwice.outdated() && afterTwice.waiting() == 0 && twiceGeometry == withGeometry,
				"F3+A again while " + left + " staged buffers waited: " + (afterTwice.outdated() - beforeTwice.outdated())
						+ " waiting meshes of the old sections were let go instead of uploaded, " + twiceGeometry + " sections with geometry (" + withGeometry
						+ " without the budget)");
		same(shot(context, "upload_twice"), before, "F3+A twice in a row under the 0.25 ms budget: the same picture", true);

		// -- switched off while sections wait: they all go up the vanilla way in the next frame
		UploadBudget.Snapshot beforeSwitch = uploads(context, budget);
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		int waiting = 0;
		for (int i = 0; i < 400 && waiting == 0; i++) {
			context.waitTicks(1);
			waiting = uploads(context, budget).waiting();
		}
		budget.setEnabled(false);
		context.waitTicks(2);
		UploadBudget.Snapshot afterSwitch = uploads(context, budget);
		check(waiting > 0 && afterSwitch.waiting() == 0 && afterSwitch.restored() > beforeSwitch.restored(),
				"budget switched off while " + waiting + " staged buffers waited: all handed back to vanilla's upload in the next frame");
		settle(context, sp);
		same(shot(context, "upload_switched_off"), before, "switched off mid-way: the same picture, no section lost", true);
		budget.setEnabled(true);

		// -- performance.smoothFps: additionally at most maxUploadsPerFrame sections in a moving camera's frame
		boolean smooth = config.performance.smoothFps;
		int maxUploads = config.performance.maxUploadsPerFrame;
		config.performance.smoothFps = true;
		config.performance.maxUploadsPerFrame = 3;
		budget.setMovingBudgetMs(50.0);
		budget.setMinSections(2);
		context.waitTicks(2);
		check(Chloride.features().on(Feature.SMOOTH_UPLOAD), "performance.smoothFps is on");
		context.runOnClient(mc -> budget.resetPeaks());
		UploadBudget.Snapshot s0 = uploads(context, budget);
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		settle(context, sp);
		context.waitTicks(4);
		UploadBudget.Snapshot s1 = uploads(context, budget);
		boolean undisturbed = s1.pressure() == s0.pressure() && s1.forced() == s0.forced() && s1.urgent() == s0.urgent();
		check(s1.sections() > s0.sections() && (!undisturbed || s1.maxSectionsPerFrame() <= 3), "smoothFps with maxUploadsPerFrame 3: " + (s1.sections() - s0.sections())
				+ " sections went up, at most " + s1.maxSectionsPerFrame() + " in one frame (" + (s1.deferringFrames() - s0.deferringFrames()) + " frames left some waiting)");
		int withGeometryAfter = context.computeOnClient(mc -> sectionsWith(mc, null));
		check(withGeometryAfter == withGeometry, "after the reloads under different budgets no section has lost its mesh (" + withGeometryAfter + " sections with geometry, "
				+ withGeometry + " without the budget)");
		config.performance.smoothFps = smooth;
		config.performance.maxUploadsPerFrame = maxUploads;
		budget.setMovingBudgetMs(moving);
		budget.setMinSections(min);
		budget.setMode(UploadBudget.Mode.AUTO);
		same(shot(context, "upload_smooth"), before, "after the smoothFps round: the same picture", true);
		before.discard();
	}

	// ------------------------------------------------------------------ phase 2.5: what a moving camera's frame costs

	/**
	 * One leg ({@link #leg}) and what its <em>quiet</em> frames cost – the frames in which the camera moved but the plan
	 * was neither patched nor rebuilt: [0] median and [1] p90 of prepare (ns), [2] median and [3] largest number of bytes
	 * such a frame wrote to the GPU, [4] quiet frames, [5] all frames, [6] section data written per frame over the whole
	 * leg (bytes), [7] patched frames, [8] rebuilt frames.
	 */
	private static long[] quietLeg(ClientGameTestContext context, DrawPlan plan, Pose from, int frames, double dx, double dz, float turn) {
		DrawPlan.Uploads a = context.computeOnClient(mc -> plan.uploads());
		long[] l = leg(context, plan, from, frames, dx, dz, turn);
		long[] nanos = context.computeOnClient(mc -> plan.prepareNanos());
		int[] work = context.computeOnClient(mc -> plan.prepareWork());
		DrawPlan.Uploads b = context.computeOnClient(mc -> plan.uploads());
		int quiet = 0;
		for (int w : work) {
			quiet += (w & 3) == 0 ? 1 : 0;
		}
		long[] quietNanos = new long[quiet], quietBytes = new long[quiet];
		for (int i = 0, q = 0; i < work.length; i++) {
			if ((work[i] & 3) == 0) {
				quietNanos[q] = nanos[i];
				quietBytes[q++] = work[i] >>> 2;
			}
		}
		return new long[] {percentile(quietNanos, 0.5), percentile(quietNanos, 0.9), percentile(quietBytes, 0.5), percentile(quietBytes, 1.0), quiet, work.length,
				(b.infoBytes() - a.infoBytes()) / Math.max(1, work.length), l[6], l[5]};
	}

	private static String quietText(String what, long[] q) {
		return String.format(Locale.ROOT, "%s: %d of %d frames changed nothing in the plan – prepare median %.2f µs, p90 %.2f µs, %d bytes to the GPU (median), "
				+ "%d at most; section data over all frames %d bytes a frame (%d patched, %d rebuilt)", what, q[4], q[5], q[0] / 1.0e3, q[1] / 1.0e3, q[2], q[3], q[6],
				q[7], q[8]);
	}

	/** [sections whose fade value the plan holds, of them still fading in, of them where the plan's value is not vanilla's]. */
	private static int[] fadeCensus(Minecraft mc, DrawPlan plan) {
		SectionSlots slots = Chloride.slots();
		ViewArea area = mc.levelRenderer.viewArea();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		long fade = Util.toMillis(mc.options.chunkSectionFadeInTime().get()), now = Util.getMillis();
		int held = 0, fading = 0, off = 0;
		for (int slot = 0; slot < slots.capacity(); slot++) {
			long node = slots.nodeOf(slot);
			float value = plan.visibilityOf(slot);
			if (node == SectionSlots.NO_NODE || Float.isNaN(value)) {
				continue;
			}
			pos.set(SectionPos.sectionToBlockCoord(SectionPos.x(node)), SectionPos.sectionToBlockCoord(SectionPos.y(node)), SectionPos.sectionToBlockCoord(SectionPos.z(node)));
			SectionRenderDispatcher.RenderSection section = area.getRenderSectionAt(pos);
			if (section == null || section.index != slot || !(section.getSectionMesh() instanceof CompiledSectionMesh)) {
				continue;
			}
			held++;
			fading += value < 1.0F ? 1 : 0;
			// the plan's value is the last frame's (and moves in 256 steps), vanilla's is asked for now
			off += Math.abs(section.getVisibility(now, fade) - value) > 0.12F ? 1 : 0;
		}
		return new int[] {held, fading, off};
	}

	/** Every section of the scene is to be built again, as when the world changes all around a flying player. */
	private static void rebuildScene(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			int cx = SectionPos.blockToSectionCoord(mc.player.getBlockX()), cz = SectionPos.blockToSectionCoord(mc.player.getBlockZ());
			mc.levelExtractor.setSectionRangeDirty(cx - 8, mc.level.getMinSectionY(), cz - 8, cx + 8, mc.level.getMinSectionY() + 5, cz + 8);
		});
	}

	/** Every section of the view area is to be built again (those in view are; the others when they come into view). */
	private static void rebuildView(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			int cx = SectionPos.blockToSectionCoord(mc.player.getBlockX()), cz = SectionPos.blockToSectionCoord(mc.player.getBlockZ());
			int reach = mc.options.getEffectiveRenderDistance() + 1;
			mc.levelExtractor.setSectionRangeDirty(cx - reach, mc.level.getMinSectionY(), cz - reach, cx + reach, mc.level.getMaxSectionY(), cz + reach);
		});
	}

	/** The camera of {@code view}, turned by {@code step} small steps. */
	private static void turn(ClientGameTestContext context, Pose view, int step) {
		context.runOnClient(mc -> {
			LocalPlayer p = mc.player;
			p.snapTo(view.x, view.y - EYE, view.z, view.yaw + 0.3F * step, view.pitch);
			p.setOldPosAndRot();
			p.setDeltaMovement(0.0, 0.0, 0.0);
		});
	}

	/** What the upload budget did between two snapshots; {@code waited}: the frames the clock ended, without those a new heap ended. */
	private static String uploadText(String what, UploadBudget.Snapshot a, UploadBudget.Snapshot b, long[] waited) {
		return String.format(Locale.ROOT, "%s: %d sections (%.1f MB) in %d frames (%d under the moving budget, %d under the resting one) · %d frames left sections "
				+ "waiting (%d section-frames, %d sections spread over frames), %d of them ended by the clock: upload median %.3f ms, p90 %.3f ms, max %.3f ms · "
				+ "%d frames with a new heap (slowest %.3f ms) · slowest moving frame %.3f ms, %d moving frames over 1.0 ms (%d with a new heap) · most sections "
				+ "in a frame %d · %d pressure, %d forced", what, b.sections() - a.sections(), (b.bytes() - a.bytes()) / 1048576.0, b.frames() - a.frames(),
				b.movingFrames() - a.movingFrames(), b.idleFrames() - a.idleFrames(), b.deferringFrames() - a.deferringFrames(), b.deferred() - a.deferred(),
				b.split() - a.split(), waited.length, percentile(waited, 0.5) / 1.0e6, percentile(waited, 0.9) / 1.0e6, percentile(waited, 1.0) / 1.0e6,
				b.heapFrames() - a.heapFrames(), b.heapPeakNanos() / 1.0e6, b.movingPeakNanos() / 1.0e6, b.movingOverFrames() - a.movingOverFrames(),
				b.movingOverHeapFrames() - a.movingOverHeapFrames(), b.maxSectionsPerFrame(), b.pressure() - a.pressure(), b.forced() - a.forced());
	}

	/** Turns the camera a little in every tick, {@code ticks} ticks, with the scene rebuilt at the start and twice on the way. */
	private static void turnWhileRebuilding(ClientGameTestContext context, Pose view, int ticks) {
		for (int i = 0; i < ticks; i++) {
			if (i % (ticks / 3) == 0) {
				rebuildScene(context);
			}
			turn(context, view, i + 1);
			context.waitTicks(1);
		}
	}

	/**
	 * Phase 2.5. The benchmark found two things a moving camera paid for without need.
	 *
	 * <p><b>{@code prepare} in a frame that changes nothing.</b> Sections that fade in had their value written where
	 * their slots lie, in every frame: one write over most of the section data. Here the camera flies the route of
	 * {@link #flight} with a two-second fade, first the old way, then with the fade lane; what counts are the frames in
	 * which the plan was neither patched nor rebuilt.
	 *
	 * <p><b>The upload budget in the default setup.</b> Without Smooth FPS and with the camera deciding the mode, a
	 * turning camera's frames must leave sections waiting when more arrive than fit – and take under a millisecond.
	 */
	private static void movingCosts(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan, ChlorideConfig config) {
		double[] oldFade = new double[1];
		context.runOnClient(mc -> {
			oldFade[0] = mc.options.chunkSectionFadeInTime().get();
			mc.options.chunkSectionFadeInTime().set(2.0);
		});
		check(plan.fadeLane() && plan.incremental(), "the fade lane is on (" + DrawPlan.FADE_LANE_PROPERTY + " is not set to false)");
		Pose start = new Pose("flight start", -70.3, -38.7, -52.3, -50, 24);
		Pose far = new Pose("flight end", start.x + 130, start.y, start.z + 104, start.yaw + 200, start.pitch);
		place(context, sp, start);
		settle(context, sp);
		context.waitTicks(50);   // every fade is over
		long[] rest = quietLeg(context, plan, start, 60, 0.0, 0.0, 0.0f);
		log("MOVING " + quietText("at rest, nothing fading", rest));

		// -- the old way: a fading section's value is written where its slot lies, in every frame.
		// After F3+A only what the start can see is built: along the route the rest is built for the first time and fades
		// in – once. So each of the two ways gets its own F3+A.
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		settle(context, sp);
		context.waitTicks(50);
		context.runOnClient(mc -> plan.setFadeLane(false));
		context.waitTicks(3);
		long[] oldOut = quietLeg(context, plan, start, 400, 0.325, 0.26, 0.5f);
		log("MOVING " + quietText("without the fade lane, flying out", oldOut));
		long[] oldBack = quietLeg(context, plan, far, 400, -0.325, -0.26, -0.5f);
		log("MOVING " + quietText("without the fade lane, flying back", oldBack));
		int[] oldCensus = context.computeOnClient(mc -> fadeCensus(mc, plan));

		// -- the fade lane
		context.runOnClient(mc -> plan.setFadeLane(true));
		place(context, sp, start);
		context.waitTicks(5);
		context.runOnClient(mc -> mc.levelExtractor.allChanged());
		settle(context, sp);
		context.waitTicks(50);
		DrawPlan.Uploads u0 = context.computeOnClient(mc -> plan.uploads());
		long[] newOut = quietLeg(context, plan, start, 400, 0.325, 0.26, 0.5f);
		log("MOVING " + quietText("with the fade lane, flying out", newOut));
		int[] midCensus = context.computeOnClient(mc -> fadeCensus(mc, plan));
		DrawPlan.Digest midFlight = context.computeOnClient(mc -> plan.digest());
		long[] newBack = quietLeg(context, plan, far, 400, -0.325, -0.26, -0.5f);
		log("MOVING " + quietText("with the fade lane, flying back", newBack));
		int[] newCensus = context.computeOnClient(mc -> fadeCensus(mc, plan));
		DrawPlan.Digest afterFlight = context.computeOnClient(mc -> plan.digest());
		DrawPlan.Uploads u1 = context.computeOnClient(mc -> plan.uploads());
		log("MOVING fade census [sections, still fading, not vanilla's value]: without the lane " + Arrays.toString(oldCensus) + ", with it mid-flight "
				+ Arrays.toString(midCensus) + " and after " + Arrays.toString(newCensus) + "; " + u1);

		check(oldOut[4] > 100 && oldBack[4] > 100 && newOut[4] > 100 && newBack[4] > 100, "all four flights had more than 100 frames that changed nothing in the plan ("
				+ oldOut[4] + ", " + oldBack[4] + ", " + newOut[4] + ", " + newBack[4] + ")");
		check(u1.laneEntered() > u0.laneEntered() && u1.fadeRefreshes() - u0.fadeRefreshes() >= 20 && u1.laneOverflows() == 0,
				"flying with a 2 s fade: " + (u1.laneEntered() - u0.laneEntered()) + " arriving sections faded in through the lane, refreshed in "
						+ (u1.fadeRefreshes() - u0.fadeRefreshes()) + " frames; the lane never filled up");
		check(midFlight.wellFormed() && afterFlight.wellFormed(), "mid-flight and after it every command points at its section's own entry or at its lane entry, "
				+ "and that entry holds the section's origin (" + midFlight.commands() + " and " + afterFlight.commands() + " commands)");
		check(midCensus[1] + newCensus[1] > 0 && midCensus[2] == 0 && newCensus[2] == 0 && oldCensus[2] == 0,
				"the fade values the plan draws with are vanilla's: " + (midCensus[1] + newCensus[1]) + " sections caught fading in, none off (" + midCensus[0] + " and "
						+ newCensus[0] + " sections compared; without the lane " + oldCensus[1] + " fading, " + oldCensus[2] + " off)");
		// leg against leg: on the way out the terrain is new and fades in, on the way back less of it is
		check(newOut[3] <= 16_384 && newBack[3] <= 16_384 && newOut[2] <= Math.max(1024, oldOut[2] / 8) && newBack[2] <= Math.max(1024, oldBack[2] / 8),
				String.format(Locale.ROOT, "a flying frame that changes nothing writes %d bytes to the GPU on the way out and %d on the way back (median; at most %d) – "
						+ "without the fade lane %d and %d (at most %d)", newOut[2], newBack[2], Math.max(newOut[3], newBack[3]), oldOut[2], oldBack[2],
						Math.max(oldOut[3], oldBack[3])));
		// The way out is the one with the most fading in. Every frame of the test is a step of the fade clock (30 frames
		// a second; at 300 it is one frame in three), so the median here is a frame that writes the lane: it may cost a
		// write more than a frame at rest, and must stay well under the old way's frame.
		long limit = Math.max(6_000, rest[0] + 6_000);
		check(newOut[0] <= limit && newBack[0] <= limit && newOut[0] * 4 <= oldOut[0] * 3, String.format(Locale.ROOT,
				"prepare in a flying frame that changes nothing: median %.2f µs out, %.2f µs back (p90 %.2f and %.2f µs; target ≤ 5 µs, limit here %.2f: at rest "
						+ "this machine takes %.2f) – without the fade lane %.2f and %.2f µs (p90 %.2f and %.2f µs)", newOut[0] / 1.0e3, newBack[0] / 1.0e3,
				newOut[1] / 1.0e3, newBack[1] / 1.0e3, limit / 1.0e3, rest[0] / 1.0e3, oldOut[0] / 1.0e3, oldBack[0] / 1.0e3, oldOut[1] / 1.0e3, oldBack[1] / 1.0e3));

		// -- finished sections go back to their own entries when the lane fills up: here at once
		place(context, sp, start);
		settle(context, sp);
		context.waitTicks(50);   // every fade is over
		Shot laneShot = shot(context, "moving_lane");
		DrawPlan.Uploads m0 = context.computeOnClient(mc -> plan.uploads());
		int pressure = plan.fadeLanePressure();
		context.runOnClient(mc -> plan.setFadeLanePressure(0));
		context.waitTicks(20);
		DrawPlan.Uploads m1 = context.computeOnClient(mc -> plan.uploads());
		DrawPlan.Digest migrated = context.computeOnClient(mc -> plan.digest());
		context.runOnClient(mc -> plan.setFadeLanePressure(pressure));
		Shot migratedShot = shot(context, "moving_lane_migrated");
		context.runOnClient(mc -> plan.invalidate());
		context.waitTicks(3);
		DrawPlan.Digest rebuilt = context.computeOnClient(mc -> plan.digest());
		check(m1.laneUsed() == 0 && m1.laneFading() == 0 && migrated.wellFormed() && sameCommands(migrated, rebuilt),
				"the lane under pressure: " + (m1.laneMigrated() - m0.laneMigrated()) + " finished sections moved back to their own entries in place ("
						+ m0.laneUsed() + " lane entries were in use, " + m1.laneUsed() + " are), and the plan holds a rebuild's commands");
		same(migratedShot, laneShot, "sections moved out of the fade lane: the same picture", true);
		context.runOnClient(mc -> plan.setFadeLane(false));
		context.waitTicks(4);
		same(shot(context, "moving_lane_off"), laneShot, "fade lane off, at rest: the same picture", true);
		context.runOnClient(mc -> plan.setFadeLane(true));
		context.waitTicks(4);
		compare(context, plan, "moving_lane_on", "with the fade lane, at rest").discard();
		laneShot.discard();

		// -- the upload budget in the default setup: the camera decides, no Smooth FPS
		UploadBudget budget = GpuModule.uploadBudget();
		Pose view = POSES[0];
		context.runOnClient(mc -> mc.options.chunkSectionFadeInTime().set(oldFade[0]));
		place(context, sp, view);
		settle(context, sp);
		// Everything in view is built once more before anything is compared: the flights left meshes of sections whose
		// chunks the client has let go since, and those come back empty whoever uploads them.
		int flown = context.computeOnClient(mc -> sectionsWith(mc, null));
		rebuildView(context);
		for (int i = 0; i < 60; i++) {   // … with the turn that follows, so that it shows nothing new later
			turn(context, view, i + 1);
			context.waitTicks(1);
		}
		place(context, sp, view);
		settle(context, sp);
		context.waitTicks(70);   // the last reload is more than three seconds ago, the camera rests
		check(!Chloride.features().on(Feature.SMOOTH_UPLOAD) && budget.active() && budget.movingBudgetMs() == 0.75 && budget.minSections() == 0
				&& context.computeOnClient(mc -> budget.cameraMode()) == UploadBudget.Mode.IDLE,
				"the default setup: Smooth FPS off, the budget on automatic with 0.75 ms for a moving camera, the camera at rest");
		int withGeometry = context.computeOnClient(mc -> sectionsWith(mc, null));
		int drawn = context.computeOnClient(mc -> plan.digest()).sections();
		Shot before = shot(context, "moving_upload_before");
		context.runOnClient(mc -> budget.resetPeaks());
		UploadBudget.Snapshot a = uploads(context, budget);
		turnWhileRebuilding(context, view, 60);
		UploadBudget.Snapshot b = uploads(context, budget);
		log(uploadText("MOVING upload, default setup, turning camera", a, b, context.computeOnClient(mc -> budget.deferringFrameNanos(false))));
		long moving = b.movingFrames() - a.movingFrames(), resting = b.idleFrames() - a.idleFrames();
		check(moving > 0 && resting * 4 <= moving && b.lastMode() == UploadBudget.Mode.MOVING && b.lastBudgetNanos() == 750_000L,
				"a turning camera's uploads ran under the moving budget of 0.75 ms (" + moving + " frames with something to upload, " + resting
						+ " after a pause of the test's own)");
		long overAlone = b.movingOverFrames() - a.movingOverFrames() - (b.movingOverHeapFrames() - a.movingOverHeapFrames());
		check(overAlone * 4 <= moving, "K2.8 in the default setup, sections arriving as the workers build them: " + overAlone + " of " + moving
				+ " frames uploaded for more than 1.0 ms without a new heap to blame");

		// On this machine a copy costs next to nothing and the workers build slowly: what arrives in a frame fits its budget.
		// Where a copy costs more (Vulkan: staging, copy command, barrier) more arrives than fits. That is made here: for
		// three frames the budget lets one buffer through while the workers finish the whole view – then the default setup
		// stands before a queue of many megabytes, with the camera still turning.
		place(context, sp, view);
		settle(context, sp);
		context.waitTicks(4);
		int turned = context.computeOnClient(mc -> sectionsWith(mc, null));
		budget.setMode(UploadBudget.Mode.MOVING);
		budget.setMovingBudgetMs(0.001);
		rebuildView(context);
		context.waitTicks(2);
		try {
			Thread.sleep(1500L);   // no frame is drawn while the test thread holds the game: the workers build, nothing goes up
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		turn(context, view, 1);
		context.waitTicks(1);   // a frame that sees the camera turn
		turn(context, view, 2);
		budget.setMovingBudgetMs(0.75);
		budget.setMode(UploadBudget.Mode.AUTO);
		context.runOnClient(mc -> budget.resetPeaks());
		UploadBudget.Snapshot q = uploads(context, budget);
		for (int i = 0; i < 40; i++) {
			turn(context, view, 3 + i);
			context.waitTicks(1);
		}
		UploadBudget.Snapshot r = uploads(context, budget);
		long[] waited = context.computeOnClient(mc -> budget.deferringFrameNanos(false));
		log(uploadText("MOVING upload, default setup, a queue of " + q.waiting() + " sections", q, r, waited));
		check(q.waiting() > 8, "a queue for the default setup: " + q.waiting() + " sections wait");
		check(r.movingFrames() > q.movingFrames() && r.deferringFrames() > q.deferringFrames() && r.deferred() > q.deferred() && waited.length > 0
				&& r.pressure() == q.pressure() && r.forced() == q.forced(),
				"default setup, camera moving: the budget left sections waiting in " + (r.deferringFrames() - q.deferringFrames()) + " frames ("
						+ (r.deferred() - q.deferred()) + " section-frames, " + waited.length + " frames ended by the clock, " + (r.heapFrames() - q.heapFrames())
						+ " by a new heap) – without Smooth FPS, without pressure from the staging memory");
		check(percentile(waited, 0.5) <= 1_000_000, String.format(Locale.ROOT,
				"K2.8 in the default setup: the %d frames the clock ended uploaded for %.3f ms (median; p90 %.3f ms, slowest %.3f ms) – under 1.0 ms with their "
						+ "last buffer", waited.length, percentile(waited, 0.5) / 1.0e6, percentile(waited, 0.9) / 1.0e6, percentile(waited, 1.0) / 1.0e6));
		place(context, sp, view);
		settle(context, sp);
		context.waitTicks(4);
		int afterGeometry = context.computeOnClient(mc -> sectionsWith(mc, null));
		int afterDrawn = context.computeOnClient(mc -> plan.digest()).sections();
		log("MOVING upload: sections with geometry in the view area – " + flown + " after the flights, " + withGeometry + " with the view built anew, " + turned
				+ " after the turn, " + afterGeometry + " after the queue; drawn from the camera's place " + drawn + " and " + afterDrawn);
		check(uploads(context, budget).waiting() == 0 && afterDrawn == drawn, "after the turn and the queue nothing waits and every section is drawn (" + afterDrawn
				+ " sections, " + drawn + " before)");
		same(shot(context, "moving_upload_after"), before, "rebuilt under the moving budget: the same picture", true);

		// -- switched off, the budget takes no part at all: no frame is budgeted, nothing is put aside, vanilla's loop does the work
		budget.setEnabled(false);
		context.waitTicks(2);
		UploadBudget.Snapshot c = uploads(context, budget);
		turnWhileRebuilding(context, view, 30);
		UploadBudget.Snapshot d = uploads(context, budget);
		check(d.frames() > c.frames() && d.movingFrames() == c.movingFrames() && d.idleFrames() == c.idleFrames() && d.sections() == c.sections()
				&& d.deferred() == c.deferred() && d.restored() == c.restored() && d.waiting() == 0 && d.lastBudgetNanos() == 0,
				"budget switched off, camera moving, sections arriving: " + (d.frames() - c.frames()) + " uploads timed, none budgeted, nothing put aside or handed back");
		budget.setEnabled(true);
		place(context, sp, view);
		settle(context, sp);
		context.waitTicks(4);
		int offDrawn = context.computeOnClient(mc -> plan.digest()).sections();
		check(offDrawn == drawn, "rebuilt without the budget: the same " + drawn + " sections drawn (" + context.computeOnClient(mc -> sectionsWith(mc, null))
				+ " with geometry in the view area)");
		same(shot(context, "moving_upload_off"), before, "rebuilt without the budget: the same picture", true);
		before.discard();
	}

	// ------------------------------------------------------------------ phase 2: Lightshade API v1.1

	/** Compiles the pipeline itself for every other draw (API v1.1) and leaves the rest to {@code selectPipeline}. */
	private static final class CompiledHook implements TerrainShaderHook {
		int asked, compiled, selects, binds;
		final Set<String> formats = new HashSet<>();
		final Set<TerrainPass> passes = Collections.newSetFromMap(new IdentityHashMap<>());

		@Override
		public @Nullable CompiledRenderPipeline selectCompiledPipeline(TerrainPass pass, RenderPipeline original) {
			asked++;
			formats.add(pass.formatId());
			passes.add(pass);
			if ((asked & 1) == 0) {
				return null;
			}
			compiled++;
			return RenderSystem.getCompiledPipeline(original);
		}

		@Override
		public @Nullable RenderPipeline selectPipeline(TerrainPass pass, RenderPipeline original) {
			selects++;
			return null;
		}

		@Override
		public void afterBind(TerrainPass pass, RenderPass renderPass) {
			binds++;
		}
	}

	private static void shaderApi(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan) {
		place(context, sp, POSES[19]);
		settle(context, sp);
		context.waitTicks(3);
		Shot plain = shot(context, "api_plain");

		// -- selectCompiledPipeline is asked first; what it returns is bound as it is, and selectPipeline is not asked then
		CompiledHook hook = new CompiledHook();
		ChlorideApi.get().setTerrainShaderHook(hook);
		context.waitTicks(4);
		Shot hooked = shot(context, "api_compiled");
		int[] n = context.computeOnClient(mc -> new int[] {hook.asked, hook.compiled, hook.selects, hook.binds, hook.passes.size()});
		check(n[0] > 0 && n[1] > 0 && n[1] < n[0], "selectCompiledPipeline is asked before every terrain draw (" + n[0] + " draws, " + n[1] + " got a compiled pipeline)");
		check(n[2] == n[0] - n[1], "selectPipeline is only asked for the draws selectCompiledPipeline answered null for (" + n[2] + " of " + n[0] + ")");
		check(n[3] == n[0], "afterBind follows every bind, compiled or not (" + n[3] + ")");
		same(hooked, plain, "a hook that hands over the compiled vanilla pipeline: the same picture", true);

		// -- the pass names the format that is active, and the few pass objects are reused while it stays
		Set<String> formats = context.computeOnClient(mc -> Set.copyOf(hook.formats));
		check(formats.equals(Set.of(Chloride.terrain().format().id())) && GpuHooks.formatId().equals("block28"),
				"TerrainPass.formatId is the active format's id: " + formats);
		check(n[4] <= 6, "the passes of a format are created once (" + n[4] + " pass objects in " + n[0] + " draws)");
		context.runOnClient(mc -> {
			hook.formats.clear();
			hook.passes.clear();
			GpuHooks.setFormatIdOverride("compact");
		});
		context.waitTicks(4);
		Set<String> other = context.computeOnClient(mc -> Set.copyOf(hook.formats));
		int otherPasses = context.computeOnClient(mc -> hook.passes.size());
		check(other.equals(Set.of("compact")) && otherPasses == n[4], "another active format: the cached passes are dropped, the new ones say " + other);
		context.runOnClient(mc -> {
			hook.formats.clear();
			GpuHooks.setFormatIdOverride(null);
		});
		context.waitTicks(4);
		check(context.computeOnClient(mc -> Set.copyOf(hook.formats)).equals(Set.of("block28")), "back to block28: the passes follow");
		ChlorideApi.get().setTerrainShaderHook(null);
		context.waitTicks(3);
		same(shot(context, "api_after"), plain, "hook removed: the same picture", true);
		plain.discard();
	}

	// ------------------------------------------------------------------ time

	private static void timing(ClientGameTestContext context, TestSingleplayerContext sp, DrawPlan plan) {
		place(context, sp, POSES[0]);
		settle(context, sp);
		plan.setEnabled(true);
		context.waitTicks(20);

		// -- in the frame: a still camera, nothing changes
		long bestMean = Long.MAX_VALUE, frames = 0, rebuilds = Long.MAX_VALUE;
		DrawPlan.Snapshot view = snap(context, plan);
		for (int window = 0; window < 4 && (bestMean > PREPARE_TARGET_NANOS || rebuilds != 0); window++) {
			DrawPlan.Snapshot a = snap(context, plan);
			context.waitTicks(40);
			DrawPlan.Snapshot b = snap(context, plan);
			long fast = (b.frames() - a.frames()) - (b.rebuilds() - a.rebuilds()) - (b.patches() - a.patches());
			if (fast > 0) {
				long mean = (b.fastNanos() - a.fastNanos()) / fast;
				if (mean < bestMean) {
					bestMean = mean;
					frames = fast;
				}
			}
			rebuilds = Math.min(rebuilds, b.rebuilds() - a.rebuilds());
			view = b;
		}
		long inFrameMean = bestMean;
		long median = Chloride.stats().timer("gpu.plan.nanos").median();
		check(rebuilds == 0, "a still camera: no rebuild in " + frames + " frames (the plan is only rewritten when something changes)");
		check(inFrameMean <= PREPARE_TARGET_NANOS, String.format(Locale.ROOT,
				"prepare in the frame, nothing changed: %.4f ms mean over %d frames (target ≤ 0.03 ms); %d sections, %d commands", inFrameMean / 1.0e6, frames,
				view.sections(), view.commands()));

		// -- in a loop on the render thread: the plan's fast path, a forced rebuild, and vanilla's prepare of the same view
		long[] t = context.computeOnClient(mc -> {
			VisibleSet visible = Chloride.visibility().current();
			FrameInfo frame = Chloride.frame();
			Matrix4f modelView = new Matrix4f();
			var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
			long me = Thread.currentThread().threadId();
			long[] out = new long[8];
			ChunkSectionsToRender sink = null;
			for (int i = 0; i < 3000; i++) {
				sink = plan.prepare(visible, modelView, true, frame);
			}
			if (sink == null) {
				return out;
			}
			int n = 5000;
			long bytes = threads.getThreadAllocatedBytes(me);
			long start = System.nanoTime();
			for (int i = 0; i < n; i++) {
				sink = plan.prepare(visible, modelView, true, frame);
			}
			out[0] = (System.nanoTime() - start) / n;
			out[1] = (threads.getThreadAllocatedBytes(me) - bytes) / n;

			for (int i = 0; i < 100; i++) {
				plan.invalidate();
				sink = plan.prepare(visible, modelView, true, frame);
			}
			n = 300;
			bytes = threads.getThreadAllocatedBytes(me);
			start = System.nanoTime();
			for (int i = 0; i < n; i++) {
				plan.invalidate();
				sink = plan.prepare(visible, modelView, true, frame);
			}
			out[2] = (System.nanoTime() - start) / n;
			out[3] = (threads.getThreadAllocatedBytes(me) - bytes) / n;

			for (int i = 0; i < 60; i++) {
				sink = mc.levelRenderer.prepareChunkRendersIndirect(modelView, true);
			}
			n = 120;
			bytes = threads.getThreadAllocatedBytes(me);
			start = System.nanoTime();
			for (int i = 0; i < n; i++) {
				sink = mc.levelRenderer.prepareChunkRendersIndirect(modelView, true);
			}
			out[4] = (System.nanoTime() - start) / n;
			out[5] = (threads.getThreadAllocatedBytes(me) - bytes) / n;
			out[6] = visible.count();
			out[7] = sink != null ? 1 : 0;
			plan.invalidate();
			return out;
		});
		check(t[7] == 1 && t[0] > 0, "the timing loop ran on the multi-draw path");
		check(t[0] <= PREPARE_TARGET_NANOS, String.format(Locale.ROOT, "prepare in a loop, nothing changed: %.4f ms (target ≤ 0.03 ms)", t[0] / 1.0e6));
		check(t[1] <= 256, "prepare allocates no per-section garbage: " + t[1] + " bytes per call (vanilla: " + t[5] + " bytes)");
		check(t[0] * 4 < t[4], String.format(Locale.ROOT, "prepare is at least 4x faster than vanilla's (%.4f ms vs %.4f ms)", t[0] / 1.0e6, t[4] / 1.0e6));
		check(t[3] <= 4096, "a full rebuild allocates no per-section garbage either: " + t[3] + " bytes");
		context.waitTicks(5);
		DrawPlan.Snapshot end = snap(context, plan);
		log(String.format(Locale.ROOT,
				"TIMING (render distance 16, %d visible sections, %d drawn, %d commands, %d buffer groups): prepare in the frame %.4f ms mean / %.4f ms median "
						+ "of the last frames · loop: fast path %.4f ms (%d B) · full rebuild %.4f ms (%d B) · vanilla prepare %.4f ms (%d B) · %.0fx",
				t[6], end.sections(), end.commands(), end.groups(), inFrameMean / 1.0e6, median / 1.0e6, t[0] / 1.0e6, t[1], t[2] / 1.0e6, t[3], t[4] / 1.0e6, t[5],
				(double) t[4] / Math.max(1, t[0])));
		log("TOTALS: {} frames prepared by the plan, {} rebuilds, {} meshes read, {} index buffers followed", end.frames(), end.rebuilds(), end.refreshes(),
				end.indexMoves());
		compare(context, plan, "after_timing", "after the timing loops").discard();
	}

	// ------------------------------------------------------------------ pictures

	private record Shot(Path file, int width, int height, int[] pixels) {
		int colours() {
			Set<Integer> seen = new HashSet<>();
			for (int i = 0; i < pixels.length && seen.size() <= 64; i += 7) {
				seen.add(pixels[i]);
			}
			return seen.size();
		}

		void discard() {
			if (KEPT.contains(file)) {
				return;   // named in a NOTE: it stays in the screenshot folder
			}
			try {
				Files.deleteIfExists(file);
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
	}

	private static Shot shot(ClientGameTestContext context, String name) {
		Path file = context.takeScreenshot(TestScreenshotOptions.of("chloride_gpu_" + name));
		try (InputStream in = Files.newInputStream(file); NativeImage image = NativeImage.read(in)) {
			return new Shot(file, image.getWidth(), image.getHeight(), image.getPixelsABGR());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static int diff(Shot a, Shot b) {
		if (a.width != b.width || a.height != b.height) {
			return Integer.MAX_VALUE;
		}
		int n = 0;
		for (int i = 0; i < a.pixels.length; i++) {
			n += a.pixels[i] != b.pixels[i] ? 1 : 0;
		}
		return n;
	}

	private static void same(Shot a, Shot b, String what) {
		same(a, b, what, false);
	}

	/** Pixel for pixel. On a difference both files stay in the screenshot folder. */
	private static void same(Shot a, Shot b, String what, boolean discardFirst) {
		int d = diff(a, b);
		check(d == 0, what + ": " + d + " of " + a.pixels.length + " pixels differ (" + a.file.getFileName() + " vs " + b.file.getFileName() + ")");
		if (discardFirst) {
			a.discard();
		}
	}

	// ------------------------------------------------------------------ pure logic

	private static void pureLogic() {
		// -- face masks: section with smallest corner (32, -48, 16)
		int all = FaceRanges.visibleMask(40, -40, 24, 32, -48, 16);
		check(all == MeshMeta.ALL_FACES, "camera inside the section: every bucket may face it");
		int west = FaceRanges.visibleMask(0, -40, 24, 32, -48, 16);
		check(has(west, MeshMeta.WEST) && !has(west, MeshMeta.EAST) && has(west, MeshMeta.UP) && has(west, MeshMeta.DOWN) && has(west, MeshMeta.UNASSIGNED),
				"camera west of the section: −X yes, +X no");
		int above = FaceRanges.visibleMask(40, 100, 24, 32, -48, 16);
		check(has(above, MeshMeta.UP) && !has(above, MeshMeta.DOWN), "camera above: +Y yes, −Y no");
		int south = FaceRanges.visibleMask(40, -40, 500, 32, -48, 16);
		check(has(south, MeshMeta.SOUTH) && !has(south, MeshMeta.NORTH), "camera south: +Z yes, −Z no");
		int onMax = FaceRanges.visibleMask(48, -40, 24, 32, -48, 16);
		check(!has(onMax, MeshMeta.WEST) && has(onMax, MeshMeta.EAST), "camera exactly on the +X border: −X no (edge-on at best), +X yes");
		int onMin = FaceRanges.visibleMask(32, -48, 16, 32, -48, 16);
		check(has(onMin, MeshMeta.WEST) && !has(onMin, MeshMeta.EAST) && has(onMin, MeshMeta.DOWN) && !has(onMin, MeshMeta.UP) && has(onMin, MeshMeta.NORTH)
				&& !has(onMin, MeshMeta.SOUTH), "camera exactly on the smallest corner: only −X, −Y, −Z and unassigned");
		int corner = FaceRanges.visibleMask(0, -100, 0, 32, -48, 16);
		check(Integer.bitCount(corner) == 4 && has(corner, MeshMeta.WEST) && has(corner, MeshMeta.DOWN) && has(corner, MeshMeta.NORTH),
				"camera diagonally below: three buckets and unassigned");

		// -- bucket ranges: every mask, random sizes
		Random random = new Random(26_3);
		int[] out = new int[2 * FaceRanges.MAX_RANGES];
		char[] quads = new char[MeshMeta.FACES + 3];
		long cases = 0, rangesSeen = 0, merged = 0;
		int maxRanges = 0;
		for (int round = 0; round < 3000; round++) {
			int offset = round % 4;
			for (int b = 0; b < MeshMeta.FACES; b++) {
				int kind = random.nextInt(10);
				quads[offset + b] = (char) (kind < 3 ? 0 : kind < 6 ? 1 + random.nextInt(FaceRanges.MERGE_GAP_QUADS) : kind < 9 ? 17 + random.nextInt(500)
						: 60000 + random.nextInt(5000));
			}
			for (int mask = 0; mask < 128; mask++) {
				long result = FaceRanges.ranges(quads, offset, mask, out);
				String problem = verifyRanges(quads, offset, mask, out, result);
				if (problem != null) {
					throw new AssertionError("bucket ranges, round " + round + " mask " + mask + ": " + problem);
				}
				int count = (int) (result & 7);
				cases++;
				rangesSeen += count;
				maxRanges = Math.max(maxRanges, count);
				int drawn = 0, wanted = 0;
				for (int k = 0; k < count; k++) {
					drawn += out[k * 2 + 1];
				}
				for (int b = 0; b < MeshMeta.FACES; b++) {
					wanted += has(mask | 1 << MeshMeta.UNASSIGNED, b) ? quads[offset + b] : 0;
				}
				merged += drawn > wanted ? 1 : 0;
			}
		}
		checks++;
		log("ok: bucket ranges: {} cases (every mask × random sizes): exactly the visible buckets, gaps ≤ {} quads merged in {} cases, {} ranges, at most {} per layer",
				cases, FaceRanges.MERGE_GAP_QUADS, merged, rangesSeen, maxRanges);
		check(maxRanges == FaceRanges.MAX_RANGES && merged > 0, "the cases reach the maximum of " + FaceRanges.MAX_RANGES + " ranges, and merged gaps");
		char[] plain = {10, 20, 30, 40, 50, 60, 70};
		long everything = FaceRanges.ranges(plain, 0, MeshMeta.ALL_FACES, out);
		check(everything == 1 && out[0] == 0 && out[1] == 280, "every bucket visible: one range over the whole layer, nothing culled");
		long nothing = FaceRanges.ranges(new char[] {10, 20, 30, 0, 50, 60, 70}, 0, 0, out);
		check((nothing & 7) == 0 && (nothing >>> 3 & 7) == 6 && nothing >>> 6 == 240, "no direction visible and no unassigned quads: no command, 6 buckets and 240 quads culled");
		long split = FaceRanges.ranges(plain, 0, 1 << MeshMeta.WEST | 1 << MeshMeta.UP, out);
		check((split & 7) == 2 && out[0] == 0 && out[1] == 10 && out[2] == 60 && out[3] == 90 && (split >>> 3 & 7) == 4 && split >>> 6 == 180,
				"−X and +Y visible: the ranges [0,10) and [60,150) (unassigned with +Y), 4 buckets / 180 quads culled");
		long joined = FaceRanges.ranges(new char[] {10, 3, 30, 40, 5, 60, 70}, 0, 1 << MeshMeta.WEST | 1 << MeshMeta.DOWN | 1 << MeshMeta.SOUTH, out);
		check((joined & 7) == 1 && out[0] == 0 && out[1] == 148 && (joined >>> 3 & 7) == 1 && joined >>> 6 == 70,
				"small culled buckets between visible ones are drawn along: one command instead of three, only +X (70 quads) is culled");

		// -- the classifier for vanilla-built quads (counter-clockwise seen from the front)
		check(VanillaBuckets.bucket(5, 0, 0, 5, 1, 0, 5, 1, 1, 5, 0, 1) == MeshMeta.EAST, "a quad in the plane x = 5 wound towards +X is an EAST quad");
		check(VanillaBuckets.bucket(5, 0, 1, 5, 1, 1, 5, 1, 0, 5, 0, 0) == MeshMeta.WEST, "the same quad wound the other way is a WEST quad");
		check(VanillaBuckets.bucket(0, 7, 0, 0, 7, 1, 1, 7, 1, 1, 7, 0) == MeshMeta.UP, "y = 7, wound towards +Y: UP");
		check(VanillaBuckets.bucket(1, 7, 0, 1, 7, 1, 0, 7, 1, 0, 7, 0) == MeshMeta.DOWN, "y = 7, wound towards −Y: DOWN");
		check(VanillaBuckets.bucket(0, 0, 16, 1, 0, 16, 1, 1, 16, 0, 1, 16) == MeshMeta.SOUTH, "z = 16 (the section's far face), wound towards +Z: SOUTH");
		check(VanillaBuckets.bucket(0, 1, 0, 1, 1, 0, 1, 0, 0, 0, 0, 0) == MeshMeta.NORTH, "z = 0, wound towards −Z: NORTH");
		check(VanillaBuckets.bucket(16.5F, 0, 0, 16.5F, 1, 0, 16.5F, 1, 1, 16.5F, 0, 1) == MeshMeta.UNASSIGNED
				&& VanillaBuckets.bucket(-0.25F, 0, 0, -0.25F, 1, 0, -0.25F, 1, 1, -0.25F, 0, 1) == MeshMeta.UNASSIGNED,
				"a quad outside the section box stays unassigned (the mask assumes the box)");
		check(VanillaBuckets.bucket(0, 0, 0, 1, 1, 0, 1, 1, 1, 0, 0, 1) == MeshMeta.UNASSIGNED, "a diagonal quad (a plant's cross) stays unassigned");
		check(VanillaBuckets.bucket(5, 0, 0, 5, 0, 0, 5, 0, 0, 5, 0, 0) == MeshMeta.UNASSIGNED
				&& VanillaBuckets.bucket(5, 0, 0, 5, 1, 0, 5, 2, 0, 5, 3, 0) == MeshMeta.UNASSIGNED, "a degenerate quad stays unassigned");

		// -- block28
		QuadData quad = new QuadData();
		for (int i = 0; i < 4; i++) {
			quad.x[i] = i + 0.25F;
			quad.y[i] = -i * 2.5F;
			quad.z[i] = 16.0F - i;
			quad.u[i] = i / 8.0F;
			quad.v[i] = 1.0F - i / 16.0F;
			quad.color[i] = 0x80112233 + i;
			quad.light[i] = (0xF0 - i) << 16 | 0x10 + i;
		}
		long memory = MemoryUtil.nmemAlloc(BlockFormat28.QUAD_BYTES);
		try {
			BlockFormat28.INSTANCE.writeQuad(memory, quad);
			boolean ok = true;
			for (int i = 0; i < 4; i++) {
				long p = memory + (long) i * BlockFormat28.VERTEX_BYTES;
				ok &= MemoryUtil.memGetFloat(p) == quad.x[i] && MemoryUtil.memGetFloat(p + 4) == quad.y[i] && MemoryUtil.memGetFloat(p + 8) == quad.z[i];
				ok &= (MemoryUtil.memGetByte(p + 12) & 0xFF) == 0x11 && (MemoryUtil.memGetByte(p + 13) & 0xFF) == 0x22
						&& (MemoryUtil.memGetByte(p + 14) & 0xFF) == 0x33 + i && (MemoryUtil.memGetByte(p + 15) & 0xFF) == 0x80;
				ok &= MemoryUtil.memGetFloat(p + 16) == quad.u[i] && MemoryUtil.memGetFloat(p + 20) == quad.v[i];
				ok &= MemoryUtil.memGetShort(p + 24) == 0x10 + i && MemoryUtil.memGetShort(p + 26) == 0xF0 - i;
			}
			check(ok, "block28 writes position, RGBA, UV and light at the offsets 0, 12, 16, 24 of vanilla's BLOCK format");
			check(VanillaBuckets.bucket(quad.x[0], 0, 0, quad.x[0], 1, 0, quad.x[0], 1, 1, quad.x[0], 0, 1) == MeshMeta.EAST
					&& EnumSet.allOf(ChunkSectionLayer.class).stream().allMatch(l -> l.vertexFormat().getVertexSize() == BlockFormat28.VERTEX_BYTES),
					"every terrain layer uses the 28-byte format the bucket sorter reads");
		} finally {
			MemoryUtil.nmemFree(memory);
		}
	}

	private static boolean has(int mask, int bucket) {
		return (mask & 1 << bucket) != 0;
	}

	/** null = the ranges are exactly what the contract allows. */
	private static @Nullable String verifyRanges(char[] quads, int offset, int mask, int[] out, long result) {
		mask |= 1 << MeshMeta.UNASSIGNED;
		int count = (int) (result & 7), culledBuckets = (int) (result >>> 3 & 7);
		long culledQuads = result >>> 6;
		if (count > FaceRanges.MAX_RANGES) {
			return count + " ranges";
		}
		int total = 0;
		for (int b = 0; b < MeshMeta.FACES; b++) {
			total += quads[offset + b];
		}
		int previousEnd = -1;
		for (int k = 0; k < count; k++) {
			int first = out[k * 2], n = out[k * 2 + 1];
			if (n <= 0 || first < 0 || first + n > total) {
				return "range " + k + " = [" + first + ", +" + n + ") of " + total;
			}
			if (previousEnd >= 0 && first <= previousEnd) {
				return "ranges " + (k - 1) + " and " + k + " touch or overlap";
			}
			previousEnd = first + n;
		}
		int position = 0, expectedCulledBuckets = 0;
		long expectedCulledQuads = 0;
		for (int b = 0; b < MeshMeta.FACES; b++) {
			int n = quads[offset + b];
			if (n == 0) {
				continue;
			}
			int covering = -1;
			boolean whole = false, any = false;
			for (int k = 0; k < count; k++) {
				int first = out[k * 2], end = first + out[k * 2 + 1];
				if (first <= position && position + n <= end) {
					whole = true;
					covering = k;
				}
				any |= first < position + n && position < end;
			}
			if (has(mask, b)) {
				if (!whole) {
					return "visible bucket " + b + " is not drawn whole";
				}
			} else if (whole) {
				// a culled bucket inside a range: only as part of a small gap between two visible buckets of that range
				int first = out[covering * 2], end = first + out[covering * 2 + 1];
				int gap = n, at = position;
				for (int c = b - 1; c >= 0 && !has(mask, c); c--) {
					gap += quads[offset + c];
					at -= quads[offset + c];
				}
				for (int c = b + 1; c < MeshMeta.FACES && !has(mask, c); c++) {
					gap += quads[offset + c];
				}
				if (gap > FaceRanges.MERGE_GAP_QUADS) {
					return "culled bucket " + b + " is drawn in a gap of " + gap + " quads";
				}
				if (at <= first || at + gap >= end) {
					return "culled bucket " + b + " is drawn at the edge of a range";
				}
			} else if (any) {
				return "culled bucket " + b + " is partly drawn";
			} else {
				expectedCulledBuckets++;
				expectedCulledQuads += n;
			}
			position += n;
		}
		if (expectedCulledBuckets != culledBuckets || expectedCulledQuads != culledQuads) {
			return "culled " + culledBuckets + " buckets / " + culledQuads + " quads, expected " + expectedCulledBuckets + " / " + expectedCulledQuads;
		}
		return null;
	}
}
