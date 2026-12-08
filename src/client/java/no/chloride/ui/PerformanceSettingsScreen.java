package no.chloride.ui;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import no.chloride.config.ChlorideConfig;

/** Performance... (docs/03 kap. 3.3), with Safe Mode full width at the top where it is easy to find. */
public class PerformanceSettingsScreen extends ChlorideOptionsScreen {
	public PerformanceSettingsScreen(Screen lastScreen) {
		super(lastScreen, Component.translatable("chloride.screen.performance"));
	}

	@Override
	protected void addRows() {
		full(setting(ChlorideOptions.bool("safeMode", c -> c.safeMode, (c, v) -> c.safeMode = v, true)));
		row(setting(ChlorideOptions.slider("performance.chunkBuilderThreads", 0, 32,
						v -> v == 0 ? Component.translatable("chloride.value.auto_threads", autoThreads())
								: Component.literal(Integer.toString(v)),
						c -> c.performance.chunkBuilderThreads, (c, v) -> c.performance.chunkBuilderThreads = v, false)),
				vanilla("chunk_builder", options.prioritizeChunkUpdates()));
		row(perf("performance.smartAnimations", true), perf("performance.chunkCulling", false));
		row(perf("performance.fogCulling", false), perf("performance.faceCulling", false));
		row(perf("performance.compactBuffers", true), perf("performance.smoothWorld", false));
		row(perf("performance.smoothFps", false),
				setting(ChlorideOptions.slider("performance.maxUploadsPerFrame", 1, 64, v -> Component.literal(Integer.toString(v)),
						c -> c.performance.maxUploadsPerFrame, (c, v) -> c.performance.maxUploadsPerFrame = v, false))
						.activeWhen(() -> ChlorideConfig.get().performance.smoothFps, "chloride.option.needs.smooth_fps"));
	}

	private Entry perf(String path, boolean geometry) {
		java.util.function.Function<ChlorideConfig, Boolean> get;
		java.util.function.BiConsumer<ChlorideConfig, Boolean> set;
		switch (path) {
			case "performance.smartAnimations" -> { get = c -> c.performance.smartAnimations; set = (c, v) -> c.performance.smartAnimations = v; }
			case "performance.chunkCulling" -> { get = c -> c.performance.chunkCulling; set = (c, v) -> c.performance.chunkCulling = v; }
			case "performance.fogCulling" -> { get = c -> c.performance.fogCulling; set = (c, v) -> c.performance.fogCulling = v; }
			case "performance.faceCulling" -> { get = c -> c.performance.faceCulling; set = (c, v) -> c.performance.faceCulling = v; }
			case "performance.compactBuffers" -> { get = c -> c.performance.compactBuffers; set = (c, v) -> c.performance.compactBuffers = v; }
			case "performance.smoothWorld" -> { get = c -> c.performance.smoothWorld; set = (c, v) -> c.performance.smoothWorld = v; }
			case "performance.smoothFps" -> { get = c -> c.performance.smoothFps; set = (c, v) -> c.performance.smoothFps = v; }
			default -> throw new IllegalArgumentException(path);
		}
		return setting(ChlorideOptions.bool(path, get, set, geometry));
	}

	/** What Auto resolves to (same rule as {@code ChlorideConfig.chunkBuilderThreadsResolved()}). */
	private static int autoThreads() {
		return Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors() / 2));
	}
}
