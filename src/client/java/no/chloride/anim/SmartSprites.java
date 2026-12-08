package no.chloride.anim;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.Features;
import no.chloride.core.FrameHooks;
import no.chloride.core.FrameInfo;
import no.chloride.core.MeshMeta;
import no.chloride.core.SectionEvents;
import no.chloride.core.SectionSlots;
import no.chloride.core.SpriteUsage;
import no.chloride.core.Stats;
import no.chloride.core.VisibleSet;
import org.jspecify.annotations.Nullable;

/**
 * Smart Animations: the animated block-atlas sprites are only copied into the atlas when something on screen can sample
 * them. The animation clocks always run; only the copy (one render pass per mip level and a draw per sprite and level,
 * every tick) is skipped. A sprite is "in use" when
 * <ul>
 *   <li>a section in this frame's {@link VisibleSet} contains it – from the mesh's {@link MeshMeta#animatedSprites}
 *       together with a scan of the section's block palette (block models of every state plus fluids), so it is right
 *       whether the section was built by Chloride's mesher or by vanilla;</li>
 *   <li>it was {@link #pin pinned} in the last 2 s by a consumer outside terrain: items (hand, GUI, frames, dropped),
 *       block models drawn by entities and block entities, moving blocks, block particles, and every sprite looked up
 *       by id at render time (entity and screen fire, block-in-wall overlay, block entity materials);</li>
 *   <li>a shader pack draws terrain outside the camera ({@link #setWholeWorldScope}).</li>
 * </ul>
 * A sprite that was skipped is "stale"; it is copied with its current frame before it is sampled again: at the start of
 * the next frame and right after the visible set of a frame is known, before the terrain passes run.
 *
 * <p>The five texture groups of the Animations screen work on every atlas: a group switched off freezes its sprites.
 * Off (safe mode, a veto, Smart Animations off) means vanilla's own answer for every sprite.
 */
public final class SmartSprites implements SpriteUsage, SectionEvents.Listener, FrameHooks.Listener {
	/** How long a pin keeps a sprite animating. */
	static final long PIN_NANOS = 2_000_000_000L;
	private static final byte SLOT_EMPTY = 0, SLOT_DIRTY = 1, SLOT_SCANNED = 2;
	private static final long[] ALL = new long[0];

	private final Features features;
	private final SectionSlots slots;
	private final SpriteScanner scanner = new SpriteScanner();
	private final LongAdder statTotal, statDrawn, statSkipped, statCatchUp;

	private volatile @Nullable AtlasTrack blockTrack;
	private int trackEpoch;

	/** Per animated id. */
	private long[] visibleBits = new long[0];
	private long[] wholeBits = new long[0];
	private long[] pinUntil = new long[0];

	/** Per slot. */
	private byte[] slotState = new byte[0];
	private long[][] slotBits = new long[0][];
	private long[][] metaBits = new long[0][];

	private int lastVersion = Integer.MIN_VALUE;
	private int lastEpoch = -1;
	private boolean publishedSince;
	private boolean wholeWorld;
	private boolean catchUpWanted;
	private volatile boolean broken;
	private long now = System.nanoTime();

	/** For tests and F3: how the last visible set and the last block-atlas tick turned out. */
	private int visibleSprites, visibleSections, scannedSections;
	private long catchUps;

	SmartSprites(Features features, SectionSlots slots, Stats stats) {
		this.features = features;
		this.slots = slots;
		this.statTotal = stats.counter("anim.sprites.total");
		this.statDrawn = stats.counter("anim.sprites.drawn");
		this.statSkipped = stats.counter("anim.sprites.skipped");
		this.statCatchUp = stats.counter("anim.sprites.catchup");
		ensureSlots(slots.capacity());
	}

	// ------------------------------------------------------------------ switches

	/** Smart Animations may cull right now. */
	public boolean cullingActive() {
		return !broken && features.on(Feature.SPRITE_CULLING);
	}

	/** Groups switched off ({@link AnimGroup} bits), 0 when every group animates or details are off. */
	int disabledGroups() {
		if (broken || !features.on(Feature.DETAILS)) {
			return 0;
		}
		return AnimGroup.disabledMask(ChlorideConfig.get().animations);
	}

	boolean broken() {
		return broken;
	}

