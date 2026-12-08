package bench;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;

/** Counters the mixins write and {@link Bench} reads. */
public final class Probe {
	private Probe() {}

	// frame loop marks of the frame in progress (render thread only), System.nanoTime
	public static long renderFrameHead, beforeRender, afterRender, afterSubmit, afterPresent, gpuWaitNs;
	public static Object fence, prevFence;   // GpuFence of the frame in progress / of the frame before

	// vanilla SectionCompiler.compile durations (ns), any thread
	public static final int MESH_CAP = 1 << 21;
	public static final AtomicLongArray meshNs = new AtomicLongArray(MESH_CAP);
	public static final AtomicInteger meshCount = new AtomicInteger();
	public static final LongAdder meshVertexBytes = new LongAdder();
	public static final LongAdder meshNonEmpty = new LongAdder();
	public static final LongAdder meshOnRenderThread = new LongAdder();
	public static final ThreadLocal<long[]> meshStart = ThreadLocal.withInitial(() -> new long[1]);

	// vanilla SectionRenderDispatcher.uploadTerrainBuffersToGpu (render thread)
	public static long uploadStart, uploadNsTotal, uploadNsFrame;

	// the caller's view of SectionCompiler.compile (same hook for vanilla and Chloride): wall, thread CPU, thread allocation
	public static final LongAdder meshCalls = new LongAdder(), meshWallNs = new LongAdder(), meshCpuNs = new LongAdder(), meshAllocBytes = new LongAdder();
	// LevelRenderer.render -> prepareChunkRendersIndirect / prepareChunkRenders (render thread)
	public static long prepNs, prepCalls, prepMaxNs;

	public static long prepMaxReset() {
		prepMaxNs = 0;
		return 0;
	}

	public static void prepDone(long ns) {
		prepNs += ns;
		prepCalls++;
		if (ns > prepMaxNs) {
			prepMaxNs = ns;
		}
	}

	public static void meshDone(long ns, long vertexBytes, boolean renderThread) {
		int i = meshCount.getAndIncrement();
		if (i < MESH_CAP) {
			meshNs.set(i, ns);
		}
		if (vertexBytes > 0) {
			meshVertexBytes.add(vertexBytes);
			meshNonEmpty.increment();
		}
		if (renderThread) {
			meshOnRenderThread.increment();
		}
	}
}
