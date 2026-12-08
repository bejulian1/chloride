package bench.mixin;

import bench.Probe;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SectionRenderDispatcher.class)
public abstract class SectionRenderDispatcherMixin {
	@Inject(method = "uploadTerrainBuffersToGpu", at = @At("HEAD"))
	private void bench$uploadHead(CallbackInfo ci) {
		if (RenderSystem.isOnRenderThread()) {
			Probe.uploadStart = System.nanoTime();
		}
	}

	@Inject(method = "uploadTerrainBuffersToGpu", at = @At("RETURN"))
	private void bench$uploadReturn(CallbackInfo ci) {
		if (RenderSystem.isOnRenderThread() && Probe.uploadStart != 0) {
			long ns = System.nanoTime() - Probe.uploadStart;
			Probe.uploadNsTotal += ns;
			Probe.uploadNsFrame += ns;
			Probe.uploadStart = 0;
		}
	}
}
