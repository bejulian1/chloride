package no.chloride.core.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import no.chloride.core.impl.CoreRuntime;
import no.chloride.core.impl.FabricContextBridge;
import no.chloride.core.impl.TerrainPipeline;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code beforeLevelRender}/{@code afterLevelRender}, and the terrain pipeline around vanilla's two
 * {@code prepareChunkRenders*} calls. Injections and operation wraps only – Lightshade's own HEAD/RETURN hooks and
 * pass hooks stay untouched. When Chloride's list replaces vanilla's, Fabric API's render context gets it through
 * {@link FabricContextBridge}, because Fabric records the list at the return of the vanilla method that is skipped.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@Inject(method = "render", at = @At("HEAD"))
	private void chloride$beforeLevelRender(GraphicsResourceAllocator resourceAllocator, boolean renderOutline, CameraRenderState cameraState,
			GpuBufferSlice terrainFog, Vector4f fogColor, boolean shouldRenderSky, boolean consistentDepthRequired, CallbackInfo ci) {
		CoreRuntime.beforeLevelRender(cameraState);
	}

	@Inject(method = "render", at = @At("RETURN"))
	private void chloride$afterLevelRender(GraphicsResourceAllocator resourceAllocator, boolean renderOutline, CameraRenderState cameraState,
			GpuBufferSlice terrainFog, Vector4f fogColor, boolean shouldRenderSky, boolean consistentDepthRequired, CallbackInfo ci) {
		CoreRuntime.afterLevelRender();
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;prepareChunkRendersIndirect(Lorg/joml/Matrix4fc;Z)Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;"))
	private ChunkSectionsToRender chloride$prepareIndirect(LevelRenderer self, Matrix4fc modelView, boolean respectTranslucentOrder,
			Operation<ChunkSectionsToRender> original) {
		ChunkSectionsToRender own = TerrainPipeline.prepare(modelView, respectTranslucentOrder);
		if (own == null) {
			return original.call(self, modelView, respectTranslucentOrder);
		}
		FabricContextBridge.publish(self, own);
		return own;
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;prepareChunkRenders(Lorg/joml/Matrix4fc;Z)Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;"))
	private ChunkSectionsToRender chloride$prepare(LevelRenderer self, Matrix4fc modelView, boolean respectTranslucentOrder,
			Operation<ChunkSectionsToRender> original) {
		ChunkSectionsToRender own = TerrainPipeline.prepare(modelView, respectTranslucentOrder);
		if (own == null) {
			return original.call(self, modelView, respectTranslucentOrder);
		}
		FabricContextBridge.publish(self, own);
		return own;
	}
}
