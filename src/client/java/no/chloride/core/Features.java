package no.chloride.core;

import org.jspecify.annotations.Nullable;

/** The switchboard. Implemented by core; read it through {@link Chloride#features()}. */
public interface Features {
	/**
	 * config ∧ ¬safe mode ∧ ¬veto ∧ ¬"turned off after an error" ∧ module switched on. Cheap (a few field reads); fine to
	 * ask per frame and per build task.
	 */
	@AnyThread
	boolean on(Feature f);

	/**
	 * Turns the feature off for the rest of the session with a reason shown to the player ("Off: Sodium found"). Used
	 * by compat at start-up and by any part that has failed. The first reason wins.
	 */
	@AnyThread
	void veto(Feature f, String reason);

	/** A part failed: logs the error once and vetoes the feature for the session (vanilla takes over). */
	@AnyThread
	default void fail(Feature f, Throwable error) {
		veto(f, "error: " + error);
	}

	/**
	 * Grows every time an answer that changes built geometry changes ({@link Feature#affectsGeometry()}, the Better
	 * Grass mode, safe mode); {@link Rebuilds#all()} has already been requested when it does.
	 */
	@AnyThread
	int geometryEpoch();

	/** Why the feature is off when config says on, for the screens and F3 (veto, error, safe mode, module off); else null. */
	@Nullable
	String vetoReason(Feature f);

	/** Safe mode is on (config file or {@code -Dchloride.safeMode=true}). */
	@AnyThread
	boolean safeMode();
}
