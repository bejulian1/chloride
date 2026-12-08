package no.chloride.graph;

import org.joml.Matrix4fc;

/**
 * The volume a frame's sections are cut to: a handful of planes seen from an origin. Three shapes:
 * <ul>
 * <li><b>view</b> ({@link #setView}, the default) – for a plain perspective view: the four side planes of the cull matrix
 * seen from the eye itself, and a plane through the eye across the view direction. Nothing is added but what the picture
 * can really show beyond the cull matrix: a margin in blocks (block models reaching out of their section, view bobbing
 * shifting the eye) and, when the picture is turned against the cull matrix (bobbing, damage tilt, nausea), side planes
 * opened by exactly as much as that turn needs;</li>
 * <li><b>exact</b> ({@link #setExact}) – the six planes of the cull matrix as they are, seen from the backed-off camera
 * vanilla tests its sections from: the fallback for every view that is not a plain perspective;</li>
 * <li><b>guarded</b> ({@link #setGuarded}, only with {@code -Dchloride.graphGuard=true}) – the four side planes each
 * opened by a few degrees and the whole pyramid pulled a few blocks back along the view direction. A set cut to this
 * volume stays right for every later frame whose own view pyramid lies inside it – {@link #covers} – so turning the
 * camera a little or moving it a little needs no new pass and no new set. The price is a band of sections just outside
 * the screen.</li>
 * </ul>
 * Boxes are tested hierarchically: {@link #test} takes the planes the enclosing box straddled and returns the ones this
 * box straddles, so a box deep inside costs nothing and one at an edge is tested against that edge only;
 * {@link #columnRange} turns the planes a chunk column straddles into the range of heights that lie inside, so the
 * sections of the column need no test of their own. No allocation after construction.
 */
final class ViewCone {
	/** {@link #test}: the box lies wholly beyond one of the planes. */
	static final int OUTSIDE = -1;
	/** Slack of the box test in blocks: rounding can never drop a box that touches the volume. */
	private static final float EPSILON = 0.02F;
	private static final float MAX_HALF_ANGLE = (float) Math.toRadians(89.0);
	/** Side of a section and the tolerance of {@link #columnRange} in blocks (on top of {@link #EPSILON}). */
	private static final float SECTION = 16.0F, RANGE_SLACK = 0.02F;
	/** Sine of the angle an edge must have moved outwards since the previous cut for its sides to lead (about 0.2°). */
	private static final float LEAD_SIN = 0.004F;
	/** Edge {@code e} is where the side planes {@code EDGE_A[e]} and {@code EDGE_B[e]} meet (0 left, 1 right, 2 bottom, 3 top). */
	private static final int[] EDGE_A = {0, 3, 1, 2}, EDGE_B = {3, 1, 2, 0};

	private final float[] nx = new float[6], ny = new float[6], nz = new float[6], nd = new float[6];
	/** Per plane: {@code -1 / ny}, or 0 for a plane that (all but) stands upright – it cuts no height away. */
	private final float[] invY = new float[6];
	private int count;
	/** {@link #columnRange}: the block heights (relative to the origin) a section's lower edge may have. */
	float rangeLo, rangeHi;
	/** The point the planes are relative to. */
	double ox, oy, oz;
	private boolean guarded;
	/** Unit edge rays of the frame a guarded cone was built for. */
	private final float[] qx = new float[4], qy = new float[4], qz = new float[4];

	// scratch: the side planes, view direction and edge rays of a matrix, and planes being turned
	private final float[] sx = new float[4], sy = new float[4], sz = new float[4], sd = new float[4];
	private final float[] tx = new float[4], ty = new float[4], tz = new float[4];
	private float wx, wy, wz;
	private final float[] ex = new float[4], ey = new float[4], ez = new float[4];

	boolean guarded() {
		return guarded;
	}

	/** The six planes of {@code m}, seen from {@code (ax, ay, az)}. */
	void setExact(Matrix4fc m, double ax, double ay, double az) {
		plane(0, m.m03() + m.m00(), m.m13() + m.m10(), m.m23() + m.m20(), m.m33() + m.m30());
		plane(1, m.m03() - m.m00(), m.m13() - m.m10(), m.m23() - m.m20(), m.m33() - m.m30());
		plane(2, m.m03() + m.m01(), m.m13() + m.m11(), m.m23() + m.m21(), m.m33() + m.m31());
		plane(3, m.m03() - m.m01(), m.m13() - m.m11(), m.m23() - m.m21(), m.m33() - m.m31());
		plane(4, m.m03() + m.m02(), m.m13() + m.m12(), m.m23() + m.m22(), m.m33() + m.m32());
		plane(5, m.m03() - m.m02(), m.m13() - m.m12(), m.m23() - m.m22(), m.m33() - m.m32());
		count = 6;
		ox = ax;
		oy = ay;
		oz = az;
		guarded = false;
		ready();
	}

