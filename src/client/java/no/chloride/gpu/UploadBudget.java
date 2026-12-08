package no.chloride.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.StagingBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.DurationRing;
import no.chloride.core.Feature;
import no.chloride.core.Features;
import no.chloride.core.FrameHooks;
import no.chloride.core.FrameInfo;
import no.chloride.core.SectionEvents;
import no.chloride.core.Stats;
import no.chloride.gpu.mixin.StagingBufferAccess;
import org.jspecify.annotations.Nullable;

/**
 * A time budget for the chunk upload (K2.8: at most a millisecond of a moving camera's frame).
 *
 * <p>Vanilla copies everything the mesh builders have staged to the GPU in one go, once per frame. A frame in which
 * forty sections arrive pays for all forty. Here the render thread takes the staged buffers section by section, in the
 * order they arrived, looks at the clock after each, and leaves the rest for the next frame when the budget is used.
 *
 * <p><b>Nothing is lost or shown half.</b> A section whose buffers wait keeps drawing its old mesh: vanilla frees the
 * old allocation and publishes the new mesh only when the new buffers are copied, and that order is untouched – the
 * waiting buffers are copied by vanilla's own {@code uploadStagedAllocations}, one section at a time. A mesh that is
 * dropped while it waits (a newer build, a cancelled task, {@code F3+A}) has its waiting buffers released.
 *
 * <p><b>Budgets.</b> While the camera moves or turns: {@value #BUDGET_PROPERTY} (0.75 ms – under the millisecond of
 * K2.8 with room for the one buffer that is under way when the clock runs out). While it rests, and for a few seconds
 * after everything was rebuilt ({@code F3+A}, a new world): {@value #IDLE_PROPERTY} (8 ms; 0 = no limit), so the world
 * comes to rest quickly. A section the render thread built itself (a block changed next to the player) always goes first.
 *
 * <p><b>What a frame takes.</b> The first waiting buffer of a frame always goes, so the queue always moves. Every
 * buffer after it – a section has up to three vertex buffers and an index buffer – only goes when it is expected to
 * be done inside the budget; the expectation comes from the buffer's size and what the last copies cost per byte. A
 * large section may so be spread over two or three frames (its mesh is published when its last buffer is up, as
 * always), instead of one frame paying for all of it. {@value #MIN_PROPERTY} (0) sections go up whole whatever the
 * clock says.
 *
 * <p><b>The staging buffer sets the outer limit.</b> Vanilla's staging memory is written front to back and only starts
 * over when every staged buffer has been copied – so its fill counts everything that arrived since the queue was last
 * empty, not what waits. From 40 % full the budget grows, at 80 % everything goes. And when a builder on the render
 * thread finds it full, vanilla uploads on the spot – then everything goes too.
 *
 * <p>Off – every frame uploads the vanilla way – in safe mode, when the draw plan is off, and with
 * {@code -D}{@value #PROPERTY}{@code =false}. With {@code performance.smoothFps} on, a moving camera's frame
 * additionally uploads at most {@code maxUploadsPerFrame} sections. Render thread only (under the dispatcher's copy lock).
 */
public final class UploadBudget implements FrameHooks.Listener, SectionEvents.Listener {
	/** {@code -Dchloride.gpu.uploadBudget=false}: every frame uploads everything, the vanilla way. */
	public static final String PROPERTY = "chloride.gpu.uploadBudget";
	/** Milliseconds of upload per frame while the camera moves or turns. */
	public static final String BUDGET_PROPERTY = "chloride.gpu.uploadBudgetMs";
	/** Milliseconds of upload per frame while the camera rests or the world has just been rebuilt; 0 = no limit. */
	public static final String IDLE_PROPERTY = "chloride.gpu.uploadBudgetIdleMs";
	/** Whole sections every frame uploads whatever the clock says (0: only the frame's first buffer is unconditional). */
	public static final String MIN_PROPERTY = "chloride.gpu.uploadMinSections";

