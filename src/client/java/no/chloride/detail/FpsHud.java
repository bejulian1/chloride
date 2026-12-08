package no.chloride.detail;

import java.util.Arrays;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.FrameHooks;
import no.chloride.core.FrameInfo;
import org.jspecify.annotations.Nullable;

/**
 * Show FPS: one quiet line in the top left corner – {@code 142 fps (1% lav: 98)} – without opening F3. Steps aside while
 * the debug screen shows anything (F3 has its own FPS line). The numbers are refreshed twice a second: frames per second
 * as vanilla counts them, and the 1 % low over the last two seconds (1000 / mean of the slowest 1 % of frame times,
 * the same definition as Chloride's bench tool).
 */
final class FpsHud implements HudElement, FrameHooks.Listener {
	static final int RING = 4096;
	private static final long WINDOW_NANOS = 2_000_000_000L;
	private static final long REFRESH_NANOS = 500_000_000L;
	static final int X = 2, Y = 2;
	private static final int COLOR = 0xFFE0E0E0;

	private final long[] durations = new long[RING];
	private final long[] stamps = new long[RING];
	private int head, size;
	private long lastFrame;
	private long nextRefresh;
	private @Nullable String text;
	private int lastFps = -1, lastLow = -1;
	private long[] scratch = new long[256];

	@Override
	public void frameStart(FrameInfo frame) {
		long t = frame.nanoTime;
		if (lastFrame != 0 && t > lastFrame) {
			durations[head] = t - lastFrame;
			stamps[head] = t;
			head = (head + 1) & (RING - 1);
			if (size < RING) {
				size++;
			}
		}
		lastFrame = t;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!Chloride.features().on(Feature.FPS_HUD)) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.getDebugOverlay().showDebugScreen()) {
			Details.count(Details.Hook.FPS_HUD_YIELD);
			return;
		}
		long now = System.nanoTime();
		if (text == null || now - nextRefresh >= 0) {
			nextRefresh = now + REFRESH_NANOS;
			lastFps = mc.getFps();
			lastLow = onePercentLow(now);
			text = format(lastFps, lastLow);
		}
		graphics.text(mc.font, text, X, Y, COLOR, true);
		Details.count(Details.Hook.FPS_HUD);
	}

	/** 1 % low FPS of the frames that started in the last two seconds, or -1 without frames. */
	int onePercentLow(long now) {
		int n = 0;
		for (int k = 0; k < size; k++) {
			int i = (head - 1 - k) & (RING - 1);
			if (now - stamps[i] > WINDOW_NANOS) {
				break;
			}
			if (n == scratch.length) {
				scratch = Arrays.copyOf(scratch, n * 2);
			}
			scratch[n++] = durations[i];
		}
		return onePercentLow(scratch, n);
	}

	/** 1000 / mean of the slowest 1 % (at least one frame) of {@code n} frame times in ns; -1 when n == 0. */
	static int onePercentLow(long[] frameNanos, int n) {
		if (n <= 0) {
			return -1;
		}
		long[] sorted = Arrays.copyOf(frameNanos, n);
		Arrays.sort(sorted);
		int slow = Math.max(1, n / 100);
		long sum = 0;
		for (int i = n - slow; i < n; i++) {
			sum += sorted[i];
		}
		double meanNanos = (double) sum / slow;
		return meanNanos <= 0 ? -1 : (int) Math.round(1e9 / meanNanos);
	}

	static String format(int fps, int low) {
		return low < 0 ? I18n.get("chloride.hud.fps", fps) : I18n.get("chloride.hud.fps_with_low", fps, low);
	}

	/** The line shown last, or null when the overlay has not been drawn yet. */
	@Nullable String lastText() {
		return text;
	}

	int lastFps() {
		return lastFps;
	}

	int lastLow() {
		return lastLow;
	}

	int frames() {
		return size;
	}
}
