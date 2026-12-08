package no.chloride.ui;

import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import no.chloride.config.ChlorideConfig;

/**
 * Animations... (docs/03 kap. 3.4): All ON / All OFF and the nine Chloride groups, plus vanilla's Particles. All ON/OFF
 * set the nine groups only; the buttons follow at once because every entry is kept in step with the config.
 */
public class AnimationSettingsScreen extends ChlorideOptionsScreen {
	public AnimationSettingsScreen(Screen lastScreen) {
		super(lastScreen, Component.translatable("chloride.screen.animations"));
	}

	@Override
	protected void addRows() {
		row(button("all_on", b -> setAll(true)), button("all_off", b -> setAll(false)));
		row(group("water", a -> a.water, (a, v) -> a.water = v), group("lava", a -> a.lava, (a, v) -> a.lava = v));
		row(group("fire", a -> a.fire, (a, v) -> a.fire = v), group("portal", a -> a.portal, (a, v) -> a.portal = v));
		row(group("otherTextures", a -> a.otherTextures, (a, v) -> a.otherTextures = v), group("smoke", a -> a.smoke, (a, v) -> a.smoke = v));
		row(group("rainSplash", a -> a.rainSplash, (a, v) -> a.rainSplash = v), group("explosions", a -> a.explosions, (a, v) -> a.explosions = v));
		row(group("particles", a -> a.particles, (a, v) -> a.particles = v), vanilla("particles", options.particles()));
	}

	private Entry group(String key, Function<ChlorideConfig.Animations, Boolean> get, BiConsumer<ChlorideConfig.Animations, Boolean> set) {
		return setting(ChlorideOptions.bool("animations." + key, c -> get.apply(c.animations), (c, v) -> set.accept(c.animations, v), false));
	}

	/** All ON / All OFF: the nine groups (not vanilla's Particles). */
	public static void setAll(boolean on) {
		ChlorideConfig.Animations a = ChlorideConfig.get().animations;
		a.water = on;
		a.lava = on;
		a.fire = on;
		a.portal = on;
		a.otherTextures = on;
		a.smoke = on;
		a.rainSplash = on;
		a.explosions = on;
		a.particles = on;
	}
}
