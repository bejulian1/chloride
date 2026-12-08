package bench.mixin;

import bench.Bench;
import bench.Probe;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.GpuFence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Shadow private boolean surfaceIsInvalid;
	@Shadow private boolean windowSurfaceNeedsReconfiguring;

	@Inject(method = "runTick", at = @At("HEAD"))
	private void bench$frame(boolean advanceGameTime, CallbackInfo ci) {
		Bench.frame();
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void bench$tickEnd(CallbackInfo ci) {
		Bench.clientTickEnd();
	}

	@Inject(method = "renderFrame", at = @At("HEAD"))
	private void bench$renderFrameHead(boolean advanceGameTime, CallbackInfo ci) {
		if (Bench.noPresent) {
			// Xvfb has no GPU present path: the NVIDIA driver copies every frame to the X server on the CPU (~115 ms at 1080p).
			// With the surface marked invalid the frame is still rendered and submitted in full, only acquire/blit/present are left out.
			this.surfaceIsInvalid = true;
			this.windowSurfaceNeedsReconfiguring = false;
		}
		Probe.renderFrameHead = System.nanoTime();
	}

	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render()V"))
	private void bench$beforeRender(boolean advanceGameTime, CallbackInfo ci) {
		Probe.beforeRender = System.nanoTime();
	}

	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render()V", shift = At.Shift.AFTER))
	private void bench$afterRender(boolean advanceGameTime, CallbackInfo ci) {
		Probe.afterRender = System.nanoTime();
		if (Bench.noPresent) {
			Probe.fence = RenderSystem.getDevice().createCommandEncoder().createFence();
		}
	}

	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;submit()V", shift = At.Shift.AFTER))
	private void bench$afterSubmit(boolean advanceGameTime, CallbackInfo ci) {
		Probe.afterSubmit = System.nanoTime();
		if (Bench.noPresent) {
			// frame pacing in place of the swapchain: at most one frame in flight (wait for the previous frame's GPU work)
			GpuFence wait = Bench.syncGpu ? (GpuFence) Probe.fence : (GpuFence) Probe.prevFence;
			if (wait != null) {
				wait.awaitCompletion(GpuFence.NO_TIMEOUT);
			}
			if (Probe.prevFence != null) {
				((GpuFence) Probe.prevFence).close();
			}
			Probe.prevFence = Probe.fence;
			Probe.fence = null;
			Probe.gpuWaitNs = System.nanoTime() - Probe.afterSubmit;
		} else {
			Probe.gpuWaitNs = 0;
		}
	}

	@Inject(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER))
	private void bench$afterPresent(boolean advanceGameTime, CallbackInfo ci) {
		Probe.afterPresent = System.nanoTime();
	}
}
