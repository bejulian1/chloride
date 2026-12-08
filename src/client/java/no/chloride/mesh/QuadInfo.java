package no.chloride.mesh;

import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import no.chloride.core.Chloride;
import no.chloride.core.MeshMeta;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * Everything the mesher needs to know about one baked quad, worked out once: its corners and texture coordinates as
 * plain floats, which face lights it, how its corners weigh the four light samples of that face, and which face
 * bucket it belongs to. Built once per quad and context, then only read.
 */
final class QuadInfo {
	/** The quad's corners are the four corners of a unit face. */
	static final int CUBIC = 1;
	/** The quad lies in a plane parallel to its light face. */
	static final int AXIS_ALIGNED = 2;
	/** The quad lies on the outer face of the block. */
	static final int ON_FACE = 4;
	/** Tint index meaning "the biome's grass colour", for covers on blocks that have no tint of their own. */
	static final int TINT_GRASS = -2;

	private static final float EPS_MIN = 1.0E-4F;
	private static final float EPS_MAX = 0.9999F;
	/** Which of the face's four light corners each vertex of a full-face quad gets, by light face. */
	private static final int[][] CORNER_OF_VERTEX = {{0, 1, 2, 3}, {2, 3, 0, 1}, {3, 0, 1, 2}, {0, 1, 2, 3}, {3, 0, 1, 2}, {1, 2, 3, 0}};

	final float[] x = new float[4], y = new float[4], z = new float[4];
	final float[] u = new float[4], v = new float[4];
	final ChunkSectionLayer layer;
	final int tintIndex;
	/** Ordinal of the direction whose brightness shades the quad. */
	final int shadeFace;
	final boolean emissive;
	/** The light the quad's material gives off by itself, as smooth light coordinates. */
	final int baseLight;
	final int lightFace;
	final int flags;
	/** For full-face quads: vertex index of the face's light corner k. */
	final int @Nullable [] cubicMap;
	/** For other quads: four corner weights per vertex. */
	final float @Nullable [] weights;
	/** Face bucket by the quad's real winding, or unassigned when it is not flat on an axis. */
	final int bucket;
	final TextureAtlasSprite sprite;
	final int animatedId;

	QuadInfo(BakedQuad quad) {
		for (int i = 0; i < 4; i++) {
			Vector3fc p = quad.position(i);
			x[i] = p.x();
			y[i] = p.y();
			z[i] = p.z();
			long uv = quad.packedUV(i);
			u[i] = UVPair.unpackU(uv);
			v[i] = UVPair.unpackV(uv);
		}
		BakedQuad.MaterialInfo material = quad.materialInfo();
		this.layer = material.layer();
		this.tintIndex = material.tintIndex();
		int emission = material.lightEmission();
		this.emissive = emission == 15;
		this.baseLight = LightCoordsUtil.pack(emission, emission);
		this.sprite = material.sprite();
		this.animatedId = animatedId(sprite);
		this.lightFace = lightFace(quad.direction());
		Direction override = material.shadeDirectionOverride();
		this.shadeFace = override != null ? override.ordinal() : lightFace;
		this.flags = shapeFlags();
		this.cubicMap = (flags & CUBIC) != 0 ? cubicMap() : null;
		this.weights = (flags & CUBIC) != 0 ? null : cornerWeights();
		this.bucket = bucket(x, y, z);
	}

	/** The same quad drawn with another sprite, laid over the face by position. */
	private QuadInfo(QuadInfo from, TextureAtlasSprite sprite, int tintIndex, ChunkSectionLayer layer) {
		for (int i = 0; i < 4; i++) {
			x[i] = from.x[i];
			y[i] = from.y[i];
			z[i] = from.z[i];
			float across = switch (from.lightFace) {
				case 2 -> 1.0F - from.x[i];
				case 3 -> from.x[i];
				case 4 -> from.z[i];
				default -> 1.0F - from.z[i];
			};
			u[i] = sprite.getU(clamp(across));
			v[i] = sprite.getV(clamp(1.0F - from.y[i]));
		}
		this.layer = layer;
		this.tintIndex = tintIndex;
		this.emissive = from.emissive;
		this.baseLight = from.baseLight;
		this.sprite = sprite;
		this.animatedId = animatedId(sprite);
		this.lightFace = from.lightFace;
		this.shadeFace = from.shadeFace;
		this.flags = from.flags;
		this.cubicMap = from.cubicMap;
		this.weights = from.weights;
		this.bucket = from.bucket;
	}

