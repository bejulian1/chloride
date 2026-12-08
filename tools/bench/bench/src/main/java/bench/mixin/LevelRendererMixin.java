package bench.mixin;

import bench.Probe;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Times the terrain draw preparation of every frame from LevelRenderer.render, outside any other mod's wrapper of the same call. */
@Mixin(value = LevelRenderer.class, priority = 2000)
public abstract class LevelRendererMixin {
	@WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/LevelRenderer;prepareChunkRendersIndirect(Lorg/joml/Matrix4fc;Z)Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;"))
	private ChunkSectionsToRender bench$prepIndirect(LevelRenderer self, Matrix4fc modelView, boolean flag, Operation<ChunkSectionsToRender> original) {
		long t0 = System.nanoTime();
		ChunkSectionsToRender r = original.call(self, modelView, flag);
		Probe.prepDone(System.nanoTime() - t0);
		return r;
	}

	@WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/LevelRenderer;prepareChunkRenders(Lorg/joml/Matrix4fc;Z)Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;"))
	private ChunkSectionsToRender bench$prep(LevelRenderer self, Matrix4fc modelView, boolean flag, Operation<ChunkSectionsToRender> original) {
		long t0 = System.nanoTime();
		ChunkSectionsToRender r = original.call(self, modelView, flag);
		Probe.prepDone(System.nanoTime() - t0);
		return r;
	}

	@WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadTerrainBuffersToGpu()V"))
	private void bench$upload(SectionRenderDispatcher dispatcher, Operation<Void> original) {
		long t0 = System.nanoTime();
		original.call(dispatcher);
		long ns = System.nanoTime() - t0;
		Probe.uploadNsTotal += ns;
		Probe.uploadNsFrame += ns;
	}
}
