package no.chloride.mesh;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.client.PrioritizeChunkUpdates;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.state.level.SectionUpdateRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.DurationRing;
import no.chloride.core.Features;
import no.chloride.core.SectionEvents;
import no.chloride.core.SectionSlots;
import no.chloride.core.Stats;
import no.chloride.core.VisibleSet;
import no.chloride.mesh.mixin.LevelRendererAccessor;
import no.chloride.mesh.mixin.RenderSectionInvoker;
import no.chloride.mesh.mixin.ViewAreaAccessor;
import org.jspecify.annotations.Nullable;

/**
 * Chloride's build queue: which dirty sections are handed to the builder threads in a frame, and in which order.
 *
 * <p>Vanilla looks at every visible section in every frame ({@code LevelExtractor.extract}, profiler node
 * {@code sectionUpdates}) to find the few that are dirty, and then hands all of them over at once, copying their
 * surroundings on the render thread. Here every section has a dirty bit (indexed by core's slot), kept up to date by
 * vanilla's own dirty marking and by core's slot events, and a frame only looks at
 *
 * <ul>
 * <li>sections that became dirty since the last frame,</li>
 * <li>sections held back in an earlier frame (budget),</li>
 * <li>sections waiting for their neighbour chunks – a slice of them when chunks arrived, else a slice now and then,</li>
 * <li>all visible sections, but only when a visible list actually changed (and every two seconds as a safety net) –
 * then a pass is one bit test per section,</li>
 * <li>the few sections right around the camera, when the camera entered another section (and once a second).</li>
 * </ul>
 *
 * A frame in which none of that is due returns after a handful of comparisons: its cost does not grow with the render
 * distance, and it allocates nothing.
 *
 * <p>A section that holds nothing but air is never handed to the builders: its mesh is the empty one whatever its
 * neighbours hold. If it already has the empty mesh, it is just marked clean; otherwise (never built, or its last block
 * was just removed) the empty mesh is published at once on the render thread, so nothing of the old mesh stays on
 * screen.
 *
 * <p>Order: blocks changed by the player first (built at once on the render thread, so a placed or broken block never
 * shows late), then urgent rebuild orders and sections within vanilla's "nearby" distance, then the sections Chloride
 * draws, front to back ({@code Chloride.visibility().current()}), then sections only vanilla's list holds, then hidden
 * sections right around the camera. Only as many sections are copied and handed over per frame as the builder threads
 * can take before the next frame; the rest wait – still dirty – and are ordered again by the next frame's view. Only the
 * front of the candidates is sorted (a selection, not a full sort), so a large backlog costs little per frame.
 *
 * <p>How much is handed over follows the builders: when they ran nearly dry while sections were held back, the next
 * frame may copy for longer (up to {@code FEED_MAX_NANOS}), and it shrinks back when they keep up. After F3+A, a resource
 * reload, a new render distance or a new level ({@code bulk}) the queue keeps the builders saturated with a generous time
 * budget until the rebuild has settled.
 *
 * <p><b>Where unbuilt sections come from.</b> Chloride's drawn set only holds sections with geometry, so a section that
 * was never built is found through vanilla's visible list, which grows ring by ring as meshes are published (vanilla's
 * search does not look through an uncompiled section). In ordinary play it is read at most every {@code LISTED_NANOS}
 * while the own graph answers (a turn or a flight changes it in almost every frame). In bulk mode it is read on every
 * change: otherwise each ring of an F3+A rebuild waits for the next read, and the rebuild crawls outward at one ring per
 * {@code LISTED_NANOS} (docs/06 kap. 2.5: 3.25 s at render distance 20). Sections the own graph reaches but vanilla's
 * strict search does not are left unbuilt on purpose: building them drew caves and terrain hidden from view (docs/06
 * kap. 8.3). Where vanilla's incremental search loses a far section after a burst of new chunks, graph starts that
 * search over once the burst is built ({@code BfsVisibility.refreshVanillaSearch}).
 *
 * <p>Render thread only, except where a method says otherwise.
 */
public final class BuildQueue implements SectionEvents.Listener {
	/** {@code -Dchloride.mesh.queue=false}: vanilla's pass decides what is built (for A/B measurements). */
	private static final boolean DISABLED = "false".equalsIgnoreCase(System.getProperty("chloride.mesh.queue"));
	/** Vanilla's "nearby" for Prioritize Chunk Updates (distance² from the camera block to the section centre). */
	private static final double NEARBY_DIST_SQR = 768.0;
	/** Hidden sections up to this many sections away from the camera's are built too, last. */
	private static final int BACKGROUND_RADIUS = 2;
	/** Copying surroundings for ordinary sections stops after this long in a frame (at least one is always copied). */
	private static final long FEED_NANOS = 2_000_000L;
	/** The most a frame may copy while the builders run dry in ordinary play (flying into new terrain). */
	private static final long FEED_MAX_NANOS = 3_500_000L;
	/** How much the time budget grows per hungry frame (and shrinks, a quarter of it, per frame that keeps up). */
	private static final long FEED_STEP_NANOS = 500_000L;
	/** Copying time per frame during a bulk rebuild (F3+A, resource reload, new level). */
	private static final long FEED_BULK_NANOS = 8_000_000L;
	/** A bulk rebuild ends once nothing was waiting or handed over for this long (or at the latest after BULK_MAX_NANOS). */
	private static final long BULK_QUIET_NANOS = 250_000_000L, BULK_MAX_NANOS = 15_000_000_000L;
	/** All visible sections are checked against vanilla's own dirty flags as well this often. */
	private static final long SAFETY_NANOS = 2_000_000_000L;
	/** While Chloride's graph decides what is drawn, vanilla's own list (only the order of what Chloride does not draw) is walked at most this often. */
	private static final long LISTED_NANOS = 250_000_000L;
	/** Sections waiting for neighbour chunks are tried again this often when no chunk arrived, a slice at a time. */
	private static final long BLOCKED_NANOS = 250_000_000L;
	private static final int BLOCKED_SLICE = 1024;
	/** The sections around the camera are looked at again this often while it stays in one section. */
	private static final long BACKGROUND_NANOS = 1_000_000_000L;
	/** More fresh dirty sections than this in one frame: a full pass is cheaper than the list. */
	private static final int FRESH_LIMIT = 16_384;
	/** Candidates are put in order in slices of at least this many. */
	private static final int SORT_SLICE = 64;
	/** The rebuild-settled watch: quiet for this long means done. */
	private static final long SETTLE_QUIET_NANOS = 300_000_000L;

