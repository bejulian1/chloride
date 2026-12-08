package no.chloride.compat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import no.chloride.api.ShaderMenuProvider;

/** Bridge for Lightshade versions exposing the public static menu method without a Fabric menu entrypoint. */
public final class LightshadeMenu implements ShaderMenuProvider {
	private final Method openMenu;

	public LightshadeMenu(Class<?> client) throws NoSuchMethodException {
		openMenu = client.getMethod("openMenu", Screen.class);
		if (!Modifier.isStatic(openMenu.getModifiers()) || openMenu.getReturnType() != void.class) {
			throw new NoSuchMethodException("Expected public static void openMenu(Screen) on " + client.getName());
		}
	}

	@Override
	public Component name() {
		return Component.literal("Lightshade");
	}

	@Override
	public void open(Screen parent) {
		try {
			openMenu.invoke(null, parent);
		} catch (IllegalAccessException e) {
			throw new IllegalStateException("Cannot access Lightshade's menu", e);
		} catch (InvocationTargetException e) {
			if (e.getCause() instanceof Error error) {
				throw error;
			}
			throw new IllegalStateException("Lightshade could not open its menu", e.getCause());
		}
	}
}
