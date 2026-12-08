package no.chloride.test;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.Direction;
import no.chloride.api.ChlorideApi;
import no.chloride.api.TerrainFormatInfo;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.DurationRing;
import no.chloride.core.Feature;
import no.chloride.core.FrameHooks;
import no.chloride.core.FrameInfo;
import no.chloride.core.MeshMeta;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleId;
import no.chloride.core.QuadData;
import no.chloride.core.SectionEvents;
import no.chloride.core.SectionMesher;
import no.chloride.core.SectionSlots;
import no.chloride.core.TerrainDraw;
import no.chloride.core.VisibleSet;
import no.chloride.core.impl.Block28Format;
import no.chloride.core.impl.CoreRuntime;
import no.chloride.core.impl.Fallbacks;
import no.chloride.core.impl.FeaturesImpl;
import no.chloride.core.impl.ServiceSlot;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * Step 0 ("the contract"): core starts with no module merged and answers every contract with a vanilla fallback; the
 * mixin gate applied the right mixin files; the registry rules hold; MeshMeta, block28, stats and the public API behave;
 * and end to end in a real world: slots are assigned, meshes are published (built by vanilla), frame hooks fire, the
 * terrain pipeline runs and vanilla draws the sections. In safe mode ({@code tools/kjor.sh safe}) no core hook exists.
 */
public class CoreContractClientTest implements FabricClientGameTest {
	private static int checks;

	private static void log(String m, Object... a) {
		ChlorideConfig.LOG.info("[Chloride core test] " + m, a);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
		checks++;
		log("ok: {}", what);
	}

	private static final class Counting implements FrameHooks.Listener, SectionEvents.Listener {
		final AtomicInteger frames = new AtomicInteger(), before = new AtomicInteger(), after = new AtomicInteger(), ticks = new AtomicInteger();
		final AtomicInteger assigned = new AtomicInteger(), cleared = new AtomicInteger(), published = new AtomicInteger(),
				publishedVanilla = new AtomicInteger(), capacity = new AtomicInteger(), levels = new AtomicInteger();
		volatile boolean wrongThread;

		private void thread() {
			if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
				wrongThread = true;
			}
		}

		@Override
		public void frameStart(FrameInfo frame) {
			thread();
			frames.incrementAndGet();
		}

		@Override
		public void beforeLevelRender(FrameInfo frame) {
			before.incrementAndGet();
		}

		@Override
		public void afterLevelRender(FrameInfo frame) {
			after.incrementAndGet();
		}

		@Override
		public void clientTick() {
			ticks.incrementAndGet();
		}

		@Override
		public void onCapacity(int newCapacity) {
			capacity.set(newCapacity);
		}

		@Override
		public void onSlotAssigned(int slot, long sectionNode) {
			thread();
			assigned.incrementAndGet();
		}

		@Override
		public void onSlotCleared(int slot) {
			cleared.incrementAndGet();
		}

		@Override
		public void onMeshPublished(int slot, @Nullable MeshMeta meta) {
			thread();
			published.incrementAndGet();
			if (meta != null && meta.has(MeshMeta.BUILT_BY_VANILLA)) {
				publishedVanilla.incrementAndGet();
			}
		}

		@Override
		public void onLevelChanged(@Nullable ClientLevel level) {
			levels.incrementAndGet();
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		context.waitTicks(5);
		boolean safe = MixinGate.safeModeAtStart();
		log("safe mode at start: {}", safe);

		startUp(safe);
		registry();
		features(safe);
		meshMeta();
		block28();
		statsAndApi();
		endToEnd(context, safe);
		log("{} checks passed", checks);
	}

	private static void startUp(boolean safe) {
		check(CoreRuntime.started(), "core started from ChlorideMod");
		check(CoreRuntime.state(ModuleId.CORE) == CoreRuntime.ModuleState.LOADED, "core is loaded");
		for (ModuleId m : ModuleId.INIT_ORDER) {
			CoreRuntime.ModuleState st = CoreRuntime.state(m);
			if (!MixinGate.moduleEnabled(m)) {
				check(st == CoreRuntime.ModuleState.OFF, "module " + m.id() + " is OFF (got " + st + ")");
			} else {
				check(st == CoreRuntime.ModuleState.LOADED || st == CoreRuntime.ModuleState.MISSING,
						"module " + m.id() + " is LOADED or MISSING (got " + st + ")");
			}
		}
		check(MixinGate.conflict() == null, "no renderer conflict in the dev run");
		for (ModuleId m : ModuleId.values()) {
			boolean want = MixinGate.moduleEnabled(m) && (!safe || m == ModuleId.UI);
			check(MixinGate.mixinsApplied(m) == want, "mixin file " + m.mixinConfig() + (want ? " applied" : " skipped"));
		}
		check(ModuleId.ofClass("no.chloride.gpu.mixin.FooMixin") == ModuleId.GPU && ModuleId.ofClass("no.chloride.ChlorideMod") == null
				&& ModuleId.ofClass("net.minecraft.client.Minecraft") == null, "ModuleId.ofClass maps packages to modules");
		check(ModuleId.MESH.entryClass().equals("no.chloride.mesh.MeshModule") && ModuleId.UI.mixinConfig().equals("chloride.ui.mixins.json"),
				"module entry class and mixin file names");
	}