	/** The camera counts as resting when neither position nor direction changed for this long. */
	private static final long REST_AFTER_NANOS = 250_000_000L;
	/** After {@code F3+A} or a new world the generous budget holds this long. */
	private static final long BURST_NANOS = 3_000_000_000L;
	private static final double PRESSURE_FROM = 0.4, PRESSURE_FULL = 0.8;
	private static final int RECENT = 1024;
	/** K2.8: a frame whose chunk upload takes longer than this is counted ({@code overBudgetFrames}). */
	public static final long K28_NANOS = 1_000_000L;
	/** What a buffer is expected to cost besides its bytes (finding room, the copy command, the callback). */
	private static final long BUFFER_NANOS = 3_000L;
	/** A buffer smaller than this says little about the cost per byte. */
	private static final long RATE_MIN_BYTES = 16_384L;
	/** Set in what {@link Staged#chloride$gpu$upload} returns when the buffer got a new heap or let one go. */
	public static final long RESIZED = 1L << 62;
	/** Set in what {@link #upload} returns when buffers of the section still wait. */
	private static final long PARTIAL = 1L << 61;
	private static final long BYTES = ~(RESIZED | PARTIAL);

	public enum Mode {
		/** Decided from the camera. */
		AUTO,
		/** Always the moving camera's budget (tests, measurements). */
		MOVING,
		/** Always the resting camera's budget. */
		IDLE
	}

	/** What the mixin on {@code UberGpuBuffer} adds: staged buffers can wait, and go up one key at a time. */
	public interface Staged {
		/** Everything staged becomes waiting (what was skipped meanwhile is released); new keys join the lane's queue. */
		void chloride$gpu$stash(Lane lane);

		/** Copies the key's waiting buffer to the GPU. Returns its bytes (with {@link #RESIZED}), or −1 when none waits. */
		long chloride$gpu$upload(Object key, GpuDevice device, StagingBuffer.Uploader uploader);

		/** Everything waiting is staged again, for vanilla's own upload. */
		void chloride$gpu$restore();

		int chloride$gpu$waiting();

		/** The size of the key's waiting buffer, −1 when none waits here. */
		long chloride$gpu$waitingBytes(Object key);

		/** Does a buffer of this key wait here? */
		boolean chloride$gpu$waits(Object key);
	}

	/** What the mixin on {@code CompiledSectionMesh} adds: the section a staged mesh was built for. */
	public interface Owned {
		@Nullable Object chloride$gpu$owner();

		void chloride$gpu$ownedBy(Object section);
	}

	/**
	 * What the mixin on {@code RenderSection} adds. A mesh that waits can be overtaken: a newer mesh of its section is
	 * published first (the render thread's own builds go up at once), or the section is handed another place in the
	 * world. Vanilla uploads everything in the frame it arrives in and so (almost) never sees this; a mesh that waited
	 * through it must be let go instead of going up – it would replace the newer mesh, or show the old place's blocks.
	 */
	public interface Owner {
		/** Not the section's mesh, and built before something newer was published or the section was reset. */
		boolean chloride$gpu$outdated(Object mesh);

		/** Vanilla's own release: the mesh is closed, its staged, waiting and uploaded buffers are let go. */
		void chloride$gpu$discard(Object mesh);
	}

	/** One dispatcher's upload queue: its twelve shared buffers and the sections waiting, oldest first. */
	public static final class Lane {
		private final StagingBuffer staging;
		private final Staged[] buffers;
		/** Which of {@link #buffers} hold vertex data (a new vertex heap ends the frame's upload, as in vanilla). */
		private final boolean[] vertex;
		private final ArrayDeque<Object> order = new ArrayDeque<>();
		private final ObjectOpenHashSet<Object> queued = new ObjectOpenHashSet<>();

		public Lane(StagingBuffer staging, Staged[] buffers, boolean[] vertex) {
			this.staging = staging;
			this.buffers = buffers;
			this.vertex = vertex;
		}

		/** Called by {@link Staged#chloride$gpu$stash}. */
		public void enqueue(Object key) {
			if (queued.add(key)) {
				order.add(key);
			}
		}

		/** Staged buffers that wait for a later frame. */
		public int waiting() {
			int n = 0;
			for (Staged buffer : buffers) {
				n += buffer.chloride$gpu$waiting();
			}
			return n;
		}