	private static final int CLASS_PLAYER = 0, CLASS_URGENT = 1, CLASS_DRAWN = 2, CLASS_LISTED = 3, CLASS_BACKGROUND = 4;
	private static final int SLOT_BITS = 25, SUB_BITS = 25;
	private static final long SLOT_MASK = (1L << SLOT_BITS) - 1, SUB_MAX = (1L << SUB_BITS) - 1;

	private static final ObjectArrayList<SectionRenderDispatcher.RenderSection> NOTHING = new ObjectArrayList<>(0);
	/** Stands in for vanilla's per-frame region cache while vanilla's pass has nothing to walk (never filled). */
	private static final RenderRegionCache UNUSED_CACHE = new RenderRegionCache();
	private static volatile @Nullable BuildQueue instance;
	private static volatile boolean vanillaLoop;
	private static boolean urgentMarks;
	private static volatile @Nullable LongArrayList trace;
	private static volatile boolean probe;
	private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
	private static volatile long probeIdleFrames, probeIdleBytes, probeBusyFrames, probeCandidates, probeBlocked, probeDeferred;
	private static volatile long probeQuietFrames, probeQuietNanos, probeIdleTouched, probeStarved, probeFedFrames, probeBulkFrames, probeMaxFeedNanos;
	private static volatile long probeListedLate, probeBulkListedLate;
	private static volatile @Nullable LongArrayList airTrace;
	private static volatile @Nullable LongArrayList compileTrace;
	// the rebuild-settled watch (render thread)
	private static volatile boolean settleWatching;
	private static volatile long settleResult = -1L;
	private static long settleStart, settleLastBusy, scheduledTasks, settleScheduled;
	private static boolean settleSawWork;

	private final Features features;
	private final SectionSlots slots;
	private final LongAdder statScheduled, statSync, statDirty, statDeferred, statFullScans, statAirSkipped, statAirCleared;
	private final DurationRing statNanos;

	// per slot
	private int capacity;
	private long[] dirty = new long[0], player = new long[0], urgent = new long[0], inBlocked = new long[0];
	private int[] listedStamp = new int[0], drawnStamp = new int[0], drawnRank = new int[0], seen = new int[0], freshStamp = new int[0];
	private int listedEpoch = 1, drawnEpoch = 1, seenEpoch = 1, freshEpoch = 1;

	// lists of slots
	private int[] fresh = new int[256], deferred = new int[256], blocked = new int[256], retry = new int[BLOCKED_SLICE];
	private int freshN, deferredN, blockedN;
	private boolean freshOverflow;
	private long[] cand = new long[256];
	private int candN;

	// what changed
	private boolean vanillaListChanged = true, resync = true, wasActive;
	private @Nullable VisibleSet lastSet;
	private int lastVersion;
	private @Nullable Class<?> lastSetClass;
	private boolean lastSetOwn;
	private @Nullable SectionUpdateTracker lastTracker;
	private long frames;
	private long lastCameraSection = Long.MIN_VALUE;
	private double camX, camY, camZ;
	private boolean failed;
	private long lastSafety, lastListedScan, lastBlockedRetry, lastBackground;
	/** Slots looked at in the current frame (lists walked, candidates weighed): 0 in a quiet frame. */
	private long touched;
	private boolean quiet;

	// the per-frame budget
	private int lastWaitingTasks, lastFed;
	private volatile int heldBack;
	private int lastBlocked;
	private long feedNanos = FEED_NANOS;
	private boolean bulkOn;
	private long bulkUntil, lastBusy;

	private BuildQueue(Features features, Stats stats, SectionSlots slots) {
		this.features = features;
		this.slots = slots;
		this.statScheduled = stats.counter("mesh.queue.scheduled");
		this.statSync = stats.counter("mesh.queue.sync");
		this.statDirty = stats.counter("mesh.queue.dirty");
		this.statDeferred = stats.counter("mesh.queue.deferred");
		this.statFullScans = stats.counter("mesh.queue.fullscans");
		this.statAirSkipped = stats.counter("mesh.queue.airSkipped");
		this.statAirCleared = stats.counter("mesh.queue.airCleared");
		this.statNanos = stats.timer("mesh.queue.nanos");
	}

	static BuildQueue create(Features features, Stats stats, SectionSlots slots) {
		BuildQueue queue = new BuildQueue(features, stats, slots);
		instance = queue;
		return queue;
	}

	static void setVanillaLoop(boolean on) {
		vanillaLoop = on;
	}

