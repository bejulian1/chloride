package no.chloride.core.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.server.packs.resources.ResourceManager;
import no.chloride.core.impl.CoreRuntime;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@code onAllChanged} (F3+A and everything that calls it), {@code onLevelChanged}, {@code resourcesReloaded}. */
@Mixin(LevelExtractor.class)
abstract class LevelExtractorMixin {
	@Inject(method = "allChanged", at = @At("TAIL"))
	private void chloride$allChanged(CallbackInfo ci) {
		CoreRuntime.SECTIONS.allChanged();
	}

	@Inject(method = "setLevel", at = @At("TAIL"))
	private void chloride$levelChanged(@Nullable ClientLevel level, CallbackInfo ci) {
		CoreRuntime.levelChanged(level);
	}

	@Inject(method = "onResourceManagerReload", at = @At("TAIL"))
	private void chloride$resourcesReloaded(ResourceManager resourceManager, CallbackInfo ci) {
		CoreRuntime.resourcesReloaded();
	}
}
