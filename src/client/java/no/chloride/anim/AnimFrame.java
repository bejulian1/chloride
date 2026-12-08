package no.chloride.anim;

/** Implemented by {@code anim.mixin.AnimationStateMixin} on {@code SpriteContents.AnimationState}. Render thread only. */
public interface AnimFrame {
	/** Index of this animation in its atlas' {@link AtlasTrack}, or -1 when it is not tracked. */
	int chloride$index();

	void chloride$setIndex(int index);

	/** Marks the current frame as changed so the next {@code drawToAtlas} copies it (a skipped frame is caught up). */
	void chloride$forceDirty();
}
