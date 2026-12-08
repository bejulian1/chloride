package no.chloride.core;

/** A pooled staging block from {@link TerrainStore#stage()}. */
public interface StagedMesh extends MeshTarget, AutoCloseable {
	/** Back to the pool. */
	@Override
	void close();
}
