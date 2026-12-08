package no.chloride.mesh;

import java.util.Arrays;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import no.chloride.mesh.mixin.SectionTaskAccessor;
import org.jspecify.annotations.Nullable;

/**
 * The builder threads' task queue: the same choice as vanilla's {@code SectionTaskDynamicQueue} – the nearest first
 * build, unless a rebuild is nearer, and never more than two rebuilds in a row while first builds wait – but kept as
 * two binary heaps instead of one list that every worker scans in full under the queue's lock.
 *
 * <p>Distances are worked out from the camera position the heaps were last ordered for, and the heaps are re-ordered
 * when the camera has moved more than {@value #REORDER_BLOCKS} blocks since. Taking a task costs O(log n) instead of
 * O(n). Not thread-safe: every call runs inside vanilla's synchronized queue methods.
 */
public final class TaskHeap {
	private static final int MAX_RECOMPILE_QUOTA = 2;
	private static final double REORDER_BLOCKS = 8.0;

	private final Half initial = new Half();
	private final Half recompile = new Half();
	private int quota = MAX_RECOMPILE_QUOTA;
	private boolean ordered;
	private double camX, camY, camZ;
	private volatile int size;

	public void add(SectionRenderDispatcher.RenderSection.SectionTask task) {
		(task.isRecompile() ? recompile : initial).push(task, key(task));
		size = initial.n + recompile.n;
	}

	public SectionRenderDispatcher.RenderSection.@Nullable SectionTask poll(Vec3 camera) {
		if (!ordered || sq(camera.x - camX) + sq(camera.y - camY) + sq(camera.z - camZ) > REORDER_BLOCKS * REORDER_BLOCKS) {
			ordered = true;
			camX = camera.x;
			camY = camera.y;
			camZ = camera.z;
			initial.reorder(this);
			recompile.reorder(this);
		}
		initial.dropCancelled();
		recompile.dropCancelled();
		boolean hasRecompile = recompile.n > 0;
		boolean hasInitial = initial.n > 0;
		SectionRenderDispatcher.RenderSection.SectionTask task;
		if (!hasRecompile || hasInitial && (quota <= 0 || !(recompile.keys[0] < initial.keys[0]))) {
			quota = MAX_RECOMPILE_QUOTA;
			task = hasInitial ? initial.pop() : null;
		} else {
			quota--;
			task = recompile.pop();
		}
		size = initial.n + recompile.n;
		return task;
	}

	/** Cancels every task and forgets them. */
	public void clear() {
		initial.cancelAll();
		recompile.cancelAll();
		size = 0;
	}

	/** Any thread; may lag a moment behind. */
	public int size() {
		return size;
	}

	private double key(SectionRenderDispatcher.RenderSection.SectionTask task) {
		if (!ordered) {
			return 0.0;
		}
		BlockPos origin = task.getRenderOrigin();
		return sq(origin.getX() + 0.5 - camX) + sq(origin.getY() + 0.5 - camY) + sq(origin.getZ() + 0.5 - camZ);
	}

	private static double sq(double d) {
		return d * d;
	}

	private static boolean cancelled(SectionRenderDispatcher.RenderSection.SectionTask task) {
		return ((SectionTaskAccessor) task).chloride$cancelled().get();
	}

	/** A binary min-heap of tasks by distance. */
	private static final class Half {
		SectionRenderDispatcher.RenderSection.SectionTask[] tasks = new SectionRenderDispatcher.RenderSection.SectionTask[64];
		double[] keys = new double[64];
		int n;

		void push(SectionRenderDispatcher.RenderSection.SectionTask task, double key) {
			if (n == tasks.length) {
				tasks = Arrays.copyOf(tasks, n * 2);
				keys = Arrays.copyOf(keys, n * 2);
			}
			int i = n++;
			while (i > 0) {
				int parent = (i - 1) >>> 1;
				if (keys[parent] <= key) {
					break;
				}
				tasks[i] = tasks[parent];
				keys[i] = keys[parent];
				i = parent;
			}
			tasks[i] = task;
			keys[i] = key;
		}

		SectionRenderDispatcher.RenderSection.SectionTask pop() {
			SectionRenderDispatcher.RenderSection.SectionTask top = tasks[0];
			int last = --n;
			SectionRenderDispatcher.RenderSection.SectionTask moved = tasks[last];
			double key = keys[last];
			tasks[last] = null;
			if (last > 0) {
				siftDown(0, moved, key);
			}
			return top;
		}

		void dropCancelled() {
			while (n > 0 && cancelled(tasks[0])) {
				pop();
			}
		}

		/** New keys for every task (the camera moved), cancelled ones dropped, then heap order again. */
		void reorder(TaskHeap heap) {
			int out = 0;
			for (int i = 0; i < n; i++) {
				SectionRenderDispatcher.RenderSection.SectionTask t = tasks[i];
				if (!cancelled(t)) {
					tasks[out] = t;
					keys[out] = heap.key(t);
					out++;
				}
			}
			Arrays.fill(tasks, out, n, null);
			n = out;
			for (int i = (n >>> 1) - 1; i >= 0; i--) {
				siftDown(i, tasks[i], keys[i]);
			}
		}

		private void siftDown(int i, SectionRenderDispatcher.RenderSection.SectionTask task, double key) {
			int half = n >>> 1;
			while (i < half) {
				int child = 2 * i + 1;
				int right = child + 1;
				if (right < n && keys[right] < keys[child]) {
					child = right;
				}
				if (key <= keys[child]) {
					break;
				}
				tasks[i] = tasks[child];
				keys[i] = keys[child];
				i = child;
			}
			tasks[i] = task;
			keys[i] = key;
		}

		void cancelAll() {
			for (int i = 0; i < n; i++) {
				tasks[i].cancel();
				tasks[i] = null;
			}
			n = 0;
		}
	}
}