		/** How full the staging memory is, 0–1. */
		public double fill() {
			StagingBufferAccess access = (StagingBufferAccess) staging;
			int capacity = access.chloride$gpu$writeBuffer().capacity();
			return capacity <= 0 ? 0.0 : (double) access.chloride$gpu$nextWriteOffset() / capacity;
		}

		/** The key's remaining buffers go first in the next frame. */
		private void enqueueFirst(Object key) {
			if (queued.add(key)) {
				order.addFirst(key);
			}
		}

		private void restore() {
			for (Staged buffer : buffers) {
				buffer.chloride$gpu$restore();
			}
			order.clear();
			queued.clear();
		}
	}

	/**
	 * For tests and the bench tool. {@code deferred}: sections that had to wait, summed over the frames they waited in;
	 * {@code deferringFrames}: frames that left something waiting; {@code waiting}: staged buffers waiting now;
	 * {@code overBudgetFrames}: frames whose upload took longer than {@link #K28_NANOS}, whatever path they took;
	 * {@code outdated}: waiting meshes let go because a newer one of their section was published or the section was reset;
	 * {@code movingFrames} / {@code idleFrames}: budgeted frames with something to upload, by the budget they got;
	 * {@code split}: sections whose buffers went up in more than one frame; {@code movingOverFrames}: frames under the
	 * moving budget whose upload took longer than {@link #K28_NANOS}; {@code movingPeakNanos}: the slowest of them.
	 * {@code heapFrames}: budgeted frames in which an uber buffer made or let go a heap – vanilla's own cost, it ends the
	 * frame's upload and no budget can keep it short; {@code movingOverHeapFrames}: those among {@code movingOverFrames};
	 * {@code heapPeakNanos}: the slowest of them.
	 */
	public record Snapshot(long frames, long sections, long bytes, long deferred, long deferringFrames, int waiting, long peakNanos, long forced, long pressure,
			long restored, long urgent, Mode lastMode, long lastBudgetNanos, int lastSections, long lastNanos, int maxSectionsPerFrame, long overBudgetFrames,
			long outdated, long movingFrames, long idleFrames, long split, long movingOverFrames, long movingPeakNanos, long heapFrames,
			long movingOverHeapFrames, long heapPeakNanos) {
	}

	private final Features features;
	private final DurationRing uploadTimer;
	private final LongAdder deferredCounter, maxMicrosCounter, sectionCounter, byteCounter, pressureCounter, movingCounter, overCounter;

	private volatile boolean enabled = !"false".equalsIgnoreCase(System.getProperty(PROPERTY));
	private volatile long movingNanos = millis(BUDGET_PROPERTY, 0.75);
	private volatile long idleNanos = millis(IDLE_PROPERTY, 8.0);
	private volatile int minSections = Math.max(0, Integer.getInteger(MIN_PROPERTY, 0));
	private volatile Mode mode = Mode.AUTO;

	// ---- the camera
	private double lastX = Double.NaN, lastY, lastZ;
	private float lastXRot, lastYRot;
	private long lastMoveNanos, burstUntilNanos;
	private boolean burst;

	// ---- the upload in progress and the last one
	private boolean forced;
	private final List<Object> urgent = new ArrayList<>();
	private @Nullable Lane lastLane;
	/** What a copied byte is expected to cost (ns): follows the last copies down slowly and up at once. */
	private double nanosPerByte = 0.25;
	private boolean deferredThisFrame, movingThisFrame, heapThisFrame;
	/** A buffer has gone up in the upload in progress: from then on the clock decides. */
	private boolean progressed;
	private Mode lastMode = Mode.AUTO;
	private long lastBudgetNanos, lastNanos;
	private int lastSections;

	// ---- numbers
	private long frames, sections, bytes, deferred, deferringFrames, peakNanos, forcedUploads, pressure, restored, urgentUploads, overBudgetFrames, outdated;
	private long movingFrames, idleFrames, split, movingOverFrames, movingPeakNanos, heapFrames, movingOverHeapFrames, heapPeakNanos;
	private long reportedMaxMicros;
	private int maxSectionsPerFrame;
	private final long[] recent = new long[RECENT];
	private int recentCount;