	/** Something in the anim hooks threw: log once, vanilla for the rest of the session. */
	void fail(String where, Throwable t) {
		if (!broken) {
			broken = true;
			ChlorideConfig.LOG.error("Chloride: Smart Animations failed in {} – vanilla animates every texture for this session", where, t);
			features.fail(Feature.SPRITE_CULLING, t);
		}
	}

	// ------------------------------------------------------------------ SpriteUsage

	@Override
	public int animatedId(TextureAtlasSprite sprite) {
		AtlasTrack t = blockTrack;
		return t == null || !sprite.contents().isAnimated() ? -1 : t.indexOf(sprite);
	}

	@Override
	public int animatedCount() {
		AtlasTrack t = blockTrack;
		return t == null ? 0 : t.size();
	}

	@Override
	public void pin(TextureAtlasSprite sprite) {
		if (!sprite.contents().isAnimated()) {
			return;
		}
		AtlasTrack t = blockTrack;
		if (t != null) {
			pinIndex(t, t.indexOf(sprite));
		}
	}

	void pinAll(int[] indices) {
		AtlasTrack t = blockTrack;
		if (t == null || indices.length == 0) {
			return;
		}
		for (int i : indices) {
			pinIndex(t, i);
		}
	}

	void pinState(BlockState state) {
		pinAll(scanner.ofState(state));
	}

	SpriteScanner scanner() {
		return scanner;
	}

	private void pinIndex(AtlasTrack t, int i) {
		if (i < 0 || i >= pinUntil.length) {
			return;
		}
		if (pinUntil[i] - now <= 0 && t.stale[i]) {
			catchUpWanted = true;
		}
		pinUntil[i] = now + PIN_NANOS;
	}

	@Override
	public void setWholeWorldScope(boolean on) {
		if (wholeWorld != on) {
			wholeWorld = on;
			lastVersion = Integer.MIN_VALUE;
		}
	}

	public boolean wholeWorldScope() {
		return wholeWorld;
	}

	@Override
	public void onVisibleSet(VisibleSet visible) {
		AtlasTrack t = blockTrack;
		if (t == null || broken) {
			return;
		}
		int version = visible.version();
		if (version != lastVersion || publishedSince || lastEpoch != trackEpoch) {
			Arrays.fill(visibleBits, 0);
			int n = visible.count();
			int[] s = visible.slots();
			int sections = 0;
			for (int k = 0; k < n; k++) {
				if (orSlot(visibleBits, s[k])) {
					sections++;
				}
			}
			if (wholeWorld) {
				Arrays.fill(wholeBits, 0);
				for (int slot = 0; slot < slotState.length; slot++) {
					orSlot(wholeBits, slot);
				}
			}
			visibleSections = sections;
			visibleSprites = bitCount(visibleBits);
			lastVersion = version;
			lastEpoch = trackEpoch;
			publishedSince = false;
			catchUpWanted = true;
		}
		if (catchUpWanted) {
			catchUp(t);
		}
	}

	// ------------------------------------------------------------------ the per-tick plan (TextureAtlas.uploadAnimationFrames)

	/** Decides, for every animation of one atlas, whether this tick copies its frame. */
	void plan(AtlasTrack t) {
		long time = System.nanoTime();
		now = time;
		boolean culling = t.blockAtlas && cullingActive();
		int disabled = disabledGroups();
		int wanted = 0, drawn = 0, skipped = 0, forced = 0;
		for (int i = 0; i < t.states.length; i++) {
			SpriteContents.AnimationState st = t.states[i];
			boolean vanilla = st.needsToDraw();
			if (vanilla) {
				wanted++;
			}
			boolean want = (disabled & (1 << t.groups[i].ordinal())) == 0 && (!culling || inUse(i, time));
			boolean draw;
			if (want) {
				if (t.stale[i]) {
					((AnimFrame) st).chloride$forceDirty();
					t.stale[i] = false;
					t.staleCount--;
					forced++;
					draw = true;
				} else {
					draw = vanilla;
				}
			} else {
				draw = false;
				if (vanilla) {
					skipped++;
					t.skipCount[i]++;
					if (!t.stale[i]) {
						t.stale[i] = true;
						t.staleCount++;
					}
				}
			}
			t.draw[i] = draw;
			if (draw) {
				drawn++;
				t.drawCount[i]++;
			}
		}
		t.anyDraw = drawn > 0;
		t.planning = true;
		t.lastWanted = wanted;
		t.lastDrawn = drawn;
		t.lastSkipped = skipped;
		t.lastForced = forced;
		if (t.blockAtlas) {
			statTotal.add(t.states.length);
			statDrawn.add(drawn);
			statSkipped.add(skipped);
		}
	}