	/** {@link MeshRebuilds}: marks made while on skip the per-frame budget. */
	static void urgent(boolean on) {
		urgentMarks = on;
	}

	// ------------------------------------------------------------------ for tests and tools

	/**
	 * Starts (or, with false, stops) recording every section handed to the builders ({@link #traced()}), every section
	 * settled as pure air without them ({@link #tracedAir()}) and every section the section compiler was asked to build,
	 * on any thread ({@link #tracedCompiles()}): {@code SectionPos.asLong} per entry.
	 */
	public static void trace(boolean on) {
		trace = on ? new LongArrayList() : null;
		airTrace = on ? new LongArrayList() : null;
		compileTrace = on ? new LongArrayList() : null;
	}

	/** The sections handed to the builders since {@link #trace(boolean)}; empty when not recording. */
	public static long[] traced() {
		LongArrayList t = trace;
		return t == null ? new long[0] : t.toLongArray();
	}

	/** The air sections given the empty mesh without a build since {@link #trace(boolean)}. */
	public static long[] tracedAir() {
		LongArrayList t = airTrace;
		return t == null ? new long[0] : t.toLongArray();
	}

	/** The sections the section compiler was asked to build since {@link #trace(boolean)} (builder threads included). */
	public static long[] tracedCompiles() {
		LongArrayList t = compileTrace;
		if (t == null) {
			return new long[0];
		}
		synchronized (t) {
			return t.toLongArray();
		}
	}

	/** Hook: {@code SectionCompiler.compile} was called (any thread). */
	public static void compiling(SectionPos pos) {
		LongArrayList t = compileTrace;
		if (t != null) {
			synchronized (t) {
				t.add(pos.asLong());
			}
		}
	}

	/** Hook: a build task went into the dispatcher's queue (render thread). */
	public static void taskScheduled() {
		scheduledTasks++;
	}

	/**
	 * Render thread: starts watching for the moment a rebuild has settled – the last frame in which a task waited, a
	 * builder ran, a task was scheduled or the queue held sections back, followed by {@code SETTLE_QUIET_NANOS} of quiet.
	 * Works the same whether Chloride's queue or vanilla's pass decides what is built.
	 */
	public static void watchSettle() {
		settleStart = settleLastBusy = System.nanoTime();
		settleScheduled = scheduledTasks;
		settleSawWork = false;
		settleResult = -1L;
		settleWatching = true;
	}

	/** Nanoseconds from {@link #watchSettle()} to the last busy frame of the rebuild; −1 while it has not settled. */
	public static long settledNanos() {
		return settleResult;
	}

	/**
	 * Starts (or stops) measuring what the queue allocates on the render thread: {@link #probed()} then reports frames in
	 * which nothing was handed over, the bytes allocated in those, and frames in which something was.
	 */
	public static void probe(boolean on) {
		probe = on;
		if (on) {
			probeIdleFrames = probeIdleBytes = probeBusyFrames = probeCandidates = probeBlocked = probeDeferred = 0;
			probeQuietFrames = probeQuietNanos = probeIdleTouched = probeStarved = probeFedFrames = probeBulkFrames = probeMaxFeedNanos = 0;
			probeListedLate = probeBulkListedLate = 0;
		}
	}

	/**
	 * Summed over the frames since {@link #probe(boolean)}: {0 idle frames (nothing handed over), 1 bytes allocated in
	 * them, 2 busy frames, 3 candidates looked at, 4 sections waiting for neighbours, 5 sections held back, 6 quiet frames
	 * (nothing was due: the early return), 7 nanoseconds spent in the quiet frames, 8 slots looked at in idle frames,
	 * 9 starved frames (no task waiting and no builder running although sections were held back), 10 frames that handed
	 * sections to the builders, 11 frames in bulk mode, 12 the longest time one frame spent handing over (ns), 13 frames in
	 * which vanilla's list had changed but was left for a later frame ({@code LISTED_NANOS}), 14 of those in bulk mode}.
	 */
	public static long[] probed() {
		return new long[] {probeIdleFrames, probeIdleBytes, probeBusyFrames, probeCandidates, probeBlocked, probeDeferred, probeQuietFrames,
				probeQuietNanos, probeIdleTouched, probeStarved, probeFedFrames, probeBulkFrames, probeMaxFeedNanos, probeListedLate, probeBulkListedLate};
	}

	/** Whether the queue is in bulk mode (after F3+A, a resource reload, a new render distance or a new level, until the rebuild settled). */
	public static boolean bulk() {
		BuildQueue q = instance;
		return q != null && q.bulkOn;
	}

	/** True when Chloride's queue decides what is built this frame (not safe mode, not stood aside, no failure). */
	public static boolean active() {
		BuildQueue q = instance;
		return q != null && q.isActive();
	}

	/** Whether the section is marked dirty and not yet handed to the builders. */
	public static boolean isDirty(int sectionX, int sectionY, int sectionZ) {
		BuildQueue q = instance;
		if (q == null) {
			return false;
		}
		int slot = q.slots.slotOf(SectionPos.asLong(sectionX, sectionY, sectionZ));
		return slot >= 0 && slot < q.capacity && bit(q.dirty, slot);
	}

	/** Sections held back by the per-frame budget at the end of the last frame (counted as queued by vanilla's queue size). */
	public static int heldBack() {
		BuildQueue q = instance;
		return q == null ? 0 : q.heldBack;
	}

	// ------------------------------------------------------------------ dirty marks

	private static boolean bit(long[] bits, int slot) {
		return (bits[slot >>> 6] & 1L << slot) != 0;
	}

