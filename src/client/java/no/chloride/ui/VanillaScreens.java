package no.chloride.ui;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.ui.mixin.OptionsSubScreenAccessor;
import org.jspecify.annotations.Nullable;

/**
 * Swaps vanilla's Video Settings screen for Chloride's (docs/03 kap. 7). Called by {@code GuiMixin} for every screen
 * that is set. A vanilla screen that was let through once – because the switch {@code ui.replaceVanillaScreen} was off,
 * or because the player asked for it with "Vanilla Video Settings..." – stays vanilla when it is shown again (for
 * example after its own GPU warning).
 */
public final class VanillaScreens {
	private static final Set<Screen> KEEP = Collections.newSetFromMap(new WeakHashMap<>());

	private VanillaScreens() {
	}

	/** The screen to show instead of {@code screen}. */
	public static @Nullable Screen replace(@Nullable Screen screen) {
		if (screen == null || screen.getClass() != VideoSettingsScreen.class || KEEP.contains(screen)) {
			return screen;
		}
		boolean on;
		try {
			on = Chloride.features().on(Feature.VIDEO_SCREEN);
		} catch (Throwable t) {
			on = false;
		}
		if (!on) {
			KEEP.add(screen);
			return screen;
		}
		try {
			Screen parent = ((OptionsSubScreenAccessor) screen).chloride$lastScreen();
			return new ChlorideVideoSettingsScreen(parent);
		} catch (Throwable t) {
			Chloride.features().fail(Feature.VIDEO_SCREEN, t);
			KEEP.add(screen);
			return screen;
		}
	}

	/** Opens vanilla's own Video Settings screen past the swap; its Done comes back to {@code parent}. */
	public static void openVanilla(Screen parent) {
		Minecraft mc = Minecraft.getInstance();
		VideoSettingsScreen vanilla = new VideoSettingsScreen(parent, mc, mc.options);
		KEEP.add(vanilla);
		mc.gui.setScreen(vanilla);
	}
}
