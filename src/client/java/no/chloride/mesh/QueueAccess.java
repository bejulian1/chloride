package no.chloride.mesh;

import net.minecraft.client.SectionUpdateTracker;
import org.jspecify.annotations.Nullable;

/** What the build queue's mixins add to vanilla classes. Implemented by mixins in {@code no.chloride.mesh.mixin}. */
public final class QueueAccess {
	private QueueAccess() {
	}

	/** On {@code SectionTaskDynamicQueue}. */
	public interface TaskQueue {
		/** Tasks waiting for a builder thread (cancelled ones not yet dropped included); not the sections Chloride holds back. */
		int chloride$waitingTasks();
	}

	/** On {@code SectionRenderDispatcher}. */
	public interface Dispatcher {
		/** Tasks in the dispatcher's queue, not counting the sections Chloride holds back. */
		int chloride$waitingTasks();

		/** Builder threads working for this dispatcher right now. */
		int chloride$activeBuilders();

		/** Render thread, once per frame: wakes a builder when tasks wait and none is running (a lost wake-up costs one frame). */
		void chloride$kick();
	}

	/** On {@code LevelExtractor}. */
	public interface Extractor {
		@Nullable SectionUpdateTracker chloride$tracker();
	}
}