	private static void set(long[] bits, int slot) {
		bits[slot >>> 6] |= 1L << slot;
	}

	private static void clear(long[] bits, int slot) {
		bits[slot >>> 6] &= ~(1L << slot);
	}

	/** Hook: vanilla marked a section dirty ({@code SectionUpdateTracker.setDirty}). Main thread. */
	public static void dirtied(int sectionX, int sectionY, int sectionZ, boolean byPlayer) {
		BuildQueue q = instance;
		if (q == null || !RenderSystem.isOnRenderThread()) {
			return; // vanilla only marks on the main thread; anything else is caught by the next safety pass
		}
		q.mark(q.slots.slotOf(SectionPos.asLong(sectionX, sectionY, sectionZ)), byPlayer, urgentMarks);
	}

	private void mark(int slot, boolean byPlayer, boolean isUrgent) {
		if (slot < 0) {
			return;
		}
		ensure(slot + 1);
		set(dirty, slot);
		if (byPlayer) {
			set(player, slot);
		}
		if (isUrgent) {
			set(urgent, slot);
		}
		statDirty.increment();
		if (freshStamp[slot] != freshEpoch) {
			freshStamp[slot] = freshEpoch;
			if (freshN == FRESH_LIMIT) {
				freshOverflow = true;
			} else {
				if (freshN == fresh.length) {
					fresh = Arrays.copyOf(fresh, freshN * 2);
				}
				fresh[freshN++] = slot;
			}
		}
	}

	private void unmark(int slot) {
		clear(dirty, slot);
		clear(player, slot);
		clear(urgent, slot);
		clear(inBlocked, slot);
	}

	private void ensure(int needed) {
		if (needed <= capacity) {
			return;
		}
		int cap = Math.max(needed, Math.max(slots.capacity(), capacity + (capacity >> 1)));
		int words = (cap + 63) >>> 6;
		dirty = Arrays.copyOf(dirty, words);
		player = Arrays.copyOf(player, words);
		urgent = Arrays.copyOf(urgent, words);
		inBlocked = Arrays.copyOf(inBlocked, words);
		listedStamp = Arrays.copyOf(listedStamp, cap);
		drawnStamp = Arrays.copyOf(drawnStamp, cap);
		drawnRank = Arrays.copyOf(drawnRank, cap);
		seen = Arrays.copyOf(seen, cap);
		freshStamp = Arrays.copyOf(freshStamp, cap);
		capacity = cap;
	}

	// ------------------------------------------------------------------ SectionEvents

	@Override
	public void onCapacity(int newCapacity) {
		ensure(newCapacity);
	}

	@Override
	public void onSlotAssigned(int slot, long sectionNode) {
		// a new section in the slot has no mesh yet: it needs a first build
		ensure(slot + 1);
		clear(player, slot);
		clear(urgent, slot);
		clear(inBlocked, slot);
		mark(slot, false, false);
	}

	@Override
	public void onSlotCleared(int slot) {
		if (slot < capacity) {
			unmark(slot);
		}
	}

	@Override
	public void onAllChanged() {
		vanillaListChanged = true;
		startBulk();
	}

	@Override
	public void onLevelChanged(@Nullable ClientLevel level) {
		Arrays.fill(dirty, 0L);
		Arrays.fill(player, 0L);
		Arrays.fill(urgent, 0L);
		Arrays.fill(inBlocked, 0L);
		freshN = deferredN = blockedN = 0;
		heldBack = 0;
		vanillaListChanged = true;
		lastTracker = null;
		lastSet = null;
		if (level != null) {
			startBulk();
		}
	}

	private void startBulk() {
		long now = System.nanoTime();
		bulkOn = true;
		bulkUntil = now + BULK_MAX_NANOS;
		lastBusy = now;
	}

	/** Hook: the region cache vanilla's pass gets while this queue does the work (it walks nothing, so it is never filled). */
	public static RenderRegionCache unusedCache() {
		return UNUSED_CACHE;
	}

	/** Hook: vanilla's visible list was rebuilt ({@code applyFrustum}, {@code clearVisibleSections}). */
	public static void vanillaListChanged() {
		BuildQueue q = instance;
		if (q != null) {
			q.vanillaListChanged = true;
		}
	}

	// ------------------------------------------------------------------ the frame

	private boolean isActive() {
		return !DISABLED && !vanillaLoop && !failed && !features.safeMode();
	}

	/** Hook: {@code Chloride} is on → let Prioritize Chunk Updates "None" still build the player's own changes at once. */
	public static PrioritizeChunkUpdates prioritize(PrioritizeChunkUpdates option) {
		return option == PrioritizeChunkUpdates.NONE && active() ? PrioritizeChunkUpdates.PLAYER_AFFECTED : option;
	}

	/** Hook: the camera of the frame being extracted. */
	public static void camera(double x, double y, double z) {
		BuildQueue q = instance;
		if (q != null) {
			q.camX = x;
			q.camY = y;
			q.camZ = z;
		}
	}

