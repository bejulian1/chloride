package no.chloride.core;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/** Lock-free ring of the last {@value #SIZE} durations in nanoseconds. Writes from any thread; reads copy. */
public final class DurationRing {
	public static final int SIZE = 4096;

	private final long[] values = new long[SIZE];
	private final AtomicLong next = new AtomicLong();

	@AnyThread
	public void record(long nanos) {
		long i = next.getAndIncrement();
		values[(int) (i & (SIZE - 1))] = nanos;
	}

	/** Durations recorded in total (not just those still in the ring). */
	public long count() {
		return next.get();
	}

	/** Median of the durations in the ring, 0 when empty. */
	public long median() {
		return percentile(0.5);
	}

	public long p99() {
		return percentile(0.99);
	}

	/** {@code q} in [0, 1]. Sorts a copy; meant for reports, not hot paths. */
	public long percentile(double q) {
		int n = (int) Math.min(next.get(), SIZE);
		if (n == 0) {
			return 0;
		}
		long[] copy = Arrays.copyOf(values, n);
		Arrays.sort(copy);
		int idx = (int) Math.min(n - 1, Math.max(0, Math.ceil(q * n) - 1));
		return copy[idx];
	}
}