	UploadBudget(Features features, Stats stats) {
		this.features = features;
		this.uploadTimer = stats.timer("gpu.upload.nanos");
		this.deferredCounter = stats.counter("gpu.upload.deferred");
		this.maxMicrosCounter = stats.counter("gpu.upload.maxMicros");
		this.sectionCounter = stats.counter("gpu.upload.sections");
		this.byteCounter = stats.counter("gpu.upload.bytes");
		this.pressureCounter = stats.counter("gpu.upload.pressure");
		this.movingCounter = stats.counter("gpu.upload.moving");
		this.overCounter = stats.counter("gpu.upload.over1ms");
	}

	private static long millis(String property, double fallback) {
		double ms = fallback;
		String text = System.getProperty(property);
		if (text != null) {
			try {
				ms = Double.parseDouble(text.trim());
			} catch (NumberFormatException e) {
				ChlorideConfig.LOG.warn("Chloride gpu: -D{}={} is not a number, using {} ms", property, text, fallback);
			}
		}
		return ms <= 0.0 || Double.isNaN(ms) ? 0L : (long) (ms * 1.0e6);
	}

	// ------------------------------------------------------------------ switches (tests, A/B measurements)

	public void setEnabled(boolean on) {
		enabled = on;
	}

	public boolean enabled() {
		return enabled;
	}

	/** Is the budget in force this frame? Not in safe mode, not without the draw plan, not when switched off. */
	public boolean active() {
		return enabled && !features.safeMode() && features.on(Feature.DRAW_PLAN);
	}

	public void setMode(Mode mode) {
		this.mode = mode;
	}

	/** Milliseconds per frame while the camera moves; 0 = no limit. */
	public void setMovingBudgetMs(double ms) {
		movingNanos = ms <= 0.0 ? 0L : (long) (ms * 1.0e6);
	}

	/** Milliseconds per frame while the camera rests; 0 = no limit. */
	public void setIdleBudgetMs(double ms) {
		idleNanos = ms <= 0.0 ? 0L : (long) (ms * 1.0e6);
	}

	public double movingBudgetMs() {
		return movingNanos / 1.0e6;
	}

	public double idleBudgetMs() {
		return idleNanos / 1.0e6;
	}

	public void setMinSections(int sections) {
		minSections = Math.max(0, sections);
	}

	public int minSections() {
		return minSections;
	}

	/** Which budget the next frame would get from the camera alone. */
	public Mode cameraMode() {
		return cameraModeAt(System.nanoTime());
	}

	/** Which budget a frame at {@code nanoTime} would get from the camera alone, as things stand now. */
	public Mode cameraModeAt(long nanoTime) {
		return burst && nanoTime < burstUntilNanos || nanoTime - lastMoveNanos > REST_AFTER_NANOS ? Mode.IDLE : Mode.MOVING;
	}

	/** {@code System.nanoTime()} of the last frame in which the camera had moved or turned. */
	public long lastMoveNanos() {
		return lastMoveNanos;
	}

	/** Until when ({@code System.nanoTime()}) the generous budget holds after everything was rebuilt; in the past when it does not. */
	public long burstUntilNanos() {
		return burst ? burstUntilNanos : Long.MIN_VALUE;
	}

	public Snapshot snapshot() {
		Lane lane = lastLane;
		return new Snapshot(frames, sections, bytes, deferred, deferringFrames, lane != null ? lane.waiting() : 0, peakNanos, forcedUploads, pressure, restored,
				urgentUploads, lastMode, lastBudgetNanos, lastSections, lastNanos, maxSectionsPerFrame, overBudgetFrames, outdated, movingFrames, idleFrames, split,
				movingOverFrames, movingPeakNanos, heapFrames, movingOverHeapFrames, heapPeakNanos);
	}

	/** The upload times (ns) of the last frames that left something waiting, oldest first; at most {@value #RECENT}. */
	public long[] deferringFrameNanos() {
		return deferringFrameNanos(true);
	}

