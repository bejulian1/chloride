package no.chloride.api;

import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/** Terrain for shadow maps. */
public interface ShadowTerrain {
	/**
	 * Render thread, inside a frame. Draws all <em>uploaded</em> geometry of the layer (SOLID or CUTOUT) for sections that
	 * intersect the volume – also behind the camera – with the caller's pipeline (which must use
	 * {@link ChlorideApi#terrainFormat()}). Chloride binds vertex, index and section-data buffers; the caller has set the
	 * pipeline and its own uniforms. Returns the number of sections drawn.
	 */
	int draw(RenderPass pass, ChunkSectionLayer layer, Volume volume);

	interface Volume {
		boolean intersects(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
	}
}
