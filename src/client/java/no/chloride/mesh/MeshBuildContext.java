package no.chloride.mesh;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.Features;
import no.chloride.core.LightOverlay;
import no.chloride.core.MeshContext;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshTarget;
import no.chloride.core.QuadData;
import no.chloride.mesh.ModelCache.PartInfo;
import no.chloride.mesh.ModelCache.StateInfo;
import no.chloride.mesh.mixin.RenderSectionRegionAccessor;
import no.chloride.mesh.mixin.SectionCopyAccessor;
import org.jspecify.annotations.Nullable;

/**
 * One builder thread's working memory, and the mesher itself.
 *
 * <p>A section is built from a snapshot: the block states of the section and one cell around it are copied into a flat
 * array once, and light and shade values are filled into flat arrays the first time they are asked for. From then on a
 * neighbour is an array index away, with no positions to allocate and no maps to search. Plain vanilla models are lit
 * and tinted right here, with the same arithmetic as the installed renderer (Fabric's), so the picture is the same to
 * the bit; every other model is handed to that renderer. Everything here is reused from section to section.
 */
final class MeshBuildContext implements MeshContext {
	private static final Direction[] DIRECTIONS = Direction.values();
	private static final int FULL_BRIGHT = 15728880;
	private static final int CULL_CACHE = 2048;
	/** The four side neighbours whose light a face mixes, by face (down, up, north, south, west, east). */
	private static final int[][] SIDES = {{4, 5, 2, 3}, {5, 4, 2, 3}, {1, 0, 5, 4}, {4, 5, 0, 1}, {1, 0, 2, 3}, {0, 1, 2, 3}};

	final ModelCache models = new ModelCache();
	final QuadSink sink = new QuadSink();
	final BiomeBlend blend = new BiomeBlend();
	final MeshView view = new MeshView(this);
	final QuadData quad = new QuadData();
	final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	private final Connectivity connectivity = new Connectivity();
	private final FluidPath fluids = new FluidPath(this);
	private final FrapiPath frapi = new FrapiPath(this);
	private final BlockPos.MutableBlockPos scratchPos = new BlockPos.MutableBlockPos();
	private final RandomSource random = RandomSource.createThreadLocalInstance(0L);
	private final ArrayList<BlockStateModelPart> partScratch = new ArrayList<>();
	private final ArrayList<BlockEntity> blockEntities = new ArrayList<>();

	// The snapshot.
	final BlockState[] states = new BlockState[Win.SIZE];
	private final int[] rawLight = new int[Win.SIZE];
	private final float[] shade = new float[Win.SIZE];
	private final DataLayer[] blockLayers = new DataLayer[27], skyLayers = new DataLayer[27];
	private final boolean[] layersRead = new boolean[27];

	// What the section is built with; set by the host from the section compiler, else read from the game.
	private boolean configured;
	private boolean ambientOcclusion;
	private boolean cutoutLeaves;
	private BlockStateModelSet blockModels;
	private FluidStateModelSet fluidModels;
	private BlockColors blockColors;
	private int epoch = -1;

	// The section being built.
	RenderSectionRegion region;
	private int ox, oy, oz;
	private int sectionX, sectionY, sectionZ;
	private final float[] faceShade = new float[6];
	private LayerLightEventListener blockLight, skyLight;
	private @Nullable LightOverlay overlay;
	private ChlorideConfig.Mode grassMode = ChlorideConfig.Mode.OFF;
	private boolean dirtPath;
	private boolean snowOn;
	private long[] animated = new long[4];
	private boolean anyAnimated;
	private int flags;
	private int modelBlocks, fallbackBlocks;

	// The block being drawn.
	private BlockState curState;
	private StateInfo curInfo;
	private int curCell;
	private int fullBlock;
	private int cullKnown, cullHidden;
	private int tintKnown;
	private final int[] tintValue = new int[32];
	private boolean grassTintKnown;
	private int grassTint;
	private long faceKnownLow, faceKnownHigh;
	private final float[] faceAo = new float[72 * 4];
	private final int[] faceLight = new int[72 * 4];
	private final float[] ao = new float[4];
	private final int[] light = new int[4];
	private float offX, offY, offZ;

