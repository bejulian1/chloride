package no.chloride.graph.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import no.chloride.graph.GraphHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla's search gives an uncompiled section the empty mesh when the chunk says the section is air
 * ({@code sectionMesh.compareAndSet(UNCOMPILED, EMPTY)} followed by {@code updateUploadTime()}), without
 * {@code setSectionMesh}. Chloride's graph has to learn of it – to it an uncompiled section is closed, an empty one open
 * (docs/02 kap. 12: graph owns {@code SectionOcclusionGraph.*}). Vanilla's behaviour is unchanged.
 */
@Mixin(SectionOcclusionGraph.class)
abstract class SectionOcclusionGraphMixin {
	@WrapOperation(method = "runUpdates", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;updateUploadTime()V"))
	private void chloride$graphMarkedEmpty(SectionRenderDispatcher.RenderSection section, Operation<Void> original) {
		original.call(section);
		GraphHooks.vanillaMarkedEmpty(section);
	}
}
