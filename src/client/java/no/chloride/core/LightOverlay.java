package no.chloride.core;

/** Dynamic lights (phase 3, detail module). The mesher only asks when {@link #active()}. */
public interface LightOverlay {
	@AnyThread
	boolean active();

	/** Worker: extra block light 0..15 from an immutable snapshot. */
	@AnyThread
	int blockLight(int x, int y, int z);
}
