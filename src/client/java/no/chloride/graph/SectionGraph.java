package no.chloride.graph;

import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkTrackingView;
import no.chloride.core.MeshMeta;
import org.jspecify.annotations.Nullable;

/**
 * Chloride's own visibility graph (docs/02 kap. 11.2, phase 2): flat tables per slot, a wrapped grid for neighbour
 * lookups, a breadth-first search over section connectivity and a per-frame frustum/fog pass over chunk columns. Render
 * thread only. Nothing is allocated per frame; tables only grow with the slot capacity or the render distance.
 *
 * <h2>What it knows (the mirror)</h2>
 * Per slot: the section position, whether its mesh is <em>uncompiled</em> (closed: nothing is known, nothing passes),
 * <em>empty</em> (open air: every face sees every face) or <em>compiled</em> (the 6×6 face connectivity of
 * {@link MeshMeta#connectivity}), and whether it has geometry or block entities. Fed by section events – the same facts
 * vanilla reads through {@code SectionMesh.facesCanSeeEachother}.
 *
 * <h2>Which sections can be seen (the search)</h2>
 * A section can only be seen along a straight ray from the camera. Two consequences, both exact:
 * <ul>
 * <li><b>Monotone paths.</b> A ray never turns back on an axis, so a section is entered only from a neighbour that lies
 * nearer the camera section on that axis, and it lets rays on only through faces its connectivity links to a face they
 * came in through.</li>
 * <li><b>Line of sight.</b> Every ray from the camera section to a section B crosses the layer of sections just in front
 * of B along B's dominant axis, inside the convex hull of the two – at most 3×3 sections. If none of those can be seen,
 * B cannot be seen. Checked when B is first entered; closer layers are final by then (breadth-first order), so it is an
 * induction over distance, never a guess. This drops what a monotone path reaches around an obstacle (the far side of a
 * hill, caves under the surface) that no straight ray reaches.</li>
 * </ul>
 * The result depends on the camera <em>section</em>, not the camera position or direction: turning the camera or moving
 * inside one section never runs the search. A published mesh that adds connectivity continues the search from that
 * section (incremental, also re-testing the line of sight of sections that waited for it); one that removes
 * connectivity only makes the result too generous, which a full search corrects within {@link #LOOSE_NANOS}.
 *
 * <h2>What is drawn this frame (the pass)</h2>
 * {@link #emit}: tiles of 4×4 chunk columns sorted by distance, then columns, then sections outward from the camera's
 * height – front to back in the sense that a section that can hide another always comes first. A tile is tested against
 * the view as a box, a column only against the planes its tile straddles, and those planes give the range of heights of
 * the column that lie in the view – the sections themselves are not tested against the view at all. What remains per
 * section is one byte ({@link #draw}: seen by the search and with geometry), the fog cylinder/sphere at the section's
 * nearest point and the face mask. It runs in every frame the camera turned or moved; the search does not.
 */
final class SectionGraph {
	/** All 36 connectivity bits. */
	static final long ALL = (1L << 36) - 1;
	static final int F_LIVE = 1, F_OPEN = 2, F_COMPILED = 4, F_GEOMETRY = 8, F_BLOCK_ENTITIES = 16;
	/** After connectivity was lost, the search result is only too generous; it is recomputed at the latest this much later. */
	static final long LOOSE_NANOS = 100_000_000L;

	private static final int V_IN = 0x3F, V_ACTIVE = 0x40, V_QUEUED = 0x80;
	/** {@code Direction} ordinals. Opposite = {@code d ^ 1}. */
	private static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
	private static final int TILE_SHIFT = 2;
	private static final short NONE_LO = Short.MAX_VALUE, NONE_HI = -1;

	// ------------------------------------------------------------------ per slot
	private int capacity;
	private int[] secX = new int[0], secY = new int[0], secZ = new int[0];
	/** Index into {@link #grid}, or -1 while the slot is not in the grid. */
	private int[] cell = new int[0];
	/** Effective connectivity: 0 uncompiled, {@link #ALL} open air, else the mesh's matrix (bit {@code a * 6 + b}). */
	private long[] conn = new long[0];
	private byte[] flags = new byte[0];
	/** Search state: bits 0–5 the directions the section was entered by, {@link #V_ACTIVE}, {@link #V_QUEUED}. */
	private byte[] vis = new byte[0];
	/** When the slot got its section (a running count): of two sections in one place the later one is the real one. */
	private int[] born = new int[0];
	private int clock;

	// ------------------------------------------------------------------ grid: (x & mask, z & mask, y - yBase) → slot + 1
	private int shift = 5, size = 1 << shift, mask = size - 1;
	private int height, yBase;
	private int[] grid = new int[0];
	/** Per grid cell: 1 when its section is active and has geometry – what the pass draws. */
	private byte[] draw = new byte[0];
	/** Per column ({@code gz << shift | gx}): y range of the sections that are active and have geometry. */
	private short[] colLo = new short[0], colHi = new short[0];
	private int tileBits, tileMask;
	private short[] tileLo = new short[0], tileHi = new short[0];
	private int[] geomPerLayer = new int[0];
	private int geomTotal, activeGeom, evicted, live;

