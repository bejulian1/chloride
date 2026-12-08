package no.chloride.graph;

import no.chloride.config.ChlorideConfig;
import no.chloride.core.ChlorideModule;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleContext;
import no.chloride.core.ModuleId;
import no.chloride.core.Visibility;
import org.jspecify.annotations.Nullable;

/**
 * A2 – graph: provides {@link Visibility} ({@link BfsVisibility}), listens to section events and adds its line
 * to F3 / {@code Chloride.stats()}. Without its hooks (safe mode at start-up, a renderer conflict) it provides nothing,
 * so core's vanilla mirror stays in place and nothing of graph runs.
 */
public final class GraphModule implements ChlorideModule {
	private static volatile @Nullable BfsVisibility active;

	/** The running engine, or null when graph did not install one (safe mode, conflict, module off). For tests and F3. */
	public static @Nullable BfsVisibility active() {
		return active;
	}

	@Override
	public void init(ModuleContext ctx) {
		if (!MixinGate.mixinsApplied(ModuleId.GRAPH)) {
			ChlorideConfig.LOG.info("Chloride graph: hooks not applied (safe mode or conflict) – vanilla visibility stays");
			return;
		}
		BfsVisibility visibility = new BfsVisibility(ctx.features(), ctx.slots(), ctx.stats());
		ctx.sectionEvents().addListener(visibility);
		ctx.stats().addDebugSource(visibility::appendDebug);
		ctx.provide(Visibility.class, visibility);
		GraphHooks.install(visibility);
		active = visibility;
	}
}
