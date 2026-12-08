package no.chloride.ui;

import net.minecraft.client.Options;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import no.chloride.config.ChlorideConfig;
import no.chloride.config.ChlorideConfig.Mode;

/** Quality... (docs/03 kap. 3.1): Better Grass first and full width – the most important choice on the screen. */
public class QualitySettingsScreen extends ChlorideOptionsScreen {
	public QualitySettingsScreen(Screen lastScreen) {
		super(lastScreen, Component.translatable("chloride.screen.quality"));
	}

	@Override
	protected void addRows() {
		Options o = options;
		full(setting(ChlorideOptions.choice("quality.betterGrass", ChlorideOptions::mode, c -> c.quality.betterGrass,
				(c, v) -> c.quality.betterGrass = v, true, Mode.OFF, Mode.FAST, Mode.FANCY)));
		row(setting(ChlorideOptions.bool("quality.betterSnow", c -> c.quality.betterSnow, (c, v) -> c.quality.betterSnow = v, true)),
				setting(ChlorideOptions.bool("quality.betterGrassDirtPath", c -> c.quality.betterGrassDirtPath,
						(c, v) -> c.quality.betterGrassDirtPath = v, true))
						.activeWhen(() -> ChlorideConfig.get().quality.betterGrass != Mode.OFF, null));
		row(vanilla("mipmap_levels", o.mipmapLevels()),
				setting(ChlorideOptions.choice("quality.mipmapType", ChlorideOptions::mipmapType, c -> c.quality.mipmapType,
						(c, v) -> c.quality.mipmapType = v, false, ChlorideConfig.MipmapType.values())));
		row(vanilla("texture_filtering", o.textureFiltering()),
				vanilla("anisotropy", o.maxAnisotropyBit())
						.activeWhen(() -> options.textureFiltering().get() == TextureFilteringMethod.ANISOTROPIC, "chloride.option.needs.anisotropic"));
		row(vanilla("biome_blend", o.biomeBlendRadius()),
				setting(ChlorideOptions.bool("quality.clearWater", c -> c.quality.clearWater, (c, v) -> c.quality.clearWater = v, true)));
		row(setting(ChlorideOptions.bool("quality.customColors", c -> c.quality.customColors, (c, v) -> c.quality.customColors = v, true)),
				setting(ChlorideOptions.choice("quality.connectedTextures", ChlorideOptions::mode, c -> c.quality.connectedTextures,
						(c, v) -> c.quality.connectedTextures = v, true, Mode.values())).unavailable());
	}
}
