package no.chloride.mesh.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import no.chloride.mesh.BuilderThreads;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A builder that finds the upload buffer full waits for the render thread's next upload. Vanilla spins on a core
 * meanwhile; with Chloride's builders on it naps a few tens of microseconds per attempt instead, leaving the core to
 * the other builders, the render thread and the integrated server.
 */
@Mixin(targets = {
		"net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask",
		"net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$ResortTransparencyTask"
})
abstract class SectionTaskSpinMixin {
	@WrapOperation(method = "doTask", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;onSpinWait()V"))
	private void chloride$nap(Operation<Void> original) {
		if (!BuilderThreads.nap()) {
			original.call();
		}
	}
}