	private boolean inUse(int i, long time) {
		int w = i >>> 6;
		long bit = 1L << i;
		return (w < visibleBits.length && (visibleBits[w] & bit) != 0)
				|| pinUntil[i] - time > 0
				|| (wholeWorld && w < wholeBits.length && (wholeBits[w] & bit) != 0);
	}

	/** Copies every stale sprite that is in use again with its current frame. Never inside a render pass. */
	private void catchUp(AtlasTrack t) {
		catchUpWanted = false;
		if (t.staleCount == 0) {
			return;
		}
		boolean culling = cullingActive();
		int disabled = disabledGroups();
		long time = now;
		int[] idx = null;
		int n = 0;
		for (int i = 0; i < t.stale.length; i++) {
			if (t.stale[i] && (disabled & (1 << t.groups[i].ordinal())) == 0 && (!culling || inUse(i, time))) {
				if (idx == null) {
					idx = new int[t.staleCount];
				}
				idx[n++] = i;
			}
		}
		if (n == 0) {
			return;
		}
		for (int k = 0; k < n; k++) {
			int i = idx[k];
			((AnimFrame) t.states[i]).chloride$forceDirty();
			t.stale[i] = false;
			t.staleCount--;
			t.drawCount[i]++;
		}
		t.atlas.chloride$drawNow(idx, n);
		catchUps += n;
		statCatchUp.add(n);
	}

	// ------------------------------------------------------------------ atlas life cycle

	/** A texture atlas was (re)built. Only the block atlas matters for culling. */
	void trackChanged(AtlasTrack t) {
		if (!t.blockAtlas) {
			return;
		}
		blockTrack = t;
		trackEpoch++;
		int words = (t.size() + 63) >>> 6;
		visibleBits = new long[words];
		wholeBits = new long[words];
		pinUntil = new long[t.size()];
		scanner.reset(t);
		for (int s = 0; s < slotState.length; s++) {
			metaBits[s] = null; // ids from before the reload; the rebuilt meshes bring new ones
			slotBits[s] = null;
			if (slotState[s] == SLOT_SCANNED) {
				slotState[s] = SLOT_DIRTY;
			}
		}
		lastVersion = Integer.MIN_VALUE;
	}

	public @Nullable AtlasTrack blockTrack() {
		return blockTrack;
	}

	// ------------------------------------------------------------------ sections

	@Override
	public void onCapacity(int newCapacity) {
		ensureSlots(newCapacity);
	}

	@Override
	public void onSlotAssigned(int slot, long sectionNode) {
		clearSlot(slot);
	}

	@Override
	public void onSlotCleared(int slot) {
		clearSlot(slot);
	}

	@Override
	public void onMeshPublished(int slot, @Nullable MeshMeta meta) {
		ensureSlots(slot + 1);
		slotBits[slot] = null;
		if (meta == null) {
			slotState[slot] = SLOT_EMPTY;
			metaBits[slot] = null;
		} else {
			slotState[slot] = SLOT_DIRTY;
			metaBits[slot] = meta.animatedSprites;
		}
		publishedSince = true;
	}

	@Override
	public void onLevelChanged(@Nullable ClientLevel level) {
		Arrays.fill(slotState, SLOT_EMPTY);
		Arrays.fill(slotBits, null);
		Arrays.fill(metaBits, null);
		lastVersion = Integer.MIN_VALUE;
	}

	private void clearSlot(int slot) {
		if (slot >= 0 && slot < slotState.length) {
			slotState[slot] = SLOT_EMPTY;
			slotBits[slot] = null;
			metaBits[slot] = null;
			publishedSince = true;
		}
	}

	private void ensureSlots(int capacity) {
		if (capacity > slotState.length) {
			slotState = Arrays.copyOf(slotState, capacity);
			slotBits = Arrays.copyOf(slotBits, capacity);
			metaBits = Arrays.copyOf(metaBits, capacity);
		}
	}

