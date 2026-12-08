package no.chloride.graph;

import no.chloride.core.MeshMeta;
import org.joml.FrustumIntersection;
import org.joml.Matrix4fc;

/**
 * The pure geometry of graph: face masks, fog distance and the camera back-off of the section frustum. Static, no state,
 * no allocation – shared by the engine and the tests.
 */
public final class Culling {
	/** Side of a chunk section in blocks. */
	public static final int SECTION = 16;
	/**
	 * Extra distance (blocks) a section must lie beyond the fog end before it is dropped: block models may reach a little
	 * outside their section box, and their vertices must be fully fogged too.
	 */
	public static final float FOG_MARGIN = 2.0F;
	/** Grid of the camera cube the section frustum must contain (same rule vanilla uses for its section list). */
	public static final int CAMERA_CUBE = 8;
	/** Step of the back-off along the view vector, in blocks. */
	public static final float BACK_OFF_STEP = 4.0F;
	/** Upper bound of back-off steps (256 blocks); a degenerate matrix can never make the loop spin. */
	public static final int MAX_BACK_OFF_STEPS = 64;

	private Culling() {
	}

	/**
	 * docs/02 kap. 10.4: bucket WEST (normal −X) may face the camera when {@code camX < ox + 16}, EAST when
	 * {@code camX > ox}, likewise DOWN/UP for Y and NORTH/SOUTH for Z; UNASSIGNED is always set.
	 */
	public static byte faceMask(double camX, double camY, double camZ, int ox, int oy, int oz) {
		int m = 1 << MeshMeta.UNASSIGNED;
		if (camX < ox + SECTION) {
			m |= 1 << MeshMeta.WEST;
		}
		if (camX > ox) {
			m |= 1 << MeshMeta.EAST;
		}
		if (camY < oy + SECTION) {
			m |= 1 << MeshMeta.DOWN;
		}
		if (camY > oy) {
			m |= 1 << MeshMeta.UP;
		}
		if (camZ < oz + SECTION) {
			m |= 1 << MeshMeta.NORTH;
		}
		if (camZ > oz) {
			m |= 1 << MeshMeta.SOUTH;
		}
		return (byte) m;
	}

	/**
	 * True when every point of the section (grown by {@link #FOG_MARGIN}) is fully fogged. The terrain shader takes the
	 * larger of the environmental fog (spherical distance) and the render-distance fog (cylindrical distance
	 * {@code max(|xz|, |y|)}); since spherical ≥ cylindrical, a nearest point whose cylindrical distance is past
	 * {@code fogEnd = min(environmentalEnd, renderDistanceEnd)} is past both ends.
	 */
	public static boolean fullyFogged(double camX, double camY, double camZ, int ox, int oy, int oz, float fogEnd) {
		double limit = (double) fogEnd + FOG_MARGIN;
		double dy = axisGap(camY, oy);
		if (dy > limit) {
			return true;
		}
		double dx = axisGap(camX, ox);
		double dz = axisGap(camZ, oz);
		return dx * dx + dz * dz > limit * limit;
	}

	/** Distance from {@code cam} to the interval {@code [o, o + 16]} (0 inside). */
	public static double axisGap(double cam, int o) {
		if (cam < o) {
			return o - cam;
		}
		double hi = o + SECTION;
		return cam > hi ? cam - hi : 0.0;
	}

	/** A fog end as a culling limit: the end plus {@link #FOG_MARGIN}; no fog ({@code ≤ 0}, not finite) is infinitely far. */
	public static double fogLimit(float end) {
		return end > 0 && Float.isFinite(end) ? (double) end + FOG_MARGIN : Double.POSITIVE_INFINITY;
	}

	/**
	 * The tight form of {@link #fullyFogged}, with the two fog terms kept apart: the section is fully fogged when its
	 * nearest point lies beyond the render-distance fog measured cylindrically ({@code max(|xz|, |y|) > cylinderLimit})
	 * <em>or</em> beyond the environmental fog measured spherically ({@code |xyz| > sphereLimit}). Limits from
	 * {@link #fogLimit}.
	 */
	public static boolean fogged(double camX, double camY, double camZ, int ox, int oy, int oz, double cylinderLimit, double sphereLimit) {
		double dy = axisGap(camY, oy);
		if (dy > cylinderLimit) {
			return true;
		}
		double dx = axisGap(camX, ox);
		double dz = axisGap(camZ, oz);
		double h2 = dx * dx + dz * dz;
		return h2 > cylinderLimit * cylinderLimit || h2 + dy * dy > sphereLimit * sphereLimit;
	}

	/**
	 * Moves the apex of the frustum back along the view vector until the {@link #CAMERA_CUBE}-grid cell holding the
	 * camera lies fully inside it, the way vanilla shapes the frustum it tests sections against: a conservative margin
	 * against view bobbing and the small rotations vanilla's own list lags behind. Writes the moved apex to {@code out}.
	 */
	public static void backOff(FrustumIntersection planes, Matrix4fc m, double camX, double camY, double camZ, double[] out) {
		double x1 = Math.floor(camX / CAMERA_CUBE) * CAMERA_CUBE;
		double y1 = Math.floor(camY / CAMERA_CUBE) * CAMERA_CUBE;
		double z1 = Math.floor(camZ / CAMERA_CUBE) * CAMERA_CUBE;
		double x2 = Math.ceil(camX / CAMERA_CUBE) * CAMERA_CUBE;
		double y2 = Math.ceil(camY / CAMERA_CUBE) * CAMERA_CUBE;
		double z2 = Math.ceil(camZ / CAMERA_CUBE) * CAMERA_CUBE;
		// the view vector is the transposed third row of projection × view
		float vx = m.m02(), vy = m.m12(), vz = m.m22();
		double cx = camX, cy = camY, cz = camZ;
		for (int i = 0; i < MAX_BACK_OFF_STEPS; i++) {
			int r = planes.intersectAab((float) (x1 - cx), (float) (y1 - cy), (float) (z1 - cz), (float) (x2 - cx), (float) (y2 - cy), (float) (z2 - cz));
			if (r == FrustumIntersection.INSIDE) {
				break;
			}
			cx -= vx * BACK_OFF_STEP;
			cy -= vy * BACK_OFF_STEP;
			cz -= vz * BACK_OFF_STEP;
		}
		out[0] = cx;
		out[1] = cy;
		out[2] = cz;
	}

	/** Section box {@code [o, o + 16]³} against the planes seen from {@code (camX, camY, camZ)}; true unless fully outside. */
	public static boolean sectionInFrustum(FrustumIntersection planes, double camX, double camY, double camZ, int ox, int oy, int oz) {
		int r = planes.intersectAab((float) (ox - camX), (float) (oy - camY), (float) (oz - camZ),
				(float) (ox + SECTION - camX), (float) (oy + SECTION - camY), (float) (oz + SECTION - camZ));
		return r == FrustumIntersection.INSIDE || r == FrustumIntersection.INTERSECT;
	}
}
