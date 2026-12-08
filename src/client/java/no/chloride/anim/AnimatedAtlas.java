package no.chloride.anim;

import org.jspecify.annotations.Nullable;

/** Implemented by {@code anim.mixin.TextureAtlasMixin} on {@code TextureAtlas}. Render thread only. */
public interface AnimatedAtlas {
	/** The animated sprites of this atlas, or null while it is (re)loading. */
	@Nullable AtlasTrack chloride$track();

	/**
	 * Draws the current frame of the given animated sprites (track indices) into the atlas now, outside the per-tick
	 * upload. Used to bring a sprite that was skipped back in phase before it is sampled. Must not be called while a
	 * render pass is open.
	 */
	void chloride$drawNow(int[] indices, int count);
}