	private static void registry() {
		check(Chloride.mesher() != null, "mesher() is present (" + Chloride.mesher().getClass().getSimpleName() + ")");
		if (Chloride.mesher() instanceof Fallbacks.VanillaMesher) {
			check(Chloride.mesher().build(Chloride.mesher().newContext(), null, null, null) == null, "the fallback mesher hands every section to vanilla");
		}
		check(Chloride.terrain() != null && Chloride.terrain().format() != null,
				"terrain() is present with format " + Chloride.terrain().format().id());
		check(Chloride.visibility() != null, "visibility() is present");
		check(Chloride.sprites() != null, "sprites() is present");
		check(Chloride.lights() != null, "lights() is present");
		check(Chloride.rebuilds() != null, "rebuilds() is present");
		check(!Chloride.hasTerrainStore(), "no TerrainStore in phase 1");

		boolean refused = false;
		try {
			CoreRuntime.context(ModuleId.GPU).provide(TerrainDraw.class, new Fallbacks.VanillaTerrainDraw());
		} catch (IllegalStateException e) {
			refused = true;
		}
		check(refused && !Chloride.hasTerrainStore(), "provide() after init throws");

		ServiceSlot<SectionMesher> slot = new ServiceSlot<>(SectionMesher.class, new Fallbacks.VanillaMesher());
		SectionMesher mine = new Fallbacks.VanillaMesher();
		slot.provide(ModuleId.MESH, mine);
		boolean twice = false;
		try {
			slot.provide(ModuleId.GPU, new Fallbacks.VanillaMesher());
		} catch (IllegalStateException e) {
			twice = true;
		}
		check(twice && slot.get() == mine && slot.provider() == ModuleId.MESH, "exactly one implementation per contract");
		slot.fail("test", new RuntimeException("expected test failure"));
		check(slot.get() == slot.fallback() && !slot.isProvided() && slot.failed(), "a failing implementation is replaced by the fallback for the session");
	}

	private static void features(boolean safe) {
		var f = Chloride.features();
		check(f.safeMode() == safe, "Features.safeMode() matches the start-up state");
		check(f.on(Feature.VIDEO_SCREEN) == ChlorideConfig.get().ui.replaceVanillaScreen, "VIDEO_SCREEN follows the config, also in safe mode");
		for (Feature x : Feature.values()) {
			if (x == Feature.VIDEO_SCREEN) {
				continue;
			}
			boolean configAllows = !safe && FeaturesImpl.configWants(ChlorideConfig.get(), x) && MixinGate.moduleEnabled(x.owner());
			if (!configAllows) {
				check(!f.on(x), x + " is off when disallowed by config/safeMode/module");
			}
			if (!f.on(x) && FeaturesImpl.configWants(ChlorideConfig.get(), x)) {
				check(f.vetoReason(x) != null, x + " has a reason for being off: " + f.vetoReason(x));
			}
		}
		check(f.geometryEpoch() == 0, "no geometry change yet");

		FeaturesImpl fresh = new FeaturesImpl();
		fresh.veto(Feature.FACE_CULLING, "first reason");
		fresh.veto(Feature.FACE_CULLING, "second reason");
		check(!fresh.on(Feature.FACE_CULLING) && "first reason".equals(fresh.vetoReason(Feature.FACE_CULLING)), "veto turns a feature off and the first reason wins");
		fresh.fail(Feature.DRAW_PLAN, new RuntimeException("expected test failure"));
		check(!fresh.on(Feature.DRAW_PLAN) && fresh.vetoReason(Feature.DRAW_PLAN).startsWith("error"), "fail() vetoes with the error");
	}