	// Which faces hide which, for the pairs of shapes vanilla has to compare.
	private final BlockState[] cullA = new BlockState[CULL_CACHE], cullB = new BlockState[CULL_CACHE];
	private final byte[] cullFace = new byte[CULL_CACHE];
	private final boolean[] cullResult = new boolean[CULL_CACHE];

	/** The host passes on what the section compiler was created with. Valid for the next build only. */
	void configure(boolean ambientOcclusion, boolean cutoutLeaves, BlockStateModelSet blockModels, FluidStateModelSet fluidModels, BlockColors blockColors) {
		this.ambientOcclusion = ambientOcclusion;
		this.cutoutLeaves = cutoutLeaves;
		this.blockModels = blockModels;
		this.fluidModels = fluidModels;
		this.blockColors = blockColors;
		this.configured = true;
	}

	List<BlockEntity> blockEntities() {
		return blockEntities;
	}

	int modelBlocks() {
		return modelBlocks;
	}

	int fallbackBlocks() {
		return fallbackBlocks;
	}

	@Override
	public void close() {
		sink.free();
		release();
	}

	/** Lets go of the world between sections. */
	private void release() {
		region = null;
		blockLight = null;
		skyLight = null;
		overlay = null;
		curState = null;
		curInfo = null;
		blend.end();
		Arrays.fill(blockLayers, null);
		Arrays.fill(skyLayers, null);
		blockModels = null;
		fluidModels = null;
		blockColors = null;
		configured = false;
	}

	/** Builds one section into the target. Returns null to leave the section to vanilla. May throw; the caller catches. */
	@Nullable MeshMeta build(SectionPos sectionPos, RenderSectionRegion region, MeshTarget target, Features features) {
		try {
			return buildSection(sectionPos, region, target, features);
		} finally {
			release();
		}
	}

	private @Nullable MeshMeta buildSection(SectionPos sectionPos, RenderSectionRegion region, MeshTarget target, Features features) {
		RenderSectionRegionAccessor access = (RenderSectionRegionAccessor) region;
		sectionX = sectionPos.x();
		sectionY = sectionPos.y();
		sectionZ = sectionPos.z();
		if (access.chloride$minSectionX() != sectionX - 1 || access.chloride$minSectionY() != sectionY - 1 || access.chloride$minSectionZ() != sectionZ - 1) {
			return null;
		}
		SectionCopy[] copies = access.chloride$sections();
		if (copies.length != 27 || !snapshot(copies)) {
			return null;
		}
		this.region = region;
		ox = sectionPos.minBlockX();
		oy = sectionPos.minBlockY();
		oz = sectionPos.minBlockZ();
		blockEntities.clear();
		modelBlocks = 0;
		fallbackBlocks = 0;
		MeshMeta meta = new MeshMeta();
		if (((SectionCopyAccessor) copies[13]).chloride$section() == null) {
			meta.connectivity = Connectivity.ALL;
			return meta;
		}

		Minecraft minecraft = Minecraft.getInstance();
		if (!configured) {
			ambientOcclusion = minecraft.options.ambientOcclusion().get();
			cutoutLeaves = minecraft.options.cutoutLeaves().get();
			blockModels = minecraft.getModelManager().getBlockStateModelSet();
			fluidModels = minecraft.getModelManager().getFluidStateModelSet();
			blockColors = minecraft.getBlockColors();
		}
		int now = MeshModule.epoch();
		if (epoch != now) {
			epoch = now;
			fluids.reset();
			frapi.reset();
		}
		models.configure(blockModels, blockColors, cutoutLeaves, now);
		fluids.configure(fluidModels);
		frapi.configure(ambientOcclusion, blockColors);

		ClientLevel level = access.chloride$level();
		Arrays.fill(rawLight, -1);
		Arrays.fill(shade, Float.NaN);
		Arrays.fill(layersRead, false);
		blockLight = region.getLightEngine().getLayerListener(LightLayer.BLOCK);
		skyLight = region.getLightEngine().getLayerListener(LightLayer.SKY);
		LightOverlay lights = Chloride.lights();
		overlay = lights.active() ? lights : null;
		CardinalLighting cardinal = region.cardinalLighting();
		for (int f = 0; f < 6; f++) {
			faceShade[f] = cardinal.byFace(DIRECTIONS[f]);
		}
		blend.begin(level, ox, oy, oz, minecraft.options.biomeBlendRadius().get());
		ChlorideConfig config = ChlorideConfig.get();
		grassMode = features.on(Feature.BETTER_GRASS) ? config.quality.betterGrass : ChlorideConfig.Mode.OFF;
		dirtPath = config.quality.betterGrassDirtPath;
		snowOn = features.on(Feature.BETTER_SNOW) && config.quality.betterSnow;
		sink.begin(target.format());
		connectivity.begin();
		flags = 0;
		if (anyAnimated) {
			Arrays.fill(animated, 0L);
			anyAnimated = false;
		}

		BlockState[] states = this.states;
		for (int lz = 0; lz < 16; lz++) {
			for (int ly = 0; ly < 16; ly++) {
				int cell = Win.index(0, ly, lz);
				for (int lx = 0; lx < 16; lx++, cell++) {
					BlockState state = states[cell];
					if (state.isAir()) {
						continue;
					}
					if (state.isSolidRender()) {
						connectivity.setOpaque(lx, ly, lz);
					}
					pos.set(ox + lx, oy + ly, oz + lz);
					if (state.hasBlockEntity()) {
						BlockEntity blockEntity = region.getBlockEntity(pos);
						if (blockEntity != null) {
							blockEntities.add(blockEntity);
						}
					}
					FluidState fluid = state.getFluidState();
					if (!fluid.isEmpty()) {
						fluids.tesselate(state, fluid, cell);
					}
					StateInfo info = models.get(state);
					if (info.kind != ModelCache.NONE) {
						draw(info, lx, ly, lz, cell);
					}
					if (snowOn && info.catchesSnow) {
						betterSnow(lx, ly, lz, cell);
					}
				}
			}
		}

		meta.connectivity = connectivity.resolve();
		if (!blockEntities.isEmpty()) {
			flags |= MeshMeta.HAS_BLOCK_ENTITIES;
		}
		if (anyAnimated) {
			int words = animated.length;
			while (words > 0 && animated[words - 1] == 0L) {
				words--;
			}
			meta.animatedSprites = Arrays.copyOf(animated, words);
		}
		// Last, so that nothing is reserved in the target unless the section is complete.
		sink.finish(target, meta);
		if (meta.totalQuads(ChunkSectionLayer.TRANSLUCENT) > 0) {
			flags |= MeshMeta.HAS_TRANSLUCENT;
		}
		meta.flags = flags;
		return meta;
	}

