package no.chloride.core;

/** Ordering chunk geometry to be built again. Core's fallback calls vanilla's {@code LevelExtractor}. */
public interface Rebuilds {
	/** Everything: same as F3+A ({@code Minecraft.levelExtractor.allChanged()}). */
	@RenderThread
	void all();

	/** One section, by section coordinates. */
	@RenderThread
	void section(int sectionX, int sectionY, int sectionZ);

	/** Every section touching the block box (inclusive, block coordinates), plus vanilla's one-block margin. */
	@RenderThread
	void blocks(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);
}