	/**
	 * As {@link #deferringFrameNanos()}; without {@code heaps} the frames in which an uber buffer made or let go a heap
	 * are left out – what remains is what the budget itself decided.
	 */
	public long[] deferringFrameNanos(boolean heaps) {
		int n = Math.min(recentCount, RECENT), kept = 0;
		long[] out = new long[n];
		for (int i = 0; i < n; i++) {
			long nanos = recent[(recentCount - n + i) % RECENT];
			if (nanos >= 0) {
				out[kept++] = nanos;
			} else if (heaps) {
				out[kept++] = -nanos;
			}
		}
		return kept == n ? out : Arrays.copyOf(out, kept);
	}

	/** Forgets the peaks, the largest frame and {@link #deferringFrameNanos()}; the counters go on. Render thread. */
	public void resetPeaks() {
		peakNanos = 0;
		movingPeakNanos = 0;
		heapPeakNanos = 0;
		maxSectionsPerFrame = 0;
		recentCount = 0;
		Arrays.fill(recent, 0L);
	}

	void appendDebug(List<String> lines) {
		if (frames == 0) {
			return;
		}
		Lane lane = lastLane;
		lines.add(String.format(java.util.Locale.ROOT, "Chloride upload: %.2f ms median, %.2f ms peak, %d waiting, %s", uploadTimer.median() / 1.0e6,
				peakNanos / 1.0e6, lane != null ? lane.waiting() : 0, active() ? lastMode.name().toLowerCase(java.util.Locale.ROOT) : "vanilla"));
	}

	// ------------------------------------------------------------------ the camera

	@Override
	public void beforeLevelRender(FrameInfo frame) {
		CameraRenderState camera = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
		float xRot = camera.xRot, yRot = camera.yRot;
		if (frame.cameraX != lastX || frame.cameraY != lastY || frame.cameraZ != lastZ || xRot != lastXRot || yRot != lastYRot) {
			if (!Double.isNaN(lastX)) {
				lastMoveNanos = frame.nanoTime;
			}
			lastX = frame.cameraX;
			lastY = frame.cameraY;
			lastZ = frame.cameraZ;
			lastXRot = xRot;
			lastYRot = yRot;
		}
	}

	@Override
	public void onAllChanged() {
		burst = true;
		burstUntilNanos = System.nanoTime() + BURST_NANOS;
	}

	@Override
	public void onLevelChanged(@Nullable ClientLevel level) {
		onAllChanged();
		lastLane = null;
	}

	// ------------------------------------------------------------------ the upload

	/** The render thread built a section itself (a block changed next to the player): its buffers go first. */
	void stagedOnRenderThread(Object key) {
		if (urgent.size() < 64 && !urgent.contains(key)) {
			urgent.add(key);
		}
	}

	/** Vanilla uploads because the staging memory is full: this upload takes everything. Returns the previous state. */
	boolean enterForced() {
		boolean before = forced;
		forced = true;
		return before;
	}

	void exitForced(boolean before) {
		forced = before;
	}

