package no.chloride.compat;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import no.chloride.ChlorideMod;
import no.chloride.api.ShaderMenuProvider;
import no.chloride.api.ShaderMenus;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.ChlorideModule;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleContext;
import no.chloride.core.Stats;

/** Phase 1 keeps vanilla section visibility, region lighting, region copies and the Fabric model path available. */
public final class CompatModule implements ChlorideModule {
	private boolean noticeShown;

	@Override
	public void init(ModuleContext ctx) {
		FabricLoader loader = FabricLoader.getInstance();
		List<String> installed = new ArrayList<>();
		for (ChlorideMod.Companion companion : ChlorideMod.Companion.values()) {
			record(ctx.stats(), installed, companion.modId, companion.displayName,
					ChlorideMod.companionVersion(companion).orElse(null));
		}
		record(ctx.stats(), installed, "claude_flora", "Flora", loader.getModContainer("claude_flora")
				.map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse(null));
		String status = "Chloride compat: " + (installed.isEmpty() ? "–" : String.join(", ", installed));
		ctx.stats().addDebugSource(lines -> lines.add(status));
		ChlorideConfig.LOG.info("{}", status);

		String conflict = MixinGate.conflict();
		if (conflict != null) {
			// Core already vetoed every feature. Fabric's event also runs when our own mixins are disabled.
			ClientTickEvents.END_CLIENT_TICK.register(client -> showNotice(client, conflict));
			return;
		}
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> registerMenus(loader));
	}

	private static void record(Stats stats, List<String> installed, String id, String name, String version) {
		var presence = stats.counter("compat.loaded." + id);
		if (version != null) {
			installed.add(name + " " + version);
			presence.increment();
		}
	}

	private void showNotice(Minecraft client, String conflict) {
		if (noticeShown || !(client.gui.screen() instanceof TitleScreen parent)) {
			return;
		}
		noticeShown = true;
		String language = client.getLanguageManager().getSelected();
		boolean norwegian = language.equals("no_no") || language.equals("nn_no");
		String message = norwegian
				? "Chloride er slått av fordi en annen renderer er installert: %s. Fjern én av dem fra mods-mappa og start spillet på nytt."
				: "Chloride is disabled because another renderer is installed: %s. Remove one of them from your mods folder and restart.";
		client.gui.setScreen(new AlertScreen(() -> client.gui.setScreen(parent), Component.literal("Chloride"),
				Component.literal(message.formatted(conflict))));
	}

	private static void registerMenus(FabricLoader loader) {
		for (EntrypointContainer<ShaderMenuProvider> entry : loader.getEntrypointContainers("chloride:shader_menu", ShaderMenuProvider.class)) {
			try {
				ShaderMenus.register(entry.getEntrypoint());
			} catch (RuntimeException | LinkageError failure) {
				ChlorideConfig.LOG.warn("Chloride: cannot load the shader menu from {}", entry.getProvider().getMetadata().getId(), failure);
			}
		}
		if (loader.isModLoaded("lightshade")) {
			try {
				Class<?> client = Class.forName("no.julian.lightshade.LightshadeClient", false, CompatModule.class.getClassLoader());
				ShaderMenus.register(new LightshadeMenu(client));
			} catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
				ChlorideConfig.LOG.warn("Chloride: Lightshade's optional menu bridge is unavailable", failure);
			}
		}
	}
}