	/** ORs the animated sprites of one slot into {@code into}; false when the slot has no mesh. */
	private boolean orSlot(long[] into, int slot) {
		if (slot < 0 || slot >= slotState.length || slotState[slot] == SLOT_EMPTY) {
			return false;
		}
		long[] bits = slotBits[slot];
		if (slotState[slot] == SLOT_DIRTY || bits == null) {
			bits = scan(slot);
			slotBits[slot] = bits;
			slotState[slot] = SLOT_SCANNED;
		}
		if (bits == ALL) {
			Arrays.fill(into, -1L);
		} else {
			int m = Math.min(bits.length, into.length);
			for (int w = 0; w < m; w++) {
				into[w] |= bits[w];
			}
		}
		return true;
	}

	/** Mesh bits ∪ every animated sprite the section's blocks and fluids can show. */
	private long[] scan(int slot) {
		scannedSections++;
		long[] bits = new long[visibleBits.length];
		long[] meta = metaBits[slot];
		if (meta != null) {
			for (int w = 0; w < Math.min(meta.length, bits.length); w++) {
				bits[w] |= meta[w];
			}
		}
		long node = slots.nodeOf(slot);
		ClientLevel level = Minecraft.getInstance().level;
		if (node == SectionSlots.NO_NODE || level == null) {
			return bits;
		}
		int sy = SectionPos.y(node);
		int index = level.getSectionIndexFromSectionY(sy);
		if (index < 0 || index >= level.getSectionsCount()) {
			return bits;
		}
		LevelChunk chunk = level.getChunkSource().getChunk(SectionPos.x(node), SectionPos.z(node), ChunkStatus.FULL, false);
		if (chunk == null) {
			return ALL; // a mesh without its chunk: be safe
		}
		LevelChunkSection section = chunk.getSection(index);
		if (section.hasOnlyAir()) {
			return bits;
		}
		PalettedContainer<BlockState> states = section.getStates();
		// the palette is usually a handful of states; a global palette answers "maybe" without visiting – then count
		boolean global = states.maybeHas(state -> {
			orIds(bits, scanner.ofState(state));
			return false;
		});
		if (global) {
			states.count((state, count) -> orIds(bits, scanner.ofState(state)));
		}
		return bits;
	}

	private static void orIds(long[] bits, int[] ids) {
		for (int i : ids) {
			int w = i >>> 6;
			if (w < bits.length) {
				bits[w] |= 1L << i;
			}
		}
	}

	private static int bitCount(long[] bits) {
		int n = 0;
		for (long b : bits) {
			n += Long.bitCount(b);
		}
		return n;
	}

	// ------------------------------------------------------------------ frame hooks

	@Override
	public void frameStart(FrameInfo frame) {
		now = frame.nanoTime != 0 ? frame.nanoTime : System.nanoTime();
		AtlasTrack t = blockTrack;
		if (t != null && !broken && catchUpWanted) {
			try {
				catchUp(t);
			} catch (Throwable e) {
				fail("catch-up", e);
			}
		}
	}

	@Override
	public void clientTick() {
		// a sprite whose pin ran out while stale needs no work; a group switched back on is caught up here
		AtlasTrack t = blockTrack;
		if (t != null && t.staleCount > 0) {
			catchUpWanted = true;
		}
	}

	// ------------------------------------------------------------------ inspection (tests, F3)

	/** Is the block-atlas sprite with this id in the visible set of the last frame? */
	public boolean isVisible(int id) {
		int w = id >>> 6;
		return id >= 0 && w < visibleBits.length && (visibleBits[w] & (1L << id)) != 0;
	}

	public boolean isPinned(int id) {
		return id >= 0 && id < pinUntil.length && pinUntil[id] - System.nanoTime() > 0;
	}

	public int visibleSprites() {
		return visibleSprites;
	}

	public int visibleSections() {
		return visibleSections;
	}

	public int scannedSections() {
		return scannedSections;
	}

	public long catchUps() {
		return catchUps;
	}

	public int pinnedSprites() {
		long t = System.nanoTime();
		int n = 0;
		for (long u : pinUntil) {
			if (u - t > 0) {
				n++;
			}
		}
		return n;
	}

	/** F3 / FPS overlay line. */
	void debugLines(List<String> lines) {
		AtlasTrack t = blockTrack;
		if (t == null) {
			return;
		}
		String mode = broken ? "off (error)" : cullingActive() ? "smart" : "all";
		lines.add(String.format(Locale.ROOT, "Chloride anim [%s]: %d/%d sprites drawn, %d skipped, %d visible, %d pinned, %d stale",
				mode, t.lastDrawn, t.size(), t.lastSkipped, visibleSprites, pinnedSprites(), t.staleCount));
	}
}
