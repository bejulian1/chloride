package no.chloride.mesh;

import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshTarget;
import no.chloride.core.QuadData;
import no.chloride.core.TerrainVertexFormat;
import org.lwjgl.system.MemoryUtil;

/**
 * Where finished quads go while a section is built: one growing native buffer per layer and face bucket, so the quads
 * come out sorted by bucket without a sorting pass. The buffers belong to the context and are reused for every section.
 */
final class QuadSink {
	static final int SLOTS = MeshMeta.LAYERS * MeshMeta.FACES;
	private static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();
	private static final int TRANSLUCENT = ChunkSectionLayer.TRANSLUCENT.ordinal();

	private final long[] addr = new long[SLOTS];
	private final int[] capacity = new int[SLOTS];
	private final int[] used = new int[SLOTS];
	private final int[] count = new int[SLOTS];
	private TerrainVertexFormat format;
	private int quadBytes;
	private int total;

	void begin(TerrainVertexFormat format) {
		this.format = format;
		this.quadBytes = format.vertexBytes() * 4;
		this.total = 0;
		for (int i = 0; i < SLOTS; i++) {
			used[i] = 0;
			count[i] = 0;
		}
	}

	/** Writes the quad into the bucket named by its {@code layer} and {@code face}. Translucent quads all share one bucket. */
	void put(QuadData quad) {
		int layer = quad.layer.ordinal();
		int slot = layer * MeshMeta.FACES + (layer == TRANSLUCENT ? MeshMeta.UNASSIGNED : quad.face);
		int at = used[slot];
		if (at + quadBytes > capacity[slot]) {
			grow(slot, at + quadBytes);
		}
		format.writeQuad(addr[slot] + at, quad);
		used[slot] = at + quadBytes;
		count[slot]++;
		total++;
	}

	private void grow(int slot, int needed) {
		int size = Math.max(needed, Math.max(quadBytes * 64, capacity[slot] * 2));
		long fresh = MemoryUtil.nmemRealloc(addr[slot], size);
		if (fresh == 0L) {
			throw new OutOfMemoryError("Chloride mesher: " + size + " bytes for a quad bucket");
		}
		addr[slot] = fresh;
		capacity[slot] = size;
	}

	int total() {
		return total;
	}

	/** Copies every layer's buckets, one after the other, into the target and writes the bucket sizes into the meta. */
	void finish(MeshTarget target, MeshMeta meta) {
		for (int layer = 0; layer < MeshMeta.LAYERS; layer++) {
			int base = layer * MeshMeta.FACES;
			int bytes = 0;
			for (int f = 0; f < MeshMeta.FACES; f++) {
				bytes += used[base + f];
				meta.quads[base + f] = count[base + f];
			}
			if (bytes == 0) {
				continue;
			}
			long dst = target.reserve(LAYERS[layer], bytes);
			for (int f = 0; f < MeshMeta.FACES; f++) {
				int n = used[base + f];
				if (n > 0) {
					MemoryUtil.memCopy(addr[base + f], dst, n);
					dst += n;
				}
			}
		}
	}

	void free() {
		for (int i = 0; i < SLOTS; i++) {
			if (addr[i] != 0L) {
				MemoryUtil.nmemFree(addr[i]);
				addr[i] = 0L;
				capacity[i] = 0;
			}
		}
	}
}