	/**
	 * First thing in {@code uploadTerrainBuffersToGpu} (the copy lock is held): takes what the budget allows; whatever
	 * else is staged waits, and vanilla's own loop right after finds nothing left to do. Returns the start time.
	 *
	 * <p>Switched off (or in safe mode, or forced by a full staging memory) this does nothing but hand back what may
	 * still wait from before the switch: no encoder is asked for, no staged buffer is touched, and the loop that
	 * follows is vanilla's own, on vanilla's own state.
	 */
	long begin(Lane lane) {
		long start = System.nanoTime();
		lastLane = lane;
		deferredThisFrame = false;
		movingThisFrame = false;
		heapThisFrame = false;
		lastSections = 0;
		if (forced || !active()) {
			if (!lane.order.isEmpty() || lane.waiting() != 0) {
				for (Object key : lane.order) {
					if (discardOutdated(key)) {
						outdated++;
					}
				}
				lane.restore();
				restored++;
			}
			if (!urgent.isEmpty()) {
				urgent.clear();
			}
			if (forced) {
				forcedUploads++;
			}
			lastBudgetNanos = 0;
			return start;
		}
		Staged[] buffers = lane.buffers;
		for (Staged buffer : buffers) {
			buffer.chloride$gpu$stash(lane);
		}
		if (lane.order.isEmpty()) {
			urgent.clear();
			return start;
		}
		Mode now = mode;
		if (now == Mode.AUTO) {
			if (burst && start >= burstUntilNanos) {
				burst = false;
			}
			now = burst || start - lastMoveNanos > REST_AFTER_NANOS ? Mode.IDLE : Mode.MOVING;
		}
		long budget = now == Mode.MOVING ? movingNanos : idleNanos;
		if (budget == 0) {
			budget = Long.MAX_VALUE;
		}
		int cap = now == Mode.MOVING && features.on(Feature.SMOOTH_UPLOAD) ? Math.max(1, Math.max(minSections, ChlorideConfig.get().performance.maxUploadsPerFrame))
				: Integer.MAX_VALUE;
		double fill = lane.fill();
		if (fill > PRESSURE_FROM) {
			// what waits holds the staging memory: the fuller it is, the more must go
			cap = Integer.MAX_VALUE;
			budget = fill >= PRESSURE_FULL || budget == Long.MAX_VALUE ? Long.MAX_VALUE
					: (long) (budget * (1.0 + 7.0 * (fill - PRESSURE_FROM) / (PRESSURE_FULL - PRESSURE_FROM)));
			pressure++;
			pressureCounter.increment();
		}
		lastMode = now;
		lastBudgetNanos = budget;
		if (now == Mode.MOVING) {
			movingThisFrame = true;
			movingFrames++;
			movingCounter.increment();
		} else {
			idleFrames++;
		}

		GpuDevice device = RenderSystem.getDevice();
		StagingBuffer.Uploader uploader = lane.staging.startUploading(device.createCommandEncoder());
		int done = 0;
		long copied = 0;
		progressed = false;
		boolean resized = false;
		try {
			for (int i = 0, n = urgent.size(); i < n; i++) {
				long result = upload(lane, urgent.get(i), device, uploader, Long.MAX_VALUE, true);
				if (result >= 0) {
					copied += result & BYTES;
					resized |= (result & RESIZED) != 0;
					done++;
					urgentUploads++;
				}
			}
			urgent.clear();
			int min = minSections;
			long deadline = budget == Long.MAX_VALUE ? Long.MAX_VALUE : start + budget;
			while (!resized && (done < min || done < cap)) {
				Object key = lane.order.poll();
				if (key == null) {
					break;
				}
				lane.queued.remove(key);
				long result = upload(lane, key, device, uploader, done < min ? Long.MAX_VALUE : deadline, false);
				if (result < 0) {
					continue;   // dropped while it waited, or already taken as urgent
				}
				copied += result & BYTES;
				resized = (result & RESIZED) != 0;   // one new heap per frame, as vanilla has it
				if ((result & PARTIAL) == 0) {
					done++;
				} else if (!resized) {
					break;   // the clock ran out with buffers of this section still waiting: it is first in line again
				}
			}
		} finally {
			uploader.close();
		}
		if (resized) {
			heapThisFrame = true;
			heapFrames++;
		}
		lastSections = done;
		sections += done;
		bytes += copied;
		sectionCounter.add(done);
		byteCounter.add(copied);
		if (done > maxSectionsPerFrame) {
			maxSectionsPerFrame = done;
		}
		int left = lane.order.size();
		if (left != 0) {
			deferredThisFrame = true;
			deferred += left;
			deferringFrames++;
			deferredCounter.add(left);
		}
		return start;
	}

