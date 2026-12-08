package no.chloride.core;

import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.SectionPos;
import org.jspecify.annotations.Nullable;

/** Builds the geometry of one chunk section (mesh module). */
public interface SectionMesher {
	/** One per worker thread; holds every reused buffer. {@code close()} when the thread stops or the level changes. */
	@AnyThread
	MeshContext newContext();

	/**
	 * Builds one section. Reads only {@code region}. Writes finished vertices in {@code target.format()} to
	 * {@code target}. Returns a new {@link MeshMeta}, or null = "build this section with vanilla's compiler" (unknown
	 * situation or error). Never throws. No allocation per block or quad.
	 */
	@AnyThread
	@Nullable MeshMeta build(MeshContext ctx, SectionPos pos, RenderSectionRegion region, MeshTarget target);
}
