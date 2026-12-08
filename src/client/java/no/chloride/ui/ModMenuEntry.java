package no.chloride.ui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;

/**
 * Mod Menu's config button for Chloride: opens the Video Settings screen, with Mod Menu's list as the screen that
 * Done returns to.
 *
 * <p>Optional by construction. The class is named only by the {@code "modmenu"} entrypoint in {@code fabric.mod.json},
 * and Fabric Loader instantiates that entrypoint only when Mod Menu asks for it, so without Mod Menu this class (and
 * Mod Menu's API types it uses) is never loaded. Mod Menu is a compile-only dependency and is not shipped in the jar.
 *
 * <p>The screen goes through {@link VanillaScreens#replace}, the same switch the Options menu uses: Chloride's screen
 * when the Video Settings feature is on, vanilla's own Video Settings screen in safe mode, with
 * {@code ui.replaceVanillaScreen} off, or when Chloride stepped aside for another renderer.
 */
public final class ModMenuEntry implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return ModMenuEntry::videoSettings;
	}

	/** The screen Mod Menu's config button opens; {@code parent} is the screen Done returns to. */
	public static Screen videoSettings(Screen parent) {
		Minecraft mc = Minecraft.getInstance();
		Screen screen = VanillaScreens.replace(new VideoSettingsScreen(parent, mc, mc.options));
		return screen != null ? screen : new VideoSettingsScreen(parent, mc, mc.options);
	}
}
