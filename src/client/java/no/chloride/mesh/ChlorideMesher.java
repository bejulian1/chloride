package no.chloride.mesh;

import java.lang.management.ManagementFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.SectionPos;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.DurationRing;
import no.chloride.core.Feature;
import no.chloride.core.Features;
import no.chloride.core.MeshContext;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshTarget;
import no.chloride.core.SectionMesher;
import no.chloride.core.Stats;
import org.jspecify.annotations.Nullable;

/**
 * Chloride's section mesher as core sees it. The work is done by the context ({@link MeshBuildContext}); this class
 * keeps the promise of the contract: it never throws, and whenever something goes wrong the section is handed back to
 * vanilla. If that keeps happening, the mesher switches itself off for the session.
 */
final class ChlorideMesher implements SectionMesher {
	private static final boolean BENCH = Boolean.getBoolean("chloride.bench");
	private static final int MAX_FAILURES = 16;

	private final Features features;
	private final LongAdder sections, quads, blocks, fallbackSections, fallbackBlocks, allocBytes, nanosTotal;
	private final DurationRing nanos;
	private final AtomicInteger failures = new AtomicInteger();

	ChlorideMesher(Features features, Stats stats) {
		this.features = features;
		this.sections = stats.counter("mesh.sections");
		this.quads = stats.counter("mesh.quads");
		this.blocks = stats.counter("mesh.blocks");
		this.fallbackSections = stats.counter("mesh.fallback.sections");
		this.fallbackBlocks = stats.counter("mesh.fallback.blocks");
		this.allocBytes = stats.counter("mesh.alloc.bytes");
		this.nanosTotal = stats.counter("mesh.nanos.total");
		this.nanos = stats.timer("mesh.nanos");
	}

	@Override
	public MeshContext newContext() {
		return new MeshBuildContext();
	}

	@Override
	public @Nullable MeshMeta build(MeshContext ctx, SectionPos pos, RenderSectionRegion region, MeshTarget target) {
		if (!(ctx instanceof MeshBuildContext context)) {
			return null;
		}
		long allocatedBefore = BENCH ? allocated() : 0L;
		long start = System.nanoTime();
		try {
			MeshMeta meta = context.build(pos, region, target, features);
			if (meta == null) {
				fallbackSections.increment();
				return null;
			}
			long took = System.nanoTime() - start;
			nanos.record(took);
			nanosTotal.add(took);
			sections.increment();
			quads.add(context.sink.total());
			blocks.add(context.modelBlocks());
			fallbackBlocks.add(context.fallbackBlocks());
			if (BENCH) {
				allocBytes.add(allocated() - allocatedBefore);
			}
			return meta;
		} catch (Throwable t) {
			fallbackSections.increment();
			failed(pos, t);
			return null;
		}
	}

	private void failed(SectionPos pos, Throwable t) {
		int count = failures.incrementAndGet();
		if (count <= 3) {
			ChlorideConfig.LOG.warn("[Chloride mesh] section {} is left to vanilla after an error", pos, t);
		}
		if (count == MAX_FAILURES) {
			ChlorideConfig.LOG.error("[Chloride mesh] {} sections failed; the mesher is off for this session", count);
			features.fail(Feature.OWN_MESHER, t);
		}
	}

	private static long allocated() {
		return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
	}
}