	// ---------------------------------------------------------------- the snapshot

	/** Copies the block states of the section and one cell around it. False in debug worlds, whose states are made up per position. */
	private boolean snapshot(SectionCopy[] copies) {
		BlockState air = Blocks.AIR.defaultBlockState();
		BlockState[] states = this.states;
		for (int sy = 0; sy < 3; sy++) {
			int y0 = sy == 0 ? -1 : (sy == 1 ? 0 : 16), y1 = sy == 1 ? 15 : y0;
			for (int sz = 0; sz < 3; sz++) {
				int z0 = sz == 0 ? -1 : (sz == 1 ? 0 : 16), z1 = sz == 1 ? 15 : z0;
				for (int sx = 0; sx < 3; sx++) {
					int x0 = sx == 0 ? -1 : (sx == 1 ? 0 : 16), x1 = sx == 1 ? 15 : x0;
					SectionCopyAccessor copy = (SectionCopyAccessor) copies[sx + sy * 3 + sz * 9];
					if (copy.chloride$debug()) {
						return false;
					}
					PalettedContainer<BlockState> section = copy.chloride$section();
					for (int ly = y0; ly <= y1; ly++) {
						for (int lz = z0; lz <= z1; lz++) {
							int cell = Win.index(x0, ly, lz);
							if (section == null) {
								for (int lx = x0; lx <= x1; lx++) {
									states[cell++] = air;
								}
							} else {
								for (int lx = x0; lx <= x1; lx++) {
									states[cell++] = section.get(lx & 15, ly & 15, lz & 15);
								}
							}
						}
					}
				}
			}
		}
		return true;
	}