	/**
	 * The view of {@code m} from the eye {@code (ax, ay, az)} itself: its four side planes and a plane through the eye
	 * across the view direction – the far plane is left out, the render distance ends the set long before it.
	 *
	 * <p>{@code margin} (blocks) moves every plane outwards: whatever lies within that distance of the view pyramid is
	 * kept. {@code turn} (the sine of an angle) is how far the picture may be turned against {@code m} about the eye, in
	 * any direction: every side plane is opened until it holds each ray within that angle of the pyramid. A plane does
	 * when each of the pyramid's four edge rays lies at least that angle inside it (a ray of the pyramid is a positive
	 * mix of the edges, and normalising the mix only moves it further in), so the plane is turned about the line across
	 * its face by the angle whose sine is {@code turn / cos(half the face's width)} – its own two edges then lie exactly
	 * {@code turn} inside. A turned picture also has no fixed plane across the view, so that one is left out then.
	 *
	 * @return false when {@code m} is no plain perspective view or the turn opens a plane past a right angle – nothing
	 * was set, use {@link #setExact}
	 */
	boolean setView(Matrix4fc m, double ax, double ay, double az, float turn, float margin) {
		if (!(turn >= 0) || !(margin >= 0) || !sides(m) || !edges()) {
			return false;
		}
		if (turn > 0) {
			for (int i = 0; i < 4; i++) {
				float a = sx[i], b = sy[i], c = sz[i];
				float sin = wx * a + wy * b + wz * c;
				float ux = wx - sin * a, uy = wy - sin * b, uz = wz - sin * c;
				float ulen = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
				if (!(ulen > 1e-4F)) {
					return false;
				}
				ux /= ulen;
				uy /= ulen;
				uz /= ulen;
				// the face of this plane lies between the two edges that have it as a side
				float narrow = 1;
				for (int e = 0; e < 4; e++) {
					if (EDGE_A[e] == i || EDGE_B[e] == i) {
						narrow = Math.min(narrow, ux * ex[e] + uy * ey[e] + uz * ez[e]);
					}
				}
				if (!(narrow > 0.05F)) {
					return false;
				}
				float open = turn / narrow * 1.001F + 1e-4F;
				if (!(open < 1) || (float) Math.asin(open) + (float) Math.asin(Math.min(1, Math.max(0, sin))) > MAX_HALF_ANGLE) {
					return false;
				}
				float cos = (float) Math.sqrt(1 - open * open);
				float pa = a * cos + ux * open, pb = b * cos + uy * open, pc = c * cos + uz * open;
				// every edge of the pyramid must lie the whole turn inside the opened plane (the far two do by a wide margin)
				for (int e = 0; e < 4; e++) {
					if (!(pa * ex[e] + pb * ey[e] + pc * ez[e] >= turn)) {
						return false;
					}
				}
				tx[i] = pa;
				ty[i] = pb;
				tz[i] = pc;
			}
			for (int i = 0; i < 4; i++) {
				plane(i, tx[i], ty[i], tz[i], margin);
			}
			count = 4;
		} else {
			for (int i = 0; i < 4; i++) {
				plane(i, sx[i], sy[i], sz[i], margin);
			}
			plane(4, wx, wy, wz, margin);
			count = 5;
		}
		ox = ax;
		oy = ay;
		oz = az;
		guarded = false;
		ready();
		return true;
	}

	/** After the planes were set: what {@link #columnRange} needs of them. */
	private void ready() {
		for (int i = 0; i < count; i++) {
			float b = ny[i];
			invY[i] = Math.abs(b) > 1e-5F ? -1.0F / b : 0;
		}
	}

	private void plane(int i, float a, float b, float c, float d) {
		float len = (float) Math.sqrt(a * a + b * b + c * c);
		if (len > 0 && Float.isFinite(len)) {
			nx[i] = a / len;
			ny[i] = b / len;
			nz[i] = c / len;
			nd[i] = d / len;
		} else {
			// a degenerate plane cuts nothing away
			nx[i] = ny[i] = nz[i] = 0;
			nd[i] = 1;
		}
	}

