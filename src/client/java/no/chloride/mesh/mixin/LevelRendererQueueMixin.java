package no.chloride.mesh.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.PrioritizeChunkUpdates;
import net.minecraft.client.renderer.LevelRenderer;
import no.chloride.mesh.BuildQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While Chloride's build queue runs, sections changed by the player are built at once on the render thread even with
 * Prioritize Chunk Updates on "None" (vanilla's "Player-affected" rule), so a placed or broken block never shows late.
 * Also tells the queue when vanilla cleared its visible list.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererQueueMixin {
	@ModifyExpressionValue(method = "compileSections", at = @At(value = "FIELD",
			target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;prioritizeChunkUpdates:Lnet/minecraft/client/PrioritizeChunkUpdates;"))
	private PrioritizeChunkUpdates chloride$playerChangesAtOnce(PrioritizeChunkUpdates option) {
		return BuildQueue.prioritize(option);
	}

	@Inject(method = "clearVisibleSections", at = @At("TAIL"))
	private void chloride$visibleListCleared(CallbackInfo ci) {
		BuildQueue.vanillaListChanged();
	}
}
