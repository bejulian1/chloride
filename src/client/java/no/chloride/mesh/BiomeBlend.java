package no.chloride.mesh;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import org.jspecify.annotations.Nullable;

/**
 * Biome colours (grass, leaves, water) for one section, blended over the same square of columns as vanilla and with
 * the same integer arithmetic, so the colours are bit for bit vanilla's.
 *
 * <p>Vanilla finds the biome of every column in the blend square separately for every block. Here the biomes of the
 * section's surroundings are read once per section from the coarse biome grid (the fine, fuzzy lookup is only needed
 * where the grid cells around a column disagree), each column's colour is found once per layer, and the blend is two
 * sliding sums, one along x and one along z. Where the surroundings are a single biome and the colour does not depend
 * on the position, the whole section has one colour and no table is filled at all.
 */
final class BiomeBlend {
	private static final int MAX_RADIUS = 7;
	private static final int SLOTS = 6;
	private static final int MEMO = 4;
	private static final int MAX_SPAN = 16 + 2 * MAX_RADIUS;
	/** Quart cells along x/z for the widest blend, and along y for one section. */
	private static final int CUBE_XZ = (MAX_SPAN + 3) / 4 + 2, CUBE_Y = 6;

	private ClientLevel level;
	private BiomeManager biomes;
	private int ox, oy, oz;
	private int radius;

	private final Biome[] cube = new Biome[CUBE_XZ * CUBE_Y * CUBE_XZ];
	private boolean cubeReady;
	private int cubeX0, cubeY0, cubeZ0, cubeNX, cubeNZ;
	private @Nullable Biome uniform;

	private final ColorResolver[] resolvers = new ColorResolver[SLOTS];
	private int resolverCount;
	private final int[][] colors = new int[SLOTS][];
	private final int[] layersDone = new int[SLOTS];
	private final boolean[] constant = new boolean[SLOTS];
	private final int[] constantColor = new int[SLOTS];
	private final Biome[] memoBiome = new Biome[SLOTS * MEMO];
	private final int[] memoColor = new int[SLOTS * MEMO];
	private final int[] memoNext = new int[SLOTS];

	private final int[] raw = new int[MAX_SPAN * MAX_SPAN];
	private final int[] rowR = new int[MAX_SPAN * 16], rowG = new int[MAX_SPAN * 16], rowB = new int[MAX_SPAN * 16];

	void begin(ClientLevel level, int ox, int oy, int oz, int radius) {
		this.level = level;
		this.biomes = level.getBiomeManager();
		this.ox = ox;
		this.oy = oy;
		this.oz = oz;
		this.radius = Math.max(0, Math.min(MAX_RADIUS, radius));
		this.cubeReady = false;
		this.uniform = null;
		for (int i = 0; i < resolverCount; i++) {
			resolvers[i] = null;
			layersDone[i] = 0;
			constant[i] = false;
		}
		this.resolverCount = 0;
	}

	/** Lets go of the level between sections. */
	void end() {
		this.level = null;
		this.biomes = null;
		java.util.Arrays.fill(cube, null);
		java.util.Arrays.fill(memoBiome, null);
	}

	/** The blended colour at a block inside the section. */
	int get(ColorResolver resolver, int x, int y, int z) {
		int slot = slot(resolver);
		if (slot < 0) {
			return level.calculateBlockTint(new BlockPos(x, y, z), resolver);
		}
		if (constant[slot]) {
			return constantColor[slot];
		}
		if (radius == 0) {
			return color(slot, resolver, biomeAt(x, y, z), x, z);
		}
		int ly = y - oy;
		if ((layersDone[slot] & 1 << ly) == 0) {
			fillLayer(slot, resolver, ly);
			if (constant[slot]) {
				return constantColor[slot];
			}
		}
		return colors[slot][ly << 8 | (z - oz) << 4 | (x - ox)];
	}

	private int slot(ColorResolver resolver) {
		for (int i = 0; i < resolverCount; i++) {
			if (resolvers[i] == resolver) {
				return i;
			}
		}
		if (resolverCount == SLOTS) {
			return -1;
		}
		int slot = resolverCount++;
		resolvers[slot] = resolver;
		layersDone[slot] = 0;
		constant[slot] = false;
		memoNext[slot] = 0;
		for (int i = 0; i < MEMO; i++) {
			memoBiome[slot * MEMO + i] = null;
		}
		return slot;
	}

