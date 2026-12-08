package no.chloride.core;

import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;

/** The terrain draw plan (gpu module). */
public interface TerrainDraw {
	TerrainVertexFormat format();

	/**
	 * True when the last {@link #prepare} returned this plan (Chloride drew the terrain), false when it left the frame to
	 * vanilla or has not prepared one yet. For F3; render thread.
	 */
	@RenderThread
	default boolean drawing() {
		return false;
	}

	/**
	 * Called where vanilla calls {@code prepareChunkRendersIndirect}/{@code prepareChunkRenders}. Returns what the frame
	 * graph should draw, or null = let vanilla prepare it (switch off, device without multi-draw indirect, error).
	 */
	@RenderThread
	@Nullable ChunkSectionsToRender prepare(VisibleSet visible, Matrix4fc modelView, boolean respectTranslucentOrder, FrameInfo frame);

	/**
	 * Draws uploaded geometry of the sections {@code filter} accepts, in one layer, with the caller's pipeline and own
	 * bindings. Chloride binds vertex, index and section-data buffers and issues the draws. Used by shadow passes
	 * (Lightshade bridge). Returns the number of sections drawn.
	 */
	@RenderThread
	int drawSections(RenderPass pass, ChunkSectionLayer layer, SectionFilter filter);

	interface SectionFilter {
		boolean test(int slot, int originX, int originY, int originZ);
	}
}
