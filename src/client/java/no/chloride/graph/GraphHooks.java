package no.chloride.graph;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import no.chloride.core.AnyThread;
import no.chloride.core.RenderThread;
import org.jspecify.annotations.Nullable;

/** Entry points for graph's mixins. Kept tiny so the mixin classes never touch the visibility engine's types. */
public final class GraphHooks {
	private static volatile @Nullable BfsVisibility target;

	private GraphHooks() {
	}

	static void install(BfsVisibility visibility) {
		target = visibility;
	}

	/** {@code LevelExtractor.applyFrustum} / {@code LevelRenderer.clearVisibleSections}: vanilla's list is new. */
	@RenderThread
	public static void vanillaListChanged() {
		BfsVisibility v = target;
		if (v != null) {
			v.markVanillaListChanged();
		}
	}

	/**
	 * {@code SectionOcclusionGraph.runUpdates}: vanilla found the uncompiled section to be air and gave it the empty
	 * mesh without going through {@code setSectionMesh} (so core raises no section event for it).
	 */
	@AnyThread
	public static void vanillaMarkedEmpty(SectionRenderDispatcher.RenderSection section) {
		BfsVisibility v = target;
		if (v != null) {
			v.vanillaMarkedEmpty(section.index);
		}
	}

	/**
	 * {@code LevelExtractor.extractVisibleBlockEntities}: the sections of vanilla's visible list worth looking at for
	 * block entities – {@code all} itself whenever graph is not in charge.
	 */
	@RenderThread
	public static ObjectArrayList<SectionRenderDispatcher.RenderSection> blockEntitySections(ObjectArrayList<SectionRenderDispatcher.RenderSection> all) {
		BfsVisibility v = target;
		return v != null ? v.blockEntitySections(all) : all;
	}
}
