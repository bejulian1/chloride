package no.chloride.api;

import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/** One terrain draw: which layer, which stage of the frame, multi-draw or not, which vertex format. */
public record TerrainPass(ChunkSectionLayer layer, Stage stage, boolean multiDraw, String formatId) {
	public enum Stage {
		OPAQUE, CLASSIC_TRANSLUCENT, OIT_DEPTH_BOUNDS, OIT_TRANSMITTANCE, OIT_ACCUMULATE, WIREFRAME
	}
}
