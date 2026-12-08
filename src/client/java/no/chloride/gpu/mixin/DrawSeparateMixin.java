package no.chloride.gpu.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import no.chloride.gpu.GpuHooks;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The shader loader's hook around the terrain draws of devices without multi-draw indirect (vanilla prepares those). */
@Mixin(ChunkSectionsToRender.DrawSeparate.class)
abstract class DrawSeparateMixin {
	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"))
	private CompiledRenderPipeline chloride$selectPipeline(RenderPipeline pipeline, Operation<CompiledRenderPipeline> original,
			@Local(argsOnly = true) ChunkSectionLayer layer) {
		if (!GpuHooks.hasShaderHook()) {
			return original.call(pipeline);
		}
		// API v1.1: a pipeline the shader loader compiled itself is bound as it is; otherwise it may name one, as before
		CompiledRenderPipeline compiled = GpuHooks.selectCompiledPipeline(layer, pipeline, false);
		return compiled != null ? compiled : original.call(GpuHooks.selectPipeline(layer, pipeline, false));
	}

	@Inject(method = "render", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setPipeline(Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;)V",
			shift = At.Shift.AFTER))
	private void chloride$afterBind(ChunkSectionLayer layer, RenderPass renderPass, @Nullable GpuBuffer defaultIndexBuffer, @Nullable IndexType defaultIndexType,
			@Nullable RenderPipeline renderPipelineOverride, @Nullable RenderPipeline renderPipelineOverrideMultidraw, CallbackInfo ci) {
		if (GpuHooks.hasShaderHook()) {
			GpuHooks.afterBind(layer, renderPipelineOverride, false, renderPass);
		}
	}
}
