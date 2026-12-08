package no.chloride.core;

/**
 * Every switchable part of Chloride. {@link Features#on} answers whether it may run now. Off always means: the vanilla
 * code runs unchanged.
 */
public enum Feature {
	/** {@code ui.replaceVanillaScreen}. Not affected by safe mode – the screens must work so safe mode can be turned off. */
	VIDEO_SCREEN(ModuleId.UI, false),
	/** Always on unless safe mode or a veto. */
	OWN_MESHER(ModuleId.MESH, true),
	/** {@code quality.betterGrass != OFF} */
	BETTER_GRASS(ModuleId.MESH, true),
	/** {@code quality.betterSnow} */
	BETTER_SNOW(ModuleId.MESH, true),
	/** Always on unless safe mode or a veto. */
	DRAW_PLAN(ModuleId.GPU, false),
	/** {@code performance.faceCulling} */
	FACE_CULLING(ModuleId.GPU, false),
	/** {@code performance.fogCulling} */
	FOG_CULLING(ModuleId.GRAPH, false),
	/** {@code performance.chunkCulling} (phase 2) */
	OWN_GRAPH(ModuleId.GRAPH, false),
	/** {@code performance.compactBuffers} (phase 2) */
	COMPACT_FORMAT(ModuleId.GPU, true),
	/** {@code performance.smoothFps} + {@code maxUploadsPerFrame} (phase 2) */
	SMOOTH_UPLOAD(ModuleId.GPU, false),
	/** {@code performance.smartAnimations} */
	SPRITE_CULLING(ModuleId.ANIM, false),
	/** {@code details.*} and {@code animations.*} – one shared veto point; the single switches are read from the config. */
	DETAILS(ModuleId.DETAIL, false),
	/** {@code lighting.dynamicLights != OFF} (phase 3) */
	DYNAMIC_LIGHTS(ModuleId.DETAIL, true),
	/** {@code other.showFps} */
	FPS_HUD(ModuleId.DETAIL, false);

	private final ModuleId owner;
	private final boolean geometry;

	Feature(ModuleId owner, boolean geometry) {
		this.owner = owner;
		this.geometry = geometry;
	}

	/** The module that implements it; switching that module off turns the feature off. */
	public ModuleId owner() {
		return owner;
	}

	/** True when turning it on or off changes built chunk geometry (then {@link Features#geometryEpoch()} moves). */
	public boolean affectsGeometry() {
		return geometry;
	}
}
