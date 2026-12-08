package no.chloride.ui;

import no.chloride.config.ChlorideConfig;
import no.chloride.core.ChlorideModule;
import no.chloride.core.FrameHooks;
import no.chloride.core.ModuleContext;

/**
 * Module {@code ui}: the classic two-column Video Settings screen and its five sub-screens (docs/03). The screens are
 * hooked in by {@code chloride.ui.mixins.json} (applied in safe mode too, so safe mode can be switched off again), as is
 * the renderer line on the F3 screen ({@link F3Renderer}); this entry class only makes sure collected rebuilds never get
 * stuck.
 */
public final class UiModule implements ChlorideModule {
	@Override
	public void init(ModuleContext ctx) {
		ctx.frameHooks().addListener(new FrameHooks.Listener() {
			@Override
			public void clientTick() {
				// normally run by the screen change itself; this is only the safety net
				if (UiRebuilds.pending() && !(net.minecraft.client.Minecraft.getInstance().gui.screen() instanceof SettingsScreen)) {
					UiRebuilds.flush();
				}
			}
		});
		ChlorideConfig.LOG.info("Chloride: ui ready (Video Settings screen {})",
				ChlorideConfig.get().ui.replaceVanillaScreen ? "replaces vanilla's" : "switched off – vanilla's screen opens");
	}
}
