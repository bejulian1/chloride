package no.chloride.core;

import net.minecraft.client.multiplayer.ClientLevel;
import org.jspecify.annotations.Nullable;

/** Section life cycle, reported by core's hooks. Every callback runs on the render thread. */
public interface SectionEvents {
	/** Register during {@link ChlorideModule#init}. A listener that throws is logged once and removed. */
	void addListener(Listener listener);

	interface Listener {
		@RenderThread
		default void onCapacity(int newCapacity) {
		}

		@RenderThread
		default void onSlotAssigned(int slot, long sectionNode) {
		}

		@RenderThread
		default void onSlotCleared(int slot) {
		}

		/**
		 * The mesh is uploaded and is what gets drawn from this frame on. {@code meta == null}: the section is empty. A
		 * mesh built by vanilla's compiler gets a meta with {@link MeshMeta#BUILT_BY_VANILLA} and every quad in
		 * {@link MeshMeta#UNASSIGNED}.
		 */
		@RenderThread
		default void onMeshPublished(int slot, @Nullable MeshMeta meta) {
		}

		/** F3+A, resource reload, or a setting that needs a rebuild. Everything built so far is stale. */
		@RenderThread
		default void onAllChanged() {
		}

		@RenderThread
		default void onLevelChanged(@Nullable ClientLevel level) {
		}
	}
}
