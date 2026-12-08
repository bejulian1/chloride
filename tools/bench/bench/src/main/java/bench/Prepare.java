package bench;

import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** Mode {@code prepare}: the seeded world, the three scenes (written to scenes.properties) and every chunk they need. */
final class Prepare {
	private Prepare() {}

	static final long SEED = 2_080_263L;
	static final int CITY = 13;   // plots (one per chunk) along each side of scene B
	static final int FLY_BLOCKS = 1400;
	static final int MARGIN = 21;   // chunks around a camera position (render distance 20 + 1)
	private static final int SET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;

	static int ax, ay, az, bx0, bz0, sea;
	static final List<int[]> tiles = new ArrayList<>();

	static void createWorld(Minecraft mc) {
		LevelSettings settings = new LevelSettings(Bench.WORLD, GameType.CREATIVE, new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false),
			true, WorldDataConfiguration.DEFAULT);
		mc.createWorldOpenFlows().createFreshLevel(Bench.WORLD, settings, new WorldOptions(SEED, true, false), WorldPresets::createNormalWorldDimensions,
			mc.gui.screen());
	}

	static <T> T onServer(java.util.function.Supplier<T> s) {
		return Minecraft.getInstance().getSingleplayerServer().submit(s).join();
	}

	static void script(ArrayDeque<Bench.Step> script) {
		Minecraft mc = Minecraft.getInstance();
		script.add(Bench.run(() -> {
			Bench.applyOptions(mc, 6);
			Bench.cmd("gamerule advance_time false", "gamerule advance_weather false", "time set 6000", "weather clear", "gamerule spawn_mobs false",
				"gamerule spawn_monsters false", "difficulty peaceful", "gamerule random_tick_speed 0", "gamerule show_advancement_messages false",
				"gamerule send_command_feedback false", "gamemode spectator @p");
		}));
		script.add(Bench.sleep(2));
		script.add(Bench.run(Prepare::locate));
		// every chunk the scenes can see at render distance 20, generated tile by tile (16 x 16 chunks, /forceload's limit)
		script.add(new Bench.Step() {
			int i = -1;
			long t0, tileStart;
			CompletableFuture<Boolean> poll;

			@Override
			public void start(long now) {
				t0 = now;
			}

			@Override
			public boolean tick(long now) {
				if (i >= 0 && i < tiles.size()) {
					if (poll == null) {
						if (now - tileStart < 1_000_000_000L) {
							return false;
						}
						int[] t = tiles.get(i);
						poll = mc.getSingleplayerServer().submit(() -> {
							ServerLevel lv = mc.getSingleplayerServer().overworld();
							for (int x = t[0]; x <= t[2]; x++) {
								for (int z = t[1]; z <= t[3]; z++) {
									if (lv.getChunkSource().getChunkNow(x, z) == null) {
										return false;
									}
								}
							}
							return true;
						});
						return false;
					}
					if (!poll.isDone()) {
						return false;
					}
					boolean loaded = poll.join();
					poll = null;
					if (!loaded && now - tileStart < 300e9) {
						tileStart = now - 500_000_000L;   // ask again in half a second
						return false;
					}
					Bench.cmd("kill @e[type=!minecraft:player]", "forceload remove all");
					if (i % 5 == 0) {
						Bench.note("pregen tile " + (i + 1) + "/" + tiles.size() + " after " + (now - t0) / 1_000_000_000L + " s");
					}
				}
				i++;
				if (i >= tiles.size()) {
					Bench.note("pregen done: " + tiles.size() + " tiles in " + (now - t0) / 1_000_000_000L + " s");
					return true;
				}
				int[] t = tiles.get(i);
				Bench.cmd("forceload add " + (t[0] << 4) + " " + (t[1] << 4) + " " + ((t[2] << 4) + 15) + " " + ((t[3] << 4) + 15));
				tileStart = now;
				return false;
			}
		});
		// scene B: the block city, one plot per frame while its chunks are force-loaded
		script.add(Bench.run(() -> Bench.cmd("forceload add " + bx0 + " " + bz0 + " " + (bx0 + CITY * 16 - 1) + " " + (bz0 + CITY * 16 - 1))));
		script.add(Bench.sleep(8));
		script.add(new Bench.Step() {
			int i;
			List<BlockState> palette, cubes;

			@Override
			public boolean tick(long now) {
				if (palette == null) {
					palette = new ArrayList<>();
					cubes = new ArrayList<>();
					onServer(() -> {
						palettes(mc.getSingleplayerServer().overworld(), palette, cubes);
						return 0;
					});
					Bench.note("palette: " + palette.size() + " model blocks, " + cubes.size() + " building cubes");
				}
				int px = i % CITY, pz = i / CITY;
				int placed = onServer(() -> plot(mc.getSingleplayerServer().overworld(), px, pz, palette, cubes));
				if (i % 20 == 0) {
					Bench.note("city plot " + i + " placed " + placed);
				}
				return ++i >= CITY * CITY;
			}
		});
		// let the water and lava run out, with the player on site
		script.add(Bench.run(() -> Bench.cmd("tp @p " + (bx0 - 8) + " " + (sea + 40) + " " + (bz0 - 8) + " -45 20")));
		script.add(Bench.sleep(75));
		script.add(Bench.run(() -> Bench.cmd("kill @e[type=!minecraft:player]", "forceload remove all", "tp @p " + ax + " " + ay + " " + az + " -90 10")));
		script.add(Bench.sleep(10));
		script.add(Bench.run(() -> Bench.cmd("kill @e[type=!minecraft:player]", "save-all flush")));
		script.add(Bench.sleep(15));
	}

	@SafeVarargs
	private static Predicate<Holder<Biome>> any(ResourceKey<Biome>... keys) {
		return h -> {
			for (ResourceKey<Biome> k : keys) {
				if (h.is(k)) {
					return true;
				}
			}
			return false;
		};
	}

	/**
	 * Scans the biome map (one sample per 64 blocks, ±6000 around the origin) and returns the cell whose 9 x 9 neighbourhood
	 * (±256 blocks) holds the most matching samples; ties go to the cell nearest {@code near}. Cells rejected by {@code allowed} are skipped.
	 */
	private static int[] bestCell(ServerLevel lv, Predicate<Holder<Biome>> match, int nearX, int nearZ, java.util.function.BiPredicate<Integer, Integer> allowed) {
		int n = 188, half = n / 2;
		boolean[][] hit = new boolean[n][n];
		for (int i = 0; i < n; i++) {
			for (int k = 0; k < n; k++) {
				int x = (i - half) * 64, z = (k - half) * 64;
				hit[i][k] = match.test(lv.getUncachedNoiseBiome(x >> 2, 96 >> 2, z >> 2));
			}
		}
		int bestScore = -1, bx = 0, bz = 0;
		long bestDist = Long.MAX_VALUE;
		for (int i = 4; i < n - 4; i++) {
			for (int k = 4; k < n - 4; k++) {
				if (!hit[i][k]) {
					continue;
				}
				int x = (i - half) * 64, z = (k - half) * 64;
				if (!allowed.test(x, z)) {
					continue;
				}
				int score = 0;
				for (int di = -4; di <= 4; di++) {
					for (int dk = -4; dk <= 4; dk++) {
						if (hit[i + di][k + dk]) {
							score++;
						}
					}
				}
				long dist = (long) (x - nearX) * (x - nearX) + (long) (z - nearZ) * (z - nearZ);
				if (score > bestScore || (score == bestScore && dist < bestDist)) {
					bestScore = score;
					bestDist = dist;
					bx = x;
					bz = z;
				}
			}
		}
		return new int[]{bx, bz, bestScore};
	}

	private static String biomeAt(ServerLevel lv, int x, int z) {
		return lv.getUncachedNoiseBiome(x >> 2, 96 >> 2, z >> 2).unwrapKey().map(k -> k.identifier().toString()).orElse("?");
	}

	private static void locate() {
		IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
		String props = onServer(() -> {
			ServerLevel lv = server.overworld();
			sea = lv.getSeaLevel();
			int[] a = bestCell(lv, any(Biomes.JUNGLE), 0, 0, (x, z) -> true);
			String aKind = "jungle";
			if (a[2] < 70) {
				int[] d = bestCell(lv, any(Biomes.DARK_FOREST), 0, 0, (x, z) -> true);
				if (d[2] > a[2]) {
					a = d;
					aKind = "dark_forest";
				}
			}
			if (a[2] < 40) {
				throw new IllegalStateException("no large forest found, best score " + a[2]);
			}
			Bench.note("scene A cell " + a[0] + "," + a[1] + " " + aKind + " score " + a[2] + "/81");
			// the highest tree top within 16 blocks: a view over the canopy and down into it
			int bestY = Integer.MIN_VALUE;
			for (int dx = -16; dx <= 16; dx++) {
				for (int dz = -16; dz <= 16; dz++) {
					int x = a[0] + dx, z = a[1] + dz;
					lv.getChunk(x >> 4, z >> 4);
					int y = lv.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
					if (y > bestY) {
						bestY = y;
						ax = x;
						az = z;
					}
				}
			}
			ay = bestY + 2;
			// phase 2B: tree tops are not identical between two generations of the same seed, so the camera of scene A (and the start
			// of the flight) can be pinned to the spot the earlier measurements used: -Dbench.sceneA=x,y,z (block coordinates)
			String pin = System.getProperty("bench.sceneA");
			if (pin != null && !pin.isBlank()) {
				String[] f = pin.split(",");
				ax = Integer.parseInt(f[0].trim());
				ay = Integer.parseInt(f[1].trim());
				az = Integer.parseInt(f[2].trim());
				lv.getChunk(ax >> 4, az >> 4);
				Bench.note("scene A pinned to " + ax + "," + ay + "," + az + " (highest tree top here now " + bestY + ", surface at the pin "
					+ lv.getHeight(Heightmap.Types.WORLD_SURFACE, ax, az) + ")");
			}
			int ground = lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ax, az);
			// scene B: the middle of an ocean, at least 1000 blocks from scene A and clear of the flight corridor
			final int fax = ax, faz = az;
			java.util.function.BiPredicate<Integer, Integer> clear = (x, z) -> {
				boolean nearA = Math.hypot(x - fax, z - faz) < 1000;
				boolean corridor = x > fax - 700 && x < fax + FLY_BLOCKS + 700 && Math.abs(z - faz) < 700;
				return !nearA && !corridor;
			};
			int[] b = bestCell(lv, any(Biomes.WARM_OCEAN, Biomes.LUKEWARM_OCEAN, Biomes.DEEP_LUKEWARM_OCEAN), ax, az, clear);
			if (b[2] < 60) {
				int[] o = bestCell(lv, any(Biomes.OCEAN, Biomes.DEEP_OCEAN, Biomes.COLD_OCEAN, Biomes.DEEP_COLD_OCEAN), ax, az, clear);
				if (o[2] > b[2]) {
					b = o;
				}
			}
			if (b[2] < 40) {
				throw new IllegalStateException("no large ocean found, best score " + b[2]);
			}
			Bench.note("scene B cell " + b[0] + "," + b[1] + " " + biomeAt(lv, b[0], b[1]) + " score " + b[2] + "/81");
			bx0 = ((b[0] >> 4) - CITY / 2) << 4;
			bz0 = ((b[1] >> 4) - CITY / 2) << 4;
			int camBx = bx0 - 6, camBz = bz0 - 6, camBy = sea + 30;
			StringBuilder p = new StringBuilder();
			p.append("seed=").append(SEED).append('\n');
			p.append("A.biome=").append(biomeAt(lv, ax, az)).append("\nA.score=").append(a[2]).append("\nA.ground=").append(ground).append('\n');
			p.append("A.x=").append(ax + 0.5).append("\nA.y=").append(ay).append("\nA.z=").append(az + 0.5).append("\nA.yaw=-90\nA.pitch=12\n");
			p.append("B.biome=").append(biomeAt(lv, b[0], b[1])).append("\nB.score=").append(b[2]).append('\n');
			p.append("B.x=").append(camBx + 0.5).append("\nB.y=").append(camBy).append("\nB.z=").append(camBz + 0.5).append("\nB.yaw=-45\nB.pitch=16\n");
			p.append("B.city=").append(bx0).append(',').append(bz0).append(',').append(CITY * 16).append('\n');
			p.append("C.x=").append(ax + 0.5).append("\nC.y=200\nC.z=").append(az + 0.5).append("\nC.blocks=").append(FLY_BLOCKS).append('\n');
			return p.toString();
		});
		try {
			Files.writeString(Bench.OUT.resolve("scenes.properties"), props);
		} catch (java.io.IOException e) {
			throw new RuntimeException(e);
		}
		Bench.note("scenes: " + props.replace('\n', ' '));
		// tiles: the flight corridor (it starts at scene A) and the square around scene B's camera
		addTiles((ax >> 4) - MARGIN, (az >> 4) - MARGIN, ((ax + FLY_BLOCKS) >> 4) + MARGIN, (az >> 4) + MARGIN);
		// scene A is also measured at render distance 32: the rest of its 67 x 67 chunk square
		int a32 = 33, acx = ax >> 4, acz = az >> 4;
		addTiles(acx - a32, acz - a32, acx + a32, acz - MARGIN - 1);
		addTiles(acx - a32, acz + MARGIN + 1, acx + a32, acz + a32);
		addTiles(acx - a32, acz - MARGIN, acx - MARGIN - 1, acz + MARGIN);
		int cbx = (bx0 - 6) >> 4, cbz = (bz0 - 6) >> 4;
		addTiles(cbx - MARGIN, cbz - MARGIN, cbx + MARGIN, cbz + MARGIN);
		Bench.note("pregen: " + tiles.size() + " tiles");
	}

	private static void addTiles(int x0, int z0, int x1, int z1) {
		for (int x = x0; x <= x1; x += 16) {
			for (int z = z0; z <= z1; z += 16) {
				tiles.add(new int[]{x, z, Math.min(x + 15, x1), Math.min(z + 15, z1)});
			}
		}
	}

	private static void palettes(ServerLevel lv, List<BlockState> palette, List<BlockState> cubes) {
		for (Block b : BuiltInRegistries.BLOCK) {
			BlockState s = b.defaultBlockState();
			String id = BuiltInRegistries.BLOCK.getKey(b).getPath();
			if (s.isAir() || s.getRenderShape() != RenderShape.MODEL || s.hasBlockEntity() || !s.getFluidState().isEmpty() || b instanceof FallingBlock
				|| !b.isEnabled(lv.enabledFeatures())) {
				continue;
			}
			if (id.contains("portal") || id.contains("command") || id.contains("structure") || id.contains("jigsaw") || id.contains("fire")
				|| id.contains("test") || id.equals("tnt") || id.contains("scaffolding") || id.contains("dripstone") || id.contains("barrier")
				|| id.contains("light")) {
				continue;
			}
			palette.add(s);
			if (s.isSolidRender() && s.isCollisionShapeFullBlock(lv, BlockPos.ZERO) && (id.contains("planks") || id.contains("bricks") || id.contains("concrete")
				|| id.contains("terracotta") || id.contains("copper") || id.contains("deepslate") || id.contains("quartz"))) {
				cubes.add(s);
			}
		}
	}

	private static Block[] clear;

	private static Block[] clear() {
		if (clear == null) {
			String[] ids = {"glass", "tinted_glass", "ice", "slime_block", "honey_block", "white_stained_glass", "orange_stained_glass",
				"magenta_stained_glass", "light_blue_stained_glass", "yellow_stained_glass", "lime_stained_glass", "pink_stained_glass", "cyan_stained_glass",
				"purple_stained_glass", "blue_stained_glass", "green_stained_glass", "red_stained_glass"};
			clear = new Block[ids.length];
			for (int i = 0; i < ids.length; i++) {
				clear[i] = BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(ids[i]));
				if (clear[i] == Blocks.AIR) {
					throw new IllegalStateException("no block " + ids[i]);
				}
			}
		}
		return clear;
	}

	/** One 12 x 12 plot in the middle of its chunk, standing in the sea; five kinds, chosen by the plot's own seed. */
	private static int plot(ServerLevel lv, int px, int pz, List<BlockState> palette, List<BlockState> cubes) {
		Random r = new Random(SEED * 31 + px * 341873128712L + pz * 132897987541L);
		int x0 = bx0 + px * 16 + 2, z0 = bz0 + pz * 16 + 2, y0 = sea;   // y0 - 1 is the water surface
		List<BlockPos> placed = new ArrayList<>();
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		// clear whatever stands above the sea in this chunk, then the floor
		for (int x = x0 - 2; x < x0 + 14; x++) {
			for (int z = z0 - 2; z < z0 + 14; z++) {
				int top = lv.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
				for (int y = y0; y <= top; y++) {
					lv.setBlock(p.set(x, y, z), Blocks.AIR.defaultBlockState(), SET);
				}
			}
		}
		BlockState floor = cubes.get(r.nextInt(cubes.size()));
		for (int x = 0; x < 12; x++) {
			for (int z = 0; z < 12; z++) {
				lv.setBlock(p.set(x0 + x, y0 - 1, z0 + z), floor, SET);
			}
		}
		int kind = Math.floorMod(px * 3 + pz * 2 + r.nextInt(2), 5);
		int h = 10 + r.nextInt(28);
		switch (kind) {
			case 0 -> {   // lattice of every kind of model block, half of the cells empty
				BlockState[] sub = new BlockState[12];
				for (int i = 0; i < sub.length; i++) {
					sub[i] = palette.get(r.nextInt(palette.size()));
				}
				for (int y = 0; y < h; y++) {
					for (int x = 0; x < 12; x++) {
						for (int z = 0; z < 12; z++) {
							if (r.nextInt(100) < 50) {
								BlockPos q = new BlockPos(x0 + x, y0 + y, z0 + z);
								lv.setBlock(q, sub[r.nextInt(sub.length)], SET);
								placed.add(q);
							}
						}
					}
				}
			}
			case 1 -> {   // a house: cube walls, pane windows, slab floors, a few random blocks as furniture
				BlockState wall = cubes.get(r.nextInt(cubes.size())), wall2 = cubes.get(r.nextInt(cubes.size()));
				BlockState pane = Blocks.GLASS_PANE.defaultBlockState(), slab = Blocks.OAK_SLAB.defaultBlockState();
				for (int y = 0; y < h; y++) {
					for (int x = 0; x < 12; x++) {
						for (int z = 0; z < 12; z++) {
							boolean edge = x == 0 || z == 0 || x == 11 || z == 11;
							BlockPos q = new BlockPos(x0 + x, y0 + y, z0 + z);
							if (edge) {
								boolean window = y % 4 >= 1 && y % 4 <= 2 && (x + z) % 3 != 0;
								lv.setBlock(q, window ? pane : (y % 4 == 3 ? wall2 : wall), SET);
								placed.add(q);
							} else if (y % 4 == 3) {
								lv.setBlock(q, slab, SET);
							} else if (y % 4 == 0 && r.nextInt(100) < 12) {
								lv.setBlock(q, palette.get(r.nextInt(palette.size())), SET);
								placed.add(q);
							}
						}
					}
				}
			}
			case 2 -> {   // a water tower: four wall posts, a basin on top that overflows on all sides
				BlockState post = Blocks.STONE_BRICK_WALL.defaultBlockState(), stone = Blocks.STONE_BRICKS.defaultBlockState();
				for (int y = 0; y < h; y++) {
					for (int[] c : new int[][]{{2, 2}, {2, 9}, {9, 2}, {9, 9}}) {
						BlockPos q = new BlockPos(x0 + c[0], y0 + y, z0 + c[1]);
						lv.setBlock(q, post, SET);
						placed.add(q);
					}
				}
				for (int x = 1; x <= 10; x++) {
					for (int z = 1; z <= 10; z++) {
						lv.setBlock(p.set(x0 + x, y0 + h, z0 + z), stone, SET);
					}
				}
				for (int x = 2; x <= 9; x++) {
					for (int z = 2; z <= 9; z++) {
						lv.setBlock(p.set(x0 + x, y0 + h + 1, z0 + z), Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
					}
				}
			}
			case 3 -> {   // a lava bowl behind tinted glass, with a lava fall from a basalt pillar
				for (int x = 0; x < 12; x++) {
					for (int z = 0; z < 12; z++) {
						boolean edge = x == 0 || z == 0 || x == 11 || z == 11;
						lv.setBlock(p.set(x0 + x, y0 - 1, z0 + z), Blocks.OBSIDIAN.defaultBlockState(), SET);
						if (edge) {
							lv.setBlock(p.set(x0 + x, y0, z0 + z), Blocks.TINTED_GLASS.defaultBlockState(), SET);
							lv.setBlock(p.set(x0 + x, y0 + 1, z0 + z), Blocks.TINTED_GLASS.defaultBlockState(), SET);
						}
					}
				}
				int ph = 8 + r.nextInt(10);
				for (int y = 0; y < ph; y++) {
					lv.setBlock(p.set(x0 + 5, y0 + y, z0 + 5), Blocks.BASALT.defaultBlockState(), SET);
				}
				for (int x = 1; x <= 10; x++) {
					for (int z = 1; z <= 10; z++) {
						if (x != 5 || z != 5) {
							lv.setBlock(p.set(x0 + x, y0, z0 + z), Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
						}
					}
				}
				lv.setBlock(p.set(x0 + 5, y0 + ph, z0 + 5), Blocks.LAVA.defaultBlockState(), Block.UPDATE_ALL);
			}
			default -> {   // translucent blocks in a 3D checker pattern
				for (int y = 0; y < h; y++) {
					for (int x = 0; x < 12; x++) {
						for (int z = 0; z < 12; z++) {
							if (((x + y + z) & 1) == 0) {
								lv.setBlock(p.set(x0 + x, y0 + y, z0 + z), clear()[r.nextInt(clear().length)].defaultBlockState(), SET);
							}
						}
					}
				}
			}
		}
		// fences, walls and panes join their neighbours (a block that could not stand there keeps its unconnected form)
		for (BlockPos q : placed) {
			BlockState cur = lv.getBlockState(q);
			BlockState joined = Block.updateFromNeighbourShapes(cur, lv, q);
			if (!joined.isAir() && joined != cur && joined.getFluidState().isEmpty()) {
				lv.setBlock(q, joined, SET);
			}
		}
		return placed.size();
	}
}
