package no.chloride.gpu;

import no.chloride.config.ChlorideConfig;
import no.chloride.core.ChlorideModule;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleContext;
import no.chloride.core.ModuleId;
import no.chloride.core.TerrainDraw;
import org.jspecify.annotations.Nullable;

/**
 * Module A4 – how the terrain reaches the GPU. Phase 1: the persistent {@link DrawPlan} with face-bucket culling, on the
 * buffers vanilla already fills. Phase 2: the plan is patched instead of rebuilt, and the chunk upload runs on a time
 * budget ({@link UploadBudget}).
 */
public final class GpuModule implements ChlorideModule {
	public GpuModule() {
	}

	@Override
	public void init(ModuleContext ctx) {
		if (!MixinGate.mixinsApplied(ModuleId.GPU)) {
			// safe mode, a conflict, or the module is switched off: without its mixins the plan would miss re-sorted
			// index buffers, so vanilla keeps preparing its own draws
			ChlorideConfig.LOG.info("Chloride gpu: mixins not applied – vanilla prepares the terrain draws");
			return;
		}
		DrawPlan plan = new DrawPlan(ctx.slots(), ctx.features(), ctx.stats());
		ctx.sectionEvents().addListener(plan);
		ctx.frameHooks().addListener(plan);
		ctx.stats().addDebugSource(plan::appendDebug);
		UploadBudget budget = new UploadBudget(ctx.features(), ctx.stats());
		ctx.sectionEvents().addListener(budget);
		ctx.frameHooks().addListener(budget);
		ctx.stats().addDebugSource(budget::appendDebug);
		GpuHooks.install(plan, budget);
		ctx.provide(TerrainDraw.class, plan);
		// no word about the device here: it does not exist yet when the modules start
		ChlorideConfig.LOG.info("Chloride gpu: draw plan on vanilla's buffers ({})", BlockFormat28.ID);
	}

	/** The running upload budget, or null (safe mode, module off). For tests and the bench tool. */
	public static @Nullable UploadBudget uploadBudget() {
		return GpuHooks.uploadBudget();
	}

	/** The running draw plan, or null (safe mode, module off). For tests and the bench tool. */
	public static @Nullable DrawPlan plan() {
		return GpuHooks.plan();
	}
}
