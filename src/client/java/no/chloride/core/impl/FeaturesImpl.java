package no.chloride.core.impl;

import java.util.concurrent.atomic.AtomicInteger;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Feature;
import no.chloride.core.Features;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleId;
import org.jspecify.annotations.Nullable;

/** {@link Features} on top of {@link ChlorideConfig}, {@link MixinGate} and a veto mask. */
public final class FeaturesImpl implements Features {
	private static final Feature[] ALL = Feature.values();
	/** {@code -Dchloride.safeMode} cannot change while running; reading a system property per call would lock. */
	private final boolean safeModeProperty = Boolean.getBoolean(ChlorideConfig.SAFE_MODE_PROPERTY);
	private final String[] vetoReasons = new String[ALL.length];
	private volatile long vetoMask;
	/** Bit per feature: its module is switched on and its mixins were applied at start-up. Set by {@link #refreshModules()}. */
	private volatile long moduleMask = -1L;
	private final AtomicInteger geometryEpoch = new AtomicInteger();
	private long geometrySignature = Long.MIN_VALUE;

	@Override
	public boolean on(Feature f) {
		long bit = 1L << f.ordinal();
		if (((vetoMask | ~moduleMask) & bit) != 0) {
			return false;
		}
		ChlorideConfig c = ChlorideConfig.get();
		if (f != Feature.VIDEO_SCREEN && (c.safeMode || safeModeProperty)) {
			return false;
		}
		return configWants(c, f);
	}

	/** What the settings ask for, before safe mode, vetoes and module switches. */
	public static boolean configWants(ChlorideConfig c, Feature f) {
		return switch (f) {
			case VIDEO_SCREEN -> c.ui.replaceVanillaScreen;
			case OWN_MESHER, DRAW_PLAN, DETAILS -> true;
			case BETTER_GRASS -> c.quality.betterGrass != ChlorideConfig.Mode.OFF;
			case BETTER_SNOW -> c.quality.betterSnow;
			case FACE_CULLING -> c.performance.faceCulling;
			case FOG_CULLING -> c.performance.fogCulling;
			case OWN_GRAPH -> c.performance.chunkCulling;
			case COMPACT_FORMAT -> c.performance.compactBuffers;
			case SMOOTH_UPLOAD -> c.performance.smoothFps;
			case SPRITE_CULLING -> c.performance.smartAnimations;
			case DYNAMIC_LIGHTS -> c.lighting.dynamicLights != ChlorideConfig.Mode.OFF;
			case FPS_HUD -> c.other.showFps;
		};
	}

	@Override
	public void veto(Feature f, String reason) {
		synchronized (vetoReasons) {
			if (vetoReasons[f.ordinal()] != null) {
				return;
			}
			vetoReasons[f.ordinal()] = reason;
			vetoMask |= 1L << f.ordinal();
		}
		ChlorideConfig.LOG.warn("Chloride: {} is off for this session: {}", f, reason);
	}

	@Override
	public void fail(Feature f, Throwable error) {
		boolean first;
		synchronized (vetoReasons) {
			first = vetoReasons[f.ordinal()] == null;
		}
		if (first) {
			ChlorideConfig.LOG.error("Chloride: {} failed – vanilla takes over for this session", f, error);
		}
		veto(f, "error: " + error);
	}

	@Override
	public int geometryEpoch() {
		return geometryEpoch.get();
	}

	@Override
	public @Nullable String vetoReason(Feature f) {
		String veto;
		synchronized (vetoReasons) {
			veto = vetoReasons[f.ordinal()];
		}
		if (veto != null) {
			return veto;
		}
		String conflict = MixinGate.conflict();
		if (conflict != null) {
			return conflict;
		}
		ModuleId owner = f.owner();
		if (!MixinGate.moduleEnabled(owner)) {
			return "module " + owner.id() + " is switched off";
		}
		if (f != Feature.VIDEO_SCREEN && safeMode()) {
			return "safe mode";
		}
		if ((moduleMask & (1L << f.ordinal())) == 0) {
			return "needs a restart (was off when the game started)";
		}
		return null;
	}

	@Override
	public boolean safeMode() {
		return ChlorideConfig.get().safeMode || safeModeProperty;
	}

	/** Recomputes which features' modules are switched on and hooked. Called once from {@link CoreRuntime#start}. */
	void refreshModules() {
		long mask = 0;
		for (Feature f : ALL) {
			ModuleId owner = f.owner();
			if (MixinGate.conflict() == null && MixinGate.moduleEnabled(owner) && MixinGate.mixinsApplied(owner)) {
				mask |= 1L << f.ordinal();
			}
		}
		moduleMask = mask;
	}

	/**
	 * Client tick: when an answer that shapes built geometry changed, bump the epoch and order one full rebuild.
	 * Returns true when it did.
	 */
	boolean checkGeometry() {
		long sig = 0;
		for (Feature f : ALL) {
			if (f.affectsGeometry() && on(f)) {
				sig |= 1L << f.ordinal();
			}
		}
		sig |= (long) ChlorideConfig.get().quality.betterGrass.ordinal() << 40;
		if (geometrySignature == Long.MIN_VALUE) {
			geometrySignature = sig;
			return false;
		}
		if (sig == geometrySignature) {
			return false;
		}
		geometrySignature = sig;
		geometryEpoch.incrementAndGet();
		return true;
	}
}
