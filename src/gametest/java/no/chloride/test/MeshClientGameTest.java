package no.chloride.test;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshMetaCarrier;
import no.chloride.core.MixinGate;
import no.chloride.mesh.BetterGrass;
import no.chloride.mesh.BetterSnow;
import no.chloride.mesh.BuildQueue;
import no.chloride.mesh.BuilderThreads;
import no.chloride.mesh.MeshModule;
import no.chloride.mesh.mixin.LevelRendererAccessor;
import no.chloride.mesh.mixin.ViewAreaAccessor;
import org.jspecify.annotations.Nullable;

/**
 * A3 (mesh): Chloride's own chunk mesher against the game's own.
 *
 * <ul>
 * <li>A built scene (grass stairs, a grass cliff, snow, plants, fences, glass, water, a chest) and several hundred
 * sections of natural terrain are each built twice from the same region, once by the game and once by Chloride, and
 * the two meshes must hold exactly the same quads, byte for byte, with the same visibility and block entities.</li>
 * <li>Chloride's quads must sit in the right face buckets.</li>
 * <li>Better Grass Off / Fast / Fancy and Better Snow: the rule is checked for every side of every grass-like block
 * in the scene against what the mesh actually draws, and screenshots are saved to {@code <java.io.tmpdir>/chloride-mesh-shots/}.</li>
 * <li>Mesh CPU time and allocation per section are measured for both meshers on the natural terrain.</li>
 * <li>The build queue: {@code Chloride.rebuilds()} is the mesh module's, {@code section}, {@code blocks} (with the
 * one-block margin) and {@code all} rebuild exactly the sections they should, nearest first; a block changed by the
 * player is rebuilt within the next frame on the render thread; an idle frame hands over nothing, allocates nothing
 * and returns early (no list walked).</li>
 * <li>Air: a section that holds nothing but air never reaches the section compiler; a section whose last block is
 * removed shows nothing of its old mesh from the next frame on (no ghost blocks, also on screen).</li>
 * <li>F3+A: the rebuild settles no slower than with vanilla's own pass in the same session, with the builders kept
 * busy (bulk mode, no starved frames).</li>
 * <li>Start-up: the Better Grass / Better Snow tables load without a warning or a stack trace in the log.</li>
 * </ul>
 *
 * In safe mode ({@code tools/kjor.sh safe}) the mesher is not there at all: the scene must look the same whatever
 * Better Grass is set to.
 */
public final class MeshClientGameTest implements FabricClientGameTest {
	private static final Path SHOTS = Path.of(System.getProperty("java.io.tmpdir"), "chloride-mesh-shots");
	private static final int QUAD = 4 * 28;
	/** The scene lives in one section: blocks 0..15, 96..111, 0..15. */
	private static final int SCENE_Y = 6;
	private static int checks;

