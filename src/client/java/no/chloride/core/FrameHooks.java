package no.chloride.core;

/** Per-frame and per-tick callbacks, fired by core's hooks. Every callback runs on the render thread. */
public interface FrameHooks {
	/** Register during {@link ChlorideModule#init}. A listener that throws is logged once and removed. */
	void addListener(Listener listener);

	interface Listener {
		/** {@code Minecraft.renderFrame}, first. */
		@RenderThread
		default void frameStart(FrameInfo frame) {
		}

		/** {@code LevelRenderer.render}, first – no render pass open. Camera and fog fields of {@code frame} are set. */
		@RenderThread
		default void beforeLevelRender(FrameInfo frame) {
		}

		@RenderThread
		default void afterLevelRender(FrameInfo frame) {
		}

		/** {@code Minecraft.tick}, last. */
		@RenderThread
		default void clientTick() {
		}

		/** After a resource reload has been applied (models and atlases are new). */
		@RenderThread
		default void resourcesReloaded() {
		}
	}
}
