package no.chloride.mesh;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.MeshContext;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshMetaCarrier;
import no.chloride.core.MeshTarget;
import no.chloride.core.SectionMesher;
import no.chloride.core.TerrainVertexFormat;
import org.jspecify.annotations.Nullable;

/**
 * Between vanilla's section compiler and the mesher: asks the mesher to build the section straight into the builder
 * thread's vanilla buffers and wraps what it wrote in the result vanilla expects (meshes per layer, visibility, block
 * entities, the translucent sort). Returns null whenever vanilla should build the section itself.
 */
public final class MeshHost {
	private static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();
	private static final Direction[] DIRECTIONS = Direction.values();
	private static final ThreadLocal<Worker> WORKER = ThreadLocal.withInitial(Worker::new);

	/** One builder thread's mesher context and its target, kept for the life of the thread. */
	private static final class Worker implements MeshTarget {
		@Nullable SectionMesher mesher;
		@Nullable MeshContext context;
		SectionBufferBuilderPack builders;
		TerrainVertexFormat format;
		final int[] bytes = new int[LAYERS.length];

		@Override
		public TerrainVertexFormat format() {
			return format;
		}

		@Override
		public long reserve(ChunkSectionLayer layer, int size) {
			bytes[layer.ordinal()] += size;
			return builders.buffer(layer).reserve(size);
		}

		void discard() {
			for (ChunkSectionLayer layer : LAYERS) {
				if (bytes[layer.ordinal()] > 0) {
					builders.buffer(layer).discard();
				}
			}
		}
	}

	private MeshHost() {
	}

	public static SectionCompiler.@Nullable Results compile(SectionPos sectionPos, RenderSectionRegion region, VertexSorting vertexSorting,
			SectionBufferBuilderPack builders, boolean ambientOcclusion, boolean cutoutLeaves, BlockStateModelSet blockModels, FluidStateModelSet fluidModels,
			BlockColors blockColors) {
		if (MeshModule.forceVanilla() || !Chloride.features().on(Feature.OWN_MESHER)) {
			return null;
		}
		SectionMesher mesher = Chloride.mesher();
		Worker worker = WORKER.get();
		if (worker.mesher != mesher) {
			if (worker.context != null) {
				worker.context.close();
			}
			worker.mesher = mesher;
			worker.context = mesher.newContext();
		}
		if (!(worker.context instanceof MeshBuildContext context)) {
			return null;
		}
		context.configure(ambientOcclusion, cutoutLeaves, blockModels, fluidModels, blockColors);
		worker.builders = builders;
		worker.format = Chloride.terrain().format();
		java.util.Arrays.fill(worker.bytes, 0);
		SectionCompiler.Results results = null;
		try {
			MeshMeta meta = mesher.build(context, sectionPos, region, worker);
			if (meta == null) {
				worker.discard();
				return null;
			}
			results = new SectionCompiler.Results();
			results.blockEntities.addAll(context.blockEntities());
			int vertexBytes = worker.format.vertexBytes();
			for (ChunkSectionLayer layer : LAYERS) {
				int bytes = worker.bytes[layer.ordinal()];
				if (bytes == 0) {
					continue;
				}
				ByteBufferBuilder buffer = builders.buffer(layer);
				ByteBufferBuilder.Result built = buffer.build();
				if (built == null) {
					continue;
				}
				int vertices = bytes / vertexBytes;
				MeshData mesh = new MeshData(built, new MeshData.DrawState(worker.format.vanillaFormat(), vertices,
						PrimitiveTopology.QUADS.indexCount(vertices), PrimitiveTopology.QUADS, IndexType.least(vertices)));
				results.renderedLayers.put(layer, mesh);
				if (layer == ChunkSectionLayer.TRANSLUCENT) {
					results.transparencyState = mesh.sortQuads(buffer, vertexSorting);
				}
			}
			results.visibilitySet = visibility(meta.connectivity);
			if ((Object) results instanceof MeshMetaCarrier carrier) {
				carrier.chloride$setMeshMeta(meta);
			}
			return results;
		} catch (Throwable t) {
			ChlorideConfig.LOG.warn("[Chloride mesh] section {} is left to vanilla after an error in the host", sectionPos, t);
			if (results != null) {
				results.release();
			}
			worker.discard();
			Chloride.features().fail(Feature.OWN_MESHER, t);
			return null;
		} finally {
			context.blockEntities().clear();
			worker.builders = null;
		}
	}

	private static VisibilitySet visibility(long connectivity) {
		VisibilitySet set = new VisibilitySet();
		if (connectivity == Connectivity.ALL) {
			set.setAll(true);
			return set;
		}
		for (int a = 0; a < 6; a++) {
			for (int b = a; b < 6; b++) {
				if ((connectivity & 1L << (a * 6 + b)) != 0) {
					set.set(DIRECTIONS[a], DIRECTIONS[b], true);
				}
			}
		}
		return set;
	}
}