	// ------------------------------------------------------------------ search
	private int[] queue = new int[4];
	private int queueMask = 3, qHead, qTail;
	private int camX, camY, camZ, camYi, viewDist = -1;
	private int yLo, yHi = -1;
	private int startSlot = -1;
	private boolean incremental;
	private boolean ready;
	private boolean fullNow = true, fullLoose;
	private long lastFull;
	private boolean membershipDirty = true;
	private int blockEntityVersion;

	// ------------------------------------------------------------------ pass
	private byte[] orderDx = new byte[0], orderDz = new byte[0];
	private int orderRadius = -1, orderCount;
	private final int[] xo = new int[4], zo = new int[4];
	private int fogCulled;

	// ------------------------------------------------------------------ counters
	private long fullRuns, incrementalRuns;
	private long lastFullNanos;

	// ================================================================== mirror

	void ensureCapacity(int n) {
		if (n <= capacity) {
			return;
		}
		int cap = Math.max(n, capacity + (capacity >> 1));
		secX = Arrays.copyOf(secX, cap);
		secY = Arrays.copyOf(secY, cap);
		secZ = Arrays.copyOf(secZ, cap);
		int old = cell.length;
		cell = Arrays.copyOf(cell, cap);
		Arrays.fill(cell, old, cap, -1);
		conn = Arrays.copyOf(conn, cap);
		flags = Arrays.copyOf(flags, cap);
		vis = Arrays.copyOf(vis, cap);
		born = Arrays.copyOf(born, cap);
		capacity = cap;
		// a slot is in the queue at most twice (once before it was dropped from the search, once after)
		int want = Integer.highestOneBit(Math.max(4, cap * 2 + 2) - 1) << 1;
		if (want > queue.length) {
			int[] q = new int[want];
			int count = 0;
			while (qHead != qTail) {
				q[count++] = queue[qHead++ & queueMask];
			}
			queue = q;
			queueMask = want - 1;
			qHead = 0;
			qTail = count;
		}
	}

	/** The slot holds a new section (uncompiled). */
	void assign(int slot, long node) {
		ensureCapacity(slot + 1);
		remove(slot);
		secX[slot] = SectionPos.x(node);
		secY[slot] = SectionPos.y(node);
		secZ[slot] = SectionPos.z(node);
		flags[slot] = F_LIVE;
		conn[slot] = 0;
		vis[slot] = 0;
		born[slot] = ++clock;
		live++;
		// a section in a new place: only a full search can tell whether it is seen
		fullNow = true;
		place(slot);
	}

	/** The slot's section is gone. */
	void remove(int slot) {
		if (slot < 0 || slot >= capacity) {
			return;
		}
		int f = flags[slot];
		if ((f & F_LIVE) == 0) {
			return;
		}
		int c = cell[slot];
		if (c >= 0) {
			dropFromSearch(slot);
			if ((f & F_GEOMETRY) != 0) {
				geometryOut(slot, secY[slot] - yBase);
			}
			if (grid[c] == slot + 1) {
				grid[c] = 0;
			}
			cell[slot] = -1;
		} else {
			evicted--;
		}
		if ((f & F_BLOCK_ENTITIES) != 0) {
			blockEntityVersion++;
		}
		flags[slot] = 0;
		conn[slot] = 0;
		live--;
	}

	/** A mesh was published: {@code meta == null} is the empty (open air) mesh. */
	void publish(int slot, @Nullable MeshMeta meta) {
		if (meta == null) {
			setMesh(slot, F_OPEN, ALL);
			return;
		}
		int f = F_COMPILED;
		int[] quads = meta.quads;
		for (int i = 0; i < quads.length; i++) {
			if (quads[i] != 0) {
				f |= F_GEOMETRY;
				break;
			}
		}
		if (meta.has(MeshMeta.HAS_BLOCK_ENTITIES)) {
			f |= F_BLOCK_ENTITIES;
		}
		setMesh(slot, f, meta.connectivity & ALL);
	}

	/** Vanilla's own search found the uncompiled section to be air and marked it empty (no mesh is published for that). */
	void markEmpty(int slot) {
		if (slot >= 0 && slot < capacity && (flags[slot] & (F_LIVE | F_OPEN | F_COMPILED)) == F_LIVE) {
			setMesh(slot, F_OPEN, ALL);
		}
	}

	private void setMesh(int slot, int newFlags, long newConn) {
		if (slot < 0 || slot >= capacity) {
			return;
		}
		int f = flags[slot];
		if ((f & F_LIVE) == 0) {
			return;
		}
		newFlags |= F_LIVE;
		long oldConn = conn[slot];
		flags[slot] = (byte) newFlags;
		conn[slot] = newConn;
		int diff = f ^ newFlags;
		if ((diff & F_BLOCK_ENTITIES) != 0) {
			blockEntityVersion++;
		}
		if (cell[slot] < 0) {
			return;
		}
		if ((diff & F_GEOMETRY) != 0) {
			int y = secY[slot] - yBase;
			if ((newFlags & F_GEOMETRY) != 0) {
				geometryIn(slot, y);
			} else {
				geometryOut(slot, y);
			}
		}
		if (oldConn != newConn) {
			int v = vis[slot];
			if ((oldConn & ~newConn) != 0 && (v & V_ACTIVE) != 0) {
				fullLoose = true;
			}
			if ((newConn & ~oldConn) != 0 && (v & V_ACTIVE) != 0 && (v & V_QUEUED) == 0) {
				vis[slot] = (byte) (v | V_QUEUED);
				push(slot);
			}
		}
	}