	/**
	 * Reads the four side planes (left, right, bottom, top; unit normals pointing inwards) and the unit view direction
	 * of {@code m} into the scratch fields.
	 *
	 * @return false unless {@code m} is a plain perspective view: side planes through the eye, the view direction inside
	 */
	private boolean sides(Matrix4fc m) {
		side(0, m.m03() + m.m00(), m.m13() + m.m10(), m.m23() + m.m20(), m.m33() + m.m30());
		side(1, m.m03() - m.m00(), m.m13() - m.m10(), m.m23() - m.m20(), m.m33() - m.m30());
		side(2, m.m03() + m.m01(), m.m13() + m.m11(), m.m23() + m.m21(), m.m33() + m.m31());
		side(3, m.m03() - m.m01(), m.m13() - m.m11(), m.m23() - m.m21(), m.m33() - m.m31());
		// the view vector is the transposed third row of projection × view
		float vx = m.m02(), vy = m.m12(), vz = m.m22();
		float len = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
		if (!(len > 1e-6F) || !Float.isFinite(len)) {
			return false;
		}
		vx /= len;
		vy /= len;
		vz /= len;
		int inside = 0;
		for (int i = 0; i < 4; i++) {
			if (!(Math.abs(sd[i]) <= 1e-4F)) {
				return false;
			}
			float dot = vx * sx[i] + vy * sy[i] + vz * sz[i];
			if (dot > 1e-3F) {
				inside++;
			} else if (dot < -1e-3F) {
				inside--;
			} else {
				return false;
			}
		}
		if (inside == -4) {
			vx = -vx;
			vy = -vy;
			vz = -vz;
		} else if (inside != 4) {
			return false;
		}
		wx = vx;
		wy = vy;
		wz = vz;
		return true;
	}

	private void side(int i, float a, float b, float c, float d) {
		float len = (float) Math.sqrt(a * a + b * b + c * c);
		if (len > 0 && Float.isFinite(len)) {
			sx[i] = a / len;
			sy[i] = b / len;
			sz[i] = c / len;
			sd[i] = d / len;
		} else {
			sx[i] = sy[i] = sz[i] = 0;
			sd[i] = Float.NaN;
		}
	}

	/**
	 * The four unit edge rays of the pyramid read by {@link #sides} – where two neighbouring side planes meet, pointing
	 * forwards – into the scratch fields.
	 */
	private boolean edges() {
		for (int e = 0; e < 4; e++) {
			int a = EDGE_A[e], b = EDGE_B[e];
			float rx = sy[a] * sz[b] - sz[a] * sy[b];
			float ry = sz[a] * sx[b] - sx[a] * sz[b];
			float rz = sx[a] * sy[b] - sy[a] * sx[b];
			float len = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
			if (!(len > 1e-6F)) {
				return false;
			}
			if (rx * wx + ry * wy + rz * wz < 0) {
				len = -len;
			}
			ex[e] = rx / len;
			ey[e] = ry / len;
			ez[e] = rz / len;
		}
		return true;
	}

	/**
	 * The guarded shape of {@code m} seen from {@code (ax, ay, az)}: every side plane opened by {@code degrees}, the eye
	 * pulled {@code back} blocks back. With {@code lead} (and a guarded shape already in place – the previous cut, a
	 * moment ago), the sides the view is turning towards get {@code leadDegrees} more: those where an edge of the pyramid
	 * has moved outwards since that cut. Turning about the vertical axis with a pitched camera moves the corners across
	 * the top and bottom planes as well, so those lead too.
	 *
	 * @return false when {@code m} is no plain perspective view – nothing was set, use {@link #setExact}
	 */
	boolean setGuarded(Matrix4fc m, double ax, double ay, double az, float degrees, float leadDegrees, float back, boolean lead) {
		if (!sides(m) || !edges()) {
			return false;
		}
		boolean turning = lead && guarded;
		for (int i = 0; i < 4; i++) {
			float a = sx[i], b = sy[i], c = sz[i];
			float sin = wx * a + wy * b + wz * c;
			// the part of the view direction that lies in the plane: turning the normal towards it opens the plane
			float ux = wx - sin * a, uy = wy - sin * b, uz = wz - sin * c;
			float ulen = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
			float open = degrees;
			if (turning) {
				for (int e = 0; e < 4; e++) {
					// an edge of this side lay inside the side's plane at the previous cut: it is on its way out
					if ((EDGE_A[e] == i || EDGE_B[e] == i) && qx[e] * a + qy[e] * b + qz[e] * c > LEAD_SIN) {
						open += leadDegrees;
						break;
					}
				}
			}
			float angle = Math.min((float) Math.toRadians(open), Math.max(0, MAX_HALF_ANGLE - (float) Math.asin(Math.min(1, sin))));
			if (ulen > 1e-6F && angle > 0) {
				float cos = (float) Math.cos(angle), s = (float) Math.sin(angle) / ulen;
				a = a * cos + ux * s;
				b = b * cos + uy * s;
				c = c * cos + uz * s;
			}
			plane(i, a, b, c, 0);
		}
		plane(4, wx, wy, wz, 0);
		count = 5;
		ox = ax - wx * back;
		oy = ay - wy * back;
		oz = az - wz * back;
		for (int e = 0; e < 4; e++) {
			qx[e] = ex[e];
			qy[e] = ey[e];
			qz[e] = ez[e];
		}
		guarded = true;
		ready();
		return true;
	}