	/**
	 * Hook: replaces vanilla's {@code sectionUpdates} pass. Returns the list vanilla should walk: nothing when this
	 * queue has done the work (into {@code out}), vanilla's own list when it stands aside.
	 */
	public static ObjectArrayList<SectionRenderDispatcher.RenderSection> sectionUpdates(ClientLevel level, SectionUpdateTracker tracker,
			LevelRenderer renderer, ObjectArrayList<SectionRenderDispatcher.RenderSection> vanillaList, boolean chunksAdded, List<SectionUpdateRenderState> out) {
		BuildQueue q = instance;
		if (q == null) {
			return vanillaList;
		}
		boolean active = q.isActive();
		BuilderThreads.refresh(active);
		if (!active) {
			q.wasActive = false;
			q.heldBack = 0;
			watch(q, renderer.sectionRenderDispatcher(), false);
			return vanillaList;
		}
		long start = System.nanoTime();
		boolean probing = probe;
		// asking the JVM costs a few hundred bytes itself: measured once more right before, and taken off
		long overhead = 0L, allocated = 0L;
		if (probing) {
			long first = allocated();
			allocated = allocated();
			overhead = allocated - first;
		}
		int before = out.size();
		try {
			long t0 = probing ? System.nanoTime() : 0L;
			q.frame(level, tracker, renderer, vanillaList, chunksAdded, out);
			if (probing) {
				long nanos = System.nanoTime() - t0;
				long bytes = Math.max(0L, allocated() - allocated - overhead);
				probeCandidates += q.candN;
				probeBlocked += q.blockedN;
				probeDeferred += q.deferredN;
				if (q.bulkOn) {
					probeBulkFrames++;
				}
				if (out.size() == before) {
					probeIdleFrames++;
					probeIdleBytes += bytes;
					probeIdleTouched += q.touched;
					if (q.quiet) {
						probeQuietFrames++;
						probeQuietNanos += nanos;
					}
				} else {
					probeBusyFrames++;
				}
			}
		} catch (Throwable t) {
			q.failed = true;
			q.heldBack = 0;
			ChlorideConfig.LOG.error("[Chloride mesh] the build queue failed; vanilla decides what is built for the rest of the session", t);
			return vanillaList;
		}
		q.statNanos.record(System.nanoTime() - start);
		watch(q, renderer.sectionRenderDispatcher(), true);
		return NOTHING;
	}

	/** The rebuild-settled watch ({@link #watchSettle()}), once per frame in both modes. */
	private static void watch(BuildQueue q, @Nullable SectionRenderDispatcher dispatcher, boolean active) {
		if (!settleWatching || dispatcher == null) {
			return;
		}
		long now = System.nanoTime();
		QueueAccess.Dispatcher d = (QueueAccess.Dispatcher) dispatcher;
		boolean busy = d.chloride$waitingTasks() > 0 || d.chloride$activeBuilders() > 0 || scheduledTasks != settleScheduled
				|| (active && (q.heldBack > 0 || q.deferredN > 0 || q.freshN > 0));
		settleScheduled = scheduledTasks;
		if (busy) {
			settleSawWork = true;
			settleLastBusy = now;
		} else if (settleSawWork && now - settleLastBusy >= SETTLE_QUIET_NANOS) {
			settleResult = settleLastBusy - settleStart;
			settleWatching = false;
		}
	}

	private boolean ownSet(VisibleSet drawn) {
		Class<?> type = drawn.getClass();
		if (type != lastSetClass) {
			lastSetClass = type;
			lastSetOwn = !type.getName().startsWith("no.chloride.core.impl.");
		}
		return lastSetOwn;
	}