	private void place(int slot) {
		int y = secY[slot] - yBase;
		if (y < 0 || y >= height) {
			growY(secY[slot]);
			return;
		}
		int c = cellIndex(secX[slot], y, secZ[slot]);
		int other = grid[c] - 1;
		if (other >= 0 && other != slot) {
			if (secX[other] == secX[slot] && secZ[other] == secZ[slot]) {
				// Two sections in the very same place: the earlier one is a leftover. Vanilla never resets the last section of
				// a view area it replaces (RotatingSectionStorage's iterator stops one short), so no event ever clears it.
				if (born[other] > born[slot]) {
					forget(slot);
					return;
				}
				remove(other);
			} else {
				evict(other);
			}
		}
		grid[c] = slot + 1;
		cell[slot] = c;
		if ((flags[slot] & F_GEOMETRY) != 0) {
			geometryIn(slot, y);
		}
	}

	/** Drops a slot that is not in the grid. */
	private void forget(int slot) {
		if ((flags[slot] & F_BLOCK_ENTITIES) != 0) {
			blockEntityVersion++;
		}
		flags[slot] = 0;
		conn[slot] = 0;
		vis[slot] = 0;
		live--;
	}

	/**
	 * Another section takes the grid cell. During a view-area move the old occupant is a section on its way out; if it
	 * stays live the grid is too small, which the next full search sees ({@link #evicted}) and repairs.
	 */
	private void evict(int slot) {
		dropFromSearch(slot);
		if ((flags[slot] & F_GEOMETRY) != 0) {
			geometryOut(slot, secY[slot] - yBase);
		}
		cell[slot] = -1;
		evicted++;
	}

	private void dropFromSearch(int slot) {
		int v = vis[slot];
		if (v == 0) {
			return;
		}
		if ((v & V_ACTIVE) != 0) {
			fullLoose = true;
			if ((flags[slot] & F_GEOMETRY) != 0) {
				drawableRemoved(slot);
			}
		}
		vis[slot] = 0;
	}

	private void geometryIn(int slot, int y) {
		geomPerLayer[y]++;
		geomTotal++;
		// the search only walks the layers around the geometry it knew of
		if (!((y > yLo || y == 0) && (y < yHi || y == height - 1)) || yHi < yLo) {
			fullNow = true;
		}
		if ((vis[slot] & V_ACTIVE) != 0) {
			drawableAdded(slot);
		}
	}

	private void geometryOut(int slot, int y) {
		geomPerLayer[y]--;
		geomTotal--;
		if ((vis[slot] & V_ACTIVE) != 0) {
			drawableRemoved(slot);
		}
	}

	private void drawableRemoved(int slot) {
		int c = cell[slot];
		activeGeom--;
		draw[c] = 0;
		membershipDirty = true;
	}

	private void drawableAdded(int slot) {
		int c = cell[slot];
		int col = c / height;
		int y = c - col * height;
		activeGeom++;
		draw[c] = 1;
		if (y < colLo[col]) {
			colLo[col] = (short) y;
		}
		if (y > colHi[col]) {
			colHi[col] = (short) y;
		}
		int t = tileOfColumn(col);
		if (y < tileLo[t]) {
			tileLo[t] = (short) y;
		}
		if (y > tileHi[t]) {
			tileHi[t] = (short) y;
		}
		membershipDirty = true;
	}

	private int tileOfColumn(int col) {
		int gx = col & mask, gz = col >>> shift;
		return ((gz >> TILE_SHIFT) << tileBits) | (gx >> TILE_SHIFT);
	}

	private int cellIndex(int x, int y, int z) {
		return ((((z & mask) << shift) | (x & mask)) * height) + y;
	}

	/** The slot at section {@code (x, y index, z)}, or -1. {@code y} must be inside the grid. */
	private int slotAt(int x, int y, int z) {
		int s = grid[((((z & mask) << shift) | (x & mask)) * height) + y] - 1;
		return s >= 0 && secX[s] == x && secZ[s] == z ? s : -1;
	}