	/**
	 * One section: its waiting buffers, layer by layer. Returns the bytes copied, with {@link #RESIZED} when a heap came
	 * or went and {@link #PARTIAL} when buffers of the section still wait (it is then first in the queue again); −1 when
	 * it had none waiting. {@code deadline}: no buffer is started that is not expected to be done by then – except the
	 * frame's very first. {@code whole}: every layer goes now, new heaps or not (the render thread's own builds).
	 */
	private long upload(Lane lane, Object key, GpuDevice device, StagingBuffer.Uploader uploader, long deadline, boolean whole) {
		if (discardOutdated(key)) {
			outdated++;
			return -1;
		}
		Staged[] buffers = lane.buffers;
		long total = -1;
		boolean resized = false;
		for (int i = 0; i < buffers.length; i++) {
			long size = buffers[i].chloride$gpu$waitingBytes(key);
			if (size < 0) {
				continue;
			}
			long before = System.nanoTime();
			if (progressed && deadline != Long.MAX_VALUE && before + BUFFER_NANOS + (long) (size * nanosPerByte) > deadline) {
				lane.enqueueFirst(key);
				if (total >= 0) {
					split++;
				}
				return Math.max(total, 0) | PARTIAL;
			}
			long result = buffers[i].chloride$gpu$upload(key, device, uploader);
			if (result < 0) {
				continue;
			}
			progressed = true;
			total = Math.max(total, 0) + (result & ~RESIZED);
			if ((result & RESIZED) == 0) {
				learn(size, System.nanoTime() - before);
			}
			if (lane.vertex[i] && (result & RESIZED) != 0) {
				if (whole) {
					resized = true;
					continue;
				}
				// a new vertex heap (or one let go): as in vanilla this layer's index buffer still goes, then the frame's
				// upload ends – a heap costs far more than a section, and a mesh with three layers could ask for three
				if (i + 1 < buffers.length && !lane.vertex[i + 1]) {
					long index = buffers[i + 1].chloride$gpu$upload(key, device, uploader);
					if (index >= 0) {
						total += index & ~RESIZED;
					}
				}
				for (int rest = i + 2; rest < buffers.length; rest++) {
					if (buffers[rest].chloride$gpu$waits(key)) {
						lane.enqueueFirst(key);   // the mesh is published when its last layer is up, as always
						split++;
						return total | RESIZED | PARTIAL;
					}
				}
				return total | RESIZED;
			}
		}
		return resized ? total | RESIZED : total;
	}

	/** What the copy of {@code size} bytes just cost: the expectation follows it, quickly when it was dearer. */
	private void learn(long size, long nanos) {
		if (size < RATE_MIN_BYTES) {
			return;
		}
		double seen = Math.max(0L, nanos - BUFFER_NANOS) / (double) size;
		double rate = nanosPerByte;
		rate = seen > rate ? Math.min(seen, rate * 4.0) : rate + (seen - rate) * 0.125;
		nanosPerByte = Math.min(50.0, Math.max(0.02, rate));
	}

	/** Lets a waiting mesh go that was overtaken while it waited ({@link Owner}). The copy lock is held. */
	private static boolean discardOutdated(Object key) {
		if (key instanceof Owned mesh && mesh.chloride$gpu$owner() instanceof Owner section && section.chloride$gpu$outdated(key)) {
			section.chloride$gpu$discard(key);
			return true;
		}
		return false;
	}

	/** Last thing in {@code uploadTerrainBuffersToGpu}: what the frame's upload cost. */
	void end(long start) {
		long nanos = System.nanoTime() - start;
		uploadTimer.record(nanos);
		frames++;
		lastNanos = nanos;
		if (nanos > peakNanos) {
			peakNanos = nanos;
		}
		if (nanos > K28_NANOS) {
			overBudgetFrames++;
			overCounter.increment();
			if (movingThisFrame) {
				movingOverFrames++;
				if (heapThisFrame) {
					movingOverHeapFrames++;
				}
			}
		}
		if (heapThisFrame && nanos > heapPeakNanos) {
			heapPeakNanos = nanos;
		}
		if (movingThisFrame && nanos > movingPeakNanos) {
			movingPeakNanos = nanos;
		}
		long micros = peakNanos / 1000L;
		if (micros > reportedMaxMicros) {
			maxMicrosCounter.add(micros - reportedMaxMicros);   // the counter reads as the largest upload so far
			reportedMaxMicros = micros;
		}
		if (deferredThisFrame) {
			recent[recentCount++ % RECENT] = heapThisFrame ? -nanos : nanos;   // the sign tells the two apart
			if (recentCount >= 2 * RECENT) {
				recentCount -= RECENT;
			}
		}
	}
}
