package no.chloride.gpu;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.core.Direction;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshMetaCarrier;
import org.lwjgl.system.MemoryUtil;

/**
 * Opt-in ({@link GpuHooks#sortVanillaBuckets}, off by default): gives a mesh built by <em>vanilla's</em> compiler face
 * buckets, so the draw plan can cull back faces before Chloride's own mesher builds the section – and so the face
 * culling can be tested against real terrain without a mesher.
 *
 * <p>On its way into the shared vertex buffer an opaque layer's quads are sorted, in place and stably, into the bucket
 * order of {@link MeshMeta}. A quad gets a direction bucket only when its four corners lie in one axis-aligned plane
 * inside the section box and its winding faces along that axis; everything else (crosses, rotated models, quads that
 * stick out of the box) stays in the unassigned bucket, which is always drawn. The opaque layers use the shared
 * sequential quad indices, so reordering whole quads changes nothing but their order – and a stable sort keeps coplanar
 * quads (overlays) in the order vanilla drew them. Translucent layers are never touched: their order is the picture.
 *
 * <p>Runs on the mesh workers; the meta it leaves on the mesh is published to the render thread by the upload itself.
 */
public final class VanillaBuckets {
	private static final Direction[] DIRECTIONS = Direction.values();
	private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
	private static final int QUAD = BlockFormat28.QUAD_BYTES, VERTEX = BlockFormat28.VERTEX_BYTES;

	private VanillaBuckets() {
	}

	/** Sorts {@code vertices} (position … limit: whole {@code block28} quads) by face bucket and records the sizes on the mesh. */
	public static void sort(ChunkSectionLayer layer, CompiledSectionMesh mesh, ByteBuffer vertices) {
		if (!LITTLE_ENDIAN || !vertices.isDirect() || !(mesh instanceof MeshMetaCarrier carrier)) {
			return;
		}
		SectionMesh.SectionDraw draw = mesh.getSectionDraw(layer);
		int bytes = vertices.remaining();
		if (draw == null || draw.hasCustomIndexBuffer() || bytes == 0 || bytes % QUAD != 0 || (long) draw.indexCount() * QUAD != (long) bytes * 6
				|| layer.vertexFormat().getVertexSize() != VERTEX) {
			return;
		}
		MeshMeta meta = carrier.chloride$meshMeta();
		if (meta == null) {
			meta = vanillaMeta(mesh);
		} else if (!meta.has(MeshMeta.BUILT_BY_VANILLA)) {
			return;   // a mesher's own buckets
		}
		int quads = bytes / QUAD;
		long data = MemoryUtil.memAddress(vertices);
		int[] counts = new int[MeshMeta.FACES];
		byte[] bucketOf = new byte[quads];
		boolean sorted = true;
		int last = 0;
		for (int q = 0; q < quads; q++) {
			int b = bucket(data + (long) q * QUAD);
			bucketOf[q] = (byte) b;
			counts[b]++;
			sorted &= b >= last;
			last = b;
		}
		if (!sorted) {
			int[] next = new int[MeshMeta.FACES];
			for (int b = 1; b < MeshMeta.FACES; b++) {
				next[b] = next[b - 1] + counts[b - 1];
			}
			long copy = MemoryUtil.nmemAlloc(bytes);
			try {
				MemoryUtil.memCopy(data, copy, bytes);
				for (int q = 0; q < quads; q++) {
					MemoryUtil.memCopy(copy + (long) q * QUAD, data + (long) next[bucketOf[q]]++ * QUAD, QUAD);
				}
			} finally {
				MemoryUtil.nmemFree(copy);
			}
		}
		System.arraycopy(counts, 0, meta.quads, layer.ordinal() * MeshMeta.FACES, MeshMeta.FACES);
		carrier.chloride$setMeshMeta(meta);
	}

	/** The meta the core gives a vanilla-built mesh (every quad unassigned); {@link #sort} then splits the layers it sorts. */
	private static MeshMeta vanillaMeta(CompiledSectionMesh mesh) {
		MeshMeta meta = new MeshMeta();
		meta.flags = MeshMeta.BUILT_BY_VANILLA;
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			SectionMesh.SectionDraw draw = mesh.getSectionDraw(layer);
			if (draw != null) {
				meta.quads[layer.ordinal() * MeshMeta.FACES + MeshMeta.UNASSIGNED] = draw.indexCount() / 6;
				if (layer.translucent()) {
					meta.flags |= MeshMeta.HAS_TRANSLUCENT;
				}
			}
		}
		if (!mesh.getRenderableBlockEntities().isEmpty()) {
			meta.flags |= MeshMeta.HAS_BLOCK_ENTITIES;
		}
		for (Direction a : DIRECTIONS) {
			for (Direction b : DIRECTIONS) {
				if (mesh.facesCanSeeEachother(a, b)) {
					meta.connectivity |= 1L << (a.ordinal() * 6 + b.ordinal());
				}
			}
		}
		return meta;
	}

	/** The face bucket of the {@code block28} quad at {@code quad}. */
	static int bucket(long quad) {
		float x0 = MemoryUtil.memGetFloat(quad), y0 = MemoryUtil.memGetFloat(quad + 4), z0 = MemoryUtil.memGetFloat(quad + 8);
		float x1 = MemoryUtil.memGetFloat(quad + VERTEX), y1 = MemoryUtil.memGetFloat(quad + VERTEX + 4), z1 = MemoryUtil.memGetFloat(quad + VERTEX + 8);
		float x2 = MemoryUtil.memGetFloat(quad + 2 * VERTEX), y2 = MemoryUtil.memGetFloat(quad + 2 * VERTEX + 4), z2 = MemoryUtil.memGetFloat(quad + 2 * VERTEX + 8);
		float x3 = MemoryUtil.memGetFloat(quad + 3 * VERTEX), y3 = MemoryUtil.memGetFloat(quad + 3 * VERTEX + 4), z3 = MemoryUtil.memGetFloat(quad + 3 * VERTEX + 8);
		return bucket(x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
	}

	/**
	 * Pure arithmetic (tested directly). The winding normal is twice the area vector of the corner loop; counter-clockwise
	 * seen from the front, as the rasteriser's back-face test has it.
	 */
	public static int bucket(float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3) {
		if (x0 == x1 && x0 == x2 && x0 == x3) {
			if (x0 >= 0.0F && x0 <= 16.0F) {
				// x component of (p2 − p0) × (p3 − p1)
				float n = (y2 - y0) * (z3 - z1) - (z2 - z0) * (y3 - y1);
				return n > 0.0F ? MeshMeta.EAST : n < 0.0F ? MeshMeta.WEST : MeshMeta.UNASSIGNED;
			}
		} else if (y0 == y1 && y0 == y2 && y0 == y3) {
			if (y0 >= 0.0F && y0 <= 16.0F) {
				float n = (z2 - z0) * (x3 - x1) - (x2 - x0) * (z3 - z1);
				return n > 0.0F ? MeshMeta.UP : n < 0.0F ? MeshMeta.DOWN : MeshMeta.UNASSIGNED;
			}
		} else if (z0 == z1 && z0 == z2 && z0 == z3) {
			if (z0 >= 0.0F && z0 <= 16.0F) {
				float n = (x2 - x0) * (y3 - y1) - (y2 - y0) * (x3 - x1);
				return n > 0.0F ? MeshMeta.SOUTH : n < 0.0F ? MeshMeta.NORTH : MeshMeta.UNASSIGNED;
			}
		}
		return MeshMeta.UNASSIGNED;
	}
}
