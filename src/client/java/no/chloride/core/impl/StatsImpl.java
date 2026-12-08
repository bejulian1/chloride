package no.chloride.core.impl;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.DurationRing;
import no.chloride.core.Stats;

final class StatsImpl implements Stats {
	private final ConcurrentHashMap<String, LongAdder> counters = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<String, DurationRing> timers = new ConcurrentHashMap<>();
	private final List<Consumer<List<String>>> sources = new CopyOnWriteArrayList<>();

	@Override
	public LongAdder counter(String id) {
		return counters.computeIfAbsent(id, k -> new LongAdder());
	}

	@Override
	public DurationRing timer(String id) {
		return timers.computeIfAbsent(id, k -> new DurationRing());
	}

	@Override
	public void addDebugSource(Consumer<List<String>> source) {
		sources.add(source);
	}

	@Override
	public void appendDebug(List<String> lines) {
		StringBuilder sb = new StringBuilder("Chloride:");
		int n = 0;
		for (Map.Entry<String, LongAdder> e : new TreeMap<>(counters).entrySet()) {
			long v = e.getValue().sum();
			if (v != 0 && n < 8) {
				sb.append(' ').append(e.getKey()).append('=').append(v);
				n++;
			}
		}
		if (n > 0) {
			lines.add(sb.toString());
		}
		for (Consumer<List<String>> s : sources) {
			try {
				s.accept(lines);
			} catch (RuntimeException e) {
				sources.remove(s);
				ChlorideConfig.LOG.error("Chloride: a debug line source failed and was removed", e);
			}
		}
	}

	@Override
	public Map<String, Long> snapshot() {
		Map<String, Long> out = new TreeMap<>();
		counters.forEach((k, v) -> out.put(k, v.sum()));
		timers.forEach((k, v) -> {
			out.put(k + ".count", v.count());
			out.put(k + ".median", v.median());
			out.put(k + ".p99", v.p99());
		});
		return out;
	}
}
