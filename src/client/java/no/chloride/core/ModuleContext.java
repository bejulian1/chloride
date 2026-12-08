package no.chloride.core;

/** What a module gets in {@link ChlorideModule#init}. Only valid during init; keep the parts, not the context. */
public interface ModuleContext {
	/** The module being initialised. */
	ModuleId module();

	Features features();

	Stats stats();

	FrameHooks frameHooks();

	SectionSlots slots();

	SectionEvents sectionEvents();

	/**
	 * Installs the implementation of one contract: {@link SectionMesher}, {@link TerrainDraw}, {@link TerrainStore},
	 * {@link Visibility}, {@link SpriteUsage}, {@link LightOverlay} or {@link Rebuilds}. Exactly one implementation per
	 * contract: a second call for the same contract throws {@link IllegalStateException}, as does a call after init.
	 * Until a module provides one, {@link Chloride} answers with core's vanilla fallback.
	 */
	<T> void provide(Class<T> contract, T implementation);
}