	private void frame(ClientLevel level, SectionUpdateTracker tracker, LevelRenderer renderer, ObjectArrayList<SectionRenderDispatcher.RenderSection> vanillaList,
			boolean chunksAdded, List<SectionUpdateRenderState> out) {
		frames++;
		touched = 0;
		quiet = false;
		candN = 0;
		ensure(slots.capacity());
		if (!wasActive) {
			// coming back from vanilla's pass: its dirty flags are the truth for everything visible
			wasActive = true;
			resync = true;
			vanillaListChanged = true;
		}
		if (tracker != lastTracker) {
			lastTracker = tracker;
			vanillaListChanged = true;
		}
		ViewArea viewArea = ((LevelRendererAccessor) renderer).chloride$viewArea();
		SectionRenderDispatcher dispatcher = renderer.sectionRenderDispatcher();
		if (viewArea == null || dispatcher == null) {
			return;
		}
		QueueAccess.Dispatcher access = (QueueAccess.Dispatcher) dispatcher;
		long now = System.nanoTime();
		int waiting = access.chloride$waitingTasks();
		if (probe && heldBack > 0 && waiting == 0 && access.chloride$activeBuilders() == 0) {
			probeStarved++;
		}
		if (bulkOn && (access.chloride$activeBuilders() > 0 || waiting > 0 || heldBack > 0 || deferredN > 0 || freshN > 0)) {
			// work is still running or waiting (the settle watch's sense of busy): the rebuild has not settled, however long
			// the last frame took – a slow frame alone must not end bulk mode and throttle the next ring
			lastBusy = now;
		}
		if (bulkOn && (now - lastBusy >= BULK_QUIET_NANOS || now - bulkUntil >= 0L)) {
			bulkOn = false;
		}

		// what is due this frame – all of it O(1) to find out
		boolean safety = now - lastSafety >= SAFETY_NANOS;
		VisibleSet drawn = Chloride.visibility().current();
		boolean ownSet = ownSet(drawn);
		boolean drawnDue = ownSet ? drawn != lastSet || drawn.version() != lastVersion || safety || resync || freshOverflow : lastSet != null;
		// during a bulk rebuild vanilla's list names the next ring of unbuilt sections: read it on every change
		boolean listedDue = resync || safety || freshOverflow || vanillaListChanged && (!ownSet || bulkOn || now - lastListedScan >= LISTED_NANOS);
		if (probe && vanillaListChanged && !listedDue) {
			probeListedLate++;
			if (bulkOn) {
				probeBulkListedLate++;
			}
		}
		boolean blockedDue = blockedN > 0 && (chunksAdded || now - lastBlockedRetry >= BLOCKED_NANOS);
		long cameraSection = SectionPos.asLong(SectionPos.posToSectionCoord(camX), SectionPos.posToSectionCoord(camY), SectionPos.posToSectionCoord(camZ));
		boolean backgroundDue = cameraSection != lastCameraSection || now - lastBackground >= BACKGROUND_NANOS;
		if (freshN == 0 && !freshOverflow && deferredN == 0 && !drawnDue && !listedDue && !blockedDue && !backgroundDue) {
			// the quiet frame: nothing became dirty, nothing is visible anew, nothing waits
			quiet = true;
			access.chloride$kick();
			if (waiting > 0) {
				lastBusy = now;
			}
			lastWaitingTasks = waiting;
			lastFed = 0;
			heldBack = 0;
			lastBlocked = blockedN;
			return;
		}

		if (++seenEpoch == 0) {
			Arrays.fill(seen, 0);
			seenEpoch = 1;
		}
		// 1. what Chloride draws, front to back – only when that set changed
		if (drawnDue) {
			if (ownSet) {
				lastSet = drawn;
				lastVersion = drawn.version();
				scanDrawn(drawn);
			} else {
				lastSet = null;
				nextDrawnEpoch();
			}
		}
		// 2. vanilla's visible list – only when it changed
		if (listedDue) {
			scanListed(vanillaList, tracker, safety || resync);
			vanillaListChanged = false;
			lastListedScan = now;
			statFullScans.increment();
		}
		if (safety) {
			lastSafety = now;
		}
		resync = false;
		// 3. sections dirtied since the last frame
		for (int i = 0; i < freshN; i++) {
			consider(fresh[i]);
		}
		touched += freshN;
		freshN = 0;
		freshOverflow = false;
		if (++freshEpoch == 0) {
			Arrays.fill(freshStamp, 0);
			freshEpoch = 1;
		}
		// 4. held back last frame
		int n = deferredN;
		deferredN = 0;
		for (int i = 0; i < n; i++) {
			consider(deferred[i]);
		}
		touched += n;
		// 5. waiting for neighbour chunks: a slice from the front of the list, again when chunks arrived, else now and then
		if (blockedDue) {
			int k = Math.min(BLOCKED_SLICE, blockedN);
			System.arraycopy(blocked, 0, retry, 0, k);
			System.arraycopy(blocked, k, blocked, 0, blockedN - k);
			blockedN -= k;
			for (int i = 0; i < k; i++) {
				int slot = retry[i];
				if (slot >= 0 && slot < capacity) {
					clear(inBlocked, slot);
				}
			}
			for (int i = 0; i < k; i++) {
				consider(retry[i]);
			}
			touched += k;
			lastBlockedRetry = now;
		}
		// 6. hidden sections right around the camera
		if (backgroundDue) {
			lastCameraSection = cameraSection;
			lastBackground = now;
			int cx = SectionPos.x(cameraSection), cy = SectionPos.y(cameraSection), cz = SectionPos.z(cameraSection);
			for (int dx = -BACKGROUND_RADIUS; dx <= BACKGROUND_RADIUS; dx++) {
				for (int dy = -BACKGROUND_RADIUS; dy <= BACKGROUND_RADIUS; dy++) {
					for (int dz = -BACKGROUND_RADIUS; dz <= BACKGROUND_RADIUS; dz++) {
						int slot = slots.slotOf(SectionPos.asLong(cx + dx, cy + dy, cz + dz));
						if (slot >= 0) {
							consider(slot);
						}
					}
				}
			}
			touched += (2 * BACKGROUND_RADIUS + 1) * (2 * BACKGROUND_RADIUS + 1) * (2 * BACKGROUND_RADIUS + 1);
		}

		access.chloride$kick();
		if (waiting > 0) {
			lastBusy = now;
		}
		if (candN == 0) {
			lastWaitingTasks = waiting;
			lastFed = 0;
			heldBack = 0;
			lastBlocked = blockedN;
			return;
		}
		feed(level, tracker, viewArea, dispatcher, waiting, out);
	}

	private void nextDrawnEpoch() {
		if (++drawnEpoch == 0) {
			Arrays.fill(drawnStamp, 0);
			drawnEpoch = 1;
		}
	}

	private void scanDrawn(VisibleSet drawn) {
		nextDrawnEpoch();
		int count = drawn.count();
		int[] list = drawn.slots();
		int cap = capacity;
		for (int i = 0; i < count; i++) {
			int slot = list[i];
			if (slot < 0 || slot >= cap) {
				continue;
			}
			drawnStamp[slot] = drawnEpoch;
			drawnRank[slot] = i;
			if (bit(dirty, slot)) {
				consider(slot);
			}
		}
		touched += count;
	}

	private void scanListed(ObjectArrayList<SectionRenderDispatcher.RenderSection> list, SectionUpdateTracker tracker, boolean withVanillaFlags) {
		if (++listedEpoch == 0) {
			Arrays.fill(listedStamp, 0);
			listedEpoch = 1;
		}
		int n = list.size();
		int cap = capacity;
		for (int i = 0; i < n; i++) {
			SectionRenderDispatcher.RenderSection section = list.get(i);
			int slot = section.index;
			if (slot < 0 || slot >= cap) {
				continue;
			}
			listedStamp[slot] = listedEpoch;
			if (withVanillaFlags && !bit(dirty, slot)) {
				SectionUpdateTracker.SectionDirtyState state = tracker.getDirtyState(section.getSectionNode());
				if (state != null && state.isDirty()) {
					set(dirty, slot);
					if (state.isDirtyFromPlayer()) {
						set(player, slot);
					}
				}
			}
			if (bit(dirty, slot)) {
				consider(slot);
			}
		}
		touched += n;
	}