	private static void log(String m, Object... a) {
		ChlorideConfig.LOG.info("[Chloride mesh test] " + m, a);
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
		ChlorideConfig.Mode grassBefore = cfg().quality.betterGrass;
		boolean snowBefore = cfg().quality.betterSnow;
		log("safe mode at start: {}", safe);
		try {
			Files.createDirectories(SHOTS);
			rules();
			startup(safe);
			check(Chloride.features().on(Feature.OWN_MESHER) == !safe, "the mesher is on, except in safe mode (" + Chloride.features().vetoReason(Feature.OWN_MESHER) + ")");
			context.runOnClient(mc -> {
				mc.options.cloudStatus().set(CloudStatus.OFF);
				if (!mc.gui.hud.isHidden()) {
					mc.gui.hud.toggle();
				}
			});
			try (TestSingleplayerContext world = context.worldBuilder().create()) {
				TestServerContext server = world.getServer();
				scene(context, world, server);
				if (safe) {
					safeScene(context, world);
				} else {
					sceneParity(context);
					buildQueue(context, world);
					airSections(context, world, server);
					rebuildSpeed(context, world, "scene");
					betterGrass(context, world);
					betterSnow(context, world, server);
					pixelParity(context, world);
				}
			}
			if (!safe) {
				try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
					s.setSeed("chloride-a3");
					s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
					s.setAllowCommands(true);
				}).create()) {
					naturalTerrain(context, world);
				}
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		} finally {
			MeshModule.setForceVanilla(false);
			MeshModule.setVanillaQueue(false);
			BuildQueue.trace(false);
			BuildQueue.probe(false);
			cfg().quality.betterGrass = grassBefore;
			cfg().quality.betterSnow = snowBefore;
			context.runOnClient(mc -> {
				if (mc.gui.hud.isHidden()) {
					mc.gui.hud.toggle();
				}
			});
			context.restoreDefaultGameOptions();
		}
		log("{} checks passed", checks);
	}

	// ------------------------------------------------------------------ the rule, without a world

	private static void rules() {
		check(MeshMeta.FACES == 7 && MeshMeta.WEST == 0 && MeshMeta.NORTH == 1 && MeshMeta.DOWN == 2 && MeshMeta.UNASSIGNED == 3 && MeshMeta.UP == 4
				&& MeshMeta.SOUTH == 5 && MeshMeta.EAST == 6, "seven face buckets in the order −X, −Z, −Y, none, +Y, +Z, +X");
		check(new MeshModule() != null && MeshModule.epoch() >= 0, "the mesh module loads");
	}

	// ------------------------------------------------------------------ start-up

	/** The Better Grass / Better Snow tables load cleanly: from the resource packs once they exist, never with a warning. */
	private static void startup(boolean safe) throws IOException {
		// in safe mode core's reload hook is not there and the mesher never runs: the built-in tables simply stay
		check(safe || MeshModule.tableLoads() >= 1, "the Better Grass / Better Snow tables were loaded from the resource packs (" + MeshModule.tableLoads() + "×)");
		check(MeshModule.tableProblems() == 0, "no warning while loading them (" + MeshModule.tableProblems() + ")");
		Path log = FabricLoader.getInstance().getGameDir().resolve("logs/latest.log");
		if (!Files.isRegularFile(log)) {
			log("no {} to read; the counters above have to do", log);
			return;
		}
		String text = Files.readString(log, java.nio.charset.StandardCharsets.UTF_8);
		check(!text.contains("could not load the Better Grass / Better Snow tables") && !text.contains("using the built-in Better Grass table")
				&& !text.contains("using the built-in Better Snow list"), "the log holds no Better Grass / Better Snow warning from start-up");
		check(!text.contains("at no.chloride.mesh.BetterGrass.reload") && !text.contains("at no.chloride.mesh.BetterSnow.reload")
				&& !text.contains("at no.chloride.mesh.MeshModule.reloadTables") && !text.contains("at no.chloride.mesh.MeshModule.init"),
				"the log holds no stack trace from the mesh module's start-up (no NullPointerException before the resources exist)");
		if (safe) {
			check(!Chloride.rebuilds().getClass().getName().startsWith("no.chloride.mesh."), "safe mode: rebuild orders go through core's vanilla fallback");
			check(!BuildQueue.active(), "safe mode: Chloride's build queue stands aside");
		}
	}

	// ------------------------------------------------------------------ the scene

	private static void scene(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) {
		// frozen first, so that the flowing water and lava placed below stay exactly as placed
		server.runCommand("tick freeze");
		server.runCommand("gamemode spectator @a");
		server.runCommand("time set 6000");
		server.runCommand("weather clear");
		server.runCommand("gamerule randomTickSpeed 0");
		server.runCommand("fill -8 99 -8 23 99 23 minecraft:stone");
		server.runCommand("fill -8 100 -8 23 112 23 minecraft:air");
		server.runCommand("fill 0 100 0 15 100 15 minecraft:grass_block");
		// grass stairs, x 1..5, rising towards the north (z 9 → 6)
		for (int i = 1; i <= 4; i++) {
			int z = 10 - i;
			if (i > 1) {
				server.runCommand(String.format(Locale.ROOT, "fill 1 101 %d 5 %d %d minecraft:dirt", z, 99 + i, z));
			}
			server.runCommand(String.format(Locale.ROOT, "fill 1 %d %d 5 %d %d minecraft:grass_block", 100 + i, z, 100 + i, z));
		}
		// a grass cliff, x 8..12, four blocks high
		server.runCommand("fill 8 101 6 12 103 9 minecraft:dirt");
		server.runCommand("fill 8 104 6 12 104 9 minecraft:grass_block");
		// mycelium and podzol
		server.runCommand("setblock 6 101 9 minecraft:mycelium");
		server.runCommand("setblock 7 101 9 minecraft:podzol");
		server.runCommand("setblock 6 101 8 minecraft:mycelium");
		server.runCommand("setblock 6 102 8 minecraft:mycelium");
		// snowy grass on a step, snow beside it
		server.runCommand("setblock 14 101 8 minecraft:grass_block");
		server.runCommand("setblock 14 102 8 minecraft:snow");
		server.runCommand("setblock 14 101 9 minecraft:snow");
		server.runCommand("setblock 13 101 8 minecraft:grass_block");
		server.runCommand("setblock 13 102 8 minecraft:snow");
		// a snowfield with plants, a fence, a wall and a pane standing in it
		server.runCommand("fill 1 101 12 13 101 14 minecraft:snow");
		server.runCommand("setblock 2 101 13 minecraft:short_grass");
		server.runCommand("setblock 4 101 13 minecraft:oak_fence");
		server.runCommand("setblock 6 101 13 minecraft:cobblestone_wall");
		server.runCommand("setblock 8 101 13 minecraft:poppy");
		server.runCommand("setblock 10 101 13 minecraft:fern");
		server.runCommand("setblock 12 101 13 minecraft:glass_pane");
		// more kinds of blocks for the comparison: light, glass, water, lava, leaves, slabs, stairs, a chest, a torch
		server.runCommand("setblock 14 101 3 minecraft:glowstone");
		server.runCommand("fill 1 101 2 3 102 2 minecraft:glass");
		server.runCommand("fill 5 100 2 7 100 3 minecraft:water");
		server.runCommand("setblock 9 100 2 minecraft:lava");
		server.runCommand("fill 11 101 2 12 103 3 minecraft:oak_leaves[persistent=true]");
		server.runCommand("setblock 1 101 4 minecraft:stone_slab");
		server.runCommand("setblock 2 101 4 minecraft:oak_stairs[facing=south]");
		server.runCommand("setblock 3 101 4 minecraft:chest");
		server.runCommand("setblock 4 101 4 minecraft:torch");
		server.runCommand("setblock 5 101 4 minecraft:tall_grass[half=lower]");
		server.runCommand("setblock 5 102 4 minecraft:tall_grass[half=upper]");
		server.runCommand("setblock 6 101 4 minecraft:red_stained_glass");
		server.runCommand("setblock 7 101 4 minecraft:ice");
		server.runCommand("setblock 8 101 4 minecraft:cobweb");
		server.runCommand("setblock 9 101 4 minecraft:sea_lantern");
		server.runCommand("setblock 10 101 4 minecraft:redstone_wire");
		server.runCommand("setblock 13 101 4 minecraft:iron_bars");
		// fluids in every shape: a slope of flowing water, falling water down a wall, lava, water two deep, water
		// against glass and leaves (its overlay texture), a waterlogged slab
		for (int level = 1; level <= 7; level++) {
			server.runCommand(String.format(Locale.ROOT, "setblock %d 101 0 minecraft:water[level=%d]", level, level));
		}
		server.runCommand("setblock 8 101 0 minecraft:water[level=8]");
		server.runCommand("setblock 8 102 0 minecraft:water[level=8]");
		server.runCommand("setblock 9 101 0 minecraft:stone");
		server.runCommand("setblock 11 101 0 minecraft:lava[level=2]");
		server.runCommand("setblock 12 101 0 minecraft:lava[level=5]");
		server.runCommand("setblock 13 101 0 minecraft:lava[level=8]");
		server.runCommand("setblock 14 101 0 minecraft:ice");
		server.runCommand("setblock 15 101 0 minecraft:water[level=8]");
		server.runCommand("setblock 8 100 2 minecraft:glass");
		server.runCommand("fill 10 101 3 10 102 3 minecraft:water");
		server.runCommand("setblock 15 101 5 minecraft:oak_slab[waterlogged=true]");
		server.runCommand("setblock 15 101 6 minecraft:water[level=3]");
		server.runCommand("tp @a 7.5 106.5 19.5 180 28");
		context.waitTicks(20);
		world.getConnection().waitForChunksRender();
		context.waitTicks(10);
	}

	private static void rebuild(ClientGameTestContext context, TestSingleplayerContext world) {
		context.runOnClient(mc -> Chloride.rebuilds().all());
		context.waitTicks(5);
		world.getConnection().waitForChunksRender();
		context.waitTicks(10);
		world.getConnection().waitForChunksRender();
		context.waitTicks(5);
	}

	private static Path shot(ClientGameTestContext context, String name) {
		return context.takeScreenshot(TestScreenshotOptions.of(name).withDestinationDir(SHOTS).disableCounterPrefix());
	}

	/** Share of pixels that differ visibly (more than 2/255 in a channel). */
	private static double differing(Path a, Path b) throws IOException {
		BufferedImage ia = ImageIO.read(a.toFile()), ib = ImageIO.read(b.toFile());
		if (ia.getWidth() != ib.getWidth() || ia.getHeight() != ib.getHeight()) {
			return 1.0;
		}
		long diff = 0;
		for (int y = 0; y < ia.getHeight(); y++) {
			for (int x = 0; x < ia.getWidth(); x++) {
				int pa = ia.getRGB(x, y), pb = ib.getRGB(x, y);
				if (Math.abs((pa >> 16 & 255) - (pb >> 16 & 255)) > 2 || Math.abs((pa >> 8 & 255) - (pb >> 8 & 255)) > 2 || Math.abs((pa & 255) - (pb & 255)) > 2) {
					diff++;
				}
			}
		}
		return (double) diff / ((long) ia.getWidth() * ia.getHeight());
	}

	// ------------------------------------------------------------------ building a section both ways

	/** One built section: the vertex bytes per layer, and what else the compiler reported. */
	private static final class Built {
		final EnumMap<ChunkSectionLayer, byte[]> layers = new EnumMap<>(ChunkSectionLayer.class);
		@Nullable MeshMeta meta;
		int blockEntities;
		String visibility = "";

		int quads() {
			int n = 0;
			for (byte[] b : layers.values()) {
				n += b.length / QUAD;
			}
			return n;
		}
	}

	private static SectionCompiler compiler(Minecraft mc) {
		return new SectionCompiler(mc.options.ambientOcclusion().get(), mc.options.cutoutLeaves().get(), mc.getModelManager().getBlockStateModelSet(),
				mc.getModelManager().getFluidStateModelSet(), mc.getBlockColors());
	}

	private static Built build(SectionCompiler compiler, RenderSectionRegion region, SectionPos pos, SectionBufferBuilderPack pack, boolean vanilla) {
		MeshModule.setForceVanilla(vanilla);
		try {
			SectionCompiler.Results results = compiler.compile(pos, region, VertexSorting.DISTANCE_TO_ORIGIN, pack);
			Built built = new Built();
			for (Map.Entry<ChunkSectionLayer, MeshData> e : results.renderedLayers.entrySet()) {
				ByteBuffer bytes = e.getValue().vertexBuffer();
				byte[] copy = new byte[bytes.remaining()];
				bytes.duplicate().get(copy);
				built.layers.put(e.getKey(), copy);
			}
			built.meta = (Object) results instanceof MeshMetaCarrier carrier ? carrier.chloride$meshMeta() : null;
			built.blockEntities = results.blockEntities.size();
			built.visibility = results.visibilitySet.toString();
			results.release();
			pack.clearAll();
			return built;
		} finally {
			MeshModule.setForceVanilla(false);
			MeshModule.setVanillaQueue(false);
			BuildQueue.trace(false);
			BuildQueue.probe(false);
		}
	}

	private static boolean comparable() {
		return Chloride.terrain().format().vertexBytes() == 28 && Chloride.terrain().format().vanillaFormat() == DefaultVertexFormat.BLOCK;
	}

	private static Map<ByteBuffer, Integer> quadBag(byte[] bytes) {
		Map<ByteBuffer, Integer> bag = new HashMap<>();
		for (int at = 0; at + QUAD <= bytes.length; at += QUAD) {
			bag.merge(ByteBuffer.wrap(bytes, at, QUAD).slice(), 1, Integer::sum);
		}
		return bag;
	}

	private static String describe(ByteBuffer quad) {
		ByteBuffer q = quad.duplicate().order(ByteOrder.LITTLE_ENDIAN);
		StringBuilder sb = new StringBuilder();
		for (int v = 0; v < 4; v++) {
			int o = q.position() + v * 28;
			sb.append(String.format(Locale.ROOT, "(%.4f %.4f %.4f c=%08x uv=%.5f,%.5f l=%04x,%04x) ", q.getFloat(o), q.getFloat(o + 4), q.getFloat(o + 8), q.getInt(o + 12),
					q.getFloat(o + 16), q.getFloat(o + 20), q.getShort(o + 24) & 0xFFFF, q.getShort(o + 26) & 0xFFFF));
		}
		return sb.toString();
	}

	/** Null when both builds hold exactly the same quads in every layer, else what differs first. */
	private static @Nullable String difference(Built vanilla, Built chloride) {
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			byte[] a = vanilla.layers.getOrDefault(layer, new byte[0]), b = chloride.layers.getOrDefault(layer, new byte[0]);
			Map<ByteBuffer, Integer> bagA = quadBag(a), bagB = quadBag(b);
			if (bagA.equals(bagB)) {
				continue;
			}
			StringBuilder sb = new StringBuilder(layer + ": game " + a.length / QUAD + " quads, Chloride " + b.length / QUAD);
			int shown = 0;
			for (Map.Entry<ByteBuffer, Integer> e : bagA.entrySet()) {
				if (!e.getValue().equals(bagB.get(e.getKey())) && shown++ < 2) {
					sb.append("\n  only game:     ").append(describe(e.getKey()));
				}
			}
			shown = 0;
			for (Map.Entry<ByteBuffer, Integer> e : bagB.entrySet()) {
				if (!e.getValue().equals(bagA.get(e.getKey())) && shown++ < 2) {
					sb.append("\n  only Chloride: ").append(describe(e.getKey()));
				}
			}
			return sb.toString();
		}
		if (vanilla.blockEntities != chloride.blockEntities) {
			return "block entities: game " + vanilla.blockEntities + ", Chloride " + chloride.blockEntities;
		}
		if (!vanilla.visibility.equals(chloride.visibility)) {
			return "visibility: game " + vanilla.visibility + ", Chloride " + chloride.visibility;
		}
		return null;
	}

	/** The face bucket a quad belongs in by its corners: the direction its front faces when it is flat on an axis. */
	private static int bucketOf(ByteBuffer q, int at) {
		float[] x = new float[4], y = new float[4], z = new float[4];
		for (int v = 0; v < 4; v++) {
			x[v] = q.getFloat(at + v * 28);
			y[v] = q.getFloat(at + v * 28 + 4);
			z[v] = q.getFloat(at + v * 28 + 8);
		}
		float ax = x[2] - x[0], ay = y[2] - y[0], az = z[2] - z[0], bx = x[3] - x[1], by = y[3] - y[1], bz = z[3] - z[1];
		if (x[0] == x[1] && x[0] == x[2] && x[0] == x[3]) {
			float n = ay * bz - az * by;
			return n > 0 ? MeshMeta.EAST : n < 0 ? MeshMeta.WEST : MeshMeta.UNASSIGNED;
		}
		if (y[0] == y[1] && y[0] == y[2] && y[0] == y[3]) {
			float n = az * bx - ax * bz;
			return n > 0 ? MeshMeta.UP : n < 0 ? MeshMeta.DOWN : MeshMeta.UNASSIGNED;
		}
		if (z[0] == z[1] && z[0] == z[2] && z[0] == z[3]) {
			float n = ax * by - ay * bx;
			return n > 0 ? MeshMeta.SOUTH : n < 0 ? MeshMeta.NORTH : MeshMeta.UNASSIGNED;
		}
		return MeshMeta.UNASSIGNED;
	}

	/** Null when the meta's bucket sizes add up to the mesh and every quad sits in the bucket its corners say. */
	private static @Nullable String bucketError(Built chloride) {
		MeshMeta meta = chloride.meta;
		if (meta == null) {
			return "no MeshMeta on a section Chloride built";
		}
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			byte[] bytes = chloride.layers.getOrDefault(layer, new byte[0]);
			if (meta.totalQuads(layer) != bytes.length / QUAD) {
				return layer + ": meta says " + meta.totalQuads(layer) + " quads, the mesh holds " + bytes.length / QUAD;
			}
			ByteBuffer q = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
			int quad = 0;
			for (int face = 0; face < MeshMeta.FACES; face++) {
				for (int i = 0; i < meta.quads(layer, face); i++, quad++) {
					int expected = layer == ChunkSectionLayer.TRANSLUCENT ? MeshMeta.UNASSIGNED : bucketOf(q, quad * QUAD);
					if (expected != face) {
						return layer + ": quad " + quad + " is in bucket " + face + " but faces " + expected;
					}
				}
			}
		}
		if (meta.has(MeshMeta.BUILT_BY_VANILLA)) {
			return "the meta says vanilla built it";
		}
		if (meta.has(MeshMeta.HAS_TRANSLUCENT) != (meta.totalQuads(ChunkSectionLayer.TRANSLUCENT) > 0)) {
			return "HAS_TRANSLUCENT does not match the translucent layer";
		}
		if (meta.has(MeshMeta.HAS_BLOCK_ENTITIES) != (chloride.blockEntities > 0)) {
			return "HAS_BLOCK_ENTITIES does not match the block entity list";
		}
		return null;
	}

	private record Pair(Built vanilla, Built chloride) {
	}

	private static Pair buildScene(Minecraft mc) {
		RenderSectionRegion region = new RenderRegionCache().createRegion(mc.level, SectionPos.asLong(0, SCENE_Y, 0));
		try (SectionBufferBuilderPack pack = new SectionBufferBuilderPack()) {
			SectionCompiler compiler = compiler(mc);
			SectionPos pos = SectionPos.of(0, SCENE_Y, 0);
			return new Pair(build(compiler, region, pos, pack, true), build(compiler, region, pos, pack, false));
		}
	}

	// ------------------------------------------------------------------ parity on the scene

	private static void sceneParity(ClientGameTestContext context) {
		cfg().quality.betterGrass = ChlorideConfig.Mode.OFF;
		cfg().quality.betterSnow = false;
		Pair pair = context.computeOnClient(MeshClientGameTest::buildScene);
		log("scene section: game {} quads, Chloride {} quads, layers {}", pair.vanilla.quads(), pair.chloride.quads(), pair.chloride.layers.keySet());
		check(pair.vanilla.meta == null, "with the mesher held back the game builds the section itself");
		check(pair.chloride.meta != null, "Chloride built the scene section (it carries a MeshMeta)");
		check(pair.chloride.quads() > 800 && pair.chloride.quads() == pair.vanilla.quads(), "the scene has plenty of quads (" + pair.chloride.quads() + ")");
		check(pair.chloride.layers.size() == 3, "the scene uses all three layers " + pair.chloride.layers.keySet());
		check(comparable(), "the terrain format is the 28-byte block format, so meshes can be compared byte for byte");
		String diff = difference(pair.vanilla, pair.chloride);
		check(diff == null, "Better Grass off: Chloride's scene mesh holds exactly the game's quads, byte for byte" + (diff == null ? "" : " – " + diff));
		String buckets = bucketError(pair.chloride);
		check(buckets == null, "every quad of the scene sits in the bucket it faces, translucent ones in 'none'" + (buckets == null ? "" : " – " + buckets));
		MeshMeta meta = pair.chloride.meta;
		int assigned = 0;
		for (int face = 0; face < MeshMeta.FACES; face++) {
			if (face != MeshMeta.UNASSIGNED) {
				check(meta.quads(ChunkSectionLayer.SOLID, face) > 0, "solid bucket " + face + " holds quads (" + meta.quads(ChunkSectionLayer.SOLID, face) + ")");
				assigned += meta.quads(ChunkSectionLayer.SOLID, face);
			}
		}
		check(meta.quads(ChunkSectionLayer.CUTOUT, MeshMeta.UNASSIGNED) > 0, "plants and the cobweb, which face no axis, are in the 'none' bucket");
		check(meta.has(MeshMeta.HAS_TRANSLUCENT) && meta.has(MeshMeta.HAS_BLOCK_ENTITIES), "the meta knows about the water and the chest");
		check(pair.chloride.blockEntities == 1, "the chest is the section's one block entity");
		check(meta.connectivity != 0, "the scene's faces see each other");
		log("solid quads in the six direction buckets: {}", assigned);
	}

	// ------------------------------------------------------------------ Better Grass

	private record Uv(float u0, float u1, float v0, float v1) {
		static Uv of(TextureAtlasSprite s) {
			return new Uv(Math.min(s.getU0(), s.getU1()), Math.max(s.getU0(), s.getU1()), Math.min(s.getV0(), s.getV1()), Math.max(s.getV0(), s.getV1()));
		}

		boolean holds(float u, float v) {
			return u >= u0 && u <= u1 && v >= v0 && v <= v1;
		}
	}

	/**
	 * For every side of every grass-like block in the scene: what the mesh draws on that side must be what the rule
	 * says. Returns {sides drawn, sides covered}.
	 */
	private static int[] grassSides(Minecraft mc, ChlorideConfig.Mode mode, Built built) {
		ClientLevel level = mc.level;
		TextureAtlas atlas = mc.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
		Map<net.minecraft.world.level.block.Block, Uv> tops = new HashMap<>();
		tops.put(Blocks.GRASS_BLOCK, Uv.of(atlas.getSprite(Identifier.withDefaultNamespace("block/grass_block_top"))));
		tops.put(Blocks.MYCELIUM, Uv.of(atlas.getSprite(Identifier.withDefaultNamespace("block/mycelium_top"))));
		tops.put(Blocks.PODZOL, Uv.of(atlas.getSprite(Identifier.withDefaultNamespace("block/podzol_top"))));
		Uv snow = Uv.of(atlas.getSprite(Identifier.withDefaultNamespace("block/snow")));
		int drawn = 0, covered = 0;
		for (BlockPos pos : BlockPos.betweenClosed(0, 100, 0, 15, 111, 15)) {
			BlockState state = level.getBlockState(pos);
			Uv top = tops.get(state.getBlock());
			if (top == null) {
				continue;
			}
			boolean snowy = state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY)
					&& state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY);
			Uv cover = snowy ? snow : top;
			for (Direction side : Direction.Plane.HORIZONTAL) {
				boolean expected = BetterGrass.coversSide(mode, level, pos, side);
				int onFace = 0, withCover = 0;
				for (byte[] bytes : built.layers.values()) {
					ByteBuffer q = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
					for (int at = 0; at + QUAD <= bytes.length; at += QUAD) {
						if (!onSide(q, at, pos.getX(), pos.getY() - SCENE_Y * 16, pos.getZ(), side)) {
							continue;
						}
						onFace++;
						float u = 0, v = 0;
						for (int i = 0; i < 4; i++) {
							u += q.getFloat(at + i * 28 + 16) / 4;
							v += q.getFloat(at + i * 28 + 20) / 4;
						}
						if (cover.holds(u, v)) {
							withCover++;
						}
					}
				}
				if (onFace == 0) {
					continue;
				}
				drawn++;
				if (expected) {
					covered++;
				}
				boolean meshCovered = withCover == onFace;
				if (meshCovered != expected) {
					throw new AssertionError("Better Grass " + mode + ": " + state.getBlock() + " at " + pos.toShortString() + " side " + side + ": the rule says "
							+ (expected ? "covered" : "plain") + ", the mesh draws " + withCover + " of " + onFace + " quads with the cover texture");
				}
				if (!snowy && mode == ChlorideConfig.Mode.OFF && state.is(Blocks.GRASS_BLOCK) && onFace != 2) {
					throw new AssertionError("Off: a grass side is the side texture plus its overlay, found " + onFace + " quads at " + pos.toShortString());
				}
				if (expected && onFace != 1) {
					throw new AssertionError("a covered side is one quad, found " + onFace + " at " + pos.toShortString() + " side " + side);
				}
			}
		}
		return new int[] {drawn, covered};
	}

	/** Whether the quad lies on the given side face of the block at section-local x, y, z, facing outwards. */
	private static boolean onSide(ByteBuffer q, int at, int bx, int by, int bz, Direction side) {
		float plane = switch (side) {
			case NORTH -> bz;
			case SOUTH -> bz + 1;
			case WEST -> bx;
			default -> bx + 1;
		};
		boolean alongZ = side.getAxis() == Direction.Axis.Z;
		for (int i = 0; i < 4; i++) {
			float x = q.getFloat(at + i * 28), y = q.getFloat(at + i * 28 + 4), z = q.getFloat(at + i * 28 + 8);
			if ((alongZ ? z : x) != plane || y < by || y > by + 1) {
				return false;
			}
			float across = alongZ ? x : z;
			int from = alongZ ? bx : bz;
			if (across < from || across > from + 1) {
				return false;
			}
		}
		return bucketOf(q, at) == MeshMeta.bucketOf(side);
	}

	private static void betterGrass(ClientGameTestContext context, TestSingleplayerContext world) throws IOException {
		cfg().quality.betterSnow = false;
		Map<ChlorideConfig.Mode, Path> shots = new EnumMap<>(ChlorideConfig.Mode.class);
		Map<ChlorideConfig.Mode, Built> meshes = new EnumMap<>(ChlorideConfig.Mode.class);
		String[] names = {"av", "rask", "fin"};
		for (ChlorideConfig.Mode mode : ChlorideConfig.Mode.values()) {
			cfg().quality.betterGrass = mode;
			check(Chloride.features().on(Feature.BETTER_GRASS) == (mode != ChlorideConfig.Mode.OFF), "the Better Grass feature follows the setting (" + mode + ")");
			Pair pair = context.computeOnClient(MeshClientGameTest::buildScene);
			int[] sides = context.computeOnClient(mc -> grassSides(mc, mode, pair.chloride));
			check(sides[0] >= 60, "Better Grass " + mode + ": the mesh agrees with the rule on all " + sides[0] + " drawn grass sides (" + sides[1] + " covered)");
			if (mode == ChlorideConfig.Mode.OFF) {
				check(sides[1] == 0, "Off covers no side");
			} else if (mode == ChlorideConfig.Mode.FAST) {
				check(sides[1] == sides[0], "Fast covers every drawn side");
			} else {
				check(sides[1] > 0 && sides[1] < sides[0], "Fancy covers some sides and leaves others (" + sides[1] + " of " + sides[0] + ")");
			}
			String diff = difference(pair.vanilla, pair.chloride);
			check((diff == null) == (mode == ChlorideConfig.Mode.OFF), "Better Grass " + mode + (mode == ChlorideConfig.Mode.OFF ? " leaves" : " changes") + " the mesh");
			check(bucketError(pair.chloride) == null, "Better Grass " + mode + ": the buckets are still right");
			meshes.put(mode, pair.chloride);
			rebuild(context, world);
			shots.put(mode, shot(context, "bettergrass_" + names[mode.ordinal()]));
			log("screenshot Better Grass {}: {}", mode, shots.get(mode));
		}
		// named places: a stair riser (ground continues below it) and the cliff (nothing below it)
		boolean[] rule = context.computeOnClient(mc -> new boolean[] {
				BetterGrass.coversSide(ChlorideConfig.Mode.FANCY, mc.level, new BlockPos(3, 102, 8), Direction.SOUTH),
				BetterGrass.coversSide(ChlorideConfig.Mode.FANCY, mc.level, new BlockPos(10, 104, 9), Direction.SOUTH),
				BetterGrass.coversSide(ChlorideConfig.Mode.FAST, mc.level, new BlockPos(10, 104, 9), Direction.SOUTH),
				BetterGrass.coversSide(ChlorideConfig.Mode.OFF, mc.level, new BlockPos(3, 102, 8), Direction.SOUTH),
				BetterGrass.coversSide(ChlorideConfig.Mode.FANCY, mc.level, new BlockPos(14, 101, 8), Direction.SOUTH),
				BetterGrass.coversSide(ChlorideConfig.Mode.FANCY, mc.level, new BlockPos(14, 101, 8), Direction.EAST),
				BetterGrass.coversSide(ChlorideConfig.Mode.FAST, mc.level, new BlockPos(3, 102, 8), Direction.UP),
				BetterGrass.coversSide(ChlorideConfig.Mode.FAST, mc.level, new BlockPos(1, 101, 2), Direction.SOUTH),
				BetterGrass.coversSide(ChlorideConfig.Mode.FANCY, mc.level, new BlockPos(6, 102, 8), Direction.SOUTH)});
		check(rule[0], "Fancy covers a stair riser: the block diagonally below is grass");
		check(!rule[1], "Fancy leaves the cliff face: nothing but air diagonally below");
		check(rule[2] && !rule[3], "Fast covers the cliff too; Off covers nothing");
		check(rule[4] && !rule[5], "Fancy covers a snowy block's side where snow lies beside it, and only there");
		check(!rule[6] && !rule[7], "never the top, never a block that is not in the table (glass)");
		check(rule[8], "mycelium on mycelium steps is covered like grass");
		check(meshes.get(ChlorideConfig.Mode.FAST).quads() < meshes.get(ChlorideConfig.Mode.OFF).quads()
				&& meshes.get(ChlorideConfig.Mode.FANCY).quads() < meshes.get(ChlorideConfig.Mode.OFF).quads()
				&& meshes.get(ChlorideConfig.Mode.FAST).quads() <= meshes.get(ChlorideConfig.Mode.FANCY).quads(),
				"Better Grass never adds a face (Off " + meshes.get(ChlorideConfig.Mode.OFF).quads() + " quads, Fancy " + meshes.get(ChlorideConfig.Mode.FANCY).quads()
						+ ", Fast " + meshes.get(ChlorideConfig.Mode.FAST).quads() + ")");
		double offFast = differing(shots.get(ChlorideConfig.Mode.OFF), shots.get(ChlorideConfig.Mode.FAST));
		double offFancy = differing(shots.get(ChlorideConfig.Mode.OFF), shots.get(ChlorideConfig.Mode.FANCY));
		double fastFancy = differing(shots.get(ChlorideConfig.Mode.FAST), shots.get(ChlorideConfig.Mode.FANCY));
		log("screenshots differ: Off/Fast {}%, Off/Fancy {}%, Fast/Fancy {}%", pct(offFast), pct(offFancy), pct(fastFancy));
		check(offFast > 0.005 && offFancy > 0.002 && fastFancy > 0.002 && offFancy < offFast, "the three modes look different on screen, Fancy between Off and Fast");
	}

	private static String pct(double share) {
		return String.format(Locale.ROOT, "%.3f", share * 100);
	}

	// ------------------------------------------------------------------ Better Snow

	private static void betterSnow(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) throws IOException {
		cfg().quality.betterGrass = ChlorideConfig.Mode.OFF;
		server.runCommand("tp @a 7.5 104.5 17.5 180 40");
		context.waitTicks(10);
		int[][] catchers = {{2, 101, 13}, {4, 101, 13}, {6, 101, 13}, {8, 101, 13}, {10, 101, 13}, {12, 101, 13}};
		boolean[] rule = context.computeOnClient(mc -> {
			boolean[] r = new boolean[catchers.length + 3];
			for (int i = 0; i < catchers.length; i++) {
				r[i] = BetterSnow.addsSnow(mc.level, new BlockPos(catchers[i][0], catchers[i][1], catchers[i][2]));
			}
			r[catchers.length] = BetterSnow.addsSnow(mc.level, new BlockPos(4, 101, 4)); // a torch far from snow
			r[catchers.length + 1] = BetterSnow.addsSnow(mc.level, new BlockPos(5, 101, 4)); // tall grass far from snow
			r[catchers.length + 2] = BetterSnow.addsSnow(mc.level, new BlockPos(3, 101, 13)); // snow itself
			return r;
		});
		for (int i = 0; i < catchers.length; i++) {
			check(rule[i], "Better Snow rule: snow under the block at " + Arrays.toString(catchers[i]));
		}
		check(!rule[catchers.length] && !rule[catchers.length + 1] && !rule[catchers.length + 2], "no snow away from snow, and none under snow itself");

		cfg().quality.betterSnow = false;
		Pair off = context.computeOnClient(MeshClientGameTest::buildScene);
		rebuild(context, world);
		Path shotOff = shot(context, "bettersnow_av");
		cfg().quality.betterSnow = true;
		check(Chloride.features().on(Feature.BETTER_SNOW), "the Better Snow feature follows the setting");
		Pair on = context.computeOnClient(MeshClientGameTest::buildScene);
		rebuild(context, world);
		Path shotOn = shot(context, "bettersnow_paa");
		log("screenshots Better Snow: {} and {}", shotOff, shotOn);
		check(difference(off.vanilla, off.chloride) == null, "Better Snow off: exactly the game's mesh");
		check(on.chloride.quads() > off.chloride.quads(), "Better Snow adds snow quads (" + off.chloride.quads() + " → " + on.chloride.quads() + ")");
		check(bucketError(on.chloride) == null, "Better Snow: the buckets are still right");
		for (int[] c : catchers) {
			check(snowTop(on.chloride, c[0], c[1] - SCENE_Y * 16, c[2]) && !snowTop(off.chloride, c[0], c[1] - SCENE_Y * 16, c[2]),
					"a snow layer is drawn in the cell at " + Arrays.toString(c) + " only with Better Snow on");
		}
		check(!snowTop(on.chloride, 4, 101 - SCENE_Y * 16, 4), "no snow layer under the torch away from the snow");
		double diff = differing(shotOff, shotOn);
		check(diff > 0.0005, "Better Snow is visible on screen (" + pct(diff) + "% of the pixels)");
		cfg().quality.betterSnow = false;
		server.runCommand("tp @a 7.5 106.5 19.5 180 28");
		context.waitTicks(10);
	}

	/** Whether the mesh has an upward quad two pixels above the floor of the cell, spanning it: the top of a snow layer. */
	private static boolean snowTop(Built built, int bx, int by, int bz) {
		for (byte[] bytes : built.layers.values()) {
			ByteBuffer q = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
			quads:
			for (int at = 0; at + QUAD <= bytes.length; at += QUAD) {
				float minX = 99, maxX = -99, minZ = 99, maxZ = -99;
				for (int i = 0; i < 4; i++) {
					float x = q.getFloat(at + i * 28), y = q.getFloat(at + i * 28 + 4), z = q.getFloat(at + i * 28 + 8);
					if (y != by + 0.125F) {
						continue quads;
					}
					minX = Math.min(minX, x);
					maxX = Math.max(maxX, x);
					minZ = Math.min(minZ, z);
					maxZ = Math.max(maxZ, z);
				}
				if (minX == bx && maxX == bx + 1 && minZ == bz && maxZ == bz + 1 && bucketOf(q, at) == MeshMeta.UP) {
					return true;
				}
			}
		}
		return false;
	}

	// ------------------------------------------------------------------ the build queue

	private static long stat(String id) {
		return Chloride.stats().snapshot().getOrDefault(id, 0L);
	}

	/** The mesh drawn for a section right now (a new object after every rebuild of a section that holds blocks). */
	private static @Nullable Object meshOf(Minecraft mc, int sx, int sy, int sz) {
		ViewArea area = ((LevelRendererAccessor) mc.levelRenderer).chloride$viewArea();
		SectionRenderDispatcher.RenderSection section = area == null ? null : ((ViewAreaAccessor) area).chloride$section(SectionPos.asLong(sx, sy, sz));
		return section == null ? null : section.sectionMesh.get();
	}

	/** The air sections settled without the builders and the sections compiled during the last {@link #handedOver}. */
	private static long[] lastAir = new long[0], lastCompiles = new long[0];

	/**
	 * Gives a rebuild order on the client and returns the sections the queue handed to the builders until all were
	 * built; the air sections it settled itself land in {@link #lastAir}, every compiler call in {@link #lastCompiles}.
	 */
	private static long[] handedOver(ClientGameTestContext context, TestSingleplayerContext world, java.util.function.Consumer<Minecraft> order) {
		context.runOnClient(mc -> {
			BuildQueue.trace(true);
			order.accept(mc);
		});
		context.waitTicks(3);
		world.getConnection().waitForChunksRender();
		context.waitTicks(3);
		world.getConnection().waitForChunksRender();
		long[][] traced = context.computeOnClient(mc -> {
			long[][] t = {BuildQueue.traced(), BuildQueue.tracedAir(), BuildQueue.tracedCompiles()};
			BuildQueue.trace(false);
			return t;
		});
		lastAir = traced[1];
		lastCompiles = traced[2];
		return traced[0];
	}

	private static Set<Long> union(long[] a, long[] b) {
		Set<Long> out = set(a);
		out.addAll(set(b));
		return out;
	}

	/** Whether the section holds nothing but air in a loaded chunk (client side). */
	private static boolean onlyAir(Minecraft mc, long node) {
		LevelChunk chunk = mc.level.getChunkSource().getChunk(SectionPos.x(node), SectionPos.z(node), ChunkStatus.FULL, false);
		if (chunk == null) {
			return false;
		}
		int index = chunk.getSectionIndexFromSectionY(SectionPos.y(node));
		return index >= 0 && index < chunk.getSections().length && chunk.getSections()[index].hasOnlyAir();
	}

	private static Set<Long> set(long[] nodes) {
		Set<Long> out = new HashSet<>();
		for (long n : nodes) {
			out.add(n);
		}
		return out;
	}

	/** Of the 5×5×5 sections around (cx, cy, cz), exactly {@code expected} were handed over. */
	private static @Nullable String exactly(Set<Long> got, int cx, int cy, int cz, Set<Long> expected) {
		for (int dx = -2; dx <= 2; dx++) {
			for (int dy = -2; dy <= 2; dy++) {
				for (int dz = -2; dz <= 2; dz++) {
					long node = SectionPos.asLong(cx + dx, cy + dy, cz + dz);
					if (got.contains(node) != expected.contains(node)) {
						return SectionPos.of(node) + (got.contains(node) ? " was rebuilt" : " was not rebuilt");
					}
				}
			}
		}
		return null;
	}

	private static void buildQueue(ClientGameTestContext context, TestSingleplayerContext world) {
		check(BuildQueue.active(), "Chloride's build queue decides what is built");
		check(Chloride.rebuilds().getClass().getName().equals("no.chloride.mesh.MeshRebuilds"),
				"Chloride.rebuilds() is provided by the mesh module, not core's fallback (" + Chloride.rebuilds().getClass().getName() + ")");
		int threads = BuilderThreads.limit();
		check(threads == cfg().chunkBuilderThreadsResolved() && BuilderThreads.capped(),
				"the builders follow performance.chunkBuilderThreads (" + threads + " threads)");
		context.waitTicks(10);
		world.getConnection().waitForChunksRender();
		context.waitTicks(10);

		// an idle frame: nothing handed over, nothing allocated, the visible lists not walked every frame
		long scheduled = stat("mesh.queue.scheduled"), scans = stat("mesh.queue.fullscans"), dirtyMarks = stat("mesh.queue.dirty");
		context.runOnClient(mc -> BuildQueue.probe(true));
		context.waitTicks(40);
		long[] probe = context.computeOnClient(mc -> {
			long[] p = BuildQueue.probed();
			BuildQueue.probe(false);
			return p;
		});
		long scansIdle = stat("mesh.queue.fullscans") - scans;
		log("idle: {} dirty marks", stat("mesh.queue.dirty") - dirtyMarks);
		log("idle: {} frames, {} bytes, {} busy frames, {} candidates, {} waiting for neighbours, {} held back, {} full passes, queue {} µs/frame median",
				probe[0], probe[1], probe[2], probe[3], probe[4], probe[5], scansIdle,
				Chloride.stats().timer("mesh.queue.nanos").median() / 1000.0);
		check(probe[0] >= 20, "idle frames were measured (" + probe[0] + ")");
		check(stat("mesh.queue.scheduled") == scheduled && probe[2] == 0, "nothing is rebuilt while nothing changes");
		check(probe[1] == 0, "an idle frame allocates nothing in the build queue (" + probe[1] + " bytes in " + probe[0] + " frames)");
		check(scansIdle * 4 < probe[0], "the visible lists are only walked when they change (" + scansIdle + " passes in " + probe[0] + " frames)");
		double quietShare = probe[0] == 0 ? 0.0 : (double) probe[6] / probe[0];
		double quietMicros = probe[6] == 0 ? 0.0 : probe[7] / 1000.0 / probe[6];
		int[] lists = context.computeOnClient(mc -> new int[] {Chloride.visibility().current().count(), mc.levelRenderer.visibleSections().size()});
		log("idle O(1): {} of {} idle frames quiet ({}%), {} µs per quiet frame, {} slots looked at in all idle frames ({} drawn, {} in vanilla's list)",
				probe[6], probe[0], Math.round(quietShare * 1000) / 10.0, String.format(Locale.ROOT, "%.2f", quietMicros), probe[8], lists[0], lists[1]);
		check(quietShare >= 0.90, "at least 90% of the idle frames take the early return and look at no section at all (" + probe[6] + " of " + probe[0] + ")");
		double medianMicros = Chloride.stats().timer("mesh.queue.nanos").median() / 1000.0;
		check(medianMicros < 20.0 && quietMicros < 100.0, "a quiet frame stays in the microsecond range (median "
				+ String.format(Locale.ROOT, "%.2f", medianMicros) + " µs, mean " + String.format(Locale.ROOT, "%.2f", quietMicros) + " µs; it looks at no section)");
		check(probe[8] <= 2L * (lists[0] + lists[1]) + 8L * 1024 + 2000,
				"idle frames together look at no more slots than one safety pass over the visible lists plus a few periodic slices (" + probe[8] + ")");

		long scene = SectionPos.asLong(0, SCENE_Y, 0);
		// one section
		Object before = context.computeOnClient(mc -> meshOf(mc, 0, SCENE_Y, 0));
		Set<Long> got = set(handedOver(context, world, mc -> Chloride.rebuilds().section(0, SCENE_Y, 0)));
		String wrong = exactly(got, 0, SCENE_Y, 0, Set.of(scene));
		check(wrong == null, "rebuilds().section(0, 6, 0) rebuilds that section and none around it" + (wrong == null ? "" : " – " + wrong));
		check(before != null && context.computeOnClient(mc -> meshOf(mc, 0, SCENE_Y, 0)) != before, "the section really got a new mesh");

		// a box inside the section: the one-block margin stays inside too
		got = set(handedOver(context, world, mc -> Chloride.rebuilds().blocks(5, 100, 5, 6, 101, 6)));
		wrong = exactly(got, 0, SCENE_Y, 0, Set.of(scene));
		check(wrong == null, "rebuilds().blocks() inside one section rebuilds only that section" + (wrong == null ? "" : " – " + wrong));
		// a block on its +x face: the margin reaches into the next section, and only that one
		got = set(handedOver(context, world, mc -> Chloride.rebuilds().blocks(15, 100, 5, 15, 100, 5)));
		wrong = exactly(got, 0, SCENE_Y, 0, Set.of(scene, SectionPos.asLong(1, SCENE_Y, 0)));
		check(wrong == null, "rebuilds().blocks() on a section's face also rebuilds the neighbour across it (the one-block margin), nothing else"
				+ (wrong == null ? "" : " – " + wrong));
		// a corner block reaches three more sections
		long[] cornerBuilt = handedOver(context, world, mc -> Chloride.rebuilds().blocks(0, 96, 0, 0, 96, 0));
		got = union(cornerBuilt, lastAir);
		Set<Long> corner = new HashSet<>();
		for (int dx = -1; dx <= 0; dx++) {
			for (int dy = -1; dy <= 0; dy++) {
				for (int dz = -1; dz <= 0; dz++) {
					corner.add(SectionPos.asLong(dx, SCENE_Y + dy, dz));
				}
			}
		}
		wrong = exactly(got, 0, SCENE_Y, 0, corner);
		check(wrong == null, "rebuilds().blocks() on a section corner rebuilds the eight sections meeting there (" + cornerBuilt.length + " built, "
				+ lastAir.length + " pure air settled without a build)" + (wrong == null ? "" : " – " + wrong));
		Set<Long> cornerCompiled = set(lastCompiles);
		check(Arrays.stream(lastAir).noneMatch(cornerCompiled::contains) && Arrays.stream(lastAir).noneMatch(set(cornerBuilt)::contains),
				"the corner's air sections never went to the builders or the compiler");

		// the player's own block change: rebuilt on the render thread within the next frame
		BlockPos at = new BlockPos(7, 101, 7);
		BlockState old = context.computeOnClient(mc -> mc.level.getBlockState(at));
		long sync = stat("mesh.queue.sync");
		Object beforePlace = context.computeOnClient(mc -> meshOf(mc, 0, SCENE_Y, 0));
		context.runOnClient(mc -> {
			BuildQueue.trace(true);
			mc.level.setBlock(at, Blocks.GOLD_BLOCK.defaultBlockState(), 11); // what the game does when the player places a block
		});
		context.waitTick();
		Object afterPlace = context.computeOnClient(mc -> meshOf(mc, 0, SCENE_Y, 0));
		long[] placed = context.computeOnClient(mc -> {
			long[] t = BuildQueue.traced();
			BuildQueue.trace(false);
			return t;
		});
		check(afterPlace != beforePlace && set(placed).contains(scene) && stat("mesh.queue.sync") > sync,
				"a block placed by the player is built at once on the render thread and drawn by the next tick (" + (stat("mesh.queue.sync") - sync)
						+ " section(s) built synchronously)");
		context.runOnClient(mc -> mc.level.setBlock(at, old, 11));
		context.waitTick();
		check(context.computeOnClient(mc -> meshOf(mc, 0, SCENE_Y, 0)) != afterPlace, "breaking it again is just as quick");

		// standing aside: vanilla's pass still builds what is ordered
		context.runOnClient(mc -> MeshModule.setVanillaQueue(true));
		context.waitTicks(2);
		check(!BuildQueue.active() && !BuilderThreads.capped(), "the test switch puts vanilla's pass and vanilla's threads back");
		Object beforeVanilla = context.computeOnClient(mc -> meshOf(mc, 0, SCENE_Y, 0));
		context.runOnClient(mc -> Chloride.rebuilds().section(0, SCENE_Y, 0));
		context.waitTicks(3);
		world.getConnection().waitForChunksRender();
		check(context.computeOnClient(mc -> meshOf(mc, 0, SCENE_Y, 0)) != beforeVanilla, "with vanilla's pass the ordered section is rebuilt too");
		context.runOnClient(mc -> MeshModule.setVanillaQueue(false));
		context.waitTicks(2);
		check(BuildQueue.active(), "and Chloride's queue takes over again");

		// everything, nearest first
		long deferred = stat("mesh.queue.deferred");
		long[] all = handedOver(context, world, mc -> Chloride.rebuilds().all());
		long[] allAir = lastAir;
		got = union(all, allAir);
		int[] camera = context.computeOnClient(mc -> {
			SectionPos p = SectionPos.of(mc.gameRenderer.mainCamera().position());
			return new int[] {p.x(), p.y(), p.z()};
		});
		SectionPos first = SectionPos.of(all.length == 0 ? Long.MAX_VALUE : all[0]);
		log("all(): {} sections handed over, the first {} (camera in {} {} {}), {} held back for a later frame on the way", all.length, first,
				camera[0], camera[1], camera[2], stat("mesh.queue.deferred") - deferred);
		check(got.size() >= 50 && got.contains(scene), "rebuilds().all() rebuilds every visible section (" + all.length + " built, " + allAir.length
				+ " pure air settled without a build)");
		check(Math.abs(first.x() - camera[0]) <= 1 && Math.abs(first.y() - camera[1]) <= 1 && Math.abs(first.z() - camera[2]) <= 1,
				"the first section handed over after all() is right at the camera (" + first + ")");
		check(got.size() == all.length + allAir.length, "no section was handed over twice for one order (" + all.length + " hand-overs, " + allAir.length
				+ " air, " + got.size() + " sections)");
	}

	// ------------------------------------------------------------------ air sections

	/** Sections whose chunk section is pure air but whose drawn mesh still has geometry: ghost blocks. */
	private static int ghosts(Minecraft mc) {
		ViewArea area = ((LevelRendererAccessor) mc.levelRenderer).chloride$viewArea();
		if (area == null) {
			return -1;
		}
		SectionPos cam = SectionPos.of(mc.gameRenderer.mainCamera().position());
		int rd = mc.options.getEffectiveRenderDistance() + 1;
		int ghosts = 0;
		for (int x = cam.x() - rd; x <= cam.x() + rd; x++) {
			for (int z = cam.z() - rd; z <= cam.z() + rd; z++) {
				for (int y = mc.level.getMinSectionY(); y <= mc.level.getMaxSectionY(); y++) {
					long node = SectionPos.asLong(x, y, z);
					SectionRenderDispatcher.RenderSection section = ((ViewAreaAccessor) area).chloride$section(node);
					if (section != null && section.getSectionNode() == node && onlyAir(mc, node) && section.sectionMesh.get().hasRenderableLayers()) {
						ghosts++;
					}
				}
			}
		}
		return ghosts;
	}

	private static void airSections(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) throws IOException {
		// 1. F3+A: every pure-air section is settled by the queue itself; the compiler never sees one
		long skipped = stat("mesh.queue.airSkipped"), cleared = stat("mesh.queue.airCleared");
		long[] built = handedOver(context, world, mc -> Chloride.rebuilds().all());
		long[] air = lastAir, compiled = lastCompiles;
		long airSkipped = stat("mesh.queue.airSkipped") - skipped;
		int[] airCompiled = context.computeOnClient(mc -> {
			int n = 0;
			for (long node : compiled) {
				if (onlyAir(mc, node)) {
					n++;
				}
			}
			int notAir = 0;
			for (long node : air) {
				if (!onlyAir(mc, node)) {
					notAir++;
				}
			}
			return new int[] {n, notAir};
		});
		log("air: all() built {} sections, compiled {} times, settled {} pure-air sections without a build (mesh.queue.airSkipped +{}, airCleared +{})",
				built.length, compiled.length, air.length, airSkipped, stat("mesh.queue.airCleared") - cleared);
		check(airSkipped > 0 && air.length > 0, "after F3+A the queue settles pure-air sections itself (mesh.queue.airSkipped +" + airSkipped + ")");
		check(airCompiled[0] == 0, "not one pure-air section reached the section compiler (" + airCompiled[0] + " of " + compiled.length + " compiles)");
		check(airCompiled[1] == 0, "every section settled as air really is air (" + airCompiled[1] + " were not)");
		check(context.computeOnClient(mc -> {
			for (long node : air) {
				Object mesh = meshOf(mc, SectionPos.x(node), SectionPos.y(node), SectionPos.z(node));
				if (mesh != null && mesh != CompiledSectionMesh.EMPTY) {
					return false;
				}
			}
			return true;
		}), "and each of them has the game's empty mesh");

		// 2. the last block of a section removed by the player: its old mesh is gone from the next frame on
		server.runCommand("tp @a 7.5 106.5 19.5 180 -10"); // look up a little: the air section above the scene is on screen
		context.waitTicks(10);
		world.getConnection().waitForChunksRender();
		context.waitTicks(5);
		int sx = 0, sy = SCENE_Y + 1, sz = 0;
		check(context.computeOnClient(mc -> onlyAir(mc, SectionPos.asLong(sx, sy, sz)) && meshOf(mc, sx, sy, sz) == CompiledSectionMesh.EMPTY),
				"the section above the scene is pure air with the empty mesh");
		Path emptyShot = shot(context, "mesh-air-before");
		context.runOnClient(mc -> {
			for (int x = 5; x <= 9; x++) {
				for (int y = 114; y <= 118; y++) {
					mc.level.setBlock(new BlockPos(x, y, 4), Blocks.GOLD_BLOCK.defaultBlockState(), 11);
				}
			}
		});
		context.waitTick();
		check(context.computeOnClient(mc -> {
			Object mesh = meshOf(mc, sx, sy, sz);
			return mesh instanceof SectionMesh m && m.hasRenderableLayers();
		}), "gold placed by the player in the air section is built at once");
		context.waitTicks(3);
		Path goldShot = shot(context, "mesh-air-gold");
		double goldDiff = differing(emptyShot, goldShot);
		check(goldDiff > 0.005, "the gold wall is on screen (" + pct(goldDiff) + "% of the pixels)");

		long clearedBefore = stat("mesh.queue.airCleared");
		context.runOnClient(mc -> {
			BuildQueue.trace(true);
			for (int x = 5; x <= 9; x++) {
				for (int y = 114; y <= 118; y++) {
					mc.level.setBlock(new BlockPos(x, y, 4), Blocks.AIR.defaultBlockState(), 11);
				}
			}
		});
		context.waitTick();
		long[][] removed = context.computeOnClient(mc -> new long[][] {BuildQueue.traced(), BuildQueue.tracedAir(), BuildQueue.tracedCompiles()});
		long node = SectionPos.asLong(sx, sy, sz);
		check(context.computeOnClient(mc -> meshOf(mc, sx, sy, sz) == CompiledSectionMesh.EMPTY),
				"removing the last block gives the section the empty mesh by the next tick (no ghost geometry)");
		check(set(removed[1]).contains(node) && !set(removed[0]).contains(node) && !set(removed[2]).contains(node),
				"without a build: the queue settled it as air, the builders and the compiler never saw it");
		check(stat("mesh.queue.airCleared") > clearedBefore, "mesh.queue.airCleared counts it (+" + (stat("mesh.queue.airCleared") - clearedBefore) + ")");
		context.waitTicks(10);
		world.getConnection().waitForChunksRender();
		context.waitTicks(5);
		context.runOnClient(mc -> BuildQueue.trace(false));
		check(context.computeOnClient(mc -> meshOf(mc, sx, sy, sz) == CompiledSectionMesh.EMPTY), "and it stays empty: no older build shows up later");
		Path afterShot = shot(context, "mesh-air-after");
		double afterDiff = differing(emptyShot, afterShot);
		int ghostCount = context.computeOnClient(MeshClientGameTest::ghosts);
		log("air: gold wall {}% of the screen, after removing it {}% differ from before, {} ghost sections in the view area", pct(goldDiff), pct(afterDiff),
				ghostCount);
		check(afterDiff <= 0.0005, "on screen the gold is gone without a trace (" + pct(afterDiff) + "% of the pixels differ from before)");
		check(ghostCount == 0, "0 ghost sections: no pure-air section in the view area draws geometry (" + ghostCount + ")");

		server.runCommand("tp @a 7.5 106.5 19.5 180 28");
		context.waitTicks(10);
		world.getConnection().waitForChunksRender();
		context.waitTicks(5);
	}

	// ------------------------------------------------------------------ F3+A

	/**
	 * Runs F3+A with Chloride's queue or vanilla's pass and returns {settle ms, starved frames, frames, bulk frames, max
	 * feed µs, sections compiled, pure-air sections compiled}.
	 */
	private static long[] timedRebuild(ClientGameTestContext context, TestSingleplayerContext world, boolean vanilla) {
		context.runOnClient(mc -> MeshModule.setVanillaQueue(vanilla));
		context.waitTicks(3);
		world.getConnection().waitForChunksRender();
		context.waitTicks(5);
		context.runOnClient(mc -> {
			BuildQueue.trace(true);
			BuildQueue.probe(true);
			BuildQueue.watchSettle();
			Chloride.rebuilds().all();
		});
		long nanos = -1L;
		for (int i = 0; i < 1200 && nanos < 0; i++) {
			context.waitTick();
			nanos = context.computeOnClient(mc -> BuildQueue.settledNanos());
		}
		long[] p = context.computeOnClient(mc -> {
			long[] r = BuildQueue.probed();
			BuildQueue.probe(false);
			long[] compiles = BuildQueue.tracedCompiles();
			BuildQueue.trace(false);
			int air = 0;
			for (long node : compiles) {
				if (onlyAir(mc, node)) {
					air++;
				}
			}
			return new long[] {r[9], r[0] + r[2], r[11], r[12], compiles.length, air, r[13], r[14]};
		});
		world.getConnection().waitForChunksRender();
		context.waitTicks(3);
		return new long[] {nanos < 0 ? -1L : nanos / 1_000_000L, p[0], p[1], p[2], p[3] / 1000L, p[4], p[5], p[6], p[7]};
	}

	/** The rounds that compiled at least three quarters of the most any round of the same side compiled ({@code [5]}). */
	private static List<long[]> complete(List<long[]> rounds) {
		long most = 0;
		for (long[] r : rounds) {
			most = Math.max(most, r[5]);
		}
		List<long[]> out = new ArrayList<>();
		for (long[] r : rounds) {
			if (r[5] * 4 >= most * 3) {
				out.add(r);
			}
		}
		return out;
	}

	private static void rebuildSpeed(ClientGameTestContext context, TestSingleplayerContext world, String where) {
		// A round "settles" after SETTLE_QUIET_NANOS without work. On a loaded machine a single slow frame or vanilla's
		// asynchronous search can leave such a gap before the rebuild is done – vanilla's pass then reports, say, 67 ms
		// for 34 of its 150 sections. A round that compiled less than three quarters of the most its side compiled in
		// this session is such a false settle: it is logged, does not count and is made up for (at most three times).
		List<long[]> chloride = new ArrayList<>(), vanillaRounds = new ArrayList<>();
		for (int round = 0; round < 6; round++) {
			long[] c = timedRebuild(context, world, false);
			long[] v = timedRebuild(context, world, true);
			log("F3+A {} round {}: Chloride {} ms ({} compiles, {} of them air; {} frames, {} in bulk mode, {} starved, longest hand-over {} µs, "
					+ "vanilla's list left for later in {} frames, {} of them in bulk mode), vanilla's pass {} ms ({} compiles, {} of them air)", where, round, c[0], c[5],
					c[6], c[2], c[3], c[1], c[4], c[7], c[8], v[0], v[5], v[6]);
			check(c[0] >= 0 && v[0] >= 0, "F3+A " + where + " settles both ways (round " + round + ")");
			check(c[6] == 0, "F3+A " + where + ": Chloride's queue sends no pure-air section to the compiler (round " + round + ")");
			// docs/06 kap. 2.5: read at most every 250 ms, vanilla's list let the rebuild grow by one ring per read
			check(c[8] == 0, "F3+A " + where + ": in bulk mode the queue reads vanilla's list on every change – the next ring of unbuilt sections is never "
					+ "left for a later frame (round " + round + ": " + c[8] + " frames)");
			chloride.add(c);
			vanillaRounds.add(v);
			// three rounds, and one more for every false settle (at most three more)
			int falseSettles = Math.max(chloride.size() - complete(chloride).size(), vanillaRounds.size() - complete(vanillaRounds).size());
			if (round + 1 >= 3 + Math.min(3, falseSettles)) {
				break;
			}
		}
		List<long[]> cOk = complete(chloride), vOk = complete(vanillaRounds);
		if (cOk.size() < chloride.size() || vOk.size() < vanillaRounds.size()) {
			log("F3+A {}: {} of {} Chloride rounds and {} of {} vanilla rounds settled before the rebuild was done (a gap longer than the quiet window) – left out",
					where, chloride.size() - cOk.size(), chloride.size(), vanillaRounds.size() - vOk.size(), vanillaRounds.size());
		}
		check(cOk.size() >= 2 && vOk.size() >= 2, "F3+A " + where + ": at least two complete rounds each way (" + cOk.size() + " and " + vOk.size() + ")");
		long bestChloride = Long.MAX_VALUE, worstChloride = 0, bestVanilla = Long.MAX_VALUE;
		long starved = 0, frames = 0, bulkFrames = 0;
		for (long[] c : cOk) {
			bestChloride = Math.min(bestChloride, c[0]);
			worstChloride = Math.max(worstChloride, c[0]);
		}
		for (long[] c : chloride) {
			starved += c[1];
			frames += c[2];
			bulkFrames += c[3];
		}
		for (long[] v : vOk) {
			bestVanilla = Math.min(bestVanilla, v[0]);
		}
		context.runOnClient(mc -> MeshModule.setVanillaQueue(false));
		context.waitTicks(3);
		world.getConnection().waitForChunksRender();
		log("F3+A {}: Chloride {} ms, vanilla's pass {} ms (best complete round) – {}×; {} of {} frames starved, {} in bulk mode", where, bestChloride, bestVanilla,
				String.format(Locale.ROOT, "%.2f", (double) bestChloride / Math.max(1L, bestVanilla)), starved, frames, bulkFrames);
		check(bulkFrames > 0, "F3+A " + where + " switches the queue to bulk mode (" + bulkFrames + " frames)");
		check(starved * 10 <= frames, "the builders are kept busy during F3+A " + where + ": at most 10% of the frames find them idle with sections held back ("
				+ starved + " of " + frames + ")");
		check(bestChloride <= bestVanilla * 1.10 + 50, "F3+A " + where + " settles no slower than vanilla's pass in the same session (" + bestChloride
				+ " ms against " + bestVanilla + " ms)");
		check(worstChloride <= bestVanilla * 1.10 + 100, "F3+A " + where + ": every round settles no slower than vanilla's pass – not only the best (slowest "
				+ worstChloride + " ms against " + bestVanilla + " ms)");
		check(BuildQueue.active(), "Chloride's queue is back in charge");
	}

	// ------------------------------------------------------------------ on screen

	private static void pixelParity(ClientGameTestContext context, TestSingleplayerContext world) throws IOException {
		cfg().quality.betterGrass = ChlorideConfig.Mode.OFF;
		cfg().quality.betterSnow = false;
		long before = Chloride.stats().snapshot().getOrDefault("mesh.sections", 0L);
		rebuild(context, world);
		Path chloride = shot(context, "paritet_chloride");
		long built = Chloride.stats().snapshot().getOrDefault("mesh.sections", 0L) - before;
		check(built > 0, "the world on screen was built by Chloride (" + built + " sections)");
		MeshModule.setForceVanilla(true);
		long vanillaBefore = Chloride.stats().snapshot().getOrDefault("mesh.sections", 0L);
		rebuild(context, world);
		Path vanilla = shot(context, "paritet_vanilje");
		check(Chloride.stats().snapshot().getOrDefault("mesh.sections", 0L) == vanillaBefore, "held back, the mesher builds nothing");
		MeshModule.setForceVanilla(false);
		rebuild(context, world);
		double diff = differing(vanilla, chloride);
		log("on screen, Better Grass off: {}% of the pixels differ from the game's own mesher ({} vs {})", pct(diff), vanilla, chloride);
		check(diff <= 0.001, "Better Grass off: at most 0.1% of the pixels differ from the game's own mesher (" + pct(diff) + "%)");
		Map<String, Long> stats = Chloride.stats().snapshot();
		check(stats.getOrDefault("mesh.fallback.sections", 0L) == 0, "no section was handed back to vanilla");
	}

	private static void safeScene(ClientGameTestContext context, TestSingleplayerContext world) throws IOException {
		Pair pair = context.computeOnClient(MeshClientGameTest::buildScene);
		check(pair.chloride.meta == null && pair.vanilla.meta == null, "safe mode: the game builds every section itself");
		check(difference(pair.vanilla, pair.chloride) == null, "safe mode: the same mesh either way");
		cfg().quality.betterGrass = ChlorideConfig.Mode.OFF;
		rebuild(context, world);
		Path off = shot(context, "safe_bettergrass_av");
		cfg().quality.betterGrass = ChlorideConfig.Mode.FAST;
		cfg().quality.betterSnow = true;
		check(!Chloride.features().on(Feature.BETTER_GRASS) && !Chloride.features().on(Feature.BETTER_SNOW), "safe mode: Better Grass and Better Snow stay off");
		rebuild(context, world);
		Path fast = shot(context, "safe_bettergrass_rask");
		double diff = differing(off, fast);
		check(diff <= 0.0005, "safe mode: the scene looks like Off whatever the setting (" + pct(diff) + "% differ)");
		check(Chloride.stats().snapshot().getOrDefault("mesh.sections", 0L) == 0, "safe mode: the mesher never ran");
	}

	// ------------------------------------------------------------------ natural terrain: parity and speed

	private record Job(SectionPos pos, RenderSectionRegion region) {
	}

	private record Timing(double cpuMs, double allocKb) {
	}

	private static void naturalTerrain(ClientGameTestContext context, TestSingleplayerContext world) {
		cfg().quality.betterGrass = ChlorideConfig.Mode.OFF;
		cfg().quality.betterSnow = false;
		world.getServer().runCommand("gamemode spectator @a");
		world.getServer().runCommand("time set 6000");
		context.waitTicks(40);
		world.getConnection().waitForChunksRender();
		context.waitTicks(100);
		world.getConnection().waitForChunksRender();
		world.getServer().runCommand("tick freeze");
		context.waitTicks(20);
		long sectionsBefore = Chloride.stats().snapshot().getOrDefault("mesh.sections", 0L);
		check(sectionsBefore > 100, "the natural world on screen was built by Chloride (" + sectionsBefore + " sections so far)");
		context.takeScreenshot(TestScreenshotOptions.of("natur_chloride").withDestinationDir(SHOTS).disableCounterPrefix());

		String report = context.computeOnClient(mc -> {
			ClientLevel level = mc.level;
			BlockPos at = mc.player.blockPosition();
			int cx = at.getX() >> 4, cz = at.getZ() >> 4;
			RenderRegionCache cache = new RenderRegionCache();
			List<Job> jobs = new ArrayList<>();
			int radius = 4;
			for (int x = cx - radius; x <= cx + radius; x++) {
				for (int z = cz - radius; z <= cz + radius; z++) {
					boolean loaded = true;
					for (int dx = -1; dx <= 1 && loaded; dx++) {
						for (int dz = -1; dz <= 1 && loaded; dz++) {
							loaded = level.getChunkSource().getChunk(x + dx, z + dz, ChunkStatus.FULL, false) != null;
						}
					}
					LevelChunk chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
					if (!loaded || chunk == null) {
						continue;
					}
					LevelChunkSection[] sections = chunk.getSections();
					for (int i = 0; i < sections.length; i++) {
						if (!sections[i].hasOnlyAir()) {
							int y = level.getSectionYFromSectionIndex(i);
							jobs.add(new Job(SectionPos.of(x, y, z), cache.createRegion(level, SectionPos.asLong(x, y, z))));
						}
					}
				}
			}
			String biome = level.getBiome(at).unwrapKey().map(k -> k.identifier().toString()).orElse("?");
			log("natural terrain: {} non-empty sections around {} in {}, biome blend {}, smooth lighting {}", jobs.size(), at.toShortString(), biome,
					mc.options.biomeBlendRadius().get(), mc.options.ambientOcclusion().get());
			if (jobs.size() < 150) {
				throw new AssertionError("too few sections to measure: " + jobs.size());
			}
			SectionCompiler compiler = compiler(mc);
			try (SectionBufferBuilderPack pack = new SectionBufferBuilderPack()) {
				// parity: every section, both ways
				int same = 0, quads = 0, withWater = 0, bucketsWrong = 0;
				String firstDiff = null, firstBucket = null;
				for (Job job : jobs) {
					Built vanilla = build(compiler, job.region, job.pos, pack, true);
					Built chloride = build(compiler, job.region, job.pos, pack, false);
					String diff = difference(vanilla, chloride);
					if (diff == null) {
						same++;
					} else if (firstDiff == null) {
						firstDiff = job.pos + ": " + diff;
					}
					String bucket = bucketError(chloride);
					if (bucket != null) {
						bucketsWrong++;
						if (firstBucket == null) {
							firstBucket = job.pos + ": " + bucket;
						}
					}
					quads += chloride.quads();
					if (chloride.layers.containsKey(ChunkSectionLayer.TRANSLUCENT)) {
						withWater++;
					}
				}
				log("natural terrain parity: {} of {} sections identical, {} quads, {} sections with translucent quads", same, jobs.size(), quads, withWater);
				if (same != jobs.size()) {
					throw new AssertionError("natural terrain: " + (jobs.size() - same) + " of " + jobs.size() + " sections differ from the game's mesh – " + firstDiff);
				}
				if (bucketsWrong != 0) {
					throw new AssertionError("natural terrain: wrong buckets in " + bucketsWrong + " sections – " + firstBucket);
				}

				// speed: warm up, then alternate; "fresh" = the game's tint caches emptied first, as for a newly loaded chunk
				for (int i = 0; i < 3; i++) {
					level.clearTintCaches();
					time(compiler, jobs, pack, true);
					time(compiler, jobs, pack, false);
				}
				int rounds = 7;
				double[] fresh = new double[rounds], warm = new double[rounds], ours = new double[rounds];
				double[] freshKb = new double[rounds], warmKb = new double[rounds], oursKb = new double[rounds];
				for (int i = 0; i < rounds; i++) {
					level.clearTintCaches();
					Timing f = time(compiler, jobs, pack, true);
					Timing o = time(compiler, jobs, pack, false);
					Timing w = time(compiler, jobs, pack, true);
					fresh[i] = f.cpuMs;
					warm[i] = w.cpuMs;
					ours[i] = o.cpuMs;
					freshKb[i] = f.allocKb;
					warmKb[i] = w.allocKb;
					oursKb[i] = o.allocKb;
				}
				level.clearTintCaches();
				double n = jobs.size();
				return String.format(Locale.ROOT,
						"MESH-CPU sections=%d quads=%d | game fresh %.3f ms/section, game rebuild %.3f, Chloride %.3f | ratio fresh %.3f, rebuild %.3f"
								+ " | alloc kB/section: game fresh %.1f, game rebuild %.1f, Chloride %.2f | alloc ratio fresh %.4f, rebuild %.4f",
						jobs.size(), quads, median(fresh) / n, median(warm) / n, median(ours) / n, median(ours) / median(fresh), median(ours) / median(warm),
						median(freshKb) / n, median(warmKb) / n, median(oursKb) / n, median(oursKb) / median(freshKb), median(oursKb) / median(warmKb));
			}
		});
		log("{}", report);
		check(true, "natural terrain: every section Chloride builds holds exactly the game's quads, in the right buckets");
		double ratioFresh = number(report, "ratio fresh "), ratioRebuild = number(report, ", rebuild ", report.indexOf("ratio fresh"));
		double allocFresh = number(report, "alloc ratio fresh ");
		check(ratioFresh <= 0.50, "mesh CPU time per section is at most 0.50× the game's on newly loaded terrain (" + ratioFresh + "×)");
		check(ratioRebuild <= 0.75, "and clearly lower on rebuilds too, where the game's tint cache is warm (" + ratioRebuild + "×)");
		check(allocFresh <= 0.25, "mesh allocation per section is at most 0.25× the game's (" + allocFresh + "×)");
		Map<String, Long> stats = Chloride.stats().snapshot();
		long blocks = stats.getOrDefault("mesh.blocks", 0L), fallback = stats.getOrDefault("mesh.fallback.blocks", 0L);
		log("mesh stats: {} sections, {} quads, {} model blocks, {} via the renderer API ({}%), {} sections left to vanilla", stats.get("mesh.sections"),
				stats.get("mesh.quads"), blocks, fallback, pct((double) fallback / Math.max(1, blocks)), stats.getOrDefault("mesh.fallback.sections", 0L));
		check(blocks > 100_000 && fallback * 100 < blocks, "fewer than 1% of the blocks needed the renderer API path (" + fallback + " of " + blocks + ")");
		check(stats.getOrDefault("mesh.fallback.sections", 0L) == 0, "no section was handed back to vanilla");
		check(Chloride.features().on(Feature.OWN_MESHER), "the mesher is still on after all of it");
		rebuildSpeed(context, world, "natural terrain");
		check(context.computeOnClient(MeshClientGameTest::ghosts) == 0, "natural terrain after F3+A: 0 ghost sections");
	}

	private static Timing time(SectionCompiler compiler, List<Job> jobs, SectionBufferBuilderPack pack, boolean vanilla) {
		com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
		MeshModule.setForceVanilla(vanilla);
		try {
			long alloc = threads.getCurrentThreadAllocatedBytes();
			long cpu = threads.getCurrentThreadCpuTime();
			for (Job job : jobs) {
				SectionCompiler.Results results = compiler.compile(job.pos, job.region, VertexSorting.DISTANCE_TO_ORIGIN, pack);
				results.release();
				pack.clearAll();
			}
			return new Timing((threads.getCurrentThreadCpuTime() - cpu) / 1.0e6, (threads.getCurrentThreadAllocatedBytes() - alloc) / 1024.0);
		} finally {
			MeshModule.setForceVanilla(false);
			MeshModule.setVanillaQueue(false);
			BuildQueue.trace(false);
			BuildQueue.probe(false);
		}
	}

	private static double median(double[] values) {
		double[] sorted = values.clone();
		Arrays.sort(sorted);
		return sorted[sorted.length / 2];
	}

	private static double number(String text, String after) {
		return number(text, after, 0);
	}

	private static double number(String text, String after, int from) {
		int start = text.indexOf(after, from) + after.length();
		int end = start;
		while (end < text.length() && (Character.isDigit(text.charAt(end)) || text.charAt(end) == '.')) {
			end++;
		}
		return Double.parseDouble(text.substring(start, end));
	}
}
