package no.chloride.core;

/** Phase 2 (signatures frozen now): own storage and uploads. Phase 1 uses vanilla's uber buffers. */
public interface TerrainStore {
	/** Worker: borrow a staging block (native, pooled) for the mesher to write to. */
	@AnyThread
	StagedMesh stage();

	/** Worker → render thread. Dropped silently when {@code generation} no longer matches. */
	@AnyThread
	void submit(int slot, int generation, StagedMesh mesh, MeshMeta meta);

	/** Once per frame: upload within the budget and publish ({@link SectionEvents.Listener#onMeshPublished}). */
	@RenderThread
	void uploadPending(long budgetBytes, int budgetSections);

	@RenderThread
	void remove(int slot);

	long gpuBytesUsed();

	long gpuBytesReserved();
}
