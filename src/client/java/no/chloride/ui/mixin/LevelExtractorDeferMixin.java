package no.chloride.ui.mixin;

import net.minecraft.client.renderer.extract.LevelExtractor;
import no.chloride.ui.UiRebuilds;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a Chloride settings screen is showing, full chunk rebuilds are collected and run once when the screens are left
 * ({@link UiRebuilds}) – clicking Biome Blend through seven steps builds the world once, not seven times.
 */
@Mixin(LevelExtractor.class)
abstract class LevelExtractorDeferMixin {
	@Inject(method = "allChanged", at = @At("HEAD"), cancellable = true)
	private void chloride$deferWhileInSettings(CallbackInfo ci) {
		if (UiRebuilds.deferAllChanged()) {
			ci.cancel();
		}
	}
}
