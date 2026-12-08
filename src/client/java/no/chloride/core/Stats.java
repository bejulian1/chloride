package no.chloride.core;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * Counters and timers. Fixed ids (the bench tool and the KPIs use them): {@code mesh.sections, mesh.nanos, mesh.quads,
 * mesh.fallback.sections, mesh.fallback.blocks, mesh.alloc.bytes} (mesh) · {@code gpu.plan.rebuilds, gpu.plan.nanos,
 * gpu.draw.commands, gpu.draw.quads, gpu.culled.quads, gpu.upload.bytes, gpu.upload.nanos, gpu.vram.bytes} (gpu) ·
 * {@code graph.visible, graph.update.nanos, graph.fogculled} (graph) · {@code anim.sprites.total, anim.sprites.drawn}
 * (anim). A module may add its own ids under its own prefix.
 */
public interface Stats {
	/** Counters are never reset; the bench tool reads differences. Keep the returned adder – the lookup is a map access. */
	@AnyThread
	LongAdder counter(String id);

	/** Ring of the last {@link DurationRing#SIZE} durations (ns) → median/p99. */
	@AnyThread
	DurationRing timer(String id);

	/** Adds a source of debug lines (F3, FPS overlay). Register during init. */
	void addDebugSource(Consumer<List<String>> source);

	/** Lines for F3 and the FPS overlay: one summary line of the counters, then every debug source. */
	@RenderThread
	void appendDebug(List<String> lines);

	/** Every counter and timer by id, for the bench tool and tests. */
	Map<String, Long> snapshot();
}
