package no.chloride.core;

/**
 * Entry point of one module ({@code no.chloride.<id>.<Name>Module}, public, with a public no-argument constructor).
 * Loaded by name from {@code ChlorideMod}; see {@link ModuleId}.
 */
public interface ChlorideModule {
	/**
	 * Render thread, once, from {@code ChlorideMod.onInitializeClient}, in the order compat, gpu, mesh, graph, anim,
	 * detail, ui. Register services with {@link ModuleContext#provide} and listeners here. An exception is logged, the
	 * module's features are vetoed for the session and core's vanilla fallbacks stay in place.
	 */
	@RenderThread
	void init(ModuleContext ctx);
}
