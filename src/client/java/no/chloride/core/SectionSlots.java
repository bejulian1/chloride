package no.chloride.core;

/**
 * Slot numbers for chunk sections. Every module keeps its own flat tables ({@code int[]}, {@code long[]}) indexed by the
 * same slot. Phase 1: slot = vanilla's {@code SectionRenderDispatcher.RenderSection.index} (the {@code ViewArea} table);
 * phase 2: gpu's own section table hands them out – the interface stays the same.
 */
public interface SectionSlots {
	int NONE = -1;
	/** {@link #nodeOf} of an empty slot. */
	long NO_NODE = Long.MAX_VALUE;

	/** Only grows; listeners get {@link SectionEvents.Listener#onCapacity}. */
	@AnyThread
	int capacity();

	/** {@code SectionPos.asLong} → slot, or {@link #NONE} when the section is not tracked. */
	@AnyThread
	int slotOf(long sectionNode);

	/** The section in the slot ({@code SectionPos.asLong}), or {@link #NO_NODE} for an empty slot. */
	@AnyThread
	long nodeOf(int slot);

	/** Block coordinate of the section's smallest corner. */
	@AnyThread
	int originX(int slot);

	@AnyThread
	int originY(int slot);

	@AnyThread
	int originZ(int slot);

	/**
	 * Grows every time the slot gets a new section. Asynchronous results carry {@code (slot, generation)} and are dropped
	 * when it no longer matches.
	 */
	@AnyThread
	int generation(int slot);
}