	/** The snapshot cell of a world position, or -1 when it lies outside the snapshot. */
	int cellOf(int x, int y, int z) {
		int cx = x - ox + 1, cy = y - oy + 1, cz = z - oz + 1;
		if ((cx | cy | cz) < 0 || cx >= Win.W || cy >= Win.W || cz >= Win.W) {
			return -1;
		}
		return (cy * Win.W + cz) * Win.W + cx;
	}

	boolean inSection(int x, int y, int z) {
		return ((x - ox) | (y - oy) | (z - oz)) >= 0 && x - ox < 16 && y - oy < 16 && z - oz < 16;
	}

	/** Block and sky light of a cell, packed as vanilla packs them, read from the light engine the first time. */
	int rawLight(int cell) {
		int raw = rawLight[cell];
		return raw != -1 ? raw : readLight(cell);
	}

	private int readLight(int cell) {
		int cx = cell % Win.W, cz = cell / Win.W % Win.W, cy = cell / Win.DY;
		int sx = cx == 0 ? 0 : (cx == 17 ? 2 : 1), sy = cy == 0 ? 0 : (cy == 17 ? 2 : 1), sz = cz == 0 ? 0 : (cz == 17 ? 2 : 1);
		int s = sx + sy * 3 + sz * 9;
		if (!layersRead[s]) {
			layersRead[s] = true;
			SectionPos section = SectionPos.of(sectionX + sx - 1, sectionY + sy - 1, sectionZ + sz - 1);
			blockLayers[s] = blockLight.getDataLayerData(section);
			skyLayers[s] = skyLight.getDataLayerData(section);
		}
		int x = ox + cx - 1, y = oy + cy - 1, z = oz + cz - 1;
		DataLayer blockLayer = blockLayers[s], skyLayer = skyLayers[s];
		int block = blockLayer != null ? blockLayer.get(x & 15, y & 15, z & 15) : blockLight.getLightValue(scratchPos.set(x, y, z));
		int sky = skyLayer != null ? skyLayer.get(x & 15, y & 15, z & 15) : skyLight.getLightValue(scratchPos.set(x, y, z));
		if (overlay != null) {
			block = Math.max(block, overlay.blockLight(x, y, z));
		}
		int raw = block << 4 | sky << 20;
		rawLight[cell] = raw;
		return raw;
	}

	/** The light a block of the given state shows at a cell: full when it glows, at least its own emission otherwise. */
	int lightAt(BlockState state, int cell) {
		if (state.emissiveRendering()) {
			return FULL_BRIGHT;
		}
		int raw = rawLight[cell];
		if (raw == -1) {
			raw = readLight(cell);
		}
		int emission = state.getLightEmission();
		return (raw >> 4 & 15) < emission ? (raw & 0xFF0000 | emission << 4) : raw;
	}

	/** How much the block in a cell darkens the corners around it. */
	private float shadeAt(int cell) {
		float s = shade[cell];
		if (s != s) {
			int cx = cell % Win.W, cz = cell / Win.W % Win.W, cy = cell / Win.DY;
			s = states[cell].getShadeBrightness(view, scratchPos.set(ox + cx - 1, oy + cy - 1, oz + cz - 1));
			shade[cell] = s;
		}
		return s;
	}

	void markAnimated(int id) {
		if (id < 0) {
			return;
		}
		int word = id >>> 6;
		if (word >= animated.length) {
			animated = Arrays.copyOf(animated, Math.max(word + 1, animated.length * 2));
		}
		animated[word] |= 1L << id;
		anyAnimated = true;
	}

	// ---------------------------------------------------------------- blocks

	private void beginBlock(StateInfo info, int cell) {
		curInfo = info;
		curState = info.state;
		curCell = cell;
		fullBlock = -1;
		cullKnown = 0;
		cullHidden = 0;
		tintKnown = 0;
		grassTintKnown = false;
		faceKnownLow = 0L;
		faceKnownHigh = 0L;
	}

