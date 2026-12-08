package no.chloride.core.impl;

import java.util.concurrent.CopyOnWriteArrayList;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.FrameHooks;
import no.chloride.core.FrameInfo;

/** Fires {@link FrameHooks.Listener}s; one that throws is logged once and removed. */
final class FrameHooksImpl implements FrameHooks {
	private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

	@Override
	public void addListener(Listener listener) {
		listeners.add(listener);
	}

	boolean isEmpty() {
		return listeners.isEmpty();
	}

	void frameStart(FrameInfo frame) {
		for (Listener l : listeners) {
			try {
				l.frameStart(frame);
			} catch (Throwable t) {
				drop(l, "frameStart", t);
			}
		}
	}

	void beforeLevelRender(FrameInfo frame) {
		for (Listener l : listeners) {
			try {
				l.beforeLevelRender(frame);
			} catch (Throwable t) {
				drop(l, "beforeLevelRender", t);
			}
		}
	}

	void afterLevelRender(FrameInfo frame) {
		for (Listener l : listeners) {
			try {
				l.afterLevelRender(frame);
			} catch (Throwable t) {
				drop(l, "afterLevelRender", t);
			}
		}
	}

	void clientTick() {
		for (Listener l : listeners) {
			try {
				l.clientTick();
			} catch (Throwable t) {
				drop(l, "clientTick", t);
			}
		}
	}

	void resourcesReloaded() {
		for (Listener l : listeners) {
			try {
				l.resourcesReloaded();
			} catch (Throwable t) {
				drop(l, "resourcesReloaded", t);
			}
		}
	}

	private void drop(Listener l, String where, Throwable t) {
		if (listeners.remove(l)) {
			ChlorideConfig.LOG.error("Chloride: frame listener {} failed in {} and was removed", l.getClass().getName(), where, t);
		}
	}
}
