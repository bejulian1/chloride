package no.chloride.core;

/** One reused object, filled by core before {@link FrameHooks.Listener#frameStart} (camera and fog before {@code beforeLevelRender}). */
public final class FrameInfo {
	/** Counts frames from 1. */
	public long index;
	/** {@code System.nanoTime()} at frame start. */
	public long nanoTime;
	public double cameraX, cameraY, cameraZ;
	public int renderDistanceChunks;
	/** Distance where the fog is fully opaque; {@link Float#MAX_VALUE} without fog. */
	public float fogEndBlocks = Float.MAX_VALUE;
	/** Vanilla's "Improved Transparency" (OIT). */
	public boolean improvedTransparency;
	/** Set by compat; core never changes it. */
	public boolean shaderPackActive;
}
