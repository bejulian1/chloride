package no.chloride.core.impl;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.locks.StampedLock;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshMetaCarrier;
import no.chloride.core.SectionEvents;
import no.chloride.core.SectionSlots;
import org.jspecify.annotations.Nullable;

/**
 * Phase 1 slots = vanilla's {@code RenderSection.index}. Fed by {@code core.mixin.RenderSectionMixin}; listener calls
 * always happen on the render thread (events raised on a worker – vanilla publishes empty sections there – are queued
 * and delivered at the next frame start, and dropped when the slot has moved on).
 */
public final class SectionTracker implements SectionSlots, SectionEvents {
	private static final Direction[] DIRS = Direction.values();

	private record Table(AtomicLongArray nodes, AtomicIntegerArray generations) {
		static Table of(int capacity) {
			AtomicLongArray nodes = new AtomicLongArray(capacity);
			for (int i = 0; i < capacity; i++) {
				nodes.set(i, NO_NODE);
			}
			return new Table(nodes, new AtomicIntegerArray(capacity));
		}
	}

	private volatile Table table = Table.of(0);
	private final Long2IntOpenHashMap nodeToSlot = new Long2IntOpenHashMap();
	private final StampedLock lock = new StampedLock();
	private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
	private volatile boolean hasListeners;
	private final ConcurrentLinkedQueue<Runnable> pending = new ConcurrentLinkedQueue<>();

	public SectionTracker() {
		nodeToSlot.defaultReturnValue(NONE);
	}

	// ------------------------------------------------------------------ SectionSlots

	@Override
	public int capacity() {
		return table.nodes().length();
	}

	@Override
	public int slotOf(long sectionNode) {
		long stamp = lock.readLock();
		try {
			return nodeToSlot.get(sectionNode);
		} finally {
			lock.unlockRead(stamp);
		}
	}

	@Override
	public long nodeOf(int slot) {
		Table t = table;
		return slot >= 0 && slot < t.nodes().length() ? t.nodes().get(slot) : NO_NODE;
	}

	@Override
	public int originX(int slot) {
		return SectionPos.sectionToBlockCoord(SectionPos.x(nodeOf(slot)));
	}

	@Override
	public int originY(int slot) {
		return SectionPos.sectionToBlockCoord(SectionPos.y(nodeOf(slot)));
	}

	@Override
	public int originZ(int slot) {
		return SectionPos.sectionToBlockCoord(SectionPos.z(nodeOf(slot)));
	}

	@Override
	public int generation(int slot) {
		Table t = table;
		return slot >= 0 && slot < t.generations().length() ? t.generations().get(slot) : 0;
	}

	// ------------------------------------------------------------------ SectionEvents

	@Override
	public void addListener(Listener listener) {
		listeners.add(listener);
		hasListeners = true;
	}

	public boolean hasListeners() {
		return hasListeners;
	}

	// ------------------------------------------------------------------ hooks (core.mixin)

	/** {@code RenderSection.setSectionNode}, after the node is set. */
	public void assigned(int slot, long node) {
		int newCapacity = -1;
		long stamp = lock.writeLock();
		try {
			Table t = table;
			if (slot >= t.nodes().length()) {
				newCapacity = Math.max(slot + 1, Math.max(1024, t.nodes().length() + (t.nodes().length() >> 1)));
				Table grown = Table.of(newCapacity);
				for (int i = 0; i < t.nodes().length(); i++) {
					grown.nodes().set(i, t.nodes().get(i));
					grown.generations().set(i, t.generations().get(i));
				}
				table = t = grown;
			}
			long old = t.nodes().get(slot);
			if (old != NO_NODE && nodeToSlot.get(old) == slot) {
				nodeToSlot.remove(old);
			}
			t.nodes().set(slot, node);
			t.generations().incrementAndGet(slot);
			nodeToSlot.put(node, slot);
		} finally {
			lock.unlockWrite(stamp);
		}
		if (!hasListeners) {
			return;
		}
		int cap = newCapacity;
		deliver(() -> {
			if (cap > 0) {
				fireCapacity(cap);
			}
			for (Listener l : listeners) {
				try {
					l.onSlotAssigned(slot, node);
				} catch (Throwable e) {
					drop(l, "onSlotAssigned", e);
				}
			}
		});
	}

