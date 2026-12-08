package no.chloride.ui;

import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import no.chloride.config.ChlorideConfig;

/** Details... (docs/03 kap. 3.2): clouds, sky, fog and the small things. */
public class DetailSettingsScreen extends ChlorideOptionsScreen {
	public DetailSettingsScreen(Screen lastScreen) {
		super(lastScreen, Component.translatable("chloride.screen.details"));
	}

	@Override
	protected void addRows() {
		Options o = options;
		row(vanilla("clouds", o.cloudStatus()),
				setting(ChlorideOptions.slider("details.cloudHeightOffset", -64, 128, ChlorideOptions::signedBlocks,
						c -> c.details.cloudHeightOffset, (c, v) -> c.details.cloudHeightOffset = v, false)));
		row(vanilla("cloud_range", o.cloudRange()), vanilla("leaves", o.cutoutLeaves()));
		row(setting(ChlorideOptions.bool("details.sky", c -> c.details.sky, (c, v) -> c.details.sky = v, false)),
				setting(ChlorideOptions.bool("details.stars", c -> c.details.stars, (c, v) -> c.details.stars = v, false)));
		row(setting(ChlorideOptions.bool("details.sunMoon", c -> c.details.sunMoon, (c, v) -> c.details.sunMoon = v, false)),
				setting(ChlorideOptions.bool("details.fog", c -> c.details.fog, (c, v) -> c.details.fog = v, false)));
		row(setting(ChlorideOptions.slider("details.fogStart", 10, 100, ChlorideOptions::percent,
						c -> c.details.fogStart, (c, v) -> c.details.fogStart = v, false))
						.activeWhen(() -> ChlorideConfig.get().details.fog, null),
				vanilla("vignette", o.vignette()));
		row(setting(ChlorideOptions.bool("details.heldItemTooltips", c -> c.details.heldItemTooltips, (c, v) -> c.details.heldItemTooltips = v, false)),
				setting(ChlorideOptions.choice("details.droppedItems", ChlorideOptions::quality2, c -> c.details.droppedItems,
						(c, v) -> c.details.droppedItems = v, false, ChlorideConfig.Quality2.values())));
		row(setting(ChlorideOptions.bool("details.showCapes", c -> c.details.showCapes, (c, v) -> c.details.showCapes = v, false)),
				setting(ChlorideOptions.bool("details.swampColors", c -> c.details.swampColors, (c, v) -> c.details.swampColors = v, true)));
		row(vanilla("entity_distance", o.entityDistanceScaling()), vanilla("chunk_fade", o.chunkSectionFadeInTime()));
		row(vanilla("weather_radius", o.weatherRadius()), vanilla("improved_transparency", o.improvedTransparency()));
	}
}