	/** Puts a dirty section that may be built now into this frame's candidates, with its order key. */
	private void consider(int slot) {
		if (slot < 0 || slot >= capacity || seen[slot] == seenEpoch || !bit(dirty, slot) || bit(inBlocked, slot)) {
			return; // a section waiting for neighbour chunks is tried again with its slice of the waiting list
		}
		seen[slot] = seenEpoch;
		long node = slots.nodeOf(slot);
		if (node == SectionSlots.NO_NODE) {
			unmark(slot);
			return;
		}
		int sx = SectionPos.x(node), sy = SectionPos.y(node), sz = SectionPos.z(node);
		double dx = (sx << 4) + 8 - Math.floor(camX), dy = (sy << 4) + 8 - Math.floor(camY), dz = (sz << 4) + 8 - Math.floor(camZ);
		double distSqr = dx * dx + dy * dy + dz * dz;
		long sections = (long) (distSqr / 256.0);
		int kind;
		long sub;
		if (bit(player, slot)) {
			kind = CLASS_PLAYER;
			sub = sections;
		} else if (bit(urgent, slot) || distSqr < NEARBY_DIST_SQR) {
			kind = CLASS_URGENT;
			sub = sections;
		} else if (drawnStamp[slot] == drawnEpoch) {
			kind = CLASS_DRAWN;
			sub = drawnRank[slot];
		} else if (listedStamp[slot] == listedEpoch) {
			kind = CLASS_LISTED;
			sub = sections;
		} else if (Math.abs(sx - SectionPos.posToSectionCoord(camX)) <= BACKGROUND_RADIUS && Math.abs(sy - SectionPos.posToSectionCoord(camY)) <= BACKGROUND_RADIUS
				&& Math.abs(sz - SectionPos.posToSectionCoord(camZ)) <= BACKGROUND_RADIUS) {
			kind = CLASS_BACKGROUND;
			sub = sections;
		} else {
			return; // not visible: stays dirty until it is
		}
		if (candN == cand.length) {
			cand = Arrays.copyOf(cand, candN * 2);
		}
		cand[candN++] = (long) kind << (SLOT_BITS + SUB_BITS) | Math.min(sub, SUB_MAX) << SLOT_BITS | slot;
	}