	private void draw(StateInfo info, int lx, int ly, int lz, int cell) {
		beginBlock(info, cell);
		modelBlocks++;
		boolean grass = grassMode != ChlorideConfig.Mode.OFF && info.grass != null && (info.grass.option() == null || dirtPath);
		if (info.kind == ModelCache.FRAPI) {
			fallbackBlocks++;
			flags |= MeshMeta.HAS_CUSTOM_MODELS;
			frapi.draw(info, lx, ly, lz, grass);
			return;
		}
		if (info.hasOffset) {
			Vec3 offset = info.state.getOffset(pos);
			offX = (float) (lx + offset.x);
			offY = (float) (ly + offset.y);
			offZ = (float) (lz + offset.z);
		} else {
			offX = lx;
			offY = ly;
			offZ = lz;
		}
		boolean smooth = ambientOcclusion && curState.getLightEmission() == 0;
		if (info.kind == ModelCache.STATIC) {
			for (PartInfo part : info.parts) {
				drawPart(info, part, smooth, grass);
			}
		} else {
			random.setSeed(curState.getSeed(pos));
			ArrayList<BlockStateModelPart> parts = partScratch;
			parts.clear();
			info.model.collectParts(random, parts);
			for (int i = 0, n = parts.size(); i < n; i++) {
				drawPart(info, models.part(parts.get(i)), smooth, grass);
			}
			parts.clear();
		}
	}

	private void drawPart(StateInfo info, PartInfo part, boolean smooth, boolean grass) {
		boolean partSmooth = smooth && part.ambientOcclusion;
		for (int f = 0; f < 7; f++) {
			QuadInfo[] quads = part.faces[f];
			if (f < 6) {
				if (quads.length == 0 || hidden(f)) {
					continue;
				}
				if (grass && f >= 2 && grassCovers(info, f)) {
					quads = info.covered(part)[f - 2];
				}
			}
			for (QuadInfo q : quads) {
				emit(q, f, partSmooth);
			}
		}
	}

	/** Whether Better Grass covers a side face (2..5) of the block being drawn. */
	boolean grassCovers(StateInfo info, int face) {
		if (grassMode == ChlorideConfig.Mode.FAST) {
			return true;
		}
		int beside = curCell + Win.STEP[face];
		BlockState below = states[beside - Win.DY];
		boolean sameKind = below.getBlock() == info.state.getBlock();
		if (!info.snowy) {
			return BetterGrass.covers(grassMode, false, sameKind, false, false);
		}
		boolean snowBelow = (sameKind && BetterGrass.isSnowy(below)) || models.get(below).snow;
		return BetterGrass.covers(grassMode, true, sameKind, snowBelow, models.get(states[beside]).snow);
	}

	/** The biome's grass colour at the block being drawn. */
	int grassTint() {
		if (!grassTintKnown) {
			grassTint = view.getBlockTint(pos, BiomeColors.GRASS_COLOR_RESOLVER);
			grassTintKnown = true;
		}
		return grassTint;
	}

	/** Better Snow: a single snow layer drawn in the cell of a plant, fence or wall that stands on solid ground beside snow. */
	private void betterSnow(int lx, int ly, int lz, int cell) {
		if (!BetterSnow.carriesSnow(states[cell - Win.DY])) {
			return;
		}
		if (!(models.get(states[cell - Win.DX]).snow || models.get(states[cell + Win.DX]).snow || models.get(states[cell - Win.DZ]).snow
				|| models.get(states[cell + Win.DZ]).snow)) {
			return;
		}
		StateInfo snow = models.snowLayer();
		if (snow.kind == ModelCache.STATIC || snow.kind == ModelCache.DYNAMIC) {
			draw(snow, lx, ly, lz, cell);
			modelBlocks--;
		}
	}

	/** Whether the neighbour on a side hides the faces on that side; found once per block and side. */
	private boolean hidden(int face) {
		int bit = 1 << face;
		if ((cullKnown & bit) == 0) {
			cullKnown |= bit;
			if (!shouldRender(curState, states[curCell + Win.STEP[face]], face)) {
				cullHidden |= bit;
			}
		}
		return (cullHidden & bit) != 0;
	}

