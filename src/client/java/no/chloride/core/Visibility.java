package no.chloride.core;

import net.minecraft.client.renderer.state.level.CameraRenderState;

/** Which sections are drawn this frame (graph module). */
public interface Visibility {
	/** Once per frame, before {@link TerrainDraw#prepare}. Returns the set that applies to this frame. Called by core. */
	@RenderThread
	VisibleSet update(CameraRenderState camera, FrameInfo frame);

	/** The set of the last {@link #update}. */
	@RenderThread
	VisibleSet current();

	/** True only when the section is built, uploaded and in {@link #current()}. For entity culling and Skarpblikk. */
	@RenderThread
	boolean isSectionDrawn(long sectionNode);

	/** Conservative: false only when the box is surely hidden (outside the frustum or behind solid terrain). */
	@RenderThread
	boolean isBoxVisible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);

	/** Forget cached state; the next {@link #update} starts over. */
	@RenderThread
	void invalidate();
}
