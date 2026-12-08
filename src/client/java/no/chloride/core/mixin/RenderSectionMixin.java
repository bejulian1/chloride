package no.chloride.core.mixin;

import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import no.chloride.core.impl.CoreRuntime;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Phase 1 slots: {@code RenderSection.index}. Assigned in {@code setSectionNode}, cleared in {@code reset}, published in {@code setSectionMesh}. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionMixin {
	@Shadow
	@Final
	public int index;

	@Inject(method = "setSectionNode", at = @At("TAIL"))
	private void chloride$assigned(long sectionNode, CallbackInfo ci) {
		CoreRuntime.SECTIONS.assigned(index, sectionNode);
	}

	@Inject(method = "reset", at = @At("HEAD"))
	private void chloride$cleared(CallbackInfo ci) {
		CoreRuntime.SECTIONS.cleared(index);
	}

	@Inject(method = "setSectionMesh", at = @At("RETURN"))
	private void chloride$published(SectionMesh sectionMesh, CallbackInfoReturnable<SectionMesh> cir) {
		CoreRuntime.SECTIONS.published((SectionRenderDispatcher.RenderSection) (Object) this, sectionMesh);
	}
}
