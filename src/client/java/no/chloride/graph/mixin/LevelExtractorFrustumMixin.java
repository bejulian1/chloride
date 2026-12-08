package no.chloride.graph.mixin;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import no.chloride.graph.GraphHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla rebuilt {@code LevelRenderer.visibleSections} from its occlusion graph (docs/02 kap. 12: graph owns this target). */
@Mixin(LevelExtractor.class)
abstract class LevelExtractorFrustumMixin {
	@Inject(method = "applyFrustum", at = @At("TAIL"))
	private void chloride$graphVisibleListRebuilt(Frustum frustum, CallbackInfo ci) {
		GraphHooks.vanillaListChanged();
	}
}
