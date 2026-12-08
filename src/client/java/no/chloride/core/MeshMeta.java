package no.chloride.core;

import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.Direction;

/**
 * What one built section contains, per layer and face bucket. One per built section (the only allowed allocation per
 * build besides the block entity list). Immutable once published.
 *
 * <p>Bucket order {@code −X, −Z, −Y, unassigned, +Y, +Z, +X} is on purpose: seen from a camera outside the section exactly
 * one bucket per axis can face it, plus {@link #UNASSIGNED}; with this nested order the visible buckets form 2.0
 * contiguous ranges on average instead of 3.0 with {@link Direction} order – fewer indirect commands.
 *
 * <p>A quad goes into a direction bucket only when all four corners lie in one axis-aligned plane and its normal points
 * along the axis; everything else (cross models, slanted quads, FRAPI quads without a known face, all of TRANSLUCENT
 * when a camera-sorted index buffer is used) goes into {@link #UNASSIGNED}, which is always drawn.
 */
public final class MeshMeta {
	/** {@link ChunkSectionLayer#ordinal()}: SOLID, CUTOUT, TRANSLUCENT. */
	public static final int LAYERS = 3;
	/** Face buckets in storage order. Not {@link Direction} order – see the class comment. */
	public static final int WEST = 0, NORTH = 1, DOWN = 2, UNASSIGNED = 3, UP = 4, SOUTH = 5, EAST = 6;
	public static final int FACES = 7;
	/** Every bucket bit set ({@link VisibleSet#faceMasks()}). */
	public static final byte ALL_FACES = (byte) 0x7F;

	public static final int HAS_TRANSLUCENT = 1, HAS_BLOCK_ENTITIES = 2, BUILT_BY_VANILLA = 4, HAS_CUSTOM_MODELS = 8;

	/** Shared empty sprite set. */
	public static final long[] NO_SPRITES = new long[0];

	private static final int[] BUCKET_OF = new int[6];

	static {
		BUCKET_OF[Direction.WEST.ordinal()] = WEST;
		BUCKET_OF[Direction.NORTH.ordinal()] = NORTH;
		BUCKET_OF[Direction.DOWN.ordinal()] = DOWN;
		BUCKET_OF[Direction.UP.ordinal()] = UP;
		BUCKET_OF[Direction.SOUTH.ordinal()] = SOUTH;
		BUCKET_OF[Direction.EAST.ordinal()] = EAST;
	}

	/** {@code quads[layer * FACES + face]}. The buckets lie in this order in the layer's vertex data. */
	public final int[] quads = new int[LAYERS * FACES];
	/** Which section faces see each other: bit {@code (a * 6 + b)} for {@link Direction} ordinals – same content as vanilla's {@code VisibilitySet}. */
	public long connectivity;
	/** Bit set over {@link SpriteUsage#animatedId} of the animated sprites in the mesh. {@link #NO_SPRITES} when none. */
	public long[] animatedSprites = NO_SPRITES;
	public int flags;

	/** Direction → bucket index. */
	public static int bucketOf(Direction d) {
		return BUCKET_OF[d.ordinal()];
	}

	public int quads(ChunkSectionLayer layer, int face) {
		return quads[layer.ordinal() * FACES + face];
	}

	/** Sum of the buckets in front of {@code face} in the same layer. */
	public int firstQuad(ChunkSectionLayer layer, int face) {
		int base = layer.ordinal() * FACES;
		int sum = 0;
		for (int i = 0; i < face; i++) {
			sum += quads[base + i];
		}
		return sum;
	}

	public int totalQuads(ChunkSectionLayer layer) {
		return firstQuad(layer, FACES);
	}

	public boolean has(int flag) {
		return (flags & flag) != 0;
	}

	/** Sets the connectivity bit for a pair of faces (both directions). */
	public void connect(Direction a, Direction b) {
		connectivity |= 1L << (a.ordinal() * 6 + b.ordinal());
		connectivity |= 1L << (b.ordinal() * 6 + a.ordinal());
	}

	public boolean connected(Direction a, Direction b) {
		return (connectivity & (1L << (a.ordinal() * 6 + b.ordinal()))) != 0;
	}

	/** Is animated sprite {@code id} used by this mesh? */
	public boolean usesSprite(int id) {
		int word = id >>> 6;
		return id >= 0 && word < animatedSprites.length && (animatedSprites[word] & (1L << id)) != 0;
	}
}
