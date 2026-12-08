package no.chloride.mesh.mixin;

import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import no.chloride.mesh.BuildQueue;
import no.chloride.mesh.MeshHost;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The mesher's host: when Chloride's own mesher is on, a section is built by it instead of by vanilla's loop. When
 * the mesher declines (returns nothing), vanilla's loop runs untouched, so the worst case is always vanilla.
 */
@Mixin(SectionCompiler.class)
abstract class SectionCompilerMixin {
	@Shadow
	@Final
	private boolean ambientOcclusion;
	@Shadow
	@Final
	private boolean cutoutLeaves;
	@Shadow
	@Final
	private BlockStateModelSet blockModelSet;
	@Shadow
	@Final
	private FluidStateModelSet fluidModelSet;
	@Shadow
	@Final
	private BlockColors blockColors;

	@Inject(method = "compile", at = @At("HEAD"), cancellable = true)
	private void chloride$compile(SectionPos sectionPos, RenderSectionRegion region, VertexSorting vertexSorting, SectionBufferBuilderPack builders,
			CallbackInfoReturnable<SectionCompiler.Results> cir) {
		BuildQueue.compiling(sectionPos);
		SectionCompiler.Results results = MeshHost.compile(sectionPos, region, vertexSorting, builders, ambientOcclusion, cutoutLeaves, blockModelSet,
				fluidModelSet, blockColors);
		if (results != null) {
			cir.setReturnValue(results);
		}
	}
}
