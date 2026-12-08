package no.chloride.core;

import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/** Where the mesher puts its result. Phase 1: wraps vanilla's {@code SectionBufferBuilderPack}. Phase 2: gpu's staging. */
public interface MeshTarget {
	TerrainVertexFormat format();

	/**
	 * Called at most once per layer and build, with the exact size ({@code quads × 4 × format().vertexBytes()}). Returns
	 * the native address the mesher copies the layer's vertices to: the seven face buckets one after the other.
	 */
	@AnyThread
	long reserve(ChunkSectionLayer layer, int bytes);
}
