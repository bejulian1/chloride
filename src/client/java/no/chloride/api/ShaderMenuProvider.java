package no.chloride.api;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Fabric entrypoint {@code "chloride:shader_menu"}: what the Shaders... button opens. */
public interface ShaderMenuProvider {
	Component name();

	void open(Screen parent);
}
