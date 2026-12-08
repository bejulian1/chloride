package no.chloride.core;

import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/**
 * One reused object per {@link MeshContext}. The mesher fills the fields, {@link TerrainVertexFormat#writeQuad} reads
 * them. Corner order and winding as in vanilla's {@code BakedQuad} (counter-clockwise seen from the front), so the
 * shared sequential quad index buffer can be used.
 */
public final class QuadData {
	/** Section-local block coordinates. */
	public final float[] x = new float[4], y = new float[4], z = new float[4];
	/** Atlas UV. */
	public final float[] u = new float[4], v = new float[4];
	/** ARGB, already multiplied by tint, directional shade and AO. */
	public final int[] color = new int[4];
	/** Packed light-map coordinate as {@code LightCoordsUtil.pack(block, sky)}. */
	public final int[] light = new int[4];
	/** Bucket index: {@link MeshMeta#WEST} … {@link MeshMeta#EAST}, or {@link MeshMeta#UNASSIGNED}. */
	public int face = MeshMeta.UNASSIGNED;
	public ChunkSectionLayer layer = ChunkSectionLayer.SOLID;
}
