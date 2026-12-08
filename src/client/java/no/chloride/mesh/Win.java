package no.chloride.mesh;

/**
 * The geometry of the section snapshot: an 18×18×18 window of cells, the 16³ section plus one cell on every side. Every
 * block state, light value and shade value the mesher needs for a section lies inside it, so each is looked up once and
 * then read from flat arrays.
 */
final class Win {
	static final int W = 18;
	static final int DX = 1, DZ = W, DY = W * W;
	static final int SIZE = W * W * W;
	/** Index step to the neighbouring cell, by {@code Direction.ordinal()} (down, up, north, south, west, east). */
	static final int[] STEP = {-DY, DY, -DZ, DZ, -DX, DX};

	private Win() {
	}

	/** Cell index of a section-local position; each coordinate may be -1..16. */
	static int index(int lx, int ly, int lz) {
		return ((ly + 1) * W + (lz + 1)) * W + (lx + 1);
	}
}