	/**
	 * Does this (guarded) volume contain the whole view pyramid of {@code m} seen from {@code (ax, ay, az)}? True when
	 * the eye and the pyramid's four edge rays lie inside every plane – then so does everything between them.
	 */
	boolean covers(Matrix4fc m, double ax, double ay, double az) {
		if (!guarded || !sides(m) || !edges()) {
			return false;
		}
		float px = (float) (ax - ox), py = (float) (ay - oy), pz = (float) (az - oz);
		for (int i = 0; i < count; i++) {
			float a = nx[i], b = ny[i], c = nz[i];
			if (a * px + b * py + c * pz < 0) {
				return false;
			}
			for (int e = 0; e < 4; e++) {
				if (a * ex[e] + b * ey[e] + c * ez[e] < 0) {
					return false;
				}
			}
		}
		return true;
	}

	/** Every plane: the mask to start {@link #test} with. */
	int planes() {
		return (1 << count) - 1;
	}

	/**
	 * The box, given relative to the origin, against the planes in {@code mask} (the ones a box around it straddles; it
	 * is inside all others).
	 *
	 * @return {@link #OUTSIDE} when it lies wholly beyond one of them, else the planes it straddles – 0 when it lies
	 * wholly inside
	 */
	int test(int mask, float x0, float y0, float z0, float x1, float y1, float z1) {
		int straddled = 0;
		for (int rest = mask; rest != 0; rest &= rest - 1) {
			int i = Integer.numberOfTrailingZeros(rest);
			float a = nx[i], b = ny[i], c = nz[i], d = nd[i];
			float far = a * (a > 0 ? x1 : x0) + b * (b > 0 ? y1 : y0) + c * (c > 0 ? z1 : z0) + d;
			if (far < -EPSILON) {
				return OUTSIDE;
			}
			float near = a * (a > 0 ? x0 : x1) + b * (b > 0 ? y0 : y1) + c * (c > 0 ? z0 : z1) + d;
			if (near < EPSILON) {
				straddled |= 1 << i;
			}
		}
		return straddled;
	}

	/**
	 * A chunk column whose corner {@code (x0, z0)} is given relative to the origin, against the planes in {@code mask}:
	 * sets {@link #rangeLo} and {@link #rangeHi} to the heights (of a section's lower edge, relative to the origin)
	 * between which a section of the column is not wholly beyond any of them. One division per plane instead of one
	 * test per section; the range errs outwards by {@link #RANGE_SLACK}.
	 */
	void columnRange(int mask, float x0, float z0) {
		float lo = Float.NEGATIVE_INFINITY, hi = Float.POSITIVE_INFINITY;
		for (int rest = mask; rest != 0; rest &= rest - 1) {
			int i = Integer.numberOfTrailingZeros(rest);
			float inv = invY[i];
			if (inv == 0) {
				continue; // an upright plane: the test of the column itself said all there is to say
			}
			float a = nx[i], b = ny[i], c = nz[i];
			// the box corner farthest along the normal is inside when b·y + k ≥ 0
			float k = a * (a > 0 ? x0 + SECTION : x0) + c * (c > 0 ? z0 + SECTION : z0) + nd[i] + EPSILON + (b > 0 ? b * SECTION : 0);
			float bound = k * inv;
			if (b > 0) {
				lo = Math.max(lo, bound - RANGE_SLACK);
			} else {
				hi = Math.min(hi, bound + RANGE_SLACK);
			}
		}
		rangeLo = lo;
		rangeHi = hi;
	}
}
