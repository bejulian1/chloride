package no.chloride.mesh;

import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.ChlorideModule;
import no.chloride.core.FrameHooks;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleContext;
import no.chloride.core.ModuleId;
import no.chloride.core.Rebuilds;
import no.chloride.core.SectionEvents;
import no.chloride.core.SectionMesher;
import org.jspecify.annotations.Nullable;

/**
 * The mesh module (A3): Chloride's own chunk mesher. It builds a section from a flat snapshot of its surroundings
 * instead of asking the world block by block, blends biome colours with sliding sums, lights plain vanilla models
 * itself and leaves every other model to the installed renderer, so mod models look exactly as before. Better Grass
 * and Better Snow live here too, because they are decided while a block is drawn.
 *
 * <p>Since phase 2 the module also owns the build queue ({@link BuildQueue}): which dirty sections are handed to the
 * builder threads each frame, in which order, and how many threads build them. It provides {@link Rebuilds}.
 *
 * <p>Without the module (or with the mesher switched off, vetoed or in safe mode) vanilla builds every section.
 */
public final class MeshModule implements ChlorideModule {
	private static volatile int epoch;
	private static volatile boolean forceVanilla;
	private static volatile int tableLoads;
	private static volatile int tableProblems;

	/** Counts up whenever something the builder threads remember (models, sprites, tags, rule tables) may have changed. */
	public static int epoch() {
		return epoch;
	}

	private static synchronized void bump() {
		epoch++;
	}

	/**
	 * For tests and measurements: while on, every section is built by vanilla even though the mesher is enabled, so
	 * the two can be compared in one session. Sections already built stay as they are until they are rebuilt.
	 */
	public static void setForceVanilla(boolean on) {
		forceVanilla = on;
	}

	public static boolean forceVanilla() {
		return forceVanilla;
	}

	/**
	 * For tests and measurements: while on, vanilla's own per-frame pass over the visible sections decides what is
	 * built (Chloride's build queue stands aside). Builder threads, task order and the mesher are not affected.
	 */
	public static void setVanillaQueue(boolean on) {
		BuildQueue.setVanillaLoop(on);
	}

	/** How often the Better Grass / Better Snow tables were read from the loaded resource packs. */
	public static int tableLoads() {
		return tableLoads;
	}

	/** Warnings logged while reading those tables (a broken table file in a resource pack). */
	public static int tableProblems() {
		return tableProblems;
	}

	@Override
	public void init(ModuleContext ctx) {
		ctx.provide(SectionMesher.class, new ChlorideMesher(ctx.features(), ctx.stats()));
		BuildQueue queue = BuildQueue.create(ctx.features(), ctx.stats(), ctx.slots());
		ctx.sectionEvents().addListener(queue);
		if (MixinGate.mixinsApplied(ModuleId.MESH)) {
			// without the hooks (safe mode at start, module switched off) core's vanilla fallback stays in place
			ctx.provide(Rebuilds.class, new MeshRebuilds());
		}
		// At start-up the resource manager does not exist yet: the built-in tables apply until the first reload.
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft != null && minecraft.getResourceManager() != null) {
			reloadTables(minecraft.getResourceManager());
		}
		ctx.frameHooks().addListener(new FrameHooks.Listener() {
			@Override
			public void resourcesReloaded() {
				reloadTables(Minecraft.getInstance().getResourceManager());
				bump();
			}
		});
		ctx.sectionEvents().addListener(new SectionEvents.Listener() {
			@Override
			public void onLevelChanged(@Nullable ClientLevel level) {
				bump();
			}
		});
		ctx.stats().addDebugSource(lines -> {
			Map<String, Long> stats = Chloride.stats().snapshot();
			long sections = stats.getOrDefault("mesh.sections", 0L);
			if (sections > 0) {
				long blocks = Math.max(1L, stats.getOrDefault("mesh.blocks", 0L));
				lines.add(String.format("Mesh: %d sections, %d µs median, %.2f%% blocks via renderer API, %d left to vanilla", sections,
						Chloride.stats().timer("mesh.nanos").median() / 1000L, 100.0 * stats.getOrDefault("mesh.fallback.blocks", 0L) / blocks,
						stats.getOrDefault("mesh.fallback.sections", 0L)));
			}
			queue.debugLine(lines);
		});
	}

	private static void reloadTables(@Nullable ResourceManager resources) {
		if (resources == null) {
			return;
		}
		try {
			tableProblems += BetterGrass.reload(resources) + BetterSnow.reload(resources);
			tableLoads++;
		} catch (RuntimeException e) {
			tableProblems++;
			ChlorideConfig.LOG.warn("[Chloride mesh] could not load the Better Grass / Better Snow tables, using the built-in ones", e);
		}
	}
}