	/** Vanilla's face test. Its cheap answers are found here; where two shapes must be compared, vanilla's answer is remembered. */
	private boolean shouldRender(BlockState state, BlockState neighbour, int face) {
		Direction direction = DIRECTIONS[face];
		VoxelShape occluder = neighbour.getFaceOcclusionShape(DIRECTIONS[face ^ 1]);
		if (occluder == Shapes.block()) {
			return false;
		}
		if (state.skipRendering(neighbour, direction)) {
			return false;
		}
		if (occluder == Shapes.empty() || state.getFaceOcclusionShape(direction) == Shapes.empty()) {
			return true;
		}
		int hash = (System.identityHashCode(state) * 31 + System.identityHashCode(neighbour)) * 7 + face;
		int slot = (hash ^ hash >>> 15) & (CULL_CACHE - 1);
		if (cullA[slot] == state && cullB[slot] == neighbour && cullFace[slot] == face) {
			return cullResult[slot];
		}
		boolean result = Block.shouldRenderFace(state, neighbour, direction);
		cullA[slot] = state;
		cullB[slot] = neighbour;
		cullFace[slot] = (byte) face;
		cullResult[slot] = result;
		return result;
	}

	private boolean fullBlock() {
		if (fullBlock < 0) {
			fullBlock = curState.isCollisionShapeFullBlock(view, pos) ? 1 : 0;
		}
		return fullBlock == 1;
	}

	private int tint(int index) {
		if (index == QuadInfo.TINT_GRASS) {
			return grassTint();
		}
		List<BlockTintSource> sources = curInfo.tints;
		if (index < 0 || index >= sources.size()) {
			return -1;
		}
		if (index >= 32) {
			return sources.get(index).colorInWorld(curState, view, pos);
		}
		int bit = 1 << index;
		if ((tintKnown & bit) == 0) {
			tintKnown |= bit;
			tintValue[index] = sources.get(index).colorInWorld(curState, view, pos);
		}
		return tintValue[index];
	}

	// ---------------------------------------------------------------- one quad: light, tint, output

	private void emit(QuadInfo q, int cullFace, boolean smooth) {
		QuadData out = quad;
		int[] color = out.color, lightOut = out.light;
		if (smooth) {
			smoothLight(q);
			for (int i = 0; i < 4; i++) {
				color[i] = ARGB.scaleRGB(-1, ao[i]);
				lightOut[i] = q.emissive ? FULL_BRIGHT : smoothMax(q.baseLight, light[i]);
			}
		} else {
			int l;
			if (q.emissive) {
				l = FULL_BRIGHT;
			} else {
				int cell;
				if (cullFace < 6) {
					cell = curCell + Win.STEP[cullFace];
				} else if ((q.flags & QuadInfo.ON_FACE) != 0 || ((q.flags & QuadInfo.AXIS_ALIGNED) != 0 && fullBlock())) {
					cell = curCell + Win.STEP[q.lightFace];
				} else {
					cell = curCell;
				}
				l = smoothMax(q.baseLight, lightAt(curState, cell));
			}
			float brightness = faceShade[q.shadeFace];
			int c = brightness != 1.0F ? ARGB.scaleRGB(-1, brightness) : -1;
			for (int i = 0; i < 4; i++) {
				color[i] = c;
				lightOut[i] = l;
			}
		}
		if (q.tintIndex != -1) {
			int tint = tint(q.tintIndex);
			for (int i = 0; i < 4; i++) {
				color[i] = ARGB.multiply(color[i], tint);
			}
		}
		float ox = offX, oy = offY, oz = offZ;
		for (int i = 0; i < 4; i++) {
			out.x[i] = q.x[i] + ox;
			out.y[i] = q.y[i] + oy;
			out.z[i] = q.z[i] + oz;
			out.u[i] = q.u[i];
			out.v[i] = q.v[i];
		}
		out.layer = curInfo.forceOpaque ? ChunkSectionLayer.SOLID : q.layer;
		out.face = q.bucket;
		sink.put(out);
		if (q.animatedId >= 0) {
			markAnimated(q.animatedId);
		}
	}

	private static int smoothMax(int a, int b) {
		return Math.max(a & 0xFF, b & 0xFF) | Math.max(a >> 16 & 0xFF, b >> 16 & 0xFF) << 16;
	}

