package no.chloride.mesh;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.SectionPos;
import no.chloride.core.Rebuilds;

/**
 * Rebuild orders through the mesh module's build queue. They use vanilla's own dirty marking (so every other listener
 * of it still sees them) and are then picked up by {@link BuildQueue} in the next frame. A single section or a small
 * box (up to 27 sections with the margin) is urgent: it is handed to the builders in the next frame whatever the
 * per-frame budget says, still off the render thread. {@link #all()} is F3+A.
 */
final class MeshRebuilds implements Rebuilds {
	/** Boxes touching at most this many sections (margin included) skip the per-frame budget. */
	private static final int URGENT_SECTIONS = 27;

	@Override
	public void all() {
		Minecraft.getInstance().levelExtractor.allChanged();
	}

	@Override
	public void section(int sectionX, int sectionY, int sectionZ) {
		LevelExtractor extractor = ready();
		if (extractor == null) {
			return;
		}
		BuildQueue.urgent(true);
		try {
			extractor.setSectionDirty(sectionX, sectionY, sectionZ);
		} finally {
			BuildQueue.urgent(false);
		}
	}

	@Override
	public void blocks(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
		LevelExtractor extractor = ready();
		if (extractor == null) {
			return;
		}
		long sections = (long) span(minX, maxX) * span(minY, maxY) * span(minZ, maxZ);
		BuildQueue.urgent(sections <= URGENT_SECTIONS);
		try {
			// vanilla adds the one-block margin itself
			extractor.setBlocksDirty(minX, minY, minZ, maxX, maxY, maxZ);
		} finally {
			BuildQueue.urgent(false);
		}
	}

	/** Sections touched by a block range plus the one-block margin on both sides. */
	private static int span(int min, int max) {
		return SectionPos.blockToSectionCoord(Math.max(min, max) + 1) - SectionPos.blockToSectionCoord(Math.min(min, max) - 1) + 1;
	}

	/** The extractor when a level is loaded and its dirty tracker exists; null otherwise (nothing to rebuild). */
	private static LevelExtractor ready() {
		Minecraft minecraft = Minecraft.getInstance();
		LevelExtractor extractor = minecraft.levelExtractor;
		if (minecraft.level == null || extractor == null || !(extractor instanceof QueueAccess.Extractor access) || access.chloride$tracker() == null) {
			return null;
		}
		return extractor;
	}
}
