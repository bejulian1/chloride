package no.chloride.gpu;

import no.chloride.core.MeshMeta;

/**
 * Face-bucket culling as pure arithmetic (no Minecraft, no GPU): which of a section's seven face buckets can face the
 * camera, and how the buckets that are drawn collapse into as few contiguous quad ranges as possible.
 *
 * <p>A layer's vertex data holds its quads sorted by bucket in the order {@code −X, −Z, −Y, unassigned, +Y, +Z, +X}
 * ({@link MeshMeta}). A quad in a direction bucket lies in one axis-aligned plane inside the section box and faces
 * along that axis, so it can only be seen from the half space in front of its plane. For a section with smallest corner
 * {@code (ox, oy, oz)} that gives: −X faces need {@code camX < ox + 16}, +X faces {@code camX > ox}, and the same for Y
 * and Z. A culled bucket therefore holds nothing but back faces, which the rasteriser would have thrown away after
 * shading their vertices – skipping them changes no pixel.
 */
public final class FaceRanges {
	/** A culled gap of at most this many quads is drawn anyway when it joins two ranges into one indirect command. */
	public static final int MERGE_GAP_QUADS = 16;
	/**
	 * At most this many ranges come out of one layer: the unassigned bucket in the middle is always drawn, so the three
	 * direction buckets on each side of it cannot alternate into a fourth range.
	 */
	public static final int MAX_RANGES = 3;

	private static final int UNASSIGNED_BIT = 1 << MeshMeta.UNASSIGNED;

	private FaceRanges() {
	}

	/** Bit b set: bucket b may face a camera at {@code (camX, camY, camZ)}. The unassigned bucket always is. */
	public static int visibleMask(double camX, double camY, double camZ, int ox, int oy, int oz) {
		int mask = UNASSIGNED_BIT;
		if (camX < ox + 16) {
			mask |= 1 << MeshMeta.WEST;
		}
		if (camX > ox) {
			mask |= 1 << MeshMeta.EAST;
		}
		if (camY < oy + 16) {
			mask |= 1 << MeshMeta.DOWN;
		}
		if (camY > oy) {
			mask |= 1 << MeshMeta.UP;
		}
		if (camZ < oz + 16) {
			mask |= 1 << MeshMeta.NORTH;
		}
		if (camZ > oz) {
			mask |= 1 << MeshMeta.SOUTH;
		}
		return mask;
	}

	/**
	 * Collapses the drawn buckets of one layer into quad ranges. A culled bucket between two drawn ones is drawn with them
	 * when it is small ({@link #MERGE_GAP_QUADS}): one command less is worth more than a few back faces.
	 *
	 * @param quads  bucket sizes in quads, {@code quads[offset + b]} for bucket b
	 * @param mask   buckets to draw; the unassigned bucket is drawn whatever the mask says
	 * @param out    receives {@code (firstQuad, quadCount)} pairs, at least {@code 2 * MAX_RANGES} long
	 * @return bits 0–2: number of ranges · bits 3–5: buckets skipped · bits 6+: quads skipped
	 */
	public static long ranges(char[] quads, int offset, int mask, int[] out) {
		mask |= UNASSIGNED_BIT;
		int count = 0;
		int culledQuads = 0, culledBuckets = 0;
		int position = 0;                  // first quad of the current bucket
		int runStart = -1, runEnd = 0;     // the open range: first quad, one past its last drawn quad
		int gapQuads = 0, gapBuckets = 0;  // culled buckets since runEnd, not yet decided
		for (int b = 0; b < MeshMeta.FACES; b++) {
			int n = quads[offset + b];
			if (n == 0) {
				continue;
			}
			if ((mask & (1 << b)) != 0) {
				if (runStart >= 0 && gapQuads > MERGE_GAP_QUADS) {
					out[count * 2] = runStart;
					out[count * 2 + 1] = runEnd - runStart;
					count++;
					culledQuads += gapQuads;
					culledBuckets += gapBuckets;
					runStart = -1;
				}
				if (runStart < 0) {
					runStart = position;
				}
				gapQuads = 0;
				gapBuckets = 0;
				runEnd = position + n;
			} else if (runStart >= 0) {
				gapQuads += n;
				gapBuckets++;
			} else {
				culledQuads += n;
				culledBuckets++;
			}
			position += n;
		}
		if (runStart >= 0) {
			out[count * 2] = runStart;
			out[count * 2 + 1] = runEnd - runStart;
			count++;
			culledQuads += gapQuads;
			culledBuckets += gapBuckets;
		}
		return (long) culledQuads << 6 | (long) culledBuckets << 3 | count;
	}
}
