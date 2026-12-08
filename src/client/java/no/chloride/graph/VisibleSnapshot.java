package no.chloride.graph;

import java.util.Arrays;
import no.chloride.core.VisibleSet;

/**
 * The one published {@link VisibleSet} of graph, shared by every engine (own graph, vanilla list), so that
 * {@link #version()} is one number line whichever engine wrote the frame.
 *
 * <p>Double-buffered: {@link #begin} / {@link #emit} write the back tables, {@link #commit} swaps them in only when
 * members, order or a face mask differ – otherwise the front tables and the version stay untouched. Nothing is allocated
 * once the tables have grown to the largest visible count seen.
 *
 * <p>{@code isSectionDrawn} is answered from a stamp per slot. The own graph writes a set in every frame the camera
 * moves and is asked about single sections almost never, so its sets ({@link #beginDrawn} / {@link #emitDrawn}: every
 * member has geometry) are not stamped while they are written – one scattered write per member – but when the first
 * question comes ({@link #isDrawn}). Slots that lost their section since ({@link #forget}) stay out until the next set.
 */
final class VisibleSnapshot implements VisibleSet {
	private int version;
	private int count;
	private int[] slots = new int[4096];
	private byte[] masks = new byte[4096];

	private int[] backSlots = new int[4096];
	private byte[] backMasks = new byte[4096];
	private int n;

	/**
	 * {@code drawnStamp[slot] == stamp} ⇔ the slot is in the current set and has geometry ({@code isSectionDrawn}) –
	 * while {@link #stamped}.
	 */
	private int[] drawnStamp = new int[0];
	private int stamp = 1;
	private int writeStamp = 1;
	/** The stamps describe the front tables (minus the forgotten slots). False: they are written at the next question. */
	private boolean stamped = true;
	/** The back / front tables were written with {@link #emitDrawn}: every member has geometry, none was stamped. */
	private boolean backDrawn, frontDrawn;
	/** Slots forgotten since the last commit. */
	private int[] forgotten = new int[256];
	private int forgottenCount;

	/** Starts a set whose members are stamped as they are emitted ({@link #emit}). */
	void begin() {
		n = 0;
		backDrawn = false;
		writeStamp = nextStamp();
	}

	/** Starts a set written with {@link #emitDrawn}. */
	void beginDrawn() {
		n = 0;
		backDrawn = true;
	}

	private int nextStamp() {
		int next = stamp + 1;
		if (next == 0) {
			Arrays.fill(drawnStamp, 0);
			next = 1;
		}
		return next;
	}

	/** Appends one section, front to back. {@code drawn}: it has geometry (counts for {@code isSectionDrawn}). */
	void emit(int slot, byte mask, boolean drawn) {
		int i = n;
		if (i == backSlots.length) {
			int cap = i * 2;
			backSlots = Arrays.copyOf(backSlots, cap);
			backMasks = Arrays.copyOf(backMasks, cap);
		}
		backSlots[i] = slot;
		backMasks[i] = mask;
		n = i + 1;
		if (drawn) {
			if (slot >= drawnStamp.length) {
				ensureSlotCapacity(slot + 1);
			}
			drawnStamp[slot] = writeStamp;
		}
	}

	/** Appends one section that has geometry, front to back (after {@link #beginDrawn}). */
	void emitDrawn(int slot, byte mask) {
		int i = n;
		if (i == backSlots.length) {
			int cap = i * 2;
			backSlots = Arrays.copyOf(backSlots, cap);
			backMasks = Arrays.copyOf(backMasks, cap);
		}
		backSlots[i] = slot;
		backMasks[i] = mask;
		n = i + 1;
	}

	/** Sections emitted since {@link #begin}. */
	int pending() {
		return n;
	}

	/** Publishes what was emitted. True when the set really changed (then the version moved). */
	boolean commit() {
		int out = n;
		boolean changed = !(out == count && Arrays.equals(backSlots, 0, out, slots, 0, out) && Arrays.equals(backMasks, 0, out, masks, 0, out));
		if (changed) {
			int[] s = slots;
			byte[] m = masks;
			slots = backSlots;
			masks = backMasks;
			backSlots = s;
			backMasks = m;
			count = out;
			version++;
		}
		if (backDrawn) {
			// the stamps still hold when this is the very set they were written for and no slot was forgotten since
			// (a forgotten slot may be back in the same place of the same set, with a new section)
			if (changed || forgottenCount > 0 || !frontDrawn) {
				stamped = false;
			}
			frontDrawn = true;
		} else {
			stamp = writeStamp;
			stamped = true;
			frontDrawn = false;
		}
		forgottenCount = 0;
		return changed;
	}

	boolean isDrawn(int slot) {
		if (!stamped) {
			stampFront();
		}
		return slot >= 0 && slot < drawnStamp.length && drawnStamp[slot] == stamp;
	}

	/** Writes the stamps of the front tables (all members drawn), leaving out the slots forgotten since they were committed. */
	private void stampFront() {
		int next = nextStamp();
		int[] s = slots, stamps = drawnStamp;
		for (int i = 0, c = count; i < c; i++) {
			int slot = s[i];
			if (slot >= stamps.length) {
				ensureSlotCapacity(slot + 1);
				stamps = drawnStamp;
			}
			stamps[slot] = next;
		}
		for (int i = 0; i < forgottenCount; i++) {
			int slot = forgotten[i];
			if (slot < stamps.length) {
				stamps[slot] = 0;
			}
		}
		stamp = next;
		stamped = true;
	}

	/** The slot lost its section (or got another): it is not drawn until a set names it again. */
	void forget(int slot) {
		if (slot < 0) {
			return;
		}
		if (slot < drawnStamp.length) {
			drawnStamp[slot] = 0;
		}
		if (forgottenCount == forgotten.length) {
			forgotten = Arrays.copyOf(forgotten, forgottenCount * 2);
		}
		forgotten[forgottenCount++] = slot;
	}

	void ensureSlotCapacity(int capacity) {
		if (capacity > drawnStamp.length) {
			drawnStamp = Arrays.copyOf(drawnStamp, Math.max(capacity, drawnStamp.length + (drawnStamp.length >> 1)));
		}
	}

	@Override
	public int version() {
		return version;
	}

	@Override
	public int count() {
		return count;
	}

	@Override
	public int[] slots() {
		return slots;
	}

	@Override
	public byte[] faceMasks() {
		return masks;
	}
}
