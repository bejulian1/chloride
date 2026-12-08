package no.chloride.graph.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.extract.LevelExtractor;
import no.chloride.graph.GraphHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * {@code extractVisibleBlockEntities} walks every visible section each frame to find the few with block entities. The
 * list it walks is replaced by graph's cached list of exactly those sections (same order, vanilla's loop body untouched);
 * vanilla's own list comes back whenever graph is not in charge.
 */
@Mixin(LevelExtractor.class)
abstract class LevelExtractorBlockEntitiesMixin {
	@ModifyExpressionValue(method = "extractVisibleBlockEntities", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> chloride$graphBlockEntitySections(
			ObjectArrayList<SectionRenderDispatcher.RenderSection> all) {
		return GraphHooks.blockEntitySections(all);
	}
}