	QuadInfo retextured(TextureAtlasSprite sprite, int tintIndex, ChunkSectionLayer layer) {
		return new QuadInfo(this, sprite, tintIndex, layer);
	}

	/** A side quad that lies flat on the block's outer face. */
	boolean onSideFace(int face) {
		return lightFace == face && (flags & (AXIS_ALIGNED | ON_FACE)) == (AXIS_ALIGNED | ON_FACE);
	}

	private static int animatedId(TextureAtlasSprite sprite) {
		return sprite.contents().isAnimated() ? Chloride.sprites().animatedId(sprite) : -1;
	}

	private static float clamp(float f) {
		return f < 0.0F ? 0.0F : (f > 1.0F ? 1.0F : f);
	}

	private float coord(int vertex, int axis) {
		return axis == 0 ? x[vertex] : (axis == 1 ? y[vertex] : z[vertex]);
	}

	private boolean parallelTo(int axis) {
		float first = coord(0, axis);
		return near(first, coord(1, axis)) && near(first, coord(2, axis)) && near(first, coord(3, axis));
	}

	private static boolean near(float a, float b) {
		return Math.abs(b - a) < 1.0E-5F;
	}

	/** The face whose light the quad takes: its nominal face when it lies parallel to it, else the face its normal points at most. */
	private int lightFace(@Nullable Direction nominal) {
		if (nominal != null && parallelTo(nominal.getAxis().ordinal())) {
			return nominal.ordinal();
		}
		float dx0 = x[2] - x[0], dy0 = y[2] - y[0], dz0 = z[2] - z[0];
		float dx1 = x[3] - x[1], dy1 = y[3] - y[1], dz1 = z[3] - z[1];
		float nx = dy0 * dz1 - dz0 * dy1;
		float ny = dz0 * dx1 - dx0 * dz1;
		float nz = dx0 * dy1 - dy0 * dx1;
		float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (length != 0.0F) {
			nx /= length;
			ny /= length;
			nz /= length;
		}
		int axis = 1;
		float longest = Math.abs(ny);
		float ax = Math.abs(nx);
		if (ax > longest) {
			axis = 0;
			longest = ax;
		}
		if (Math.abs(nz) > longest) {
			axis = 2;
		}
		return switch (axis) {
			case 0 -> nx > 0.0F ? 5 : 4;
			case 1 -> ny > 0.0F ? 1 : 0;
			default -> nz > 0.0F ? 3 : 2;
		};
	}

	private int shapeFlags() {
		int axis = axisOf(lightFace);
		int bits = 0;
		if (parallelTo(axis)) {
			bits |= AXIS_ALIGNED;
			float depth = coord(0, axis);
			if (positive(lightFace) ? depth >= EPS_MAX : depth <= EPS_MIN) {
				bits |= ON_FACE;
			}
		}
		if (squareCorners()) {
			bits |= CUBIC;
		}
		return bits;
	}

	private static int axisOf(int face) {
		return face < 2 ? 1 : (face < 4 ? 2 : 0);
	}

	private static boolean positive(int face) {
		return (face & 1) == 1;
	}

	/** True when the four vertices sit on the four different corners of the unit square seen along the light face. */
	private boolean squareCorners() {
		int a, b;
		if (lightFace >= 4) {
			a = 1;
			b = 2;
		} else if (lightFace < 2) {
			a = 0;
			b = 2;
		} else {
			a = 1;
			b = 0;
		}
		int seen = 0;
		for (int i = 0; i < 4; i++) {
			float ca = coord(i, a);
			float cb = coord(i, b);
			boolean lowA = ca <= EPS_MIN, lowB = cb <= EPS_MIN;
			if ((!lowA && !(ca >= EPS_MAX)) || (!lowB && !(cb >= EPS_MAX))) {
				return false;
			}
			seen |= 1 << ((lowA ? 0 : 2) + (lowB ? 0 : 1));
		}
		return seen == 15;
	}