	/** Fills {@link #ao} and {@link #light} for the quad's four vertices from the light of the face it belongs to. */
	private void smoothLight(QuadInfo q) {
		int lightFace = q.lightFace;
		boolean onFace = (q.flags & QuadInfo.ON_FACE) != 0 || ((q.flags & QuadInfo.AXIS_ALIGNED) != 0 && fullBlock());
		int face = q.shadeFace + lightFace * 6 + (onFace ? 36 : 0);
		boolean known = face < 64 ? (faceKnownLow & 1L << face) != 0 : (faceKnownHigh & 1L << (face - 64)) != 0;
		if (!known) {
			if (face < 64) {
				faceKnownLow |= 1L << face;
			} else {
				faceKnownHigh |= 1L << (face - 64);
			}
			lightFace(face, lightFace, onFace, q.shadeFace);
		}
		int base = face * 4;
		int[] map = q.cubicMap;
		if (map != null) {
			for (int k = 0; k < 4; k++) {
				int vertex = map[k];
				ao[vertex] = faceAo[base + k];
				light[vertex] = faceLight[base + k];
			}
			return;
		}
		float a0 = faceAo[base], a1 = faceAo[base + 1], a2 = faceAo[base + 2], a3 = faceAo[base + 3];
		int l0 = faceLight[base], l1 = faceLight[base + 1], l2 = faceLight[base + 2], l3 = faceLight[base + 3];
		int b0 = l0 & 0xFFFF, b1 = l1 & 0xFFFF, b2 = l2 & 0xFFFF, b3 = l3 & 0xFFFF;
		int s0 = l0 >>> 16 & 0xFFFF, s1 = l1 >>> 16 & 0xFFFF, s2 = l2 >>> 16 & 0xFFFF, s3 = l3 >>> 16 & 0xFFFF;
		float[] w = q.weights;
		for (int i = 0; i < 4; i++) {
			int o = i * 4;
			float w0 = w[o], w1 = w[o + 1], w2 = w[o + 2], w3 = w[o + 3];
			int sky = (int) (s0 * w0 + s1 * w1 + s2 * w2 + s3 * w3) & 0xFF;
			int block = (int) (b0 * w0 + b1 * w1 + b2 * w2 + b3 * w3) & 0xFF;
			light[i] = sky << 16 | block;
			ao[i] = a0 * w0 + a1 * w1 + a2 * w2 + a3 * w3;
		}
	}

