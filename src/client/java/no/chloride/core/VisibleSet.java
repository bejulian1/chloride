package no.chloride.core;

/**
 * Immutable until the next {@link Visibility#update}. The arrays belong to graph; read only {@code [0, count())}.
 *
 * <p>Face mask of a section with smallest corner {@code (ox, oy, oz)}: bucket WEST (normal −X) is drawn when
 * {@code camX < ox + 16}, EAST when {@code camX > ox}, likewise for Y and Z. It only changes when the camera crosses a
 * section border, so {@link #version()} is stable while the camera stands still or moves inside one section.
 */
public interface VisibleSet {
	/** Changes if and only if the members, their order or a face mask changed. */
	int version();

	int count();

	/** Front to back (nearest to the camera first). */
	int[] slots();

	/** Bit b: bucket b ({@link MeshMeta} index) may face the camera · bit {@link MeshMeta#UNASSIGNED} is always set. */
	byte[] faceMasks();
}