	private static void meshMeta() {
		check(MeshMeta.bucketOf(Direction.WEST) == 0 && MeshMeta.bucketOf(Direction.NORTH) == 1 && MeshMeta.bucketOf(Direction.DOWN) == 2
				&& MeshMeta.bucketOf(Direction.UP) == 4 && MeshMeta.bucketOf(Direction.SOUTH) == 5 && MeshMeta.bucketOf(Direction.EAST) == 6,
				"bucket order −X, −Z, −Y, unassigned, +Y, +Z, +X");
		MeshMeta m = new MeshMeta();
		m.quads[ChunkSectionLayer.CUTOUT.ordinal() * MeshMeta.FACES + MeshMeta.WEST] = 3;
		m.quads[ChunkSectionLayer.CUTOUT.ordinal() * MeshMeta.FACES + MeshMeta.UNASSIGNED] = 5;
		m.quads[ChunkSectionLayer.CUTOUT.ordinal() * MeshMeta.FACES + MeshMeta.EAST] = 7;
		check(m.quads(ChunkSectionLayer.CUTOUT, MeshMeta.UNASSIGNED) == 5 && m.firstQuad(ChunkSectionLayer.CUTOUT, MeshMeta.UNASSIGNED) == 3
				&& m.firstQuad(ChunkSectionLayer.CUTOUT, MeshMeta.EAST) == 8 && m.totalQuads(ChunkSectionLayer.CUTOUT) == 15
				&& m.totalQuads(ChunkSectionLayer.SOLID) == 0, "quads / firstQuad / totalQuads");
		m.connect(Direction.UP, Direction.NORTH);
		check(m.connected(Direction.NORTH, Direction.UP) && m.connected(Direction.UP, Direction.NORTH) && !m.connected(Direction.UP, Direction.DOWN),
				"connectivity bits are symmetric");
		m.animatedSprites = new long[] {0, 1L << 5};
		check(m.usesSprite(69) && !m.usesSprite(5) && !m.usesSprite(500) && !m.usesSprite(-1), "animated sprite bit set");
	}

	/** Core's fallback format writes exactly what vanilla's BufferBuilder writes for DefaultVertexFormat.BLOCK. */
	private static void block28() {
		QuadData q = new QuadData();
		float[][] pos = {{0, 1, 0}, {0, 1, 1}, {1, 1, 1}, {1, 1, 0}};
		for (int i = 0; i < 4; i++) {
			q.x[i] = pos[i][0] + 0.25f;
			q.y[i] = pos[i][1] - 0.5f;
			q.z[i] = pos[i][2] + 3;
			q.u[i] = 0.125f * i;
			q.v[i] = 0.5f - 0.0625f * i;
			q.color[i] = 0xFF102030 + i * 0x010101;
			q.light[i] = (15 << 20) | (i << 4);
		}
		Block28Format f = Block28Format.INSTANCE;
		check(f.vertexBytes() == 28 && f.vanillaFormat().getVertexSize() == 28, "block28 is 28 bytes per vertex, like DefaultVertexFormat.BLOCK");
		long addr = MemoryUtil.nmemAlloc(4 * 28);
		byte[] ours = new byte[4 * 28];
		byte[] vanilla = new byte[4 * 28];
		try {
			f.writeQuad(addr, q);
			MemoryUtil.memByteBuffer(addr, 4 * 28).get(ours);
		} finally {
			MemoryUtil.nmemFree(addr);
		}
		try (ByteBufferBuilder bytes = new ByteBufferBuilder(4 * 28)) {
			BufferBuilder bb = new BufferBuilder(bytes, PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK);
			for (int i = 0; i < 4; i++) {
				bb.addVertex(q.x[i], q.y[i], q.z[i], q.color[i], q.u[i], q.v[i], 0, q.light[i], 0, 1, 0);
			}
			try (MeshData mesh = bb.buildOrThrow()) {
				ByteBuffer vb = mesh.vertexBuffer();
				check(vb.remaining() == vanilla.length, "vanilla wrote 4 × 28 bytes");
				vb.get(vanilla);
			}
		}
		check(java.util.Arrays.equals(ours, vanilla), "block28.writeQuad is byte for byte what vanilla's BufferBuilder writes");
	}

