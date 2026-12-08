package no.chloride.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import org.jspecify.annotations.Nullable;

/**
 * Collects chunk rebuilds while a Chloride settings screen is open and orders exactly one when the player leaves them
 * (docs/03 kap. 7). Every {@code LevelExtractor.allChanged()} asked for while one of the screens is showing – by
 * vanilla's own options (Smooth Lighting, Biome Blend, Leaves ...), by core's geometry check or by Chloride's options –
 * is noted instead of run; the first screen change to something that is not a settings screen runs
 * {@link Chloride#rebuilds()}{@code .all()} once.
 */
public final class UiRebuilds {
	private static boolean pending;
	private static boolean flushing;
	private static int deferred;
	private static int flushes;

	private UiRebuilds() {
	}

	/** Render thread: should {@code allChanged} be held back right now? Notes it when so. */
	public static boolean deferAllChanged() {
		if (flushing || !(Minecraft.getInstance().gui.screen() instanceof SettingsScreen)) {
			return false;
		}
		pending = true;
		deferred++;
		return true;
	}

	/** A Chloride setting that changes built geometry was changed; rebuild when the screens are left. */
	public static void request() {
		pending = true;
	}

	/** Called after every {@code Gui.setScreen}: leaving the settings screens runs the collected rebuild. */
	public static void screenChanged(@Nullable Screen now) {
		if (pending && !(now instanceof SettingsScreen)) {
			flush();
		}
	}

	/** Runs the collected rebuild now (when a level is loaded). */
	public static void flush() {
		if (!pending) {
			return;
		}
		pending = false;
		if (Minecraft.getInstance().level == null) {
			return;
		}
		flushing = true;
		try {
			flushes++;
			ChlorideConfig.LOG.info("Chloride: settings changed – rebuilding chunks once ({} requests collected)", deferred);
			Chloride.rebuilds().all();
		} finally {
			flushing = false;
			deferred = 0;
		}
	}

	public static boolean pending() {
		return pending;
	}

	/** {@code allChanged} calls held back since the last flush (for tests). */
	public static int deferredCount() {
		return deferred;
	}

	/** Rebuilds ordered by the settings screens this session (for tests). */
	public static int flushCount() {
		return flushes;
	}
}
