package no.chloride.ui;

import com.mojang.serialization.Codec;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import no.chloride.config.ChlorideConfig;

/**
 * The classic two-column Video Settings screen (docs/03 kap. 2), shown instead of vanilla's. Nine rows: vanilla options
 * on vanilla's widgets, Chloride's Smooth Light and Dynamic Lights, and the buttons to Shaders... and the five
 * sub-screens. Done/Esc saves both files, reloads textures when mipmaps or filtering changed (as vanilla's screen does)
 * and – through {@link UiRebuilds} – rebuilds the chunks once if anything that shapes them changed.
 */
public class ChlorideVideoSettingsScreen extends ChlorideOptionsScreen {
	private final int oldMipmaps;
	private final int oldAnisotropy;
	private final TextureFilteringMethod oldFiltering;
	private final ChlorideConfig.MipmapType oldMipmapType;

	public ChlorideVideoSettingsScreen(Screen lastScreen) {
		super(lastScreen, Component.translatable("chloride.screen.video"));
		Options o = Minecraft.getInstance().options;
		Minecraft.getInstance().getGpuWarnlistManager().resetWarnings();
		this.oldMipmaps = o.mipmapLevels().get();
		this.oldAnisotropy = o.maxAnisotropyBit().get();
		this.oldFiltering = o.textureFiltering().get();
		this.oldMipmapType = ChlorideConfig.get().quality.mipmapType;
	}

	@Override
	protected void addRows() {
		Options o = options;
		row(vanilla("graphics", o.graphicsPreset()), vanilla("render_distance", o.renderDistance()));
		row(vanilla("smooth_lighting", o.ambientOcclusion()), derived("max_framerate", maxFramerate(o), () -> framerateStep(o)));
		row(setting(ChlorideOptions.slider("lighting.smoothLightingLevel", 0, 100, ChlorideOptions::percent,
						c -> c.lighting.smoothLightingLevel, (c, v) -> c.lighting.smoothLightingLevel = v, true))
						.activeWhen(() -> options.ambientOcclusion().get(), null),
				vanilla("view_bobbing", o.bobView()));
		row(vanilla("gui_scale", o.guiScale()), vanilla("entity_shadows", o.entityShadows()));
		row(vanilla("brightness", o.gamma()), vanilla("attack_indicator", o.attackIndicator()));
		row(setting(ChlorideOptions.choice("lighting.dynamicLights", ChlorideOptions::mode, c -> c.lighting.dynamicLights,
						(c, v) -> c.lighting.dynamicLights = v, true, ChlorideConfig.Mode.values())).unavailable(),
				derived("dynamic_fov", fovEffects(o), () -> o.fovEffectScale().get()));
		row(button("shaders", b -> Shaders.open(this)).tooltip(Shaders::tooltip), button("quality", open(QualitySettingsScreen::new)));
		row(button("details", open(DetailSettingsScreen::new)), button("performance", open(PerformanceSettingsScreen::new)));
		row(button("animations", open(AnimationSettingsScreen::new)), button("other", open(OtherSettingsScreen::new)));
	}

	/** Max Framerate: VSync, 10, 20 ... 250, Unlimited (docs/03 kap. 2). Position 0 is VSync, 26 is Unlimited (260). */
	static OptionInstance<Integer> maxFramerate(Options o) {
		return new OptionInstance<>("options.framerateLimit", OptionInstance.noTooltip(), (cap, v) -> {
			if (v <= 0) {
				return Options.genericValueLabel(cap, Component.translatable("chloride.value.vsync"));
			}
			if (v >= 26) {
				return Options.genericValueLabel(cap, Component.translatable("options.framerateLimit.max"));
			}
			return Options.genericValueLabel(cap, Component.translatable("options.framerate", v * 10));
		}, new OptionInstance.IntRange(0, 26), framerateStep(o), v -> {
			if (v <= 0) {
				o.enableVsync().set(true);
				o.framerateLimit().set(260);
			} else {
				o.enableVsync().set(false);
				o.framerateLimit().set(Math.min(26, v) * 10);
			}
		});
	}

	static int framerateStep(Options o) {
		return o.enableVsync().get() ? 0 : Math.max(1, Math.min(26, o.framerateLimit().get() / 10));
	}

	/** FOV Effects: ON = 100 %, OFF = 0 %; another value from options.txt is shown as a percentage, the next click is OFF. */
	static OptionInstance<Double> fovEffects(Options o) {
		return new OptionInstance<>("options.fovEffectScale", OptionInstance.noTooltip(), (cap, v) -> {
			// a cycle button: the value only, the button puts the name in front
			if (v >= 1.0) {
				return ChlorideOptions.onOff(true);
			}
			if (v <= 0.0) {
				return ChlorideOptions.onOff(false);
			}
			return ChlorideOptions.percent((int) Math.round(v * 100));
		}, new OptionInstance.Enum<>(List.of(0.0, 1.0), Codec.DOUBLE), o.fovEffectScale().get(), v -> o.fovEffectScale().set(v));
	}

	@Override
	protected void beforeLeaving() {
		if (options.mipmapLevels().get() != oldMipmaps || options.maxAnisotropyBit().get() != oldAnisotropy
				|| options.textureFiltering().get() != oldFiltering || ChlorideConfig.get().quality.mipmapType != oldMipmapType) {
			minecraft.updateMaxMipLevel(options.mipmapLevels().get());
			minecraft.delayTextureReload();
		}
		minecraft.getWindow().changeFullscreenVideoMode();
	}
}
