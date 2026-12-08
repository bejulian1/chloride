package no.chloride.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Util;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.DurationRing;
import no.chloride.core.Feature;
import no.chloride.core.Features;
import no.chloride.core.FrameHooks;
import no.chloride.core.FrameInfo;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshMetaCarrier;
import no.chloride.core.SectionEvents;
import no.chloride.core.SectionSlots;
import no.chloride.core.Stats;
import no.chloride.core.TerrainDraw;
import no.chloride.core.TerrainVertexFormat;
import no.chloride.core.VisibleSet;
import no.chloride.gpu.mixin.RenderPassUniformsAccess;
import no.chloride.gpu.mixin.RenderSectionAccess;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * The persistent terrain draw plan on vanilla's GPU buffers.
 *
 * <p>Vanilla prepares the terrain draws from scratch every frame. The plan remembers instead, and since phase 2 it is
 * <em>patched</em>: a section that enters or leaves the visible set, gets a new mesh or a new face mask costs a handful
 * of memory writes, whatever the size of the scene.
 *
 * <p><b>Tables.</b> One {@link #STRIDE}-int record per slot: origin, the three layers' buffer group, base vertex, first
 * index and index count (read once, when the mesh is published), and where the slot's indirect commands lie.
 *
 * <p><b>Order by distance ring, not by list position.</b> A section's ring is the Manhattan distance, in sections, from
 * the camera's section. A ray from the camera passes sections in strictly rising ring order, so drawing ring by ring is
 * front to back – and two different sections of the same ring are never crossed by the same ray, so their order among
 * themselves changes no pixel (neither for depth-tested opaque geometry nor for blended translucent geometry). That
 * makes the plan a function of the <em>set</em> of visible sections: every (layer, buffer group) keeps one command
 * stream of ring bags, opaque layers nearest ring first, the translucent layer farthest ring first. Inside a bag the
 * order is free, so a command is added at the bag's end and removed by moving the last one into its place.
 *
 * <p><b>The camera enters another section.</b> Only what must change does. The translucent streams, whose order shows
 * when blended the classic way, are sorted into the new rings (a walk over the translucent commands only). The opaque
 * streams keep the rings of the section they were laid out around – the <em>anchor</em>: for depth-tested geometry
 * the order is a courtesy to the depth test, not something a pixel depends on, and a few sections off is still near
 * to far. And the sections in the two slabs the camera left and entered get their face masks anew. Only when the
 * camera has drifted {@value #ANCHOR_DRIFT} sections from the anchor is everything laid out again.
 *
 * <p><b>Slack.</b> While things change, every bag has a few spare cells (commands that draw nothing) so that an insert
 * does not move its neighbours; a full bag re-lays its stream, which only moves whole bags. After half a second without
 * a change the streams are packed tight again, so a resting camera draws exactly the commands it needs.
 *
 * <p><b>Section data</b> (origin and fade-in, one instance per command) is indexed by slot, so it never moves either –
 * except while a section fades in. Its fade value changes with the clock, and the slots of the sections that fade in
 * at one time lie all over the table (new chunks arrive along the edge of the view): writing them where they lie meant
 * one write spanning most of the table in every frame of a flight (0.6 MB at render distance 20). So the table has a
 * <em>fade lane</em> in front of the slots, {@value #LANE} entries handed out in the order sections arrive: a section
 * that fades in has its commands point at its lane entry, and what goes up per clock tick is the short run of entries
 * still fading. When its fade is over the section is drawn from its slot's entry again the next time its commands are
 * written anyway (or, should the lane ever fill up, right then).
 *
 * <p><b>What is uploaded</b> each frame is the dirty range of every stream and the changed section data, nothing else.
 * A full rebuild – one walk over the visible set – happens after a reload, when a switch changes, when the camera has
 * drifted from the anchor, and when more than a quarter of the visible set changes at once.
 *
 * <p>Face culling: a layer whose mesh came with face buckets ({@link MeshMeta}) is drawn as the ranges of the buckets
 * that can face the camera ({@link FaceRanges}); a mesh without buckets (vanilla's compiler) is drawn whole.
 *
 * <p>What comes out is an ordinary {@link ChunkSectionsToRender.DrawIndirect}, so the frame graph, OIT, wireframe and
 * other mods' hooks around the passes see no difference. Render thread only.
 */
public final class DrawPlan implements TerrainDraw, SectionEvents.Listener, FrameHooks.Listener {
	/** {@code -Dchloride.gpu.plan=false}: the plan steps aside and vanilla prepares every frame (for A/B measurements). */
	public static final String PLAN_PROPERTY = "chloride.gpu.plan";
	/** {@code -Dchloride.gpu.plan.incremental=false}: every change rebuilds the whole plan, as in phase 1 (A/B). */
	public static final String INCREMENTAL_PROPERTY = "chloride.gpu.plan.incremental";

	static final int LAYERS = 3;
	static final int STRIDE = 24;
	static final int R_OX = 0, R_OY = 1, R_OZ = 2;
	/** Bits 0–7, 8–15, 16–23: buffer group of SOLID, CUTOUT, TRANSLUCENT ({@link #NO_GROUP} = no draw); bit 24/25: SOLID/CUTOUT has face buckets. */
	static final int R_META = 3;
	/** Per layer: base vertex, first index, index count. */
	static final int R_LAYER = 4;
	/**
	 * {@link #S_MEMBER}, {@link #S_DRAWN}; bits 2–8: the face mask its commands were cut with; bits 9–19: the ring of its
	 * opaque commands; bits 20–30: the ring of its translucent command.
	 */
	static final int R_STATE = 13;
	private static final int STATE_MASK_SHIFT = 2, STATE_RING_SHIFT = 9, STATE_TRING_SHIFT = 20, RING_BITS = 0x7FF;
	/** More rings than this do not fit a slot's record; sections farther out share the last one. */
	private static final int MAX_RINGS = RING_BITS + 1;
	static final int R_UPLOADED_LO = 14, R_UPLOADED_HI = 15;
	/** Seven ints: where in its ring bag each command of the slot lies (3 SOLID, 3 CUTOUT, 1 TRANSLUCENT), −1 = none. */
	static final int R_CELL = 16;
	/** The face mask the visible set gave the slot. */
	static final int R_GMASK = 23;
	/** The slot is in the visible set the plan was built for. */
	static final int S_MEMBER = 1;
	/** The slot's commands are in the streams and its numbers in the totals. */
	static final int S_DRAWN = 2;
	static final int NO_GROUP = 0xFF;
	static final int NO_DRAWS = 0xFFFFFF;
	static final int BUCKETS_PER_SLOT = 2 * MeshMeta.FACES;
	static final int COMMAND_BYTES = 20;
	static final int INFO_BYTES = 16;
	private static final int STAGED_BYTES = COMMAND_BYTES + 4;
	private static final int[] CELL_BASE = {0, 3, 6};
	private static final int[] CELL_COUNT = {3, 3, 1};
	/** Rings beyond the farthest one seen at a rebuild; a section farther out than that asks for a rebuild. */
	private static final int RING_HEADROOM = 12;
	/** The camera may be this many sections from where the opaque streams were laid out before they are laid out anew. */
	static final int ANCHOR_DRIFT = 8;
	/**
	 * Changed section data closer together than {@code INFO_GAP_TIGHT} slots goes up in one write (bridging 2 kB costs
	 * less than another write). When that would take more than {@code INFO_RUNS} writes, runs up to {@code INFO_GAP}
	 * slots apart are joined – but no write is larger than {@code INFO_WRITE} entries: a buffer write over half a
	 * megabyte gets a staging buffer of its own on Vulkan, made and thrown away for that one write.
	 */
	private static final int INFO_GAP = 2048, INFO_GAP_TIGHT = 128, INFO_RUNS = 32, INFO_WRITE = 16384;
	/** No write of indirect commands is larger than this many cells, for the same reason. */
	private static final int COMMAND_WRITE = 12800;
	/** {@code -Dchloride.gpu.plan.fadeLane=false}: fading sections are refreshed where their slots lie, every frame, as before (A/B). */
	public static final String FADE_LANE_PROPERTY = "chloride.gpu.plan.fadeLane";
	/** Entries of the fade lane at the front of the section data (a power of two); a slot's own entry is at {@code LANE + slot}. */
	static final int LANE = 16384;
	private static final int LANE_MASK = LANE - 1;
	/** A fade value moves at most this often: 256 steps over the fade, which is all eight bits of colour can show … */
	private static final int FADE_STEPS = 256;
	/** … and not more than 125 times a second: at 300 frames a second two of three frames write no fade value at all. */
	private static final long FADE_TICK_MILLIS = 8L;
	/** Without a change for this long the streams are packed tight. */
	private static final long PACK_AFTER_NANOS = 500_000_000L;
	private static final ChunkSectionLayer[] LAYER_VALUES = ChunkSectionLayer.values();

	/** One combination of vertex buffer, index buffer and index type: what one multi-draw call can cover. */
	private static final class Group {
		final GpuBuffer vertexBuffer;
		final @Nullable GpuBuffer indexBuffer;
		final @Nullable IndexType indexType;
		final GpuBufferSlice vertexSlice;
		final @Nullable GpuBufferSlice indexSlice;
		/** The command stream: {@link #capacity} cells of {@link #COMMAND_BYTES}, {@link #extent} of them laid out. */
		long addr;
		int capacity;
		@Nullable ByteBuffer view;
		/** Per ring: first cell of its bag, commands in it, cells it may hold. */
		int[] start = new int[0], count = new int[0], room = new int[0];
		int extent;
		/** Commands that draw something. */
		int total;
		/** First cell of this stream in the plan's GPU command buffer. */
		int gpuOffset;
		int dirtyFrom = Integer.MAX_VALUE, dirtyTo = -1;
		boolean loose;
		boolean listed;
		/** A rebuild's commands before they are sorted into the bags: 24 bytes each, the command and its ring. */
		long stagedAddr;
		int stagedCapacity, stagedCount;

		Group(GpuBuffer vertexBuffer, @Nullable GpuBuffer indexBuffer, @Nullable IndexType indexType) {
			this.vertexBuffer = vertexBuffer;
			this.indexBuffer = indexBuffer;
			this.indexType = indexType;
			this.vertexSlice = vertexBuffer.slice();
			this.indexSlice = indexBuffer != null ? indexBuffer.slice() : null;
		}

		boolean closed() {
			return vertexBuffer.isClosed() || (indexBuffer != null && indexBuffer.isClosed());
		}

		void rings(int n) {
			if (start.length < n) {
				start = Arrays.copyOf(start, n);
				count = Arrays.copyOf(count, n);
				room = Arrays.copyOf(room, n);
			}
		}

		void touch(int cell) {
			if (cell < dirtyFrom) {
				dirtyFrom = cell;
			}
			if (cell > dirtyTo) {
				dirtyTo = cell;
			}
		}

		void touchAll() {
			dirtyFrom = 0;
			dirtyTo = extent - 1;
		}

		void forget() {
			Arrays.fill(count, 0);
			Arrays.fill(room, 0);
			Arrays.fill(start, 0);
			stagedCount = 0;
			total = 0;
			extent = 0;
			dirtyFrom = Integer.MAX_VALUE;
			dirtyTo = -1;
		}

		void stage(int indexCount, int firstIndex, int baseVertex, int slot, int ring) {
			if (stagedCount == stagedCapacity) {
				stagedCapacity = Math.max(256, stagedCapacity * 2);
				stagedAddr = MemoryUtil.nmemRealloc(stagedAddr, (long) stagedCapacity * STAGED_BYTES);
			}
			long p = stagedAddr + (long) stagedCount * STAGED_BYTES;
			MemoryUtil.memPutInt(p, indexCount);
			MemoryUtil.memPutInt(p + 4, 1);
			MemoryUtil.memPutInt(p + 8, firstIndex);
			MemoryUtil.memPutInt(p + 12, baseVertex);
			MemoryUtil.memPutInt(p + 16, slot);
			MemoryUtil.memPutInt(p + 20, ring);
			count[ring]++;
			stagedCount++;
		}

		/**
		 * Gives every ring's bag its place, from {@link #count}: rising rings for an opaque layer, falling for the
		 * translucent one. Returns true when the stream outgrew its memory (then its place on the GPU moves too).
		 */
		boolean place(int rings, boolean farFirst, boolean slack) {
			int at = 0;
			for (int i = 0; i < rings; i++) {
				int ring = farFirst ? rings - 1 - i : i;
				int n = count[ring];
				int cells = slack ? n + (n == 0 ? 1 : 2 + (n >> 3)) : n;
				start[ring] = at;
				room[ring] = cells;
				at += cells;
			}
			extent = at;
			loose = slack;
			if (at <= capacity) {
				return false;
			}
			capacity = Math.max(256, Math.max(at, capacity * 2));
			addr = MemoryUtil.nmemRealloc(addr, (long) capacity * COMMAND_BYTES);
			view = MemoryUtil.memByteBuffer(addr, capacity * COMMAND_BYTES);
			return true;
		}

		void free() {
			MemoryUtil.nmemFree(addr);
			MemoryUtil.nmemFree(stagedAddr);
			addr = 0;
			stagedAddr = 0;
			capacity = 0;
			stagedCapacity = 0;
		}
	}

	/** What a test or the bench tool can read about the plan. */
	public record Snapshot(long frames, long rebuilds, long fastNanos, long rebuildNanos, int visible, int sections, int commands, int quads,
			int culledQuads, int culledBuckets, int bucketedSections, int groups, boolean cullingActive, long refreshes, long indexMoves, long patches,
			long patchNanos, long edits, long relayouts, int spareCells, long crossings) {
	}

	/**
	 * The plan's commands as numbers that do not depend on their order inside a ring bag: two plans of the same view have
	 * the same {@code hash}, however they came about. {@code wellFormed}: every bag holds exactly the commands the slot
	 * records say, of sections of its own ring, and every spare cell draws nothing.
	 */
	public record Digest(long hash, int commands, int spareCells, int sections, boolean wellFormed) {
	}

	/**
	 * What went to the GPU, for tests and the bench tool. {@code infoBytes} / {@code commandBytes}: section data and
	 * indirect commands written since the plan was made; {@code writes}: buffer writes; {@code fadeRefreshes}: frames in
	 * which fade values were written; {@code laneFading}: lane entries from the oldest still fading to the newest;
	 * {@code laneUsed}: lane entries not handed back yet; {@code laneEntered}: sections that got a lane entry;
	 * {@code laneMigrated}: sections moved back to their slot's entry because the lane was filling up;
	 * {@code laneOverflows}: sections that found the lane full and fade the old way.
	 */
	public record Uploads(long infoBytes, long commandBytes, long writes, long fadeRefreshes, int laneFading, int laneUsed, long laneEntered, long laneMigrated,
			long laneOverflows) {
	}

	private final SectionSlots slots;
	private final Features features;
	/** 0 = not asked yet (the modules start before the GPU device exists), 1 = available, −1 = not. */
	private volatile int multiDrawIndirect;
	private final int[] vertexBytes = new int[LAYERS];
	private final BlockPos.MutableBlockPos lookup = new BlockPos.MutableBlockPos();

	// ---- tables, indexed by slot
	private int capacity;
	private int[] rec = new int[0];
	private char[] buckets = new char[0];
	private SectionMesh[] meshes = new SectionMesh[0];
	/** Per slot: bits 0–6 the face mask the visible set gave it, bit 7 it is a member, bits 8–15 the patch that last saw it. */
	private char[] tags = new char[0];
	private int epoch;
	/** Per slot: its section's x, y, z – a compact copy of the origins for the walks that only ask where a section is. */
	private int[] sec = new int[0];

	// ---- buffer groups per layer
	private final Group[][] groups = new Group[LAYERS][8];
	private final int[] groupCount = new int[LAYERS];
	private boolean tooManyGroups;
	/** Set from another thread when something the plan relies on did not hold; vanilla prepares until the next reload. */
	private volatile boolean steppedAside;
	/** The last {@link #prepare} returned the plan (F3 shows "multidraw"). */
	private boolean drawing;

	// ---- the built plan
	private final EnumMap<ChunkSectionLayer, List<ChunkSectionsToRender.GpuMultiDrawIndexedIndirect>> drawGroups = new EnumMap<>(ChunkSectionLayer.class);
	private @Nullable GpuBuffer commandBuffer;
	private int commandCapacity;
	private final List<GpuBuffer> retired = new ArrayList<>();
	/** The last frames' prepare times, for measurements of a moving camera ({@link #prepareNanos()}). */
	private static final int RECENT = 8192;
	private final long[] recentNanos = new long[RECENT];
	/** Per remembered frame: bits 0–1 what it was (0 nothing changed, 1 patched, 2 rebuilt), the rest the bytes it wrote to the GPU. */
	private final int[] recentWork = new int[RECENT];
	private long recentCount;
	private int frameBytes;
	private int largestIndexCount, requestedIndexCount;
	/** The streams and the slot records do not belong together (any more): the next prepare rebuilds. Patches are skipped while it is set. */
	private boolean dirty = true;
	private boolean gpuLayoutDirty = true, structureDirty = true, bagsDirty;
	private boolean anyLoose;
	private @Nullable VisibleSet builtSet;
	private int builtVersion;
	private boolean builtOrdered, builtCulling;
	private int builtKeyX, builtKeyY, builtKeyZ;
	private double camX, camY, camZ;
	private int camSectionX, camSectionY, camSectionZ;
	/** The section the opaque streams' rings are counted from, and the one the translucent streams' are. */
	private int anchorX, anchorY, anchorZ, tAnchorX, tAnchorY, tAnchorZ;
	/** A member slot got another section: its remembered mask says nothing until the visible set has been read again. */
	private boolean masksStale;
	/** The list of the last rebuild held a slot twice: every change is rebuilt (exact for any list) until one comes without. */
	private boolean doubles, warnedDoubles;
	/** {@link #patch}: how far it looks ahead for the place where two lists meet again, and how many loose places it notes. */
	private static final int RESYNC = 8, LOOSE = 1024;
	private final int[] looseOld = new int[LOOSE], looseNow = new int[LOOSE];
	private long nowMillis, fadeMillis;
	private int rings;
	private int[] planSlots = new int[256];
	private byte[] planMasks = new byte[256];
	private int planCount;
	private int planVisible, planSections, planCommands, planQuads, planCulledQuads, planCulledBuckets, planBucketed;
	private int pendingEdits;
	private long lastEditNanos;

	// ---- section data by slot (origin, fade-in): the instance data of the plan's commands
	private long infoAddr;
	private int infoCpuCapacity;
	private @Nullable ByteBuffer infoView;
	private @Nullable GpuBuffer infoBuffer;
	private int infoCapacity;
	private GpuBufferSlice infoSlice;
	private long[] infoBits = new long[0], fadeBits = new long[0], validBits = new long[0];
	private int infoDirtyCount, fadeCount;
	private int infoLo = Integer.MAX_VALUE, infoHi = -1, fadeLo = Integer.MAX_VALUE, fadeHi = -1;

	// ---- the fade lane: entries 0 .. LANE-1 of the section data, a ring filled in the order sections arrive
	private volatile boolean fadeLane = !"false".equalsIgnoreCase(System.getProperty(FADE_LANE_PROPERTY));
	/** Per lane entry: the slot it belongs to, −1 when it is free. */
	private final int[] laneSlot = new int[LANE];
	/** Per slot: its lane entry, −1 when it is drawn from its own entry. */
	private int[] laneOf = new int[0];
	/**
	 * Positions in the ring (entry = position &amp; {@link #LANE_MASK}), only ever counted up: {@code laneTail} ≤
	 * {@code laneFadeFrom} ≤ {@code laneSent} ≤ {@code laneHead}. Before {@code laneFadeFrom} every entry has finished
	 * fading (or is free); up to {@code laneSent} the entries are on the GPU.
	 */
	private int laneHead, laneTail, laneFadeFrom, laneSent;
	/** More entries than this in use: finished sections are moved back to their slot's entry. */
	private int lanePressure = LANE / 2;
	private long fadeClock;
	/** Scratch for {@link #uploadInfo}: the runs of changed slots, as (first, last) pairs. */
	private int[] infoRuns = new int[2 * INFO_RUNS + 2];
	private long infoBytesTotal, commandBytesTotal, writesTotal, fadeRefreshes, laneEntered, laneMigrated, laneOverflows;

	// ---- scratch
	private final int[] ranges = new int[2 * FaceRanges.MAX_RANGES];
	private final int[] cc = new int[LAYERS * 9];
	private final int[] ccCount = new int[LAYERS];
	private int ccQuads, ccCulledQuads, ccCulledBuckets, ccBucketed, ccLargest;
	private int[] edits = new int[192];
	private long moveAddr;
	private long moveCapacity;
	private int[] moveStart = new int[0], moveCount = new int[0];

	// ---- shadow draws (drawSections): section data indexed by slot, fade-in always 1
	private @Nullable GpuBuffer slotInfoBuffer;
	private int slotInfoCapacity;
	private int slotInfoDirtyFrom = Integer.MAX_VALUE, slotInfoDirtyTo = -1;
	/** The slots whose section data on the GPU is not theirs yet (they got another section since the frame began). */
	private long[] slotInfoStale = new long[0];
	private long slotInfoAddr;
	private int slotInfoCpuCapacity;

	// ---- switches and numbers
	private volatile boolean enabled = !"false".equalsIgnoreCase(System.getProperty(PLAN_PROPERTY));
	private volatile boolean incremental = !"false".equalsIgnoreCase(System.getProperty(INCREMENTAL_PROPERTY));
	private final DurationRing prepareTimer, rebuildTimer, patchTimer;
	private final LongAdder rebuildCounter, patchCounter, editCounter, commandCounter, quadCounter, culledQuadCounter, sectionCounter, culledBucketCounter;
	private long frames, rebuilds, fastNanos, rebuildNanos, refreshes, indexMoves, patches, patchNanos, editsTotal, relayouts, crossings;

	DrawPlan(SectionSlots slots, Features features, Stats stats) {
		this.slots = slots;
		this.features = features;
		// nothing here may touch the GPU device: the modules are created while the game is still starting
		for (ChunkSectionLayer layer : LAYER_VALUES) {
			vertexBytes[layer.ordinal()] = layer.vertexFormat().getVertexSize();
			drawGroups.put(layer, new ArrayList<>());
		}
		this.infoSlice = new GpuBufferSlice(null, 0L, 0L);
		this.prepareTimer = stats.timer("gpu.plan.nanos");
		this.rebuildTimer = stats.timer("gpu.plan.rebuild.nanos");
		this.patchTimer = stats.timer("gpu.plan.patch.nanos");
		this.rebuildCounter = stats.counter("gpu.plan.rebuilds");
		this.patchCounter = stats.counter("gpu.plan.patches");
		this.editCounter = stats.counter("gpu.plan.edits");
		this.commandCounter = stats.counter("gpu.draw.commands");
		this.quadCounter = stats.counter("gpu.draw.quads");
		this.culledQuadCounter = stats.counter("gpu.culled.quads");
		this.sectionCounter = stats.counter("gpu.draw.sections");
		this.culledBucketCounter = stats.counter("gpu.culled.buckets");
		onCapacity(slots.capacity());
	}

	// ------------------------------------------------------------------ switches

	/** Runtime switch (tests, A/B measurements): off = {@link #prepare} returns null and vanilla prepares. */
	public void setEnabled(boolean on) {
		enabled = on;
		dirty = true;
	}

	public boolean enabled() {
		return enabled;
	}

	/** Runtime switch (tests, A/B measurements): off = every change rebuilds the whole plan, as in phase 1. */
	public void setIncremental(boolean on) {
		incremental = on;
		dirty = true;
	}

	public boolean incremental() {
		return incremental;
	}

	/**
	 * Runtime switch (tests, A/B measurements): off = a fading section's value is written where its slot lies, in every
	 * frame, as before the fade lane. Render thread.
	 */
	public void setFadeLane(boolean on) {
		if (fadeLane == on) {
			return;
		}
		fadeLane = on;
		// every section's data is written anew, the way that is now in force
		Arrays.fill(laneSlot, -1);
		Arrays.fill(laneOf, -1);
		laneHead = laneTail = laneFadeFrom = laneSent = 0;
		Arrays.fill(validBits, 0L);
		Arrays.fill(fadeBits, 0L);
		fadeCount = 0;
		fadeLo = Integer.MAX_VALUE;
		fadeHi = -1;
		fadeClock = 0L;
		dirty = true;
	}

	public boolean fadeLane() {
		return fadeLane;
	}

	/** For tests: how many lane entries may be in use before finished sections are moved back to their slots. */
	public void setFadeLanePressure(int entries) {
		lanePressure = Math.max(0, Math.min(LANE, entries));
	}

	public int fadeLanePressure() {
		return lanePressure;
	}

	public Uploads uploads() {
		return new Uploads(infoBytesTotal, commandBytesTotal, writesTotal, fadeRefreshes, laneHead - laneFadeFrom, laneHead - laneTail, laneEntered, laneMigrated,
				laneOverflows);
	}

	/**
	 * Can this device take the multi-draw path? The same test as {@code LevelRenderer}: without it vanilla draws section
	 * by section, and the plan leaves that path to vanilla. Asked the first time a frame is prepared, not at start-up.
	 */
	public boolean multiDrawIndirectAvailable() {
		int known = multiDrawIndirect;
		if (known == 0) {
			DeviceInfo info = RenderSystem.getDevice().getDeviceInfo();
			known = info.limits().maxDrawIndirectDrawCount() > 0 && info.features().nonZeroFirstInstance() && info.features().multiDrawIndirect()
					&& !info.hintsAndWorkarounds().multiDrawIndirectHasKnownIssues() ? 1 : -1;
			multiDrawIndirect = known;
		}
		return known > 0;
	}

	/** The next {@link #prepare} rewrites the whole plan. */
	public void invalidate() {
		dirty = true;
	}

	/** Vanilla prepares until the next reload (any thread). */
	void invalidateFromAnyThread() {
		steppedAside = true;
	}

	public Snapshot snapshot() {
		return new Snapshot(frames, rebuilds, fastNanos, rebuildNanos, planVisible, planSections, planCommands, planQuads, planCulledQuads,
				planCulledBuckets, planBucketed, groupCount[0] + groupCount[1] + groupCount[2], builtCulling, refreshes, indexMoves, patches, patchNanos,
				editsTotal, relayouts, spareCells(), crossings);
	}

	private int spareCells() {
		int spare = 0;
		for (int layer = 0; layer < LAYERS; layer++) {
			for (int i = 0, c = groupCount[layer]; i < c; i++) {
				spare += groups[layer][i].extent - groups[layer][i].total;
			}
		}
		return spare;
	}

	void appendDebug(List<String> lines) {
		if (frames == 0) {
			return;
		}
		lines.add(String.format(java.util.Locale.ROOT, "Chloride plan: %d sections, %d cmds, %d quads (-%d culled), prepare %.3f ms, %d rebuilds, %d patches",
				planSections, planCommands, planQuads, planCulledQuads, prepareTimer.median() / 1.0e6, rebuilds, patches));
	}

	// ------------------------------------------------------------------ TerrainDraw

	@Override
	public TerrainVertexFormat format() {
		return BlockFormat28.INSTANCE;
	}

	@Override
	public @Nullable ChunkSectionsToRender prepare(VisibleSet visible, Matrix4fc modelView, boolean respectTranslucentOrder, FrameInfo frame) {
		drawing = false;
		if (!enabled || tooManyGroups || steppedAside || !features.on(Feature.DRAW_PLAN) || !multiDrawIndirectAvailable()) {
			return null;
		}
		Minecraft mc = Minecraft.getInstance();
		if (!mc.gameRenderer.gameRenderState().levelRenderState.shouldUseMultiDrawIndirectForTerrain) {
			return null;   // vanilla is on its non-indirect path this frame
		}
		long start = System.nanoTime();
		frameBytes = 0;
		// a shader loader may move vertices and draws shadows from other eyes: then every face stays
		boolean culling = features.on(Feature.FACE_CULLING) && !frame.shaderPackActive && Chloride.terrainShaderHook() == null;
		int keyX = boundaryKey(frame.cameraX), keyY = boundaryKey(frame.cameraY), keyZ = boundaryKey(frame.cameraZ);
		// the camera is on or off a section border, or in another section: face masks may have changed
		boolean moved = keyX != builtKeyX || keyY != builtKeyY || keyZ != builtKeyZ;
		boolean setChanged = visible != builtSet || visible.version() != builtVersion;
		boolean rebuilt = false;
		nowMillis = Util.getMillis();
		fadeMillis = Util.toMillis(mc.gameRenderer.gameRenderState().optionsRenderState.chunkSectionFadeInTime);
		if (dirty || culling != builtCulling || (!incremental && (moved || setChanged || pendingEdits != 0))) {
			rebuild(visible, culling, frame, mc);
			rebuilt = true;
		} else {
			camX = frame.cameraX;
			camY = frame.cameraY;
			camZ = frame.cameraZ;
			if (moved) {
				cameraMoved(keyX, keyY, keyZ);
			}
			if (!dirty && respectTranslucentOrder && (tAnchorX != camSectionX || tAnchorY != camSectionY || tAnchorZ != camSectionZ)) {
				resortTranslucent();   // blended the classic way, the translucent layer must follow the camera's section
			}
			// a patch may meet something it cannot do in place (a ring beyond the last): then the plan is dirty again
			if (dirty || (setChanged && (doubles || !patch(visible))) || dirty) {
				rebuild(visible, culling, frame, mc);
				rebuilt = true;
			}
		}
		if (tooManyGroups) {
			return null;
		}
		builtSet = visible;
		builtVersion = visible.version();
		builtKeyX = keyX;
		builtKeyY = keyY;
		builtKeyZ = keyZ;
		if (respectTranslucentOrder != builtOrdered) {
			builtOrdered = respectTranslucentOrder;
			structureDirty = true;
		}
		boolean patched = !rebuilt && pendingEdits != 0;
		if (pendingEdits != 0) {
			editsTotal += pendingEdits;
			editCounter.add(pendingEdits);
			pendingEdits = 0;
			lastEditNanos = start;
		} else if (anyLoose && start - lastEditNanos > PACK_AFTER_NANOS) {
			pack();
		}
		if (laneHead - laneTail > lanePressure) {
			reclaimLane(256);
		}
		flush(mc);

		GpuTextureView atlas = mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
		GpuBufferSlice transform = RenderSystem.getDynamicUniforms().writeTerrainTransform(modelView, atlas.getWidth(0), atlas.getHeight(0));
		ChunkSectionsToRender result = new ChunkSectionsToRender.DrawIndirect(transform, drawGroups, largestIndexCount, infoSlice);

		commandCounter.add(planCommands);
		quadCounter.add(planQuads);
		culledQuadCounter.add(planCulledQuads);
		sectionCounter.add(planSections);
		culledBucketCounter.add(planCulledBuckets);
		long nanos = System.nanoTime() - start;
		prepareTimer.record(nanos);
		int recent = (int) (recentCount++ & (RECENT - 1));
		recentNanos[recent] = nanos;
		recentWork[recent] = Math.min(frameBytes, Integer.MAX_VALUE >> 2) << 2 | (rebuilt ? 2 : patched ? 1 : 0);
		frames++;
		if (rebuilt) {
			rebuilds++;
			rebuildNanos += nanos;
			rebuildCounter.increment();
			rebuildTimer.record(nanos);
		} else if (patched) {
			patches++;
			patchNanos += nanos;
			patchCounter.increment();
			patchTimer.record(nanos);
		} else {
			fastNanos += nanos;
		}
		drawing = true;
		return result;
	}

	@Override
	public boolean drawing() {
		return drawing;
	}

	/** Changes exactly when a face mask can: the camera enters another section, or sits exactly on a section border. */
	private static int boundaryKey(double camera) {
		double section = Math.floor(camera / 16.0);
		return (int) section * 2 + (section * 16.0 == camera ? 0 : 1);
	}

	/** The ring of a slot's opaque commands: sections from the anchor. */
	private int ring(int slot) {
		int at = slot * 3;
		return Math.min(MAX_RINGS - 1, Math.abs(sec[at] - anchorX) + Math.abs(sec[at + 1] - anchorY) + Math.abs(sec[at + 2] - anchorZ));
	}

	/** The ring of a slot's translucent command: sections from the camera's section (as of the last time the order mattered). */
	private int translucentRing(int slot) {
		int at = slot * 3;
		return Math.min(MAX_RINGS - 1, Math.abs(sec[at] - tAnchorX) + Math.abs(sec[at + 1] - tAnchorY) + Math.abs(sec[at + 2] - tAnchorZ));
	}

	/** No ring of a section in the view area lies beyond this while the camera is inside the world's height. */
	private static int ringBound(Minecraft mc) {
		ViewArea area = mc.levelRenderer.viewArea();
		return area == null ? 64 : 2 * (area.getViewDistance() + 1) + area.sectionCount() + 2;
	}

	// ------------------------------------------------------------------ one slot's commands

	/**
	 * The commands of a slot's mesh under a face mask, into {@link #cc} (index count, first index, base vertex), and what
	 * they add to the plan's totals. The same numbers come out when the slot is taken out again.
	 */
	private void commandsOf(int slot, int r, int meta, int mask) {
		final int[] rec = this.rec;
		final int[] cc = this.cc;
		int quads = 0, culledQuads = 0, culledBuckets = 0, bucketed = 0, largest = 0;
		for (int layer = 0; layer < LAYERS; layer++) {
			int g = meta >>> (layer * 8) & 0xFF;
			if (g == NO_GROUP) {
				ccCount[layer] = 0;
				continue;
			}
			int l = r + R_LAYER + layer * 3;
			int baseVertex = rec[l], firstIndex = rec[l + 1], indexCount = rec[l + 2];
			int at = layer * 9;
			if (layer < 2 && (meta & 1 << (24 + layer)) != 0) {
				bucketed++;
				if (builtCulling) {
					long result = FaceRanges.ranges(buckets, slot * BUCKETS_PER_SLOT + layer * MeshMeta.FACES, mask, ranges);
					int count = (int) (result & 7);
					for (int k = 0; k < count; k++) {
						cc[at + k * 3] = ranges[k * 2 + 1] * 6;
						cc[at + k * 3 + 1] = 0;
						cc[at + k * 3 + 2] = baseVertex + ranges[k * 2] * 4;
					}
					ccCount[layer] = count;
					int culled = (int) (result >>> 6);
					culledQuads += culled;
					culledBuckets += (int) (result >>> 3 & 7);
					quads += indexCount / 6 - culled;
					if (indexCount > largest) {
						largest = indexCount;
					}
					continue;
				}
			}
			cc[at] = indexCount;
			cc[at + 1] = firstIndex;
			cc[at + 2] = baseVertex;
			ccCount[layer] = 1;
			quads += indexCount / 6;
			if (groups[layer][g].indexBuffer == null && indexCount > largest) {
				largest = indexCount;
			}
		}
		ccQuads = quads;
		ccCulledQuads = culledQuads;
		ccCulledBuckets = culledBuckets;
		ccBucketed = bucketed;
		ccLargest = largest;
	}

	private int maskOf(int r) {
		return builtCulling ? FaceRanges.visibleMask(camX, camY, camZ, rec[r + R_OX], rec[r + R_OY], rec[r + R_OZ]) & rec[r + R_GMASK] & 0x7F
				: MeshMeta.ALL_FACES;
	}

	/** Puts a member's commands into the streams (it has none there yet). */
	private void addSlot(int slot) {
		final int[] rec = this.rec;
		int r = slot * STRIDE;
		int meta = rec[r + R_META];
		if ((meta & NO_DRAWS) == NO_DRAWS) {
			return;
		}
		int opaqueRing = ring(slot), translucentRing = translucentRing(slot);
		if (opaqueRing >= rings || translucentRing >= rings) {
			dirty = true;   // farther out than the streams were laid out for
			return;
		}
		int mask = maskOf(r);
		commandsOf(slot, r, meta, mask);
		int commands = 0;
		if ((validBits[slot >> 6] & 1L << slot) == 0) {
			writeInfo(slot, r);
		}
		int instance = instanceFor(slot, r);
		for (int layer = 0; layer < LAYERS; layer++) {
			int n = ccCount[layer];
			int cell = r + R_CELL + CELL_BASE[layer];
			int ring = layer == 2 ? translucentRing : opaqueRing;
			if (n != 0) {
				Group group = groups[layer][meta >>> (layer * 8) & 0xFF];
				for (int k = 0; k < n; k++) {
					if (group.count[ring] == group.room[ring]) {
						relay(group, layer, true);
					}
					int idx = group.count[ring]++;
					int at = group.start[ring] + idx;
					long p = group.addr + (long) at * COMMAND_BYTES;
					MemoryUtil.memPutInt(p, cc[layer * 9 + k * 3]);
					MemoryUtil.memPutInt(p + 4, 1);
					MemoryUtil.memPutInt(p + 8, cc[layer * 9 + k * 3 + 1]);
					MemoryUtil.memPutInt(p + 12, cc[layer * 9 + k * 3 + 2]);
					MemoryUtil.memPutInt(p + 16, instance);
					group.touch(at);
					rec[cell + k] = idx;
					if (group.total++ == 0) {
						structureDirty = true;
					}
					bagsDirty |= layer == 2;
				}
				commands += n;
			}
			for (int k = n; k < CELL_COUNT[layer]; k++) {
				rec[cell + k] = -1;
			}
		}
		rec[r + R_STATE] = rec[r + R_STATE] & S_MEMBER | S_DRAWN | mask << STATE_MASK_SHIFT | opaqueRing << STATE_RING_SHIFT
				| translucentRing << STATE_TRING_SHIFT;
		planSections++;
		planCommands += commands;
		planQuads += ccQuads;
		planCulledQuads += ccCulledQuads;
		planCulledBuckets += ccCulledBuckets;
		planBucketed += ccBucketed;
		if (ccLargest > largestIndexCount) {
			largestIndexCount = ccLargest;
		}
		pendingEdits++;
	}

	/** Takes a slot's commands out of the streams. Must run before its record changes. */
	private void dropSlot(int slot) {
		final int[] rec = this.rec;
		int r = slot * STRIDE;
		int state = rec[r + R_STATE];
		if ((state & S_DRAWN) == 0) {
			return;
		}
		int meta = rec[r + R_META];
		commandsOf(slot, r, meta, state >>> STATE_MASK_SHIFT & 0x7F);
		int commands = 0;
		for (int layer = 0; layer < LAYERS; layer++) {
			int cell = r + R_CELL + CELL_BASE[layer];
			int cells = CELL_COUNT[layer];
			if (rec[cell] < 0) {
				continue;
			}
			int ring = state >>> (layer == 2 ? STATE_TRING_SHIFT : STATE_RING_SHIFT) & RING_BITS;
			Group group = groups[layer][meta >>> (layer * 8) & 0xFF];
			int base = group.start[ring];
			for (int k = 0; k < cells; k++) {
				int idx = rec[cell + k];
				if (idx < 0) {
					break;
				}
				int last = --group.count[ring];
				long lastAt = group.addr + (long) (base + last) * COMMAND_BYTES;
				if (idx != last) {
					// the bag's last command moves into the gap; its owner is told where it went
					long p = group.addr + (long) (base + idx) * COMMAND_BYTES;
					MemoryUtil.memPutLong(p, MemoryUtil.memGetLong(lastAt));
					MemoryUtil.memPutLong(p + 8, MemoryUtil.memGetLong(lastAt + 8));
					int instance = MemoryUtil.memGetInt(lastAt + 16);
					MemoryUtil.memPutInt(p + 16, instance);
					int owner = slotOf(instance);
					if (owner < 0) {
						dirty = true;   // a command nobody owns: should not happen, and a rebuild puts it right
					} else {
						int o = owner * STRIDE + R_CELL + CELL_BASE[layer];
						for (int j = 0; j < cells; j++) {
							if (rec[o + j] == last) {
								rec[o + j] = idx;
								break;
							}
						}
					}
					group.touch(base + idx);
				}
				MemoryUtil.memPutLong(lastAt, 0L);
				MemoryUtil.memPutLong(lastAt + 8, 0L);
				MemoryUtil.memPutInt(lastAt + 16, 0);
				group.touch(base + last);
				rec[cell + k] = -1;
				commands++;
				if (--group.total == 0) {
					structureDirty = true;
				}
				bagsDirty |= layer == 2;
			}
		}
		rec[r + R_STATE] = state & S_MEMBER;
		planSections--;
		planCommands -= commands;
		planQuads -= ccQuads;
		planCulledQuads -= ccCulledQuads;
		planCulledBuckets -= ccCulledBuckets;
		planBucketed -= ccBucketed;
		pendingEdits++;
	}

	/**
	 * Lays a stream out anew, with fresh spare cells in every bag (or none): whole bags move, the commands keep their
	 * place inside their bag, so no slot record changes.
	 */
	private void relay(Group group, int layer, boolean slack) {
		int n = rings;
		long bytes = (long) group.extent * COMMAND_BYTES;
		if (moveCapacity < bytes) {
			moveCapacity = Math.max(bytes, moveCapacity * 2);
			moveAddr = MemoryUtil.nmemRealloc(moveAddr, moveCapacity);
		}
		if (moveStart.length < n) {
			moveStart = new int[n];
		}
		if (bytes != 0) {
			MemoryUtil.memCopy(group.addr, moveAddr, bytes);
		}
		System.arraycopy(group.start, 0, moveStart, 0, n);
		if (group.place(n, layer == 2, slack)) {
			gpuLayoutDirty = true;
		}
		MemoryUtil.memSet(group.addr, 0, (long) group.extent * COMMAND_BYTES);
		for (int ring = 0; ring < n; ring++) {
			int c = group.count[ring];
			if (c != 0) {
				MemoryUtil.memCopy(moveAddr + (long) moveStart[ring] * COMMAND_BYTES, group.addr + (long) group.start[ring] * COMMAND_BYTES,
						(long) c * COMMAND_BYTES);
			}
		}
		group.touchAll();
		structureDirty = true;
		anyLoose |= slack;
		relayouts++;
	}

	/** The camera rests: every spare cell goes, so the frame draws exactly the commands it needs. */
	private void pack() {
		for (int layer = 0; layer < LAYERS; layer++) {
			for (int i = 0, c = groupCount[layer]; i < c; i++) {
				Group group = groups[layer][i];
				if (group.loose && group.extent != group.total) {
					relay(group, layer, false);
				}
				group.loose = false;
			}
		}
		anyLoose = false;
	}

	// ------------------------------------------------------------------ the camera moved

	/**
	 * The camera is in another section, or on or off a section border. Face masks change only in the slabs of sections
	 * the camera left and entered; the translucent order is seen to by the caller.
	 */
	private void cameraMoved(int keyX, int keyY, int keyZ) {
		boolean x = keyX != builtKeyX, y = keyY != builtKeyY, z = keyZ != builtKeyZ;
		int oldX = builtKeyX >> 1, oldY = builtKeyY >> 1, oldZ = builtKeyZ >> 1;
		int newX = keyX >> 1, newY = keyY >> 1, newZ = keyZ >> 1;
		if (newX != oldX || newY != oldY || newZ != oldZ) {
			crossings++;
			camSectionX = newX;
			camSectionY = newY;
			camSectionZ = newZ;
			if (Math.abs(newX - oldX) > 1 || Math.abs(newY - oldY) > 1 || Math.abs(newZ - oldZ) > 1
					|| Math.abs(newX - anchorX) + Math.abs(newY - anchorY) + Math.abs(newZ - anchorZ) > ANCHOR_DRIFT) {
				dirty = true;   // a jump, or far enough from the anchor that near-to-far has lost its meaning
				return;
			}
		}
		if (!builtCulling || planBucketed == 0) {
			return;
		}
		final int[] slots = planSlots;
		final int[] sec = this.sec;
		final int[] rec = this.rec;
		final int capacity = this.capacity;
		int budget = Math.max(64, planCount >> 2);   // more than that (a flat world, the camera crossing its only layer): a rebuild is cheaper
		for (int i = 0, n = planCount; i < n && !dirty; i++) {
			int slot = slots[i];
			if (slot < 0 || slot >= capacity) {
				continue;
			}
			int at = slot * 3;
			int sx = sec[at], sy = sec[at + 1], sz = sec[at + 2];
			if (!(x && (sx == oldX || sx == newX)) && !(y && (sy == oldY || sy == newY)) && !(z && (sz == oldZ || sz == newZ))) {
				continue;
			}
			int r = slot * STRIDE, state = rec[r + R_STATE];
			if ((state & S_DRAWN) != 0 && (rec[r + R_META] & 3 << 24) != 0 && maskOf(r) != (state >>> STATE_MASK_SHIFT & 0x7F)) {
				if (--budget < 0) {
					dirty = true;
					return;
				}
				dropSlot(slot);
				addSlot(slot);
			}
		}
	}

	/**
	 * Sorts the translucent streams into the rings around the camera's section: a walk over the translucent commands,
	 * which each go to the bag of their section's new ring.
	 */
	private void resortTranslucent() {
		tAnchorX = camSectionX;
		tAnchorY = camSectionY;
		tAnchorZ = camSectionZ;
		final int n = rings;
		final int[] rec = this.rec;
		if (moveStart.length < n) {
			moveStart = new int[n];
		}
		if (moveCount.length < n) {
			moveCount = new int[n];
		}
		for (int i = 0, c = groupCount[2]; i < c; i++) {
			Group group = groups[2][i];
			if (group.total == 0) {
				continue;
			}
			long bytes = (long) group.extent * COMMAND_BYTES;
			if (moveCapacity < bytes) {
				moveCapacity = Math.max(bytes, moveCapacity * 2);
				moveAddr = MemoryUtil.nmemRealloc(moveAddr, moveCapacity);
			}
			MemoryUtil.memCopy(group.addr, moveAddr, bytes);
			System.arraycopy(group.start, 0, moveStart, 0, n);
			System.arraycopy(group.count, 0, moveCount, 0, n);
			Arrays.fill(group.count, 0, n, 0);
			for (int ring = 0; ring < n; ring++) {
				long p = moveAddr + (long) moveStart[ring] * COMMAND_BYTES + 16;
				for (int k = moveCount[ring]; k > 0; k--, p += COMMAND_BYTES) {
					int owner = slotOf(MemoryUtil.memGetInt(p));
					int to = owner < 0 ? n : translucentRing(owner);
					if (to >= n) {
						dirty = true;   // farther out than the streams were laid out for: everything is laid out anew
						return;
					}
					group.count[to]++;
				}
			}
			if (group.place(n, true, true)) {
				gpuLayoutDirty = true;
			}
			MemoryUtil.memSet(group.addr, 0, (long) group.extent * COMMAND_BYTES);
			Arrays.fill(group.count, 0, n, 0);
			for (int ring = 0; ring < n; ring++) {
				long p = moveAddr + (long) moveStart[ring] * COMMAND_BYTES;
				for (int k = moveCount[ring]; k > 0; k--, p += COMMAND_BYTES) {
					int instance = MemoryUtil.memGetInt(p + 16);
					int slot = slotOf(instance);
					int to = translucentRing(slot);
					int idx = group.count[to]++;
					long q = group.addr + (long) (group.start[to] + idx) * COMMAND_BYTES;
					MemoryUtil.memPutLong(q, MemoryUtil.memGetLong(p));
					MemoryUtil.memPutLong(q + 8, MemoryUtil.memGetLong(p + 8));
					MemoryUtil.memPutInt(q + 16, instance);
					int r = slot * STRIDE;
					rec[r + R_CELL + CELL_BASE[2]] = idx;
					rec[r + R_STATE] = rec[r + R_STATE] & ~(RING_BITS << STATE_TRING_SHIFT) | to << STATE_TRING_SHIFT;
				}
			}
			group.touchAll();
			anyLoose = true;
			structureDirty = true;
			relayouts++;
		}
		pendingEdits++;
	}

	// ------------------------------------------------------------------ the visible set changed: patch

	/**
	 * Finds what entered, left or got another face mask between the list the plan was built for and the new one, and
	 * patches exactly that. The order of the list does not matter (the rings order the plan), so this is a comparison of
	 * two sets – but the lists mostly are alike: the graph walks the same way from frame to frame, and a few sections
	 * drop out of the walk or join it. So the two lists are read side by side: stretches that are the same in both are
	 * passed over whole (a vectorised compare), and where they part, a short look ahead finds where they meet again.
	 * What lies between – and everything from where they do not meet again – is settled exactly: the new list's loose
	 * sections are ticked off in a small per-slot table, and an old loose section without a tick has left.
	 *
	 * <p>This leans on the visible set being a set. A slot listed twice is noticed (a loose section that stayed has no
	 * old place to account for it, or is ticked twice): the plan is then rebuilt, and {@link #rebuild} – which is exact
	 * whatever the list holds – switches patching off for as long as the lists come with doubles.
	 *
	 * <p>Returns false when so much changed that a rebuild is cheaper (nothing has been touched then).
	 */
	private boolean patch(VisibleSet visible) {
		final int n = visible.count();
		final int[] now = visible.slots();
		final byte[] nowMasks = visible.faceMasks();
		final int[] old = planSlots;
		final byte[] oldMasks = planMasks;
		final int oldCount = planCount;
		final char[] tags = this.tags;
		final int capacity = this.capacity;
		final int[] looseOld = this.looseOld, looseNow = this.looseNow;
		// sections that enter or leave are counted against the limit; another mask is a note in two tables, and the few
		// sections it really cuts anew were seen to when the camera crossed the border
		final int limit = Math.max(64, oldCount >> 2);
		int count = 0, moves = 0;   // (kind, slot, mask) triples in edits: 0 = left, 1 = another mask, 2 = entered

		int i = 0, j = 0, oldLoose = 0, nowLoose = 0;
		if (!masksStale) {
			while (i < oldCount && j < n) {
				int common = Math.min(oldCount - i, n - j);
				int run = Arrays.mismatch(old, i, i + common, now, j, j + common);
				if (run < 0) {
					run = common;
				}
				if (run != 0) {
					for (int a = 0; a < run; a++) {
						int m = Arrays.mismatch(oldMasks, i + a, i + run, nowMasks, j + a, j + run);
						if (m < 0) {
							break;
						}
						a += m;
						int s = now[j + a];
						if (s >= 0 && s < capacity) {
							count = edit(count, 1, s, nowMasks[j + a]);
						}
					}
					i += run;
					j += run;
					if (i >= oldCount || j >= n) {
						break;
					}
				}
				// the lists part here: a few sections left or entered, and they go on alike after them – or they do not
				int skipOld = 0, skipNow = 0;
				for (int d = 1; d <= RESYNC; d++) {
					if (i + d < oldCount && old[i + d] == now[j]) {
						skipOld = d;
						break;
					}
					if (j + d < n && now[j + d] == old[i]) {
						skipNow = d;
						break;
					}
				}
				if ((skipOld | skipNow) == 0 || oldLoose + RESYNC > LOOSE || nowLoose + RESYNC > LOOSE) {
					break;   // no common thread: what is left of both lists is compared as sets
				}
				for (int d = 0; d < skipOld; d++) {
					looseOld[oldLoose++] = i++;
				}
				for (int d = 0; d < skipNow; d++) {
					looseNow[nowLoose++] = j++;
				}
			}
		}
		final int oldCandidates = oldLoose + oldCount - i, nowCandidates = nowLoose + n - j;
		if ((oldCandidates | nowCandidates) != 0) {
			if (++epoch > 0xFF) {
				for (int k = 0; k < capacity; k++) {
					tags[k] &= 0xFF;
				}
				epoch = 1;
			}
			final int tick = epoch << 8;
			int kept = 0;
			for (int q = 0; q < nowCandidates; q++) {
				int at = q < nowLoose ? looseNow[q] : j + q - nowLoose;
				int s = now[at];
				if (s < 0 || s >= capacity) {
					continue;
				}
				int tag = tags[s], mask = nowMasks[at] & 0x7F;
				if ((tag & 0xFF00) == tick) {
					dirty = true;   // listed twice
					return false;
				}
				if ((tag & 0x80) == 0) {
					tags[s] = (char) tick;
					count = edit(count, 2, s, mask);
					if (++moves > limit) {
						return false;
					}
					continue;
				}
				tags[s] = (char) (tag & 0xFF | tick);
				kept++;
				if ((tag & 0x7F) != mask) {
					count = edit(count, 1, s, mask);
				}
			}
			// every old loose section either stayed (ticked: it accounts for one that was kept) or has left
			int stayed = 0;
			for (int q = 0; q < oldCandidates; q++) {
				int t = old[q < oldLoose ? looseOld[q] : i + q - oldLoose];
				if (t < 0 || t >= capacity) {
					continue;
				}
				if ((tags[t] & 0xFF00) == tick) {
					stayed++;
				} else {
					count = edit(count, 0, t, 0);
					if (++moves > limit) {
						return false;
					}
				}
			}
			if (stayed != kept) {
				dirty = true;   // a kept section with no old place of its own: one of the lists holds it twice
				return false;
			}
		}

		final int[] rec = this.rec;
		final int[] edits = this.edits;
		for (int e = 0; e < count; e += 3) {
			if (edits[e] == 0) {
				int slot = edits[e + 1], r = slot * STRIDE;
				if ((rec[r + R_STATE] & S_MEMBER) != 0) {
					dropSlot(slot);
					rec[r + R_STATE] = 0;
					tags[slot] = 0;
				}
			}
		}
		remember(visible);   // from here on every member is in the remembered list, whatever happens below
		for (int e = 0; e < count; e += 3) {
			int slot = edits[e + 1], r = slot * STRIDE, mask = edits[e + 2] & 0x7F;
			if (edits[e] == 1) {
				rec[r + R_GMASK] = mask;
				tags[slot] = (char) (tags[slot] & 0xFF80 | mask);
				int state = rec[r + R_STATE];
				if ((state & S_DRAWN) != 0 && builtCulling && (rec[r + R_META] & 3 << 24) != 0
						&& maskOf(r) != (state >>> STATE_MASK_SHIFT & 0x7F)) {
					dropSlot(slot);
					addSlot(slot);
				}
			} else if (edits[e] == 2 && (rec[r + R_STATE] & S_MEMBER) == 0) {
				rec[r + R_STATE] = S_MEMBER;
				rec[r + R_GMASK] = mask;
				tags[slot] = (char) (tags[slot] & 0xFF00 | 0x80 | mask);
				addSlot(slot);
			}
		}
		masksStale = false;
		return true;
	}

	private int edit(int count, int kind, int slot, int mask) {
		if (count + 3 > edits.length) {
			edits = Arrays.copyOf(edits, edits.length * 2);
		}
		edits[count] = kind;
		edits[count + 1] = slot;
		edits[count + 2] = mask;
		return count + 3;
	}

	private void remember(VisibleSet visible) {
		int n = visible.count();
		if (planSlots.length < n) {
			planSlots = new int[Math.max(n, planSlots.length * 2)];
			planMasks = new byte[planSlots.length];
		}
		System.arraycopy(visible.slots(), 0, planSlots, 0, n);
		System.arraycopy(visible.faceMasks(), 0, planMasks, 0, n);
		planCount = n;
		planVisible = n;
	}

	// ------------------------------------------------------------------ everything changed: rebuild

	private void rebuild(VisibleSet visible, boolean culling, FrameInfo frame, Minecraft mc) {
		final int n = visible.count();
		final int[] visibleSlots = visible.slots();
		final byte[] masks = visible.faceMasks();
		final int[] rec = this.rec;
		final int capacity = this.capacity;
		final char[] tags = this.tags;
		dirty = true;   // until the end of this method the streams and the records do not belong together
		for (int i = 0, c = planCount; i < c; i++) {
			int slot = planSlots[i];
			if (slot >= 0 && slot < capacity) {
				rec[slot * STRIDE + R_STATE] = 0;
				tags[slot] = 0;
			}
		}
		planCount = 0;
		masksStale = false;
		doubles = false;
		builtCulling = culling;
		camX = frame.cameraX;
		camY = frame.cameraY;
		camZ = frame.cameraZ;
		anchorX = tAnchorX = camSectionX = (int) Math.floor(camX / 16.0);
		anchorY = tAnchorY = camSectionY = (int) Math.floor(camY / 16.0);
		anchorZ = tAnchorZ = camSectionZ = (int) Math.floor(camZ / 16.0);
		for (int layer = 0; layer < LAYERS; layer++) {
			for (int i = 0, c = groupCount[layer]; i < c; i++) {
				groups[layer][i].forget();
			}
		}
		int sections = 0, commands = 0, quads = 0, culledQuads = 0, culledBuckets = 0, bucketed = 0, largest = 0, farthest = -1;
		for (int i = 0; i < n; i++) {
			int slot = visibleSlots[i];
			if (slot < 0 || slot >= capacity) {
				continue;
			}
			int r = slot * STRIDE;
			if (rec[r + R_STATE] != 0) {
				doubles = true;   // listed twice: drawn once, and no patching while the lists come like this
				if (!warnedDoubles) {
					warnedDoubles = true;
					ChlorideConfig.LOG.warn("Chloride: the visible set lists a section twice – the draw plan rebuilds on every change instead of patching");
				}
				continue;
			}
			rec[r + R_GMASK] = masks[i] & 0x7F;
			tags[slot] = (char) (0x80 | masks[i] & 0x7F);
			int meta = rec[r + R_META];
			if ((meta & NO_DRAWS) == NO_DRAWS) {
				rec[r + R_STATE] = S_MEMBER;
				continue;
			}
			int ring = ring(slot);
			int mask = maskOf(r);
			commandsOf(slot, r, meta, mask);
			if ((validBits[slot >> 6] & 1L << slot) == 0) {
				writeInfo(slot, r);
			}
			instanceFor(slot, r);   // a section whose fade is over leaves the lane here; sort() writes the instances
			for (int layer = 0; layer < LAYERS; layer++) {
				int c = ccCount[layer];
				if (c == 0) {
					continue;
				}
				Group group = groups[layer][meta >>> (layer * 8) & 0xFF];
				if (group.count.length <= ring) {
					group.rings(ring + 16);
				}
				for (int k = 0; k < c; k++) {
					group.stage(cc[layer * 9 + k * 3], cc[layer * 9 + k * 3 + 1], cc[layer * 9 + k * 3 + 2], slot, ring);
				}
				commands += c;
			}
			for (int k = 0; k < 7; k++) {
				rec[r + R_CELL + k] = -1;
			}
			rec[r + R_STATE] = S_MEMBER | S_DRAWN | mask << STATE_MASK_SHIFT | ring << STATE_RING_SHIFT | ring << STATE_TRING_SHIFT;
			sections++;
			quads += ccQuads;
			culledQuads += ccCulledQuads;
			culledBuckets += ccCulledBuckets;
			bucketed += ccBucketed;
			if (ccLargest > largest) {
				largest = ccLargest;
			}
			if (ring > farthest) {
				farthest = ring;
			}
		}

		rings = Math.min(MAX_RINGS, Math.max(ringBound(mc), farthest + 1) + RING_HEADROOM);
		for (int layer = 0; layer < LAYERS; layer++) {
			for (int i = 0, c = groupCount[layer]; i < c; i++) {
				Group group = groups[layer][i];
				group.rings(rings);
				if (group.place(rings, layer == 2, true)) {
					gpuLayoutDirty = true;
				}
				if (group.stagedCount == 0) {
					MemoryUtil.memSet(group.addr, 0, (long) group.extent * COMMAND_BYTES);
					Arrays.fill(group.count, 0, rings, 0);
					group.touchAll();
					continue;
				}
				MemoryUtil.memSet(group.addr, 0, (long) group.extent * COMMAND_BYTES);
				Arrays.fill(group.count, 0, rings, 0);
				sort(group, layer);
				group.touchAll();
			}
		}
		anyLoose = true;
		structureDirty = true;
		bagsDirty = false;
		largestIndexCount = largest;
		requestedIndexCount = 0;
		planSections = sections;
		planCommands = commands;
		planQuads = quads;
		planCulledQuads = culledQuads;
		planCulledBuckets = culledBuckets;
		planBucketed = bucketed;
		remember(visible);
		pendingEdits = 0;
		lastEditNanos = System.nanoTime();
		dirty = false;
	}

	/** A rebuild's commands of one stream go from the order they were found in into their ring bags. */
	private void sort(Group group, int layer) {
		final int[] rec = this.rec;
		int base = R_CELL + CELL_BASE[layer];
		long from = group.stagedAddr;
		int previous = -1, k = 0;
		for (int i = 0, n = group.stagedCount; i < n; i++, from += STAGED_BYTES) {
			int ring = MemoryUtil.memGetInt(from + 20);
			int idx = group.count[ring]++;
			long to = group.addr + (long) (group.start[ring] + idx) * COMMAND_BYTES;
			MemoryUtil.memPutLong(to, MemoryUtil.memGetLong(from));
			MemoryUtil.memPutLong(to + 8, MemoryUtil.memGetLong(from + 8));
			int slot = MemoryUtil.memGetInt(from + 16);
			int lane = laneOf[slot];
			MemoryUtil.memPutInt(to + 16, lane >= 0 ? lane : LANE + slot);
			k = slot == previous ? k + 1 : 0;
			previous = slot;
			rec[slot * STRIDE + base + k] = idx;
		}
		group.total = group.stagedCount;
	}

	// ------------------------------------------------------------------ to the GPU

	/** Everything that changed since the last frame goes up: the dirty range of every stream, changed section data, the draw lists. */
	private void flush(Minecraft mc) {
		if (gpuLayoutDirty) {
			int cells = 0;
			for (int layer = 0; layer < LAYERS; layer++) {
				for (int i = 0, c = groupCount[layer]; i < c; i++) {
					Group group = groups[layer][i];
					group.gpuOffset = cells;
					cells += group.capacity;
					group.touchAll();
				}
			}
			if (commandBuffer == null || commandCapacity < cells) {
				if (commandBuffer != null) {
					retired.add(commandBuffer);
				}
				commandCapacity = Math.max(1024, Math.max(cells, commandCapacity * 2));
				commandBuffer = RenderSystem.getDevice().createBuffer(() -> "Chloride terrain commands",
						GpuBuffer.USAGE_INDIRECT_PARAMETERS | GpuBuffer.USAGE_COPY_DST, (long) commandCapacity * COMMAND_BYTES);
			}
			gpuLayoutDirty = false;
			structureDirty = true;
		}
		CommandEncoder encoder = null;
		for (int layer = 0; layer < LAYERS; layer++) {
			Group[] list = groups[layer];
			for (int i = 0, c = groupCount[layer]; i < c; i++) {
				Group group = list[i];
				if (group.listed && group.closed()) {
					structureDirty = true;   // its heap is gone, so nothing in it can still be meant
				}
				int from = group.dirtyFrom, to = Math.min(group.dirtyTo, group.extent - 1);
				group.dirtyFrom = Integer.MAX_VALUE;
				group.dirtyTo = -1;
				if (to < from || group.view == null) {
					continue;
				}
				if (encoder == null) {
					encoder = RenderSystem.getDevice().createCommandEncoder();
				}
				// in pieces under half a megabyte: a larger write gets a staging buffer of its own on Vulkan (see INFO_WRITE)
				for (int at = from; at <= to; at += COMMAND_WRITE) {
					int cells = Math.min(COMMAND_WRITE, to - at + 1);
					encoder.writeToBuffer(commandBuffer.slice((long) (group.gpuOffset + at) * COMMAND_BYTES, (long) cells * COMMAND_BYTES),
							group.view.limit((at + cells) * COMMAND_BYTES).position(at * COMMAND_BYTES));
					frameBytes += cells * COMMAND_BYTES;
					commandBytesTotal += cells * COMMAND_BYTES;
					writesTotal++;
				}
			}
		}
		uploadInfo(mc, encoder);
		if (structureDirty || (bagsDirty && builtOrdered && groupCount[2] > 1)) {
			list();
		}
		bagsDirty = false;
		if (largestIndexCount > requestedIndexCount) {
			RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(largestIndexCount);
			requestedIndexCount = largestIndexCount;
		}
	}

	/** The draw calls: one per stream – or, for classic translucent blending over several buffer groups, one per run of rings. */
	private void list() {
		GpuBuffer commands = commandBuffer;
		for (int layer = 0; layer < LAYERS; layer++) {
			List<ChunkSectionsToRender.GpuMultiDrawIndexedIndirect> out = drawGroups.get(LAYER_VALUES[layer]);
			out.clear();
			Group[] list = groups[layer];
			int c = groupCount[layer], used = 0;
			for (int i = 0; i < c; i++) {
				list[i].listed = list[i].total != 0 && !list[i].closed();
				used += list[i].listed ? 1 : 0;
			}
			if (layer == 2 && builtOrdered && used > 1) {
				// back to front is ring by ring, and only neighbours in that order may share a call
				int current = -1, from = 0, to = 0;
				for (int ring = rings - 1; ring >= 0; ring--) {
					for (int i = 0; i < c; i++) {
						Group group = list[i];
						if (!group.listed || group.count[ring] == 0) {
							continue;
						}
						if (i != current) {
							if (current >= 0) {
								out.add(call(commands, list[current], from, to));
							}
							current = i;
							from = group.start[ring];
						}
						to = group.start[ring] + group.count[ring];
					}
				}
				if (current >= 0) {
					out.add(call(commands, list[current], from, to));
				}
				continue;
			}
			for (int i = 0; i < c; i++) {
				if (list[i].listed) {
					out.add(call(commands, list[i], 0, list[i].extent));
				}
			}
		}
		structureDirty = false;
	}

	private static ChunkSectionsToRender.GpuMultiDrawIndexedIndirect call(GpuBuffer commands, Group group, int from, int to) {
		return new ChunkSectionsToRender.GpuMultiDrawIndexedIndirect(group.vertexSlice, group.indexSlice, group.indexType,
				commands.slice((long) (group.gpuOffset + from) * COMMAND_BYTES, (long) (to - from) * COMMAND_BYTES), to - from);
	}

	// ------------------------------------------------------------------ section data by slot

	/** When the slot's section was uploaded ({@code Util.getMillis()}): where its fade-in starts. */
	private long uploadedAt(int r) {
		return (long) rec[r + R_UPLOADED_HI] << 32 | rec[r + R_UPLOADED_LO] & 0xFFFFFFFFL;
	}

	/**
	 * The slot's origin into its own entry of the CPU copy; it goes up with the next frame. A section that is still
	 * fading in also gets an entry in the fade lane, and its own entry says "fully there" from the start – that is what
	 * it is drawn from once the fade is over.
	 */
	private void writeInfo(int slot, int r) {
		long p = infoAddr + (long) (LANE + slot) * INFO_BYTES;
		MemoryUtil.memPutInt(p, rec[r + R_OX]);
		MemoryUtil.memPutInt(p + 4, rec[r + R_OY]);
		MemoryUtil.memPutInt(p + 8, rec[r + R_OZ]);
		// the frame's clock: between frames it is a little behind, which only means one more look at the slot next frame
		long fade = fadeMillis;
		long elapsed = nowMillis - uploadedAt(r);
		boolean fading = elapsed < fade;
		float value = fading ? (float) elapsed / (float) fade : 1.0F;
		boolean inLane = fading && fadeLane && enterLane(slot, r, value);
		MemoryUtil.memPutFloat(p + 12, inLane ? 1.0F : value);
		int w = slot >> 6;
		long bit = 1L << slot;
		validBits[w] |= bit;
		if ((infoBits[w] & bit) == 0) {
			infoBits[w] |= bit;
			infoDirtyCount++;
			infoLo = Math.min(infoLo, w);
			infoHi = Math.max(infoHi, w);
		}
		if (fading && !inLane && (fadeBits[w] & bit) == 0) {
			// the fade lane is switched off or full: the value is kept up to date where the slot lies
			fadeBits[w] |= bit;
			fadeCount++;
			fadeLo = Math.min(fadeLo, w);
			fadeHi = Math.max(fadeHi, w);
		}
	}

	/** The slot's section data must be written again before it is drawn (another section, another upload time). */
	private void staleInfo(int slot) {
		int w = slot >> 6;
		long bit = 1L << slot;
		validBits[w] &= ~bit;
		if ((fadeBits[w] & bit) != 0) {
			fadeBits[w] &= ~bit;
			fadeCount--;
		}
		leaveLane(slot);
	}

	// ------------------------------------------------------------------ the fade lane

	/** The slot a command's instance stands for. */
	private int slotOf(int instance) {
		return instance >= LANE ? instance - LANE : laneSlot[instance];
	}

	/**
	 * The instance the slot's commands are to be written with now: its lane entry while it fades in, its own entry
	 * otherwise. A section whose fade is over leaves the lane here – its commands are being written anyway.
	 */
	private int instanceFor(int slot, int r) {
		int lane = laneOf[slot];
		if (lane < 0) {
			return LANE + slot;
		}
		if (nowMillis - uploadedAt(r) >= fadeMillis) {
			leaveLane(slot);
			return LANE + slot;
		}
		return lane;
	}

	/** A lane entry for a section that fades in. False when the lane is full of sections still fading. */
	private boolean enterLane(int slot, int r, float value) {
		leaveLane(slot);
		if (laneHead - laneTail >= LANE) {
			reclaimLane(64);
			if (laneHead - laneTail >= LANE) {
				laneOverflows++;
				return false;
			}
		}
		int entry = laneHead++ & LANE_MASK;
		laneSlot[entry] = slot;
		laneOf[slot] = entry;
		long p = infoAddr + (long) entry * INFO_BYTES;
		MemoryUtil.memPutInt(p, rec[r + R_OX]);
		MemoryUtil.memPutInt(p + 4, rec[r + R_OY]);
		MemoryUtil.memPutInt(p + 8, rec[r + R_OZ]);
		MemoryUtil.memPutFloat(p + 12, value);
		laneEntered++;
		return true;
	}

	/** Gives the slot's lane entry back. Only when no command points at it: after {@link #dropSlot}, or while the plan is dirty. */
	private void leaveLane(int slot) {
		int entry = laneOf[slot];
		if (entry >= 0) {
			laneSlot[entry] = -1;
			laneOf[slot] = -1;
		}
	}

	/**
	 * The lane is filling up: up to {@code most} sections whose fade is over go back to their own entries (their
	 * commands get the other instance, in place), oldest first, and the tail moves past everything that is free.
	 */
	private void reclaimLane(int most) {
		final int[] rec = this.rec;
		for (int at = laneTail; at != laneFadeFrom && most > 0; at++) {
			int slot = laneSlot[at & LANE_MASK];
			if (slot < 0) {
				continue;
			}
			int r = slot * STRIDE, state = rec[r + R_STATE];
			if (!dirty && (state & S_DRAWN) != 0) {
				int meta = rec[r + R_META];
				for (int layer = 0; layer < LAYERS; layer++) {
					int cell = r + R_CELL + CELL_BASE[layer];
					if (rec[cell] < 0) {
						continue;
					}
					Group group = groups[layer][meta >>> (layer * 8) & 0xFF];
					int base = group.start[state >>> (layer == 2 ? STATE_TRING_SHIFT : STATE_RING_SHIFT) & RING_BITS];
					for (int k = 0; k < CELL_COUNT[layer] && rec[cell + k] >= 0; k++) {
						int cellAt = base + rec[cell + k];
						MemoryUtil.memPutInt(group.addr + (long) cellAt * COMMAND_BYTES + 16, LANE + slot);
						group.touch(cellAt);
					}
				}
			}
			leaveLane(slot);
			laneMigrated++;
			most--;
		}
		while (laneTail != laneFadeFrom && laneSlot[laneTail & LANE_MASK] < 0) {
			laneTail++;
		}
	}

	/**
	 * The lane's share of a frame: the entries from the oldest still fading to the newest get the clock's value and go
	 * up in one write (two when the ring wraps). Without a new entry this happens once per clock step, not per frame.
	 */
	private @Nullable CommandEncoder uploadLane(@Nullable CommandEncoder encoder, boolean tick) {
		int from = laneFadeFrom, head = laneHead;
		if (from == head || !(tick || laneSent != head)) {
			return encoder;
		}
		final int[] rec = this.rec;
		long now = nowMillis, fade = fadeMillis;
		int stillFading = head;
		for (int at = head - 1; at - from >= 0; at--) {
			int entry = at & LANE_MASK;
			int slot = laneSlot[entry];
			if (slot < 0) {
				continue;
			}
			long elapsed = now - uploadedAt(slot * STRIDE);
			boolean done = elapsed >= fade;
			MemoryUtil.memPutFloat(infoAddr + (long) entry * INFO_BYTES + 12, done ? 1.0F : (float) elapsed / (float) fade);
			if (!done) {
				stillFading = at;
			}
		}
		if (encoder == null) {
			encoder = RenderSystem.getDevice().createCommandEncoder();
		}
		int first = from & LANE_MASK, count = head - from;
		int run = Math.min(count, LANE - first);
		writeInfoEntries(encoder, first, run);
		if (run < count) {
			writeInfoEntries(encoder, 0, count - run);
		}
		laneFadeFrom = stillFading;
		laneSent = head;
		while (laneTail != laneFadeFrom && laneSlot[laneTail & LANE_MASK] < 0) {
			laneTail++;
		}
		fadeRefreshes++;
		return encoder;
	}

	/** Changed section data, the fade lane, and (without the lane) the sections still fading in, in as few writes as their places allow. */
	private void uploadInfo(Minecraft mc, @Nullable CommandEncoder encoder) {
		if (capacity == 0) {
			return;
		}
		int entries = LANE + capacity;
		if (infoBuffer == null || infoCapacity < entries) {
			if (infoBuffer != null) {
				retired.add(infoBuffer);
			}
			infoCapacity = entries;
			infoBuffer = RenderSystem.getDevice().createBuffer(() -> "Chloride terrain sections", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
					(long) infoCapacity * INFO_BYTES);
			infoSlice = infoBuffer.slice();
			if (encoder == null) {
				encoder = RenderSystem.getDevice().createCommandEncoder();
			}
			for (int at = 0; at < infoCapacity; at += INFO_WRITE) {
				writeInfoEntries(encoder, at, Math.min(INFO_WRITE, infoCapacity - at));
			}
			Arrays.fill(infoBits, 0L);
			infoDirtyCount = 0;
			infoLo = Integer.MAX_VALUE;
			infoHi = -1;
			laneSent = laneHead;
		}
		// with the lane a fade value moves once per step of the clock that can be seen; without it in every frame, as before
		boolean lane = fadeLane;
		long sinceTick = nowMillis - fadeClock;
		boolean tick = !lane || sinceTick < 0 || sinceTick >= Math.max(FADE_TICK_MILLIS, fadeMillis / FADE_STEPS);
		if (tick) {
			fadeClock = nowMillis;
		}
		encoder = uploadLane(encoder, tick);
		boolean fades = tick && fadeCount != 0;
		if (infoDirtyCount == 0 && !fades) {
			return;
		}
		long now = nowMillis, fade = fadeMillis;
		int lo = fades ? Math.min(infoLo, fadeLo) : infoLo, hi = fades ? Math.max(infoHi, fadeHi) : infoHi;
		int gap = lane ? INFO_GAP_TIGHT : INFO_GAP;
		int runs = 0;
		int runFrom = -1, runTo = -1;
		for (int w = lo; w <= hi; w++) {
			long fading = fades ? fadeBits[w] : 0L, bits = infoBits[w] | fading;
			if (bits == 0) {
				continue;
			}
			infoBits[w] = 0;
			while (bits != 0) {
				int bit = Long.numberOfTrailingZeros(bits);
				bits &= bits - 1;
				int slot = (w << 6) + bit;
				if ((fading >>> bit & 1) != 0) {
					long elapsed = now - uploadedAt(slot * STRIDE);
					boolean done = elapsed >= fade;
					MemoryUtil.memPutFloat(infoAddr + (long) (LANE + slot) * INFO_BYTES + 12, done ? 1.0F : (float) elapsed / (float) fade);
					if (done) {
						fadeBits[w] &= ~(1L << bit);
						fadeCount--;
					}
				}
				if (runFrom < 0) {
					runFrom = slot;
				} else if (slot - runTo > gap) {
					runs = noteRun(runs, runFrom, runTo);
					runFrom = slot;
				}
				runTo = slot;
			}
		}
		if (runFrom >= 0) {
			runs = noteRun(runs, runFrom, runTo);
		}
		if (encoder == null) {
			encoder = RenderSystem.getDevice().createCommandEncoder();
		}
		final int[] list = infoRuns;
		boolean join = lane && runs > INFO_RUNS;   // too scattered for a write each
		for (int i = 0; i < runs; i++) {
			int from = list[i * 2], to = list[i * 2 + 1];
			while (join && i + 1 < runs && list[i * 2 + 2] - to <= INFO_GAP) {
				to = list[++i * 2 + 1];
			}
			if (!lane) {
				writeInfoEntries(encoder, LANE + from, to - from + 1);   // as before the fade lane, whatever its size
				continue;
			}
			for (int at = from; at <= to; at += INFO_WRITE) {
				writeInfoEntries(encoder, LANE + at, Math.min(INFO_WRITE, to - at + 1));
			}
		}
		infoDirtyCount = 0;
		infoLo = Integer.MAX_VALUE;
		infoHi = -1;
		if (fadeCount == 0) {
			fadeLo = Integer.MAX_VALUE;
			fadeHi = -1;
		}
	}

	/** Slots {@code from} to {@code to} are to go up in one write. */
	private int noteRun(int runs, int from, int to) {
		if (infoRuns.length < runs * 2 + 2) {
			infoRuns = Arrays.copyOf(infoRuns, infoRuns.length * 2);
		}
		infoRuns[runs * 2] = from;
		infoRuns[runs * 2 + 1] = to;
		return runs + 1;
	}

	/** {@code count} entries of the section data from entry {@code first}, CPU copy to GPU. */
	private void writeInfoEntries(CommandEncoder encoder, int first, int count) {
		int offset = first * INFO_BYTES, length = count * INFO_BYTES;
		encoder.writeToBuffer(infoBuffer.slice(offset, length), infoView.limit(offset + length).position(offset));
		frameBytes += length;
		infoBytesTotal += length;
		writesTotal++;
	}

	/** Outgrown buffers are closed a frame later, when no draw of the frame that used them is left to record. */
	private void closeRetired() {
		if (!retired.isEmpty()) {
			for (GpuBuffer buffer : retired) {
				buffer.close();
			}
			retired.clear();
		}
	}

	// ------------------------------------------------------------------ for tests

	/** What {@code prepare} took (ns) in the frames since {@link #forgetPrepareNanos()}, oldest first; at most the last {@value #RECENT}. */
	public long[] prepareNanos() {
		int n = (int) Math.min(recentCount, RECENT);
		long[] out = new long[n];
		for (int i = 0; i < n; i++) {
			out[i] = recentNanos[(int) ((recentCount - n + i) & (RECENT - 1))];
		}
		return out;
	}

	/**
	 * What the frames of {@link #prepareNanos()} were, in the same order: bits 0–1 = 0 nothing changed (the camera may
	 * have moved), 1 patched, 2 rebuilt; the value shifted right by two = the bytes the frame wrote to the GPU.
	 */
	public int[] prepareWork() {
		int n = (int) Math.min(recentCount, RECENT);
		int[] out = new int[n];
		for (int i = 0; i < n; i++) {
			out[i] = recentWork[(int) ((recentCount - n + i) & (RECENT - 1))];
		}
		return out;
	}

	/**
	 * The fade-in value the slot's section is drawn with (0 – 1), as of the last frame; NaN when the plan holds no
	 * section data for the slot. For tests.
	 */
	public float visibilityOf(int slot) {
		if (slot < 0 || slot >= capacity || (validBits[slot >> 6] & 1L << slot) == 0) {
			return Float.NaN;
		}
		int lane = laneOf[slot];
		return MemoryUtil.memGetFloat(infoAddr + (long) (lane >= 0 ? lane : LANE + slot) * INFO_BYTES + 12);
	}

	/** Starts a new measurement for {@link #prepareNanos()}. Render thread. */
	public void forgetPrepareNanos() {
		recentCount = 0;
	}

	/** See {@link Digest}. Walks every stream; for tests and the bench tool, not for a frame. */
	public Digest digest() {
		long hash = 0;
		int commands = 0, spare = 0;
		// blended the classic way, the translucent rings must be the camera's own
		boolean ok = !dirty && (!builtOrdered || (tAnchorX == camSectionX && tAnchorY == camSectionY && tAnchorZ == camSectionZ));
		for (int layer = 0; ok && layer < LAYERS; layer++) {
			for (int i = 0, c = groupCount[layer]; i < c; i++) {
				Group group = groups[layer][i];
				int found = 0, cells = 0;
				for (int ring = 0; ring < rings && ring < group.count.length; ring++) {
					ok &= group.count[ring] <= group.room[ring] && group.start[ring] + group.room[ring] <= group.extent;
					int next = layer == 2 ? ring - 1 : ring + 1;
					if (next >= 0 && next < rings) {
						ok &= group.start[ring] + group.room[ring] == group.start[next];
					}
					cells += group.room[ring];
					for (int idx = 0; idx < group.room[ring]; idx++) {
						long p = group.addr + (long) (group.start[ring] + idx) * COMMAND_BYTES;
						int indexCount = MemoryUtil.memGetInt(p), instances = MemoryUtil.memGetInt(p + 4), firstIndex = MemoryUtil.memGetInt(p + 8);
						int baseVertex = MemoryUtil.memGetInt(p + 12), instance = MemoryUtil.memGetInt(p + 16);
						if (idx >= group.count[ring]) {
							ok &= (indexCount | instances | firstIndex | baseVertex | instance) == 0;
							spare++;
							continue;
						}
						// the instance is the slot's own entry, or its entry in the fade lane (which then names the slot back)
						ok &= indexCount > 0 && instances == 1 && instance >= 0 && instance < LANE + capacity;
						int slot = ok ? slotOf(instance) : -1;
						ok &= slot >= 0 && slot < capacity && (instance >= LANE ? laneOf[slot] < 0 : laneOf[slot] == instance);
						if (!ok) {
							break;
						}
						int r = slot * STRIDE, state = rec[r + R_STATE];
						boolean owned = false;
						for (int k = 0; k < CELL_COUNT[layer]; k++) {
							owned |= rec[r + R_CELL + CELL_BASE[layer] + k] == idx;
						}
						ok &= owned && (state & (S_MEMBER | S_DRAWN)) == (S_MEMBER | S_DRAWN)
								&& (state >>> (layer == 2 ? STATE_TRING_SHIFT : STATE_RING_SHIFT) & RING_BITS) == ring
								&& ring == (layer == 2 ? translucentRing(slot) : ring(slot))
								&& (rec[r + R_META] >>> (layer * 8) & 0xFF) == i && (validBits[slot >> 6] & 1L << slot) != 0
								&& MemoryUtil.memGetInt(infoAddr + (long) instance * INFO_BYTES) == rec[r + R_OX]
								&& MemoryUtil.memGetInt(infoAddr + (long) instance * INFO_BYTES + 4) == rec[r + R_OY]
								&& MemoryUtil.memGetInt(infoAddr + (long) instance * INFO_BYTES + 8) == rec[r + R_OZ];
						long x = ((long) layer << 56 | (long) i << 48) ^ ((long) indexCount << 32 | firstIndex & 0xFFFFFFFFL);
						x = (x ^ x >>> 30) * 0xBF58476D1CE4E5B9L + baseVertex;
						x = (x ^ x >>> 27) * 0x94D049BB133111EBL + rec[r + R_OX] * 31L + rec[r + R_OY];
						x = (x ^ x >>> 31) * 0x9E3779B97F4A7C15L + rec[r + R_OZ];
						hash += x ^ x >>> 29;
						found++;
					}
				}
				ok &= found == group.total && cells == group.extent;
				commands += found;
			}
		}
		return new Digest(hash, commands, spare, planSections, ok && commands == planCommands);
	}

	// ------------------------------------------------------------------ shadow draws

	@Override
	public int drawSections(RenderPass pass, ChunkSectionLayer layer, SectionFilter filter) {
		GpuBuffer info = slotInfoBuffer;
		if (info == null) {
			return 0;   // no frame has been prepared yet, so nothing is uploaded either
		}
		RenderSystem.AutoStorageIndexBuffer shared = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
		GpuBuffer sharedIndices = shared.getBuffer();
		final int[] rec = this.rec;
		int l = layer.ordinal();
		Group[] layerGroups = groups[l];
		bindGlobals(pass);
		pass.setVertexBuffer(1, info.slice());
		Group bound = null;
		int drawn = 0;
		// a slot that got another section since the frame began has the old section's data on the GPU: it waits a frame
		// (nothing can be written to a buffer while the caller's pass is open)
		final long[] stale = slotInfoStale;
		for (int slot = 0, n = Math.min(capacity, slotInfoCapacity); slot < n; slot++) {
			int r = slot * STRIDE;
			int g = rec[r + R_META] >>> (l * 8) & 0xFF;
			if (g == NO_GROUP || (stale[slot >> 6] & 1L << slot) != 0 || !filter.test(slot, rec[r + R_OX], rec[r + R_OY], rec[r + R_OZ])) {
				continue;
			}
			Group group = layerGroups[g];
			int indexCount = rec[r + R_LAYER + l * 3 + 2];
			if (group.vertexBuffer.isClosed() || (group.indexBuffer != null ? group.indexBuffer.isClosed() : sharedIndices == null || !shared.hasStorage(indexCount))) {
				continue;
			}
			if (group != bound) {
				pass.setVertexBuffer(0, group.vertexSlice);
				if (group.indexBuffer != null) {
					pass.setIndexBuffer(group.indexBuffer, group.indexType);
				} else {
					pass.setIndexBuffer(sharedIndices, shared.type());
				}
				bound = group;
			}
			// all of the section, whatever faces the main camera sees: the shadow eye is somewhere else
			pass.drawIndexed(indexCount, 1, rec[r + R_LAYER + l * 3 + 1], rec[r + R_LAYER + l * 3], slot);
			drawn++;
		}
		return drawn;
	}

	/**
	 * {@code chl_position()} reads the camera from Minecraft's {@code Globals} block. A shadow pass is the caller's own,
	 * so nobody has bound the default uniforms: the plan binds {@code Globals} – unless the caller already bound its own.
	 */
	private static void bindGlobals(RenderPass pass) {
		if (hasUniform(pass, "Globals")) {
			return;
		}
		GpuBuffer globals = RenderSystem.getGlobalSettingsUniform();
		if (globals != null) {
			pass.setUniform("Globals", globals);
		}
	}

	/** Whether the pass has the uniform bound; false when it cannot be told (another kind of pass). */
	public static boolean hasUniform(RenderPass pass, String name) {
		return pass instanceof RenderPassUniformsAccess access && access.chloride$gpu$uniforms().containsKey(name);
	}

	@Override
	public void beforeLevelRender(FrameInfo frame) {
		closeRetired();
		if (capacity == 0) {
			return;
		}
		if (slotInfoBuffer == null || slotInfoCapacity < capacity) {
			if (slotInfoBuffer != null) {
				retired.add(slotInfoBuffer);
			}
			slotInfoCapacity = capacity;
			slotInfoBuffer = RenderSystem.getDevice().createBuffer(() -> "Chloride terrain sections by slot",
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, (long) slotInfoCapacity * INFO_BYTES);
			slotInfoDirtyFrom = 0;
			slotInfoDirtyTo = capacity - 1;
		}
		if (slotInfoDirtyTo < 0) {
			return;
		}
		int from = Math.max(0, slotInfoDirtyFrom), to = Math.min(capacity - 1, slotInfoDirtyTo);
		int largest = 0;
		for (int slot = from; slot <= to; slot++) {
			int r = slot * STRIDE;
			long p = slotInfoAddr + (long) slot * INFO_BYTES;
			MemoryUtil.memPutInt(p, rec[r + R_OX]);
			MemoryUtil.memPutInt(p + 4, rec[r + R_OY]);
			MemoryUtil.memPutInt(p + 8, rec[r + R_OZ]);
			MemoryUtil.memPutFloat(p + 12, 1.0F);
			if ((rec[r + R_META] & NO_DRAWS) != NO_DRAWS) {
				largest = Math.max(largest, Math.max(rec[r + R_LAYER + 2], rec[r + R_LAYER + 5]));
			}
		}
		if (largest != 0) {
			// sections the camera never saw are drawn too: the shared quad indices must reach as far as their largest layer
			RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(largest);
		}
		if (to >= from) {
			int length = (to - from + 1) * INFO_BYTES;
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(slotInfoBuffer.slice((long) from * INFO_BYTES, length),
					MemoryUtil.memByteBuffer(slotInfoAddr + (long) from * INFO_BYTES, length));
			Arrays.fill(slotInfoStale, from >> 6, (to >> 6) + 1, 0L);
		}
		slotInfoDirtyFrom = Integer.MAX_VALUE;
		slotInfoDirtyTo = -1;
	}

	private void slotInfoChanged(int slot) {
		slotInfoDirtyFrom = Math.min(slotInfoDirtyFrom, slot);
		slotInfoDirtyTo = Math.max(slotInfoDirtyTo, slot);
		slotInfoStale[slot >> 6] |= 1L << slot;
	}

	// ------------------------------------------------------------------ section events

	@Override
	public void onCapacity(int newCapacity) {
		if (newCapacity <= capacity) {
			return;
		}
		int old = capacity;
		rec = Arrays.copyOf(rec, newCapacity * STRIDE);
		buckets = Arrays.copyOf(buckets, newCapacity * BUCKETS_PER_SLOT);
		meshes = Arrays.copyOf(meshes, newCapacity);
		tags = Arrays.copyOf(tags, newCapacity);
		sec = Arrays.copyOf(sec, newCapacity * 3);
		int words = (newCapacity + 63) >> 6;
		infoBits = Arrays.copyOf(infoBits, words);
		fadeBits = Arrays.copyOf(fadeBits, words);
		validBits = Arrays.copyOf(validBits, words);
		slotInfoStale = Arrays.copyOf(slotInfoStale, words);
		// the fade lane's entries come first and stay where they are; the slots' own entries follow
		boolean first = infoAddr == 0L;
		infoAddr = MemoryUtil.nmemRealloc(infoAddr, (long) (LANE + newCapacity) * INFO_BYTES);
		if (first) {
			MemoryUtil.memSet(infoAddr, 0, (long) LANE * INFO_BYTES);
			Arrays.fill(laneSlot, -1);
		}
		MemoryUtil.memSet(infoAddr + (long) (LANE + old) * INFO_BYTES, 0, (long) (newCapacity - old) * INFO_BYTES);
		infoView = MemoryUtil.memByteBuffer(infoAddr, (LANE + newCapacity) * INFO_BYTES);
		infoCpuCapacity = newCapacity;
		laneOf = Arrays.copyOf(laneOf, newCapacity);
		Arrays.fill(laneOf, old, newCapacity, -1);
		slotInfoAddr = MemoryUtil.nmemRealloc(slotInfoAddr, (long) newCapacity * INFO_BYTES);
		slotInfoCpuCapacity = newCapacity;
		for (int slot = old; slot < newCapacity; slot++) {
			rec[slot * STRIDE + R_META] = NO_DRAWS;
		}
		capacity = newCapacity;
		for (int slot = old; slot < newCapacity; slot++) {
			long node = slots.nodeOf(slot);
			if (node != SectionSlots.NO_NODE) {
				setOrigin(slot, node);
			}
		}
		for (int slot = old; slot < newCapacity; slot++) {
			slotInfoChanged(slot);
		}
	}

	@Override
	public void onSlotAssigned(int slot, long sectionNode) {
		if (slot >= capacity) {
			onCapacity(Math.max(slot + 1, slots.capacity()));
		}
		clear(slot);
		setOrigin(slot, sectionNode);
		if ((rec[slot * STRIDE + R_STATE] & S_MEMBER) != 0) {
			// the mask the visible set gave the slot was another section's: until the set has been read again, every face may show
			rec[slot * STRIDE + R_GMASK] = MeshMeta.ALL_FACES;
			tags[slot] |= 0x7F;
			masksStale = true;
		}
		slotInfoChanged(slot);
	}

	@Override
	public void onSlotCleared(int slot) {
		if (slot < capacity) {
			clear(slot);
		}
	}

	@Override
	public void onMeshPublished(int slot, @Nullable MeshMeta meta) {
		refresh(slot);
	}

	@Override
	public void onAllChanged() {
		reset();
	}

	@Override
	public void onLevelChanged(@Nullable ClientLevel level) {
		reset();
	}

	private void setOrigin(int slot, long node) {
		int r = slot * STRIDE;
		int x = SectionPos.sectionToBlockCoord(SectionPos.x(node)), y = SectionPos.sectionToBlockCoord(SectionPos.y(node));
		int z = SectionPos.sectionToBlockCoord(SectionPos.z(node));
		sec[slot * 3] = SectionPos.x(node);
		sec[slot * 3 + 1] = SectionPos.y(node);
		sec[slot * 3 + 2] = SectionPos.z(node);
		if (rec[r + R_OX] != x || rec[r + R_OY] != y || rec[r + R_OZ] != z) {
			rec[r + R_OX] = x;
			rec[r + R_OY] = y;
			rec[r + R_OZ] = z;
			staleInfo(slot);
		}
	}

	private void clear(int slot) {
		int r = slot * STRIDE;
		if (!dirty) {
			dropSlot(slot);
		}
		rec[r + R_META] = NO_DRAWS;
		for (int i = 0; i < 9; i++) {
			rec[r + R_LAYER + i] = 0;
		}
		meshes[slot] = null;
	}

	/**
	 * Forgets every mesh. Everything built so far is stale ({@code F3+A}, a new level): vanilla has already let go of the
	 * old meshes, and the new sections publish theirs one by one.
	 */
	private void reset() {
		for (int slot = 0; slot < capacity; slot++) {
			SectionMesh mesh = meshes[slot];
			if (mesh != null && currentMesh(slot) == mesh) {
				continue;   // published after the change that raised this event
			}
			int r = slot * STRIDE;
			rec[r + R_META] = NO_DRAWS;
			meshes[slot] = null;
		}
		dirty = true;
		builtSet = null;
		tooManyGroups = false;
		steppedAside = false;
	}

	private @Nullable SectionRenderDispatcher.RenderSection section(int slot) {
		long node = slots.nodeOf(slot);
		if (node == SectionSlots.NO_NODE) {
			return null;
		}
		ViewArea area = Minecraft.getInstance().levelRenderer.viewArea();
		if (area == null) {
			return null;
		}
		lookup.set(SectionPos.sectionToBlockCoord(SectionPos.x(node)), SectionPos.sectionToBlockCoord(SectionPos.y(node)),
				SectionPos.sectionToBlockCoord(SectionPos.z(node)));
		SectionRenderDispatcher.RenderSection section = area.getRenderSectionAt(lookup);
		return section != null && section.index == slot && section.getSectionNode() == node ? section : null;
	}

	private @Nullable SectionMesh currentMesh(int slot) {
		SectionRenderDispatcher.RenderSection section = section(slot);
		return section != null ? section.getSectionMesh() : null;
	}

	/**
	 * Reads where the slot's current mesh lies in vanilla's buffers – the only place the plan asks vanilla's allocation
	 * maps, once per published mesh instead of once per frame – and, when the slot is in the plan, swaps its commands
	 * for the new mesh's. The plan trusts the mesh it finds in the section, not the event, so a late or repeated event
	 * can never leave it pointing at freed memory.
	 */
	void refresh(int slot) {
		if (slot < 0) {
			return;
		}
		if (slot >= capacity) {
			onCapacity(Math.max(slot + 1, slots.capacity()));
		}
		refreshes++;
		int r = slot * STRIDE;
		boolean live = !dirty;
		if (live) {
			dropSlot(slot);
		}
		rec[r + R_META] = NO_DRAWS;
		meshes[slot] = null;
		LevelRenderer levelRenderer = Minecraft.getInstance().levelRenderer;
		SectionRenderDispatcher dispatcher = levelRenderer.sectionRenderDispatcher();
		SectionRenderDispatcher.RenderSection section = section(slot);
		if (dispatcher == null || section == null || !(section.getSectionMesh() instanceof CompiledSectionMesh mesh)) {
			return;
		}
		setOrigin(slot, section.getSectionNode());
		long uploaded = ((RenderSectionAccess) section).chloride$gpu$uploadedTime();
		if (rec[r + R_UPLOADED_LO] != (int) uploaded || rec[r + R_UPLOADED_HI] != (int) (uploaded >>> 32)) {
			rec[r + R_UPLOADED_LO] = (int) uploaded;
			rec[r + R_UPLOADED_HI] = (int) (uploaded >>> 32);
			staleInfo(slot);
		}
		MeshMeta meta = mesh instanceof MeshMetaCarrier carrier ? carrier.chloride$meshMeta() : null;
		int packed = NO_DRAWS;
		dispatcher.lock();
		try {
			for (int l = 0; l < LAYERS; l++) {
				ChunkSectionLayer layer = LAYER_VALUES[l];
				SectionMesh.SectionDraw draw = mesh.getSectionDraw(layer);
				if (draw == null || draw.indexCount() <= 0) {
					continue;
				}
				SectionRenderDispatcher.RenderSectionBufferSlice slice = dispatcher.getRenderSectionSlice(mesh, layer);
				if (slice == null || (draw.hasCustomIndexBuffer() && slice.indexBuffer() == null)) {
					continue;
				}
				boolean custom = draw.hasCustomIndexBuffer();
				int g = group(l, slice.vertexBuffer(), custom ? slice.indexBuffer() : null, custom ? draw.indexType() : null);
				if (g < 0) {
					return;
				}
				int at = r + R_LAYER + l * 3;
				rec[at] = (int) (slice.vertexBufferOffset() / vertexBytes[l]);
				rec[at + 1] = custom ? (int) (slice.indexBufferOffset() / draw.indexType().bytes) : 0;
				rec[at + 2] = draw.indexCount();
				packed = packed & ~(0xFF << (l * 8)) | g << (l * 8);
				if (l < 2 && !custom && meta != null && readBuckets(slot, l, meta, draw.indexCount())) {
					packed |= 1 << (24 + l);
				}
			}
		} finally {
			dispatcher.unlock();
		}
		rec[r + R_META] = packed;
		meshes[slot] = mesh;
		if (live && !dirty && (rec[r + R_STATE] & S_MEMBER) != 0) {
			addSlot(slot);
		}
		// shadow draws reach sections the camera never saw: the shared quad indices must cover them too
		int largest = Math.max(rec[r + R_LAYER + 2], rec[r + R_LAYER + 5]);
		if (largest > requestedIndexCount && slotInfoBuffer != null) {
			RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(largest);
		}
	}

	/**
	 * Takes the layer's bucket sizes when they can be trusted: they add up to exactly the quads that were uploaded, fit
	 * the table, and at least one quad has a direction. Anything else is drawn whole.
	 */
	private boolean readBuckets(int slot, int layer, MeshMeta meta, int indexCount) {
		int from = layer * MeshMeta.FACES;
		int to = slot * BUCKETS_PER_SLOT + from;
		long sum = 0;
		boolean directed = false;
		for (int b = 0; b < MeshMeta.FACES; b++) {
			int q = meta.quads[from + b];
			if (q < 0 || q > Character.MAX_VALUE) {
				return false;
			}
			sum += q;
			directed |= q != 0 && b != MeshMeta.UNASSIGNED;
		}
		if (!directed || sum * 6 != indexCount) {
			return false;
		}
		for (int b = 0; b < MeshMeta.FACES; b++) {
			buckets[to + b] = (char) meta.quads[from + b];
		}
		return true;
	}

	/** Finds or adds the layer's group for these buffers: a handful of identity comparisons, done once per published mesh. */
	private int group(int layer, GpuBuffer vertexBuffer, @Nullable GpuBuffer indexBuffer, @Nullable IndexType indexType) {
		Group[] list = groups[layer];
		int count = groupCount[layer];
		int free = -1;
		for (int i = 0; i < count; i++) {
			Group g = list[i];
			if (g.vertexBuffer == vertexBuffer && g.indexBuffer == indexBuffer && g.indexType == indexType) {
				return i;
			}
			if (free < 0 && g.closed() && !referenced(layer, i)) {
				free = i;
			}
		}
		Group created = new Group(vertexBuffer, indexBuffer, indexType);
		created.rings(Math.max(rings, 1));
		if (free >= 0) {
			list[free].free();
			list[free] = created;
			gpuLayoutDirty = true;
			structureDirty = true;
			return free;
		}
		if (count == NO_GROUP) {
			tooManyGroups = true;
			ChlorideConfig.LOG.warn("Chloride: more than {} terrain buffer groups in one layer – the draw plan steps aside until the next reload", NO_GROUP);
			return -1;
		}
		if (count == list.length) {
			groups[layer] = list = Arrays.copyOf(list, count * 2);
		}
		list[count] = created;
		groupCount[layer] = count + 1;
		gpuLayoutDirty = true;
		structureDirty = true;
		return count;
	}

	/** Is a group whose buffer has been closed still named by a slot? Only asked when a new buffer shows up. */
	private boolean referenced(int layer, int group) {
		int shift = layer * 8;
		for (int slot = 0; slot < capacity; slot++) {
			if ((rec[slot * STRIDE + R_META] >>> shift & 0xFF) == group) {
				return true;
			}
		}
		return false;
	}

	/**
	 * A re-sorted translucent index buffer was uploaded for {@code mesh}: vanilla gives it a new place without publishing
	 * the mesh again, so the plan reads the layer's index range anew. Called by {@code RenderSectionGpuMixin}.
	 */
	void indexBufferMoved(SectionRenderDispatcher.RenderSection section, CompiledSectionMesh mesh, ChunkSectionLayer layer) {
		int slot = section.index;
		if (slot < 0 || slot >= capacity || meshes[slot] != mesh) {
			return;   // not published yet: onMeshPublished reads everything
		}
		indexMoves++;
		refresh(slot);
	}
}