	/** Which vertex takes which light corner of the face, found from where the first vertex sits. */
	private int[] cubicMap() {
		float x0 = x[0], y0 = y[0], z0 = z[0];
		boolean a, b;
		switch (lightFace) {
			case 5 -> {
				a = z0 < EPS_MAX;
				b = y0 < EPS_MAX;
			}
			case 4 -> {
				a = z0 > EPS_MIN;
				b = y0 < EPS_MAX;
			}
			case 1 -> {
				a = x0 > EPS_MIN;
				b = z0 > EPS_MIN;
			}
			case 0 -> {
				a = x0 > EPS_MIN;
				b = z0 < EPS_MAX;
			}
			case 3 -> {
				a = x0 > EPS_MIN;
				b = y0 < EPS_MAX;
			}
			default -> {
				a = x0 < EPS_MAX;
				b = y0 < EPS_MAX;
			}
		}
		int first = 0;
		if (a) {
			first ^= 1;
		}
		if (b) {
			first ^= 3;
		}
		int[] corners = CORNER_OF_VERTEX[lightFace];
		int[] map = new int[4];
		for (int k = 0; k < 4; k++) {
			map[k] = corners[(first + k) % 4];
		}
		return map;
	}

	/** Bilinear weights of the face's four light corners for each vertex, by where the vertex sits on the face. */
	private float[] cornerWeights() {
		float[] w = new float[16];
		for (int i = 0; i < 4; i++) {
			float cx = clamp(x[i]), cy = clamp(y[i]), cz = clamp(z[i]);
			int o = i * 4;
			switch (lightFace) {
				case 0 -> {
					w[o] = (1.0F - cx) * cz;
					w[o + 1] = (1.0F - cx) * (1.0F - cz);
					w[o + 2] = cx * (1.0F - cz);
					w[o + 3] = cx * cz;
				}
				case 1 -> {
					w[o] = cx * cz;
					w[o + 1] = cx * (1.0F - cz);
					w[o + 2] = (1.0F - cx) * (1.0F - cz);
					w[o + 3] = (1.0F - cx) * cz;
				}
				case 2 -> {
					w[o] = cy * (1.0F - cx);
					w[o + 1] = cy * cx;
					w[o + 2] = (1.0F - cy) * cx;
					w[o + 3] = (1.0F - cy) * (1.0F - cx);
				}
				case 3 -> {
					w[o] = cy * (1.0F - cx);
					w[o + 1] = (1.0F - cy) * (1.0F - cx);
					w[o + 2] = (1.0F - cy) * cx;
					w[o + 3] = cy * cx;
				}
				case 4 -> {
					w[o] = cy * cz;
					w[o + 1] = cy * (1.0F - cz);
					w[o + 2] = (1.0F - cy) * (1.0F - cz);
					w[o + 3] = (1.0F - cy) * cz;
				}
				default -> {
					w[o] = (1.0F - cy) * cz;
					w[o + 1] = (1.0F - cy) * (1.0F - cz);
					w[o + 2] = cy * (1.0F - cz);
					w[o + 3] = cy * cz;
				}
			}
		}
		return w;
	}

	/**
	 * The face bucket of a quad given by its corners: the direction its front points at when all four corners share one
	 * coordinate exactly, else unassigned. The front is the side from which the corners run counter-clockwise.
	 */
	static int bucket(float[] x, float[] y, float[] z) {
		float dx0 = x[2] - x[0], dy0 = y[2] - y[0], dz0 = z[2] - z[0];
		float dx1 = x[3] - x[1], dy1 = y[3] - y[1], dz1 = z[3] - z[1];
		if (x[0] == x[1] && x[0] == x[2] && x[0] == x[3]) {
			float n = dy0 * dz1 - dz0 * dy1;
			return n > 0.0F ? MeshMeta.EAST : (n < 0.0F ? MeshMeta.WEST : MeshMeta.UNASSIGNED);
		}
		if (y[0] == y[1] && y[0] == y[2] && y[0] == y[3]) {
			float n = dz0 * dx1 - dx0 * dz1;
			return n > 0.0F ? MeshMeta.UP : (n < 0.0F ? MeshMeta.DOWN : MeshMeta.UNASSIGNED);
		}
		if (z[0] == z[1] && z[0] == z[2] && z[0] == z[3]) {
			float n = dx0 * dy1 - dy0 * dx1;
			return n > 0.0F ? MeshMeta.SOUTH : (n < 0.0F ? MeshMeta.NORTH : MeshMeta.UNASSIGNED);
		}
		return MeshMeta.UNASSIGNED;
	}
}