	private void fillLayer(int slot, ColorResolver resolver, int ly) {
		ensureCube();
		int r = radius;
		int count = (r * 2 + 1) * (r * 2 + 1);
		if (uniform != null && positionFree(resolver, uniform)) {
			int c = resolver.getColor(uniform, ox, oz);
			int red = c >> 16 & 0xFF, green = c >> 8 & 0xFF, blue = c & 0xFF;
			constant[slot] = true;
			constantColor[slot] = 0xFF000000 | (red * count / count) << 16 | (green * count / count) << 8 | (blue * count / count);
			return;
		}
		int[] out = colors[slot];
		if (out == null) {
			colors[slot] = out = new int[16 * 256];
		}
		int span = 16 + 2 * r;
		int window = 2 * r + 1;
		int y = oy + ly;
		for (int iz = 0; iz < span; iz++) {
			int wz = oz - r + iz;
			for (int ix = 0; ix < span; ix++) {
				int wx = ox - r + ix;
				raw[iz * span + ix] = color(slot, resolver, biomeAt(wx, y, wz), wx, wz);
			}
		}
		for (int iz = 0; iz < span; iz++) {
			int base = iz * span;
			int sr = 0, sg = 0, sb = 0;
			for (int k = 0; k < window; k++) {
				int c = raw[base + k];
				sr += c >> 16 & 0xFF;
				sg += c >> 8 & 0xFF;
				sb += c & 0xFF;
			}
			int o = iz * 16;
			rowR[o] = sr;
			rowG[o] = sg;
			rowB[o] = sb;
			for (int lx = 1; lx < 16; lx++) {
				int add = raw[base + lx + window - 1], sub = raw[base + lx - 1];
				sr += (add >> 16 & 0xFF) - (sub >> 16 & 0xFF);
				sg += (add >> 8 & 0xFF) - (sub >> 8 & 0xFF);
				sb += (add & 0xFF) - (sub & 0xFF);
				rowR[o + lx] = sr;
				rowG[o + lx] = sg;
				rowB[o + lx] = sb;
			}
		}
		int layer = ly << 8;
		for (int lx = 0; lx < 16; lx++) {
			int sr = 0, sg = 0, sb = 0;
			for (int k = 0; k < window; k++) {
				sr += rowR[k * 16 + lx];
				sg += rowG[k * 16 + lx];
				sb += rowB[k * 16 + lx];
			}
			out[layer | lx] = 0xFF000000 | (sr / count) << 16 | (sg / count) << 8 | (sb / count);
			for (int lz = 1; lz < 16; lz++) {
				int add = (lz + window - 1) * 16 + lx, sub = (lz - 1) * 16 + lx;
				sr += rowR[add] - rowR[sub];
				sg += rowG[add] - rowG[sub];
				sb += rowB[add] - rowB[sub];
				out[layer | lz << 4 | lx] = 0xFF000000 | (sr / count) << 16 | (sg / count) << 8 | (sb / count);
			}
		}
		layersDone[slot] |= 1 << ly;
	}

	/** One column's own colour; remembered per biome where the colour cannot depend on the position. */
	private int color(int slot, ColorResolver resolver, Biome biome, int x, int z) {
		if (!positionFree(resolver, biome)) {
			return resolver.getColor(biome, x, z);
		}
		int base = slot * MEMO;
		for (int i = 0; i < MEMO; i++) {
			if (memoBiome[base + i] == biome) {
				return memoColor[base + i];
			}
		}
		int c = resolver.getColor(biome, x, z);
		int at = base + memoNext[slot];
		memoNext[slot] = (memoNext[slot] + 1) % MEMO;
		memoBiome[at] = biome;
		memoColor[at] = c;
		return c;
	}

	/** Leaves and water have one colour per biome; grass too, except where the biome varies it by position (swamps). */
	private static boolean positionFree(ColorResolver resolver, Biome biome) {
		if (resolver == BiomeColors.GRASS_COLOR_RESOLVER) {
			BiomeSpecialEffects.GrassColorModifier modifier = biome.getSpecialEffects().grassColorModifier();
			return modifier == BiomeSpecialEffects.GrassColorModifier.NONE || modifier == BiomeSpecialEffects.GrassColorModifier.DARK_FOREST;
		}
		return resolver == BiomeColors.FOLIAGE_COLOR_RESOLVER || resolver == BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER
				|| resolver == BiomeColors.WATER_COLOR_RESOLVER;
	}

	/** Reads the coarse biome grid around the section once. */
	private void ensureCube() {
		if (cubeReady) {
			return;
		}
		cubeReady = true;
		int r = radius;
		cubeX0 = (ox - r - 2) >> 2;
		cubeY0 = (oy - 2) >> 2;
		cubeZ0 = (oz - r - 2) >> 2;
		cubeNX = ((ox + 15 + r - 2) >> 2) + 1 - cubeX0 + 1;
		int ny = ((oy + 15 - 2) >> 2) + 1 - cubeY0 + 1;
		cubeNZ = ((oz + 15 + r - 2) >> 2) + 1 - cubeZ0 + 1;
		Biome first = null;
		boolean same = true;
		int i = 0;
		for (int qy = 0; qy < ny; qy++) {
			for (int qz = 0; qz < cubeNZ; qz++) {
				for (int qx = 0; qx < cubeNX; qx++) {
					Biome biome = biomes.getNoiseBiomeAtQuart(cubeX0 + qx, cubeY0 + qy, cubeZ0 + qz).value();
					cube[i++] = biome;
					if (first == null) {
						first = biome;
					} else if (biome != first) {
						same = false;
					}
				}
			}
		}
		uniform = same ? first : null;
	}

	/** The biome of a block: the grid's answer where the eight grid cells around it agree, else vanilla's fuzzy lookup. */
	private Biome biomeAt(int x, int y, int z) {
		ensureCube();
		if (uniform != null) {
			return uniform;
		}
		int qx = ((x - 2) >> 2) - cubeX0, qy = ((y - 2) >> 2) - cubeY0, qz = ((z - 2) >> 2) - cubeZ0;
		int plane = cubeNX * cubeNZ;
		int i = (qy * cubeNZ + qz) * cubeNX + qx;
		Biome b = cube[i];
		if (cube[i + 1] == b && cube[i + cubeNX] == b && cube[i + cubeNX + 1] == b && cube[i + plane] == b && cube[i + plane + 1] == b
				&& cube[i + plane + cubeNX] == b && cube[i + plane + cubeNX + 1] == b) {
			return b;
		}
		return biomes.getBiome(x, y, z).value();
	}
}
