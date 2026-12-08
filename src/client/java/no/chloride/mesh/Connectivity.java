package no.chloride.mesh;

/**
 * Which faces of a section can see each other through its non-opaque cells: the same answer vanilla's visibility graph
 * gives (fewer than 256 opaque cells count as fully open), found with a flood fill over reused arrays.
 */
final class Connectivity {
	/** Every pair of the six faces, both ways and with itself. */
	static final long ALL = (1L << 36) - 1;
	private static final int CELLS = 4096;
	private static final int MIN_OPAQUE = 256;

	private final long[] opaque = new long[CELLS / 64];
	private final long[] seen = new long[CELLS / 64];
	private final int[] stack = new int[CELLS];
	private int opaqueCount;

	void begin() {
		java.util.Arrays.fill(opaque, 0L);
		opaqueCount = 0;
	}

	void setOpaque(int lx, int ly, int lz) {
		int i = lx | lz << 4 | ly << 8;
		opaque[i >> 6] |= 1L << i;
		opaqueCount++;
	}

	/** Bit {@code a * 6 + b} is set when face a and face b (by {@code Direction.ordinal()}) see each other. */
	long resolve() {
		if (opaqueCount < MIN_OPAQUE) {
			return ALL;
		}
		if (opaqueCount == CELLS) {
			return 0L;
		}
		System.arraycopy(opaque, 0, seen, 0, opaque.length);
		long result = 0L;
		for (int i = 0; i < CELLS; i++) {
			int x = i & 15, z = i >> 4 & 15, y = i >> 8;
			boolean edge = x == 0 || x == 15 || y == 0 || y == 15 || z == 0 || z == 15;
			if (edge && (seen[i >> 6] & 1L << i) == 0) {
				int faces = fill(i);
				for (int a = 0; a < 6; a++) {
					if ((faces & 1 << a) != 0) {
						result |= (long) faces << (a * 6);
					}
				}
			}
		}
		return result;
	}

	/** Fills the open space reachable from the cell and returns the faces it touches as a 6-bit mask. */
	private int fill(int start) {
		int faces = 0;
		int top = 0;
		stack[top++] = start;
		seen[start >> 6] |= 1L << start;
		while (top > 0) {
			int i = stack[--top];
			int x = i & 15, z = i >> 4 & 15, y = i >> 8;
			if (y == 0) {
				faces |= 1;
			} else {
				top = visit(i - 256, top);
			}
			if (y == 15) {
				faces |= 2;
			} else {
				top = visit(i + 256, top);
			}
			if (z == 0) {
				faces |= 4;
			} else {
				top = visit(i - 16, top);
			}
			if (z == 15) {
				faces |= 8;
			} else {
				top = visit(i + 16, top);
			}
			if (x == 0) {
				faces |= 16;
			} else {
				top = visit(i - 1, top);
			}
			if (x == 15) {
				faces |= 32;
			} else {
				top = visit(i + 1, top);
			}
		}
		return faces;
	}

	private int visit(int i, int top) {
		long bit = 1L << i;
		if ((seen[i >> 6] & bit) == 0) {
			seen[i >> 6] |= bit;
			stack[top++] = i;
		}
		return top;
	}
}
