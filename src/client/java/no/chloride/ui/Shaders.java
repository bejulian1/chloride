package no.chloride.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import no.chloride.api.ShaderMenus;

/**
 * The Shaders... button (docs/03 kap. 4): the API's {@link ShaderMenus} opens the shader loader's menu (Lightshade, or
 * any {@code chloride:shader_menu} provider compat registered) with the Chloride screen as parent, so its Done comes
 * back here. With no shader loader the button opens a friendly info screen instead.
 */
public final class Shaders {
	private Shaders() {
	}

	/** Opens the shader loader's menu with {@code parent} as its parent, or the info screen. */
	public static void open(Screen parent) {
		if (!ShaderMenus.open(parent)) {
			Minecraft.getInstance().gui.setScreen(new InfoScreen(parent));
		}
	}

	/** A shader loader has registered a menu. */
	public static boolean available() {
		return ShaderMenus.available();
	}

	/** Tooltip of the button: what it opens, or the same text as the info screen. */
	public static Component tooltip() {
		return available() ? Component.translatable("chloride.button.shaders.tooltip") : Component.translatable("chloride.shaders.missing.message");
	}

	/** "No shader loader installed" with Done, back to the screen that opened it (Esc too). */
	public static final class InfoScreen extends AlertScreen implements SettingsScreen {
		private final Screen parent;

		public InfoScreen(Screen parent) {
			super(() -> Minecraft.getInstance().gui.setScreen(parent), Component.translatable("chloride.shaders.missing.title"),
					Component.translatable("chloride.shaders.missing.message"), CommonComponents.GUI_DONE, true);
			this.parent = parent;
		}

		public Screen parent() {
			return parent;
		}

		@Override
		public void onClose() {
			minecraft.gui.setScreen(parent);
		}
	}
}