	private void growY(int sectionY) {
		int lo = height == 0 ? sectionY : Math.min(yBase, sectionY);
		int hi = height == 0 ? sectionY : Math.max(yBase + height - 1, sectionY);
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null) {
			lo = Math.min(lo, level.getMinSectionY());
			hi = Math.max(hi, level.getMaxSectionY());
		}
		regrid(shift, lo, hi - lo + 1);
	}

	private void regrid(int newShift, int newYBase, int newHeight) {
		// every live section must fit (a leftover of another dimension may lie outside the level's own height)
		int lo = newYBase, hi = newYBase + newHeight - 1;
		for (int slot = 0; slot < capacity; slot++) {
			if ((flags[slot] & F_LIVE) != 0) {
				if (newHeight == 0) {
					lo = hi = secY[slot];
					newHeight = 1;
				}
				lo = Math.min(lo, secY[slot]);
				hi = Math.max(hi, secY[slot]);
			}
		}
		newYBase = lo;
		newHeight = newHeight == 0 ? 0 : hi - lo + 1;
		shift = newShift;
		size = 1 << shift;
		mask = size - 1;
		yBase = newYBase;
		height = newHeight;
		grid = new int[size * size * height];
		draw = new byte[size * size * height];
		colLo = new short[size * size];
		colHi = new short[size * size];
		tileBits = shift - TILE_SHIFT;
		tileMask = (1 << tileBits) - 1;
		tileLo = new short[1 << (tileBits * 2)];
		tileHi = new short[1 << (tileBits * 2)];
		geomPerLayer = new int[height];
		geomTotal = 0;
		activeGeom = 0;
		evicted = 0;
		Arrays.fill(vis, (byte) 0);
		qHead = qTail = 0;
		resetRanges();
		yLo = 0;
		yHi = -1;
		Arrays.fill(cell, -1);
		for (int slot = 0; slot < capacity; slot++) {
			if ((flags[slot] & F_LIVE) != 0) {
				place(slot);
			}
		}
		fullNow = true;
		membershipDirty = true;
	}

	private void resetRanges() {
		Arrays.fill(colLo, NONE_LO);
		Arrays.fill(colHi, NONE_HI);
		Arrays.fill(tileLo, NONE_LO);
		Arrays.fill(tileHi, NONE_HI);
	}

	// ================================================================== search

	void requestFull() {
		fullNow = true;
	}

	/**
	 * Brings the search up to date for the camera section: a full search when the camera section, the render distance
	 * or the walked layers changed (or a too generous result is due), else whatever published meshes queued up.
	 *
	 * @return false when the graph cannot answer this frame (no section at the camera) – the caller uses vanilla's list
	 */
	boolean sync(int camSectionX, int camSectionY, int camSectionZ, int viewDistance, long now) {
		if (fullNow || camSectionX != camX || camSectionY != camY || camSectionZ != camZ || viewDistance != viewDist
				|| (fullLoose && now - lastFull > LOOSE_NANOS)) {
			full(camSectionX, camSectionY, camSectionZ, viewDistance, now);
		} else if (qHead != qTail) {
			incremental = true;
			try {
				drain();
			} finally {
				incremental = false;
			}
			incrementalRuns++;
		}
		return ready;
	}

	private void full(int cx, int cy, int cz, int vd, long now) {
		long t0 = System.nanoTime();
		// room for the view area plus two tiles of margin, so that no two live columns or tiles share a grid cell
		int need = 32 - Integer.numberOfLeadingZeros(Math.max(31, vd * 2 + 9) - 1);
		if (need > shift) {
			regrid(need, yBase, height);
		} else if (evicted > 0 && shift < need + 2) {
			// live sections share a cell although the view area fits: sections of two areas are alive at once – more room
			regrid(shift + 1, yBase, height);
		}
		if (evicted > 0) {
			// still shared: the graph does not know every section – vanilla's list answers until that has passed
			ready = false;
			fullNow = true;
			return;
		}
		camX = cx;
		camY = cy;
		camZ = cz;
		camYi = cy - yBase;
		viewDist = vd;
		Arrays.fill(vis, 0, capacity, (byte) 0);
		Arrays.fill(draw, (byte) 0);
		resetRanges();
		activeGeom = 0;
		qHead = qTail = 0;
		startSlot = -1;
		fullNow = false;
		fullLoose = false;
		lastFull = now;
		membershipDirty = true;
		ready = true;
		fullRuns++;

		int gMin = -1, gMax = -1;
		for (int y = 0; y < height; y++) {
			if (geomPerLayer[y] > 0) {
				if (gMin < 0) {
					gMin = y;
				}
				gMax = y;
			}
		}
		if (gMin < 0) {
			yLo = 0;
			yHi = -1;
			lastFullNanos = System.nanoTime() - t0;
			return;
		}
		// one layer of air around the geometry is enough: a ray that leaves these layers never comes back
		yLo = Math.max(0, gMin - 1);
		yHi = Math.min(height - 1, gMax + 1);
		if (camYi > yHi) {
			seeded(yHi, DOWN);
		} else if (camYi < yLo) {
			seeded(yLo, UP);
		} else {
			int start = slotAt(cx, camYi, cz);
			if (start < 0) {
				ready = false;
				fullNow = true;
				lastFullNanos = System.nanoTime() - t0;
				return;
			}
			startSlot = start;
			vis[start] = (byte) (V_ACTIVE | V_QUEUED);
			push(start);
			activated(start);
			// every path is monotone, so the queue holds the sections in order of their step distance from the camera
			// section: whatever a line-of-sight test looks at (strictly nearer) is final when it is asked
			drain();
		}
		lastFullNanos = System.nanoTime() - t0;
	}

	/**
	 * The camera is above (below) every layer with geometry: all it sees it sees through the top (bottom) of the
	 * outermost walked layer {@code y}, through nothing but air – every section of that layer is entered. Same height
	 * rule as vanilla: a layer further away than the render distance is only entered when the camera is outside the
	 * world and the layer is the world's own boundary.
	 *
	 * <p>The layer is fed to the search ring by ring (step distance from the camera's column), each ring just before the
	 * sections at the same step distance from the camera are processed. That keeps the queue in order of step distance
	 * from the camera section, which the line-of-sight test relies on.
	 */
	private void seeded(int y, int direction) {
		boolean outsideWorld = camYi < 0 || camYi >= height;
		if (Math.abs(camYi - y) > viewDist && !(outsideWorld && (y == 0 || y == height - 1))) {
			return;
		}
		int rings = viewDist * 2;
		for (int ring = 0; ring <= rings || qHead != qTail; ring++) {
			if (ring == 0) {
				seed(camX, y, camZ, direction);
			} else if (ring <= rings) {
				for (int i = 0; i < ring; i++) {
					seed(camX + i, y, camZ - ring + i, direction);
					seed(camX + ring - i, y, camZ + i, direction);
					seed(camX - i, y, camZ + ring - i, direction);
					seed(camX - ring + i, y, camZ - i, direction);
				}
			}
			int end = qTail;
			while (qHead != end) {
				process(queue[qHead++ & queueMask]);
			}
		}
	}

	private void seed(int x, int y, int z, int direction) {
		if (Math.abs(x - camX) > viewDist || Math.abs(z - camZ) > viewDist) {
			return;
		}
		int s = slotAt(x, y, z);
		if (s >= 0 && ChunkTrackingView.isInViewDistance(camX, camZ, viewDist, x, z)) {
			int v = vis[s] & 0xFF;
			vis[s] = (byte) (v | V_ACTIVE | V_QUEUED | 1 << direction);
			if ((v & V_QUEUED) == 0) {
				push(s);
			}
			if ((v & V_ACTIVE) == 0) {
				activated(s);
			}
		}
	}

	private void push(int slot) {
		queue[qTail++ & queueMask] = slot;
	}

	private void drain() {
		while (qHead != qTail) {
			process(queue[qHead++ & queueMask]);
		}
	}

	private void process(int n) {
		int v = vis[n] & 0xFF;
		vis[n] = (byte) (v & ~V_QUEUED);
		if ((v & V_ACTIVE) == 0) {
			return;
		}
		int exits;
		if (n == startSlot) {
			exits = 63;
		} else {
			long c = conn[n];
			if (c == 0) {
				return;
			}
			if (c == ALL) {
				exits = 63;
			} else {
				exits = 0;
				int in = v & V_IN;
				while (in != 0) {
					int d = Integer.numberOfTrailingZeros(in);
					in &= in - 1;
					// entered by moving in direction d = through the face d ^ 1: row d ^ 1 lists the faces it sees
					exits |= (int) (c >>> ((d ^ 1) * 6)) & 63;
				}
			}
		}
		int x = secX[n], y = secY[n] - yBase, z = secZ[n];
		int dx = x - camX, dy = y - camYi, dz = z - camZ;
		// never back towards the camera section on an axis
		if (dx > 0) {
			exits &= ~(1 << WEST);
		} else if (dx < 0) {
			exits &= ~(1 << EAST);
		}
		if (dz > 0) {
			exits &= ~(1 << NORTH);
		} else if (dz < 0) {
			exits &= ~(1 << SOUTH);
		}
		if (dy > 0 || y <= yLo || Math.abs(dy - 1) > viewDist) {
			exits &= ~(1 << DOWN);
		}
		if (dy < 0 || y >= yHi || Math.abs(dy + 1) > viewDist) {
			exits &= ~(1 << UP);
		}
		if (exits == 0) {
			return;
		}
		if ((exits & 1 << DOWN) != 0) {
			int m = slotAt(x, y - 1, z);
			if (m >= 0) {
				enter(m, DOWN, x, y - 1, z);
			}
		}
		if ((exits & 1 << UP) != 0) {
			int m = slotAt(x, y + 1, z);
			if (m >= 0) {
				enter(m, UP, x, y + 1, z);
			}
		}
		if ((exits & 1 << NORTH) != 0) {
			side(x, y, z - 1, NORTH);
		}
		if ((exits & 1 << SOUTH) != 0) {
			side(x, y, z + 1, SOUTH);
		}
		if ((exits & 1 << WEST) != 0) {
			side(x - 1, y, z, WEST);
		}
		if ((exits & 1 << EAST) != 0) {
			side(x + 1, y, z, EAST);
		}
	}

	private void side(int x, int y, int z, int direction) {
		int m = slotAt(x, y, z);
		if (m >= 0 && ChunkTrackingView.isInViewDistance(camX, camZ, viewDist, x, z)) {
			enter(m, direction, x, y, z);
		}
	}

	private void enter(int m, int direction, int x, int y, int z) {
		int v = vis[m] & 0xFF;
		int bit = 1 << direction;
		if ((v & bit) != 0) {
			return;
		}
		v |= bit;
		if ((v & V_ACTIVE) == 0) {
			if (!lineOfSight(x, y, z)) {
				vis[m] = (byte) v;
				return;
			}
			v |= V_ACTIVE | V_QUEUED;
			vis[m] = (byte) v;
			push(m);
			activated(m);
			return;
		}
		// a new way in can open new ways out
		if ((v & V_QUEUED) == 0) {
			v |= V_QUEUED;
			push(m);
		}
		vis[m] = (byte) v;
	}

	private void activated(int slot) {
		if ((flags[slot] & F_GEOMETRY) != 0) {
			drawableAdded(slot);
		}
		if (incremental) {
			wake(slot);
		}
	}

	/**
	 * Can any ray from the camera section reach section {@code (x, y, z)}? Every such ray crosses the layer one step
	 * nearer the camera along the dominant axis inside the hull of camera section and target: lateral offsets
	 * {@code [⌊|d|·(D−2)/D⌋, |d|]} towards the target, D the dominant distance. One active section there is enough.
	 */
	private boolean lineOfSight(int x, int y, int z) {
		int dx = x - camX, dy = y - camYi, dz = z - camZ;
		int ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
		int d = Math.max(ax, Math.max(ay, az));
		if (d <= 1) {
			return true;
		}
		int sx = Integer.signum(dx), sy = Integer.signum(dy), sz = Integer.signum(dz);
		int lowX = ax * (d - 2) / d, lowY = ay * (d - 2) / d, lowZ = az * (d - 2) / d;
		if (ax == d) {
			int px = x - sx;
			for (int ly = ay; ly >= lowY; ly--) {
				for (int lz = az; lz >= lowZ; lz--) {
					if (passable(px, camYi + sy * ly, camZ + sz * lz)) {
						return true;
					}
				}
			}
		} else if (az == d) {
			int pz = z - sz;
			for (int ly = ay; ly >= lowY; ly--) {
				for (int lx = ax; lx >= lowX; lx--) {
					if (passable(camX + sx * lx, camYi + sy * ly, pz)) {
						return true;
					}
				}
			}
		} else {
			int py = y - sy;
			for (int lx = ax; lx >= lowX; lx--) {
				for (int lz = az; lz >= lowZ; lz--) {
					if (passable(camX + sx * lx, py, camZ + sz * lz)) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/** Air outside the walked layers (only ever between a camera out there and the geometry) lets every ray through. */
	private boolean passable(int x, int y, int z) {
		if (y < yLo || y > yHi) {
			return true;
		}
		int s = slotAt(x, y, z);
		return s >= 0 && (vis[s] & V_ACTIVE) != 0;
	}

	/**
	 * Incremental only: {@code slot} became active after farther sections were already entered and refused for lack of
	 * a line of sight. It lies in the tested layer of exactly those sections up to two steps farther from the camera
	 * on each axis (either side on an axis where it is level with the camera); re-test them.
	 */
	private void wake(int slot) {
		int x = secX[slot], y = secY[slot] - yBase, z = secZ[slot];
		int dx = x - camX, dy = y - camYi, dz = z - camZ;
		int x0 = dx < 0 ? -2 : dx > 0 ? 0 : -2, x1 = dx < 0 ? 0 : 2;
		int y0 = dy < 0 ? -2 : dy > 0 ? 0 : -2, y1 = dy < 0 ? 0 : 2;
		int z0 = dz < 0 ? -2 : dz > 0 ? 0 : -2, z1 = dz < 0 ? 0 : 2;
		for (int oy = y0; oy <= y1; oy++) {
			int by = y + oy;
			if (by < yLo || by > yHi) {
				continue;
			}
			for (int oz = z0; oz <= z1; oz++) {
				for (int ox = x0; ox <= x1; ox++) {
					int b = slotAt(x + ox, by, z + oz);
					if (b < 0 || b == slot) {
						continue;
					}
					int v = vis[b] & 0xFF;
					if ((v & V_IN) != 0 && (v & V_ACTIVE) == 0 && lineOfSight(x + ox, by, z + oz)) {
						vis[b] = (byte) (v | V_ACTIVE | V_QUEUED);
						push(b);
						activated(b);
					}
				}
			}
		}
	}

	// ================================================================== pass

	/**
	 * Writes this frame's sections to {@code out} (after {@code beginDrawn}), front to back: active, with geometry, inside the view given by
	 * {@code cone}, and not fully fogged for a camera at {@code (cx, cy, cz)} ({@link Culling#fogged}; infinite limits
	 * switch the fog test off).
	 */
	void emit(VisibleSnapshot out, ViewCone cone, double cx, double cy, double cz, double cylinderLimit, double sphereLimit) {
		final double fx = cone.ox, fy = cone.oy, fz = cone.oz;
		fogCulled = 0;
		membershipDirty = false;
		if (activeGeom <= 0 || yHi < yLo) {
			return;
		}
		final double cyl2 = cylinderLimit * cylinderLimit, sph2 = sphereLimit * sphereLimit;
		final int vd = viewDist, h = height, base = yBase, camYi = this.camYi;
		final int txMin = (camX - vd) >> TILE_SHIFT, txMax = (camX + vd) >> TILE_SHIFT;
		final int tzMin = (camZ - vd) >> TILE_SHIFT, tzMax = (camZ + vd) >> TILE_SHIFT;
		final int ctx = camX >> TILE_SHIFT, ctz = camZ >> TILE_SHIFT;
		ensureOrder(Math.max(Math.max(ctx - txMin, txMax - ctx), Math.max(ctz - tzMin, tzMax - ctz)));
		final int[] grid = this.grid;
		final byte[] draw = this.draw;
		final short[] colLo = this.colLo, colHi = this.colHi;
		final int unassigned = 1 << MeshMeta.UNASSIGNED;
		final int allPlanes = cone.planes();
		final int span = Culling.SECTION << TILE_SHIFT;
		// a section's lower edge at grid height y lies (y + base) · 16 − fy above the cone's origin
		final double yOrigin = fy - (base << 4);
		int fog = 0;

		for (int i = 0, n = orderCount; i < n; i++) {
			int tx = ctx + orderDx[i], tz = ctz + orderDz[i];
			if (tx < txMin || tx > txMax || tz < tzMin || tz > tzMax) {
				continue;
			}
			int t = ((tz & tileMask) << tileBits) | (tx & tileMask);
			int tlo = tileLo[t], thi = tileHi[t];
			if (tlo > thi) {
				continue;
			}
			int tbx = tx << (TILE_SHIFT + 4), tbz = tz << (TILE_SHIFT + 4);
			int tilePlanes = cone.test(allPlanes, (float) (tbx - fx), (float) ((tlo << 4) - yOrigin), (float) (tbz - fz), (float) (tbx + span - fx),
					(float) ((thi << 4) + Culling.SECTION - yOrigin), (float) (tbz + span - fz));
			if (tilePlanes == ViewCone.OUTSIDE) {
				continue;
			}
			nearFirst(xo, tx << TILE_SHIFT, camX);
			nearFirst(zo, tz << TILE_SHIFT, camZ);
			for (int xi = 0; xi < 4; xi++) {
				int wx = xo[xi];
				int ox = wx << 4;
				double gapX = Culling.axisGap(cx, ox);
				int maskX = unassigned | (cx < ox + Culling.SECTION ? 1 << MeshMeta.WEST : 0) | (cx > ox ? 1 << MeshMeta.EAST : 0);
				float rx = (float) (ox - fx);
				for (int zi = 0; zi < 4; zi++) {
					int wz = zo[zi];
					int col = ((wz & mask) << shift) | (wx & mask);
					int lo = colLo[col], hi = colHi[col];
					if (lo > hi) {
						continue;
					}
					int oz = wz << 4;
					if (tilePlanes != 0) {
						float rz = (float) (oz - fz);
						int planes = cone.test(tilePlanes, rx, (float) ((lo << 4) - yOrigin), rz, rx + Culling.SECTION, (float) ((hi << 4) + Culling.SECTION - yOrigin),
								rz + Culling.SECTION);
						if (planes == ViewCone.OUTSIDE) {
							continue;
						}
						if (planes != 0) {
							// the planes the column straddles leave a range of heights: no test per section
							cone.columnRange(planes, rx, rz);
							double from = (cone.rangeLo + yOrigin) * 0.0625, to = (cone.rangeHi + yOrigin) * 0.0625;
							if (from > lo) {
								lo = (int) Math.ceil(from);
							}
							if (to < hi) {
								hi = (int) Math.floor(to);
							}
							if (lo > hi) {
								continue;
							}
						}
					}
					int cb = col * h;
					double gapZ = Culling.axisGap(cz, oz);
					double h2 = gapX * gapX + gapZ * gapZ;
					if (h2 > cyl2 || h2 > sph2) {
						// the whole column lies behind the fog: count what the view would have shown of it
						for (int y = lo; y <= hi; y++) {
							fog += draw[cb + y];
						}
						continue;
					}
					int maskXZ = maskX | (cz < oz + Culling.SECTION ? 1 << MeshMeta.NORTH : 0) | (cz > oz ? 1 << MeshMeta.SOUTH : 0);
					int y0 = camYi < lo ? lo : Math.min(camYi, hi);
					// the camera's own height first, then down, then up: nearest first in both directions
					for (int pass = 0; pass < 2; pass++) {
						int y = pass == 0 ? y0 : y0 + 1;
						int end = pass == 0 ? lo - 1 : hi + 1;
						int step = pass == 0 ? -1 : 1;
						for (; y != end; y += step) {
							if (draw[cb + y] == 0) {
								continue;
							}
							int oy = (y + base) << 4;
							double gapY = Culling.axisGap(cy, oy);
							if (gapY > cylinderLimit || h2 + gapY * gapY > sph2) {
								fog++;
								continue;
							}
							int m = maskXZ | (cy < oy + Culling.SECTION ? 1 << MeshMeta.DOWN : 0) | (cy > oy ? 1 << MeshMeta.UP : 0);
							out.emitDrawn(grid[cb + y] - 1, (byte) m);
						}
					}
				}
			}
		}
		fogCulled = fog;
	}

	/** The four section coordinates {@code base .. base + 3}, nearest to {@code cam} first. */
	private static void nearFirst(int[] o, int base, int cam) {
		if (cam <= base) {
			o[0] = base;
			o[1] = base + 1;
			o[2] = base + 2;
			o[3] = base + 3;
		} else if (cam >= base + 3) {
			o[0] = base + 3;
			o[1] = base + 2;
			o[2] = base + 1;
			o[3] = base;
		} else {
			int n = 0;
			o[n++] = cam;
			for (int k = 1; n < 4; k++) {
				if (cam - k >= base) {
					o[n++] = cam - k;
				}
				if (cam + k <= base + 3) {
					o[n++] = cam + k;
				}
			}
		}
	}

	/** Tile offsets within {@code radius}, nearest first. A table for a larger radius serves a smaller one. */
	private void ensureOrder(int radius) {
		if (radius <= orderRadius) {
			return;
		}
		int side = radius * 2 + 1;
		long[] keys = new long[side * side];
		int n = 0;
		for (int dz = -radius; dz <= radius; dz++) {
			for (int dx = -radius; dx <= radius; dx++) {
				keys[n++] = (long) (dx * dx + dz * dz) << 32 | (long) (dz + radius) << 16 | (dx + radius);
			}
		}
		Arrays.sort(keys);
		orderDx = new byte[n];
		orderDz = new byte[n];
		for (int i = 0; i < n; i++) {
			orderDx[i] = (byte) ((int) (keys[i] & 0xFFFF) - radius);
			orderDz[i] = (byte) ((int) (keys[i] >>> 16 & 0xFFFF) - radius);
		}
		orderRadius = radius;
		orderCount = n;
	}

	// ================================================================== reads

	boolean membershipDirty() {
		return membershipDirty;
	}

	/** Search work waits: a full search is due or published meshes are queued. */
	boolean pending() {
		return fullNow || qHead != qTail;
	}

	int blockEntityVersion() {
		return blockEntityVersion;
	}

	boolean hasBlockEntities(int slot) {
		return slot >= 0 && slot < capacity && (flags[slot] & F_BLOCK_ENTITIES) != 0;
	}

	int flags(int slot) {
		return slot >= 0 && slot < capacity ? flags[slot] : 0;
	}

	long connectivity(int slot) {
		return slot >= 0 && slot < capacity ? conn[slot] : 0;
	}

	/** The search reached the slot and found a line of sight to it. */
	boolean active(int slot) {
		return slot >= 0 && slot < capacity && (vis[slot] & V_ACTIVE) != 0;
	}

	/** True while the slot holds a section that never had a mesh (neither built nor known to be empty). */
	boolean neverBuilt(int slot) {
		return slot >= 0 && slot < capacity && (flags[slot] & (F_LIVE | F_OPEN | F_COMPILED)) == F_LIVE;
	}

	/** Sections with geometry the mirror knows of. */
	int geometrySections() {
		return geomTotal;
	}

	/** Of those, the ones the search can see from the camera section (any direction). */
	int reachableSections() {
		return activeGeom;
	}

	int fogCulled() {
		return fogCulled;
	}

	long fullRuns() {
		return fullRuns;
	}

	long incrementalRuns() {
		return incrementalRuns;
	}

	long lastFullNanos() {
		return lastFullNanos;
	}

	int liveSections() {
		return live;
	}

	/** The state of the search in one line, for the log. */
	String describe() {
		StringBuilder shared = new StringBuilder();
		for (int slot = 0, shown = 0; slot < capacity && shown < 4; slot++) {
			if ((flags[slot] & F_LIVE) != 0 && cell[slot] < 0 && height > 0) {
				int y = secY[slot] - yBase;
				int holder = y >= 0 && y < height ? grid[cellIndex(secX[slot], y, secZ[slot])] - 1 : -2;
				shared.append(" [slot ").append(slot).append(" at ").append(secX[slot]).append(',').append(secY[slot]).append(',').append(secZ[slot])
						.append(" held by ").append(holder);
				if (holder >= 0) {
					shared.append(" at ").append(secX[holder]).append(',').append(secY[holder]).append(',').append(secZ[holder]);
				}
				shared.append(']');
				shown++;
			}
		}
		return shared + "live=" + live + " capacity=" + capacity + " grid=" + size + "²×" + height + " yBase=" + yBase + " walked=[" + yLo + "," + yHi + "] camera=("
				+ camX + "," + camY + "," + camZ + ") viewDistance=" + viewDist + " ready=" + ready + " start=" + startSlot + " sharedCells=" + evicted
				+ " geometry=" + geomTotal + " reachable=" + activeGeom + " full=" + fullRuns + " incremental=" + incrementalRuns;
	}
}
