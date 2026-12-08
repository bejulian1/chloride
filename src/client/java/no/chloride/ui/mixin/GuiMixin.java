package no.chloride.ui.mixin;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import no.chloride.ui.UiRebuilds;
import no.chloride.ui.VanillaScreens;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The one place screens are set: a vanilla {@code VideoSettingsScreen} becomes {@code ChlorideVideoSettingsScreen} with
 * the same parent, and leaving Chloride's settings screens runs the rebuild they collected.
 */
@Mixin(Gui.class)
abstract class GuiMixin {
	@ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
	private @Nullable Screen chloride$swapVideoSettings(@Nullable Screen screen) {
		return VanillaScreens.replace(screen);
	}

	@Inject(method = "setScreen", at = @At("RETURN"))
	private void chloride$afterSetScreen(@Nullable Screen screen, CallbackInfo ci) {
		UiRebuilds.screenChanged(((Gui) (Object) this).screen());
	}
}