	/**
	 * Moves the {@code k} smallest keys of {@code a[from, to)} to {@code a[from, from + k)}, in no particular order
	 * (selection by repeated partitioning; the keys are distinct because each holds its slot).
	 */
	static void selectSmallest(long[] a, int from, int to, int k) {
		int lo = from, hi = to - 1, target = from + k - 1;
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			long x = a[lo], y = a[mid], z = a[hi];
			long pivot = x < y ? (y < z ? y : Math.max(x, z)) : (x < z ? x : Math.max(y, z));
			int i = lo, j = hi;
			while (i <= j) {
				while (a[i] < pivot) {
					i++;
				}
				while (a[j] > pivot) {
					j--;
				}
				if (i <= j) {
					long t = a[i];
					a[i] = a[j];
					a[j] = t;
					i++;
					j--;
				}
			}
			if (target <= j) {
				hi = j;
			} else if (target >= i) {
				lo = i;
			} else {
				return;
			}
		}
	}

	/**
	 * Whether the section holds nothing but air in a loaded chunk, so that its mesh is the empty one whatever its
	 * neighbours hold. False when the chunk is not there (nothing is known yet).
	 */
	private static boolean onlyAir(ClientLevel level, long node) {
		ChunkAccess chunk = level.getChunk(SectionPos.x(node), SectionPos.z(node), ChunkStatus.FULL, false);
		if (!(chunk instanceof LevelChunk loaded) || loaded.isEmpty()) {
			return false;
		}
		int index = loaded.getSectionIndexFromSectionY(SectionPos.y(node));
		LevelChunkSection[] sections = loaded.getSections();
		return index >= 0 && index < sections.length && sections[index].hasOnlyAir();
	}

	/**
	 * Settles an air section without the builders: it gets the empty mesh at once, as a build with an empty result would
	 * give it. A new (never scheduled) build task is made first so that running tasks are cancelled and anything still
	 * waiting to be uploaded from an older build counts as overtaken; then the empty mesh is published (section events,
	 * the visibility graph) and the old one is let go. A section that already has the empty mesh is only marked clean.
	 */
	private void settleAir(SectionRenderDispatcher dispatcher, SectionRenderDispatcher.RenderSection section, long node) {
		SectionMesh current = section.sectionMesh.get();
		if (current == CompiledSectionMesh.EMPTY) {
			statAirSkipped.increment();
		} else {
			RenderSectionInvoker invoker = (RenderSectionInvoker) section;
			invoker.chloride$newTask(null).cancel();
			SectionMesh old = invoker.chloride$publish(CompiledSectionMesh.EMPTY);
			if (old != CompiledSectionMesh.EMPTY && old != CompiledSectionMesh.UNCOMPILED) {
				dispatcher.lock();
				try {
					invoker.chloride$release(old);
				} finally {
					dispatcher.unlock();
				}
				statAirCleared.increment();
			} else {
				statAirSkipped.increment();
			}
		}
		LongArrayList t = airTrace;
		if (t != null) {
			t.add(node);
		}
	}

	private void feed(ClientLevel level, SectionUpdateTracker tracker, ViewArea viewArea, SectionRenderDispatcher dispatcher, int waiting,
			List<SectionUpdateRenderState> out) {
		long start = System.nanoTime();
		int threads = BuilderThreads.limit();
		// tasks the builders took since the last frame: they keep up with at least that many per frame
		int taken = Math.max(0, lastWaitingTasks + lastFed - waiting);
		// the builders (nearly) ran dry while sections were held back: hand over more, and copy for longer if need be
		boolean hungry = heldBack > 0 && waiting < threads;
		int target;
		if (bulkOn) {
			feedNanos = FEED_BULK_NANOS;
			target = Math.max(threads * 16, 4 * taken + threads * 4);
		} else if (hungry) {
			feedNanos = Math.min(FEED_MAX_NANOS, Math.max(FEED_NANOS, feedNanos) + FEED_STEP_NANOS);
			target = Math.max(threads * 8, 3 * taken + threads * 4);
		} else {
			feedNanos = Math.max(FEED_NANOS, Math.min(feedNanos, FEED_MAX_NANOS) - FEED_STEP_NANOS / 4);
			target = Math.max(threads * 4, 2 * taken + threads * 2);
		}
		int budget = Math.max(0, target - waiting);
		long deadline = start + feedNanos;
		boolean timeLeft = true;
		RenderRegionCache cache = null;
		LongArrayList traceList = trace;
		int fed = 0, held = 0, handed = 0, sortedEnd = 0;
		ViewAreaAccessor sections = (ViewAreaAccessor) viewArea;
		for (int i = 0; i < candN; i++) {
			if (i == sortedEnd) {
				// put the next slice in order: just enough for what may still be handed over this frame
				int left = candN - i;
				int slice = Math.min(left, Math.max(SORT_SLICE, 2 * (budget - fed)));
				if (slice < left) {
					selectSmallest(cand, i, candN, slice);
				}
				Arrays.sort(cand, i, i + slice);
				sortedEnd = i + slice;
			}
			long key = cand[i];
			int slot = (int) (key & SLOT_MASK);
			int kind = (int) (key >>> (SLOT_BITS + SUB_BITS));
			if (kind > CLASS_URGENT && (fed >= budget || !timeLeft)) {
				// everything from here on is ordinary (the order puts the player's and urgent sections first): a later frame
				held = candN - i;
				if (deferredN + held > deferred.length) {
					deferred = Arrays.copyOf(deferred, Math.max(deferred.length * 2, deferredN + held));
				}
				for (int j = i; j < candN; j++) {
					deferred[deferredN++] = (int) (cand[j] & SLOT_MASK);
				}
				break;
			}
			long node = slots.nodeOf(slot);
			SectionRenderDispatcher.RenderSection section = node == SectionSlots.NO_NODE ? null : sections.chloride$section(node);
			SectionUpdateTracker.SectionDirtyState state = node == SectionSlots.NO_NODE ? null : tracker.getDirtyState(node);
			if (section == null || section.index != slot || section.getSectionNode() != node || state == null) {
				unmark(slot); // outside the view area: vanilla would never build it either
				continue;
			}
			if (onlyAir(level, node)) {
				state.setNotDirty();
				unmark(slot);
				settleAir(dispatcher, section, node);
				handed++;
				continue;
			}
			if (section.sectionMesh.get() == CompiledSectionMesh.UNCOMPILED && !tracker.hasAllNeighbors(level, node)) {
				if (!bit(inBlocked, slot)) {
					if (blockedN == blocked.length) {
						blocked = Arrays.copyOf(blocked, blockedN * 2);
					}
					blocked[blockedN++] = slot;
					set(inBlocked, slot);
				}
				continue;
			}
			boolean byPlayer = bit(player, slot) || state.isDirtyFromPlayer();
			if (cache == null) {
				cache = new RenderRegionCache();
			}
			out.add(new SectionUpdateRenderState(node, byPlayer, cache.createRegion(level, node)));
			handed++;
			state.setNotDirty();
			unmark(slot);
			statScheduled.increment();
			if (byPlayer) {
				statSync.increment();
			} else {
				fed++;
			}
			if (traceList != null) {
				traceList.add(node);
			}
			if (kind > CLASS_URGENT && (fed & 7) == 0) {
				timeLeft = System.nanoTime() < deadline;
			}
		}
		if (held > 0) {
			statDeferred.add(held);
		}
		touched += candN;
		if (handed > 0 || held > 0) {
			lastBusy = System.nanoTime();
		}
		lastWaitingTasks = waiting;
		lastFed = fed;
		heldBack = held;
		lastBlocked = blockedN;
		if (probe) {
			if (fed > 0) {
				probeFedFrames++;
			}
			long nanos = System.nanoTime() - start;
			if (nanos > probeMaxFeedNanos) {
				probeMaxFeedNanos = nanos;
			}
		}
	}

	private static long allocated() {
		return THREADS.getCurrentThreadAllocatedBytes();
	}

	void debugLine(List<String> lines) {
		if (capacity == 0) {
			return;
		}
		lines.add(String.format("Mesh queue: %s%s, %d held back, %d wait for neighbours, %d µs/frame, %d builder threads, %d air sections skipped",
				isActive() ? "Chloride" : "vanilla", bulkOn ? " (bulk)" : "", heldBack, lastBlocked, statNanos.median() / 1000L, BuilderThreads.limit(),
				statAirSkipped.sum() + statAirCleared.sum()));
	}
}
