package no.chloride.mesh.mixin;

import net.minecraft.client.SectionUpdateTracker;
import no.chloride.mesh.BuildQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every dirty mark vanilla makes (block changes, light, chunk loads, F3+A of one section) reaches the build queue. */
@Mixin(SectionUpdateTracker.class)
abstract class SectionUpdateTrackerMixin {
	@Inject(method = "setDirty", at = @At("TAIL"))
	private void chloride$dirtied(int sectionX, int sectionY, int sectionZ, boolean playerChanged, CallbackInfo ci) {
		BuildQueue.dirtied(sectionX, sectionY, sectionZ, playerChanged);
	}
}