	private static void statsAndApi() {
		Chloride.stats().counter("test.core.count").add(3);
		Chloride.stats().counter("test.core.count").increment();
		DurationRing ring = Chloride.stats().timer("test.core.timer");
		for (int i = 1; i <= 100; i++) {
			ring.record(i);
		}
		check(Chloride.stats().snapshot().get("test.core.count") == 4L, "counters add up");
		check(ring.median() == 50 && ring.p99() == 99 && ring.count() == 100, "timer median 50 / p99 99 (got " + ring.median() + "/" + ring.p99() + ")");
		List<String> lines = new ArrayList<>();
		Chloride.stats().addDebugSource(l -> l.add("core test line"));
		Chloride.stats().appendDebug(lines);
		check(lines.contains("core test line") && lines.get(0).startsWith("Chloride:"), "debug lines: counter summary + sources " + lines);

		ChlorideApi api = ChlorideApi.get();
		check(api.version() == ChlorideApi.VERSION && ChlorideApi.VERSION == 1, "ChlorideApi.get() finds API v1 through META-INF/services");
		TerrainFormatInfo info = api.terrainFormat();
		check(info.id().equals("block28") && info.vertexBytes() == 28 && info.vertexFormat() == DefaultVertexFormat.BLOCK
				&& info.glslInclude().toString().equals("chloride:include/terrain_vertex.glsl"), "API terrain format = block28 " + info);
		check(api.terrainFormat() == info, "the format info is cached while the format stays");
		api.setTerrainShaderHook(null);
		check(Chloride.terrainShaderHook() == null, "no shader hook set");
		check(api.shadowTerrain() != null && api.visibility() != null, "shadow terrain and visibility are there");
	}

	private static void endToEnd(ClientGameTestContext context, boolean safe) {
		Counting counting = new Counting();
		CoreRuntime.frameHooks().addListener(counting);
		CoreRuntime.SECTIONS.addListener(counting);
		long framesBefore = Chloride.frame().index;

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			context.waitTicks(20);
			world.getConnection().waitForChunksRender();

			record Seen(int visible, int vanillaVisible, int capacity, int mismatched, int version, int version2, long frame, float fog, int renderDistance) {
			}
			Seen seen = context.computeOnClient(mc -> {
				VisibleSet set = Chloride.visibility().current();
				int n = set.count();
				int[] slots = set.slots();
				SectionSlots s = Chloride.slots();
				int bad = 0;
				for (int i = 0; i < n; i++) {
					long node = s.nodeOf(slots[i]);
					if (node == SectionSlots.NO_NODE || s.slotOf(node) != slots[i] || s.generation(slots[i]) <= 0
							|| (set.faceMasks()[i] & (1 << MeshMeta.UNASSIGNED)) == 0) {
						bad++;
					}
				}
				return new Seen(n, mc.levelRenderer.visibleSections().size(), s.capacity(), bad, set.version(), set.version(),
						Chloride.frame().index, Chloride.frame().fogEndBlocks, Chloride.frame().renderDistanceChunks);
			});
			log("end to end: {}", seen);
			log("events: frames={} before={} after={} ticks={} assigned={} cleared={} published={} (vanilla-built {}) capacity={} levels={}",
					counting.frames, counting.before, counting.after, counting.ticks, counting.assigned, counting.cleared, counting.published,
					counting.publishedVanilla, counting.capacity, counting.levels);
			check(seen.vanillaVisible() > 0, "vanilla draws sections in the new world (" + seen.vanillaVisible() + " visible)");

			if (safe) {
				check(counting.frames.get() == 0 && counting.ticks.get() == 0 && counting.assigned.get() == 0 && seen.capacity() == 0,
						"safe mode: no core hook is in the game");
			} else {
				check(seen.frame() > framesBefore && counting.frames.get() > 0, "frameStart fires every frame");
				check(counting.before.get() > 0 && counting.after.get() > 0 && counting.ticks.get() > 0, "beforeLevelRender / afterLevelRender / clientTick fire");
				check(counting.levels.get() >= 1, "onLevelChanged fired for the new world");
				check(seen.capacity() > 0 && counting.assigned.get() >= seen.capacity() / 2, "slots were assigned (capacity " + seen.capacity() + ")");
				check(counting.published.get() > 0, "meshes were published (" + counting.published.get() + ")");
				check(!counting.wrongThread, "every event arrived on the render thread");
				if (Chloride.visibility() instanceof Fallbacks.VanillaVisibility) {
					check(seen.visible() == seen.vanillaVisible(), "the fallback visible set mirrors LevelRenderer.visibleSections");
				} else {
					check(seen.visible() > 0, "custom visibility reports sections (" + seen.visible() + " vs vanilla " + seen.vanillaVisible() + ")");
				}
				check(seen.mismatched() == 0, "every visible slot maps back to its section, has a generation and the UNASSIGNED bit");
				check(seen.version() == seen.version2(), "the visible set version is stable within a frame");
				check(seen.renderDistance() > 0 && seen.fog() > 0, "frame info has render distance and fog end");
			}
			context.takeScreenshot(safe ? "chloride_core_world_safe" : "chloride_core_world");
		}
		check(Chloride.features().geometryEpoch() == 0, "the geometry epoch did not move without a settings change");
	}
}