	/** {@code RenderSection.reset}, first: the slot's mesh goes away. */
	public void cleared(int slot) {
		long stamp = lock.writeLock();
		try {
			Table t = table;
			if (slot >= t.nodes().length()) {
				return;
			}
			long old = t.nodes().get(slot);
			if (old == NO_NODE) {
				return;
			}
			if (nodeToSlot.get(old) == slot) {
				nodeToSlot.remove(old);
			}
			t.nodes().set(slot, NO_NODE);
		} finally {
			lock.unlockWrite(stamp);
		}
		if (!hasListeners) {
			return;
		}
		deliver(() -> {
			for (Listener l : listeners) {
				try {
					l.onSlotCleared(slot);
				} catch (Throwable e) {
					drop(l, "onSlotCleared", e);
				}
			}
		});
	}

	/** {@code RenderSection.setSectionMesh}: vanilla swapped in a new, uploaded mesh. */
	public void published(SectionRenderDispatcher.RenderSection section, SectionMesh mesh) {
		if (!hasListeners) {
			return;
		}
		int slot = section.index;
		int generation = generation(slot);
		deliver(() -> {
			if (generation(slot) != generation || section.sectionMesh.get() != mesh) {
				return; // something newer happened to the slot meanwhile
			}
			MeshMeta meta = metaOf(mesh);
			for (Listener l : listeners) {
				try {
					l.onMeshPublished(slot, meta);
				} catch (Throwable e) {
					drop(l, "onMeshPublished", e);
				}
			}
		});
	}

	public void allChanged() {
		if (!hasListeners) {
			return;
		}
		deliver(() -> {
			for (Listener l : listeners) {
				try {
					l.onAllChanged();
				} catch (Throwable e) {
					drop(l, "onAllChanged", e);
				}
			}
		});
	}

	public void levelChanged(@Nullable ClientLevel level) {
		if (!hasListeners) {
			return;
		}
		deliver(() -> {
			for (Listener l : listeners) {
				try {
					l.onLevelChanged(level);
				} catch (Throwable e) {
					drop(l, "onLevelChanged", e);
				}
			}
		});
	}

	/** Render thread: deliver events raised on other threads. */
	public void drain() {
		Runnable r;
		while ((r = pending.poll()) != null) {
			r.run();
		}
	}

	private void deliver(Runnable event) {
		if (RenderSystem.isOnRenderThread()) {
			drain();
			event.run();
		} else {
			pending.add(event);
		}
	}

	private void fireCapacity(int cap) {
		for (Listener l : listeners) {
			try {
				l.onCapacity(cap);
			} catch (Throwable e) {
				drop(l, "onCapacity", e);
			}
		}
	}

	private void drop(Listener l, String where, Throwable t) {
		if (listeners.remove(l)) {
			ChlorideConfig.LOG.error("Chloride: section listener {} failed in {} and was removed", l.getClass().getName(), where, t);
		}
	}

	/**
	 * Chloride-built meshes carry their own meta; a vanilla-built one gets every quad in UNASSIGNED and BUILT_BY_VANILLA;
	 * an empty one is null.
	 */
	static @Nullable MeshMeta metaOf(SectionMesh mesh) {
		if (!(mesh instanceof CompiledSectionMesh compiled)) {
			return null;
		}
		if (compiled instanceof MeshMetaCarrier carrier && carrier.chloride$meshMeta() != null) {
			return carrier.chloride$meshMeta();
		}
		MeshMeta meta = new MeshMeta();
		meta.flags = MeshMeta.BUILT_BY_VANILLA;
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			SectionMesh.SectionDraw draw = compiled.getSectionDraw(layer);
			if (draw != null) {
				meta.quads[layer.ordinal() * MeshMeta.FACES + MeshMeta.UNASSIGNED] = draw.indexCount() / 6;
				if (layer.translucent()) {
					meta.flags |= MeshMeta.HAS_TRANSLUCENT;
				}
			}
		}
		if (!compiled.getRenderableBlockEntities().isEmpty()) {
			meta.flags |= MeshMeta.HAS_BLOCK_ENTITIES;
		}
		for (Direction a : DIRS) {
			for (Direction b : DIRS) {
				if (compiled.facesCanSeeEachother(a, b)) {
					meta.connectivity |= 1L << (a.ordinal() * 6 + b.ordinal());
				}
			}
		}
		return meta;
	}
}
