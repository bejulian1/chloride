package no.chloride.mesh;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import no.chloride.config.ChlorideConfig;

/**
 * How many builder threads work on chunk sections at once, and what they do while they wait for room in the upload
 * buffer.
 *
 * <p>Vanilla hands every queued section to the shared background pool as a job of its own, so as many sections are
 * built at once as the pool has threads – and the integrated server's world generation runs on the same pool. Here the
 * sections are built by at most {@code performance.chunkBuilderThreads} workers (Auto: half the cores, 1–8); each
 * worker takes the next section from the queue until it is empty. A worker that finds the upload buffer full naps for
 * a moment instead of spinning on a core until the render thread has uploaded.
 *
 * <p>Thread-safe: the counter is per dispatcher and atomic; the limit is read from the config once per frame.
 */
public final class BuilderThreads {
	/** A builder waiting for room in the upload buffer sleeps this long between attempts. */
	private static final long NAP_NANOS = 50_000L;
	private static final ThreadLocal<int[]> STATE = ThreadLocal.withInitial(() -> new int[2]);
	private static final int CONTINUED = 0, REQUEUED = 1;

	private static volatile int limit = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors() / 2));
	private static volatile boolean capped = true;

	private BuilderThreads() {
	}

	/** Render thread, once per frame: the limit from the config; uncapped (vanilla) in safe mode or while the queue stands aside. */
	static void refresh(boolean active) {
		capped = active;
		if (active) {
			int threads = ChlorideConfig.get().chunkBuilderThreadsResolved();
			if (threads != limit) {
				limit = threads;
			}
		}
	}

	public static int limit() {
		return limit;
	}

	public static boolean capped() {
		return capped;
	}

	/**
	 * A new worker may start: counts it and returns true when fewer than the limit are running (or when uncapped –
	 * vanilla's one job per section).
	 */
	public static boolean tryStart(AtomicInteger active) {
		if (!capped) {
			active.incrementAndGet();
			return true;
		}
		int max = limit;
		while (true) {
			int now = active.get();
			if (now >= max) {
				return false;
			}
			if (active.compareAndSet(now, now + 1)) {
				return true;
			}
		}
	}

	/** Start of one round of vanilla's worker loop. */
	public static void roundStart() {
		int[] s = STATE.get();
		s[CONTINUED] = 0;
		s[REQUEUED] = 0;
	}

	/** The worker goes on with the next task (vanilla hands itself to the pool again). */
	public static void continued() {
		STATE.get()[CONTINUED] = 1;
	}

	/** The task went back into the queue (no buffer was free). */
	public static void requeued() {
		STATE.get()[REQUEUED] = 1;
	}

	/**
	 * End of one round. Returns true when the worker stopped and another one should be started because tasks are still
	 * waiting (a worker that found a cancelled task stops in vanilla even though more tasks wait).
	 */
	public static boolean roundEnd(AtomicInteger active, boolean tasksWaiting) {
		int[] s = STATE.get();
		if (s[CONTINUED] != 0) {
			return false;
		}
		active.decrementAndGet();
		return capped && s[REQUEUED] == 0 && tasksWaiting;
	}

	/** Instead of {@code Thread.onSpinWait()} while the upload buffer is full. Returns false to spin as vanilla does. */
	public static boolean nap() {
		if (!capped) {
			return false;
		}
		LockSupport.parkNanos(NAP_NANOS);
		return true;
	}
}
