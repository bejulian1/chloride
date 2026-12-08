package no.chloride.api;

/** What Chloride draws this frame. Render thread. */
public interface TerrainVisibility {
	/** The section is built, uploaded and drawn this frame. */
	boolean isSectionDrawn(int sectionX, int sectionY, int sectionZ);

	/** Conservative: false only when the box is surely hidden. */
	boolean isBoxVisible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
}
