package no.chloride.ui;

import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import no.chloride.config.ChlorideConfig;
import org.jspecify.annotations.Nullable;

/** Other... (docs/03 kap. 3.5): FPS, autosave, fullscreen, weather, the menu switch and Reset. */
public class OtherSettingsScreen extends ChlorideOptionsScreen {
	static final List<Integer> AUTOSAVE_STEPS = List.of(30, 60, 120, 300, 600, 900, 1800);

	public OtherSettingsScreen(Screen lastScreen) {
		super(lastScreen, Component.translatable("chloride.screen.other"));
	}

	@Override
	protected void addRows() {
		Options o = options;
		row(setting(ChlorideOptions.bool("other.showFps", c -> c.other.showFps, (c, v) -> c.other.showFps = v, false)),
				setting(ChlorideOptions.steps("other.autosaveSeconds", AUTOSAVE_STEPS, ChlorideOptions::duration,
						c -> c.other.autosaveSeconds, (c, v) -> c.other.autosaveSeconds = v)));
		row(vanilla("fullscreen", o.fullscreen()), vanilla("fullscreen_resolution", fullscreenResolution(minecraft.getWindow())));
		row(vanilla("vsync", o.enableVsync()),
				setting(ChlorideOptions.bool("other.weather", c -> c.other.weather, (c, v) -> c.other.weather = v, false)));
		row(setting(ChlorideOptions.bool("other.debugProfiler", c -> c.other.debugProfiler, (c, v) -> c.other.debugProfiler = v, false)),
				setting(ChlorideOptions.bool("ui.showTooltips", c -> c.ui.showTooltips, (c, v) -> c.ui.showTooltips = v, false)));
		row(setting(ChlorideOptions.bool("ui.replaceVanillaScreen", c -> c.ui.replaceVanillaScreen, (c, v) -> c.ui.replaceVanillaScreen = v, false)),
				button("vanilla_screen", b -> {
					ChlorideConfig.save();
					VanillaScreens.openVanilla(this);
				}));
		full(button("reset", b -> minecraft.gui.setScreen(new ResetConfirmScreen(this))));
	}

	/** Vanilla's exclusive-fullscreen video mode slider: Current, then every mode of the monitor the window is on. */
	static OptionInstance<Integer> fullscreenResolution(Window window) {
		@Nullable Monitor monitor = window.findBestMonitor();
		int initial = monitor == null ? -1 : window.getPreferredFullscreenVideoMode().map(monitor::indexOfMode).orElse(-1);
		return new OptionInstance<>("options.fullscreen.exclusive.mode", OptionInstance.noTooltip(), (cap, v) -> {
			if (monitor == null) {
				return Component.translatable("options.fullscreen.unavailable");
			}
			if (v == -1) {
				return Options.genericValueLabel(cap, Component.translatable("options.fullscreen.current"));
			}
			VideoMode m = monitor.mode(v);
			return Options.genericValueLabel(cap, Component.translatable("options.fullscreen.entry", m.getWidth(), m.getHeight(),
					m.refreshRateLabel(), m.getRedBits() + m.getGreenBits() + m.getBlueBits()));
		}, new OptionInstance.IntRange(-1, monitor != null ? monitor.modeCount() - 1 : -1), initial, v -> {
			if (monitor != null) {
				window.setPreferredFullscreenVideoMode(v == -1 ? Optional.empty() : Optional.of(monitor.mode(v)));
			}
		});
	}

	@Override
	protected void beforeLeaving() {
		minecraft.getWindow().changeFullscreenVideoMode();
	}

	/** "Reset Video Settings?" – Chloride's settings only; options.txt is kept (the message says so). */
	public static final class ResetConfirmScreen extends ConfirmScreen implements SettingsScreen {
		public ResetConfirmScreen(Screen back) {
			super(yes -> {
				if (yes) {
					ChlorideConfig.resetToDefaults();
					UiRebuilds.request();
					ChlorideConfig.LOG.info("Chloride: video settings reset to the defaults");
				}
				Minecraft.getInstance().gui.setScreen(back);
			}, Component.translatable("chloride.reset.title"), Component.translatable("chloride.reset.message"));
		}
	}
}
