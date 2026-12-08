package no.chloride.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.gui.screens.Screen;

/** Render-thread menu dispatch. Fabric providers are registered by compat in discovery order. */
public final class ShaderMenus {
	private static final List<ShaderMenuProvider> providers = new ArrayList<>();
	private static final System.Logger LOG = System.getLogger("Chloride");

	private ShaderMenus() {
	}

	/** Registers a provider at the end of the list. Run the returned action to remove it. */
	public static Runnable register(ShaderMenuProvider provider) {
		providers.add(Objects.requireNonNull(provider));
		return () -> providers.remove(provider);
	}

	/** Whether the button has a provider left to try. */
	public static boolean available() {
		return !providers.isEmpty();
	}

	/** Tries each provider until one opens the menu. False requests the caller's information screen. */
	public static boolean open(Screen parent) {
		for (ShaderMenuProvider provider : List.copyOf(providers)) {
			try {
				provider.open(parent);
				return true;
			} catch (RuntimeException | LinkageError failure) {
				providers.remove(provider);
				LOG.log(System.Logger.Level.WARNING, "Chloride disabled shader menu provider " + provider.getClass().getName(), failure);
			}
		}
		return false;
	}
}