	/**
	 * The light and shade of one face of the block being drawn, at the face's four corners: each corner mixes the two
	 * side neighbours it touches, the diagonal neighbour between them and the cell in front. {@code onFace} says
	 * whether the samples are taken in front of the block (a quad on the block's surface) or inside its own cell.
	 */
	private void lightFace(int slot, int face, boolean onFace, int shadeFace) {
		BlockState[] states = this.states;
		int centre = curCell;
		int base = onFace ? centre + Win.STEP[face] : centre;
		int[] sides = SIDES[face];
		int step0 = Win.STEP[sides[0]], step1 = Win.STEP[sides[1]], step2 = Win.STEP[sides[2]], step3 = Win.STEP[sides[3]];

		int cell = base + step0;
		BlockState state = states[cell];
		int light0 = lightAt(state, cell);
		float ao0 = shadeAt(cell);
		boolean clear0 = state.isLightPermeable();
		cell = base + step1;
		state = states[cell];
		int light1 = lightAt(state, cell);
		float ao1 = shadeAt(cell);
		boolean clear1 = state.isLightPermeable();
		cell = base + step2;
		state = states[cell];
		int light2 = lightAt(state, cell);
		float ao2 = shadeAt(cell);
		boolean clear2 = state.isLightPermeable();
		cell = base + step3;
		state = states[cell];
		int light3 = lightAt(state, cell);
		float ao3 = shadeAt(cell);
		boolean clear3 = state.isLightPermeable();

		int cornerLight0, cornerLight1, cornerLight2, cornerLight3;
		float cornerAo0, cornerAo1, cornerAo2, cornerAo3;
		boolean cornerClear0, cornerClear1, cornerClear2, cornerClear3;
		if (!clear2 && !clear0) {
			cornerAo0 = ao0;
			cornerLight0 = light0;
			cornerClear0 = false;
		} else {
			cell = base + step0 + step2;
			state = states[cell];
			cornerAo0 = shadeAt(cell);
			cornerLight0 = lightAt(state, cell);
			cornerClear0 = state.isLightPermeable();
		}
		if (!clear3 && !clear0) {
			cornerAo1 = ao0;
			cornerLight1 = light0;
			cornerClear1 = false;
		} else {
			cell = base + step0 + step3;
			state = states[cell];
			cornerAo1 = shadeAt(cell);
			cornerLight1 = lightAt(state, cell);
			cornerClear1 = state.isLightPermeable();
		}
		if (!clear2 && !clear1) {
			cornerAo2 = ao1;
			cornerLight2 = light1;
			cornerClear2 = false;
		} else {
			cell = base + step1 + step2;
			state = states[cell];
			cornerAo2 = shadeAt(cell);
			cornerLight2 = lightAt(state, cell);
			cornerClear2 = state.isLightPermeable();
		}
		if (!clear3 && !clear1) {
			cornerAo3 = ao1;
			cornerLight3 = light1;
			cornerClear3 = false;
		} else {
			cell = base + step1 + step3;
			state = states[cell];
			cornerAo3 = shadeAt(cell);
			cornerLight3 = lightAt(state, cell);
			cornerClear3 = state.isLightPermeable();
		}

		int front = centre + Win.STEP[face];
		BlockState frontState = states[front];
		int lightCentre;
		boolean clearCentre;
		if (onFace && !frontState.isSolidRender()) {
			lightCentre = lightAt(frontState, front);
			clearCentre = frontState.isLightPermeable();
		} else {
			lightCentre = lightAt(curState, centre);
			clearCentre = curState.isLightPermeable();
		}
		float aoCentre = shadeAt(base);
		float brightness = faceShade[shadeFace];

		int o = slot * 4;
		faceAo[o] = (ao3 + ao0 + cornerAo1 + aoCentre) * 0.25F * brightness;
		faceAo[o + 1] = (ao2 + ao0 + cornerAo0 + aoCentre) * 0.25F * brightness;
		faceAo[o + 2] = (ao2 + ao1 + cornerAo2 + aoCentre) * 0.25F * brightness;
		faceAo[o + 3] = (ao3 + ao1 + cornerAo3 + aoCentre) * 0.25F * brightness;
		faceLight[o] = meanLight(light3, light0, cornerLight1, lightCentre, clear3, clear0, cornerClear1, clearCentre);
		faceLight[o + 1] = meanLight(light2, light0, cornerLight0, lightCentre, clear2, clear0, cornerClear0, clearCentre);
		faceLight[o + 2] = meanLight(light2, light1, cornerLight2, lightCentre, clear2, clear1, cornerClear2, clearCentre);
		faceLight[o + 3] = meanLight(light3, light1, cornerLight3, lightCentre, clear3, clear1, cornerClear3, clearCentre);
	}

	/**
	 * The mean of four light samples. A sample that is darker than the darkest sample of an open cell is raised to
	 * it first, so the darkness inside solid neighbours does not leak into the corner.
	 */
	private static int meanLight(int a, int b, int c, int d, boolean clearA, boolean clearB, boolean clearC, boolean clearD) {
		int aBlock = a & 0xFFFF, aSky = a >>> 16 & 0xFFFF;
		int bBlock = b & 0xFFFF, bSky = b >>> 16 & 0xFFFF;
		int cBlock = c & 0xFFFF, cSky = c >>> 16 & 0xFFFF;
		int dBlock = d & 0xFFFF, dSky = d >>> 16 & 0xFFFF;
		int minBlock = 0x10000, minSky = 0x10000;
		if (clearA) {
			minBlock = aBlock;
			minSky = aSky;
		}
		if (clearB) {
			minBlock = Math.min(minBlock, bBlock);
			minSky = Math.min(minSky, bSky);
		}
		if (clearC) {
			minBlock = Math.min(minBlock, cBlock);
			minSky = Math.min(minSky, cSky);
		}
		if (clearD) {
			minBlock = Math.min(minBlock, dBlock);
			minSky = Math.min(minSky, dSky);
		}
		minBlock &= 0xFFFF;
		minSky &= 0xFFFF;
		a = Math.max(aSky, minSky) << 16 | Math.max(aBlock, minBlock);
		b = Math.max(bSky, minSky) << 16 | Math.max(bBlock, minBlock);
		c = Math.max(cSky, minSky) << 16 | Math.max(cBlock, minBlock);
		d = Math.max(dSky, minSky) << 16 | Math.max(dBlock, minBlock);
		return a + b + c + d >> 2 & 0xFF00FF;
	}
}
