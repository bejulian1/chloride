package no.chloride.graph.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import no.chloride.graph.GraphHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every change of {@code visibleSections} starts with {@code clearVisibleSections} (applyFrustum, new view area, level
 * reset). Catches the paths that do not go through {@code applyFrustum}. Not {@code render} – that one belongs to core.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererVisibleMixin {
	@Inject(method = "clearVisibleSections", at = @At("TAIL"))
	private void chloride$graphVisibleListCleared(CallbackInfo ci) {
		GraphHooks.vanillaListChanged();
	}
}
