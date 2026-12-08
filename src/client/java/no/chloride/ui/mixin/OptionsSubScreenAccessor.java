package no.chloride.ui.mixin;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The screen vanilla's Video Settings would go back to, so Chloride's screen goes back to the same one. */
@Mixin(OptionsSubScreen.class)
public interface OptionsSubScreenAccessor {
	@Accessor("lastScreen")
	Screen chloride$lastScreen();
}
