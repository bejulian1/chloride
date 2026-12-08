package no.chloride.api;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import org.jspecify.annotations.Nullable;

/** A shader loader's hook into Chloride's terrain draws. */
public interface TerrainShaderHook {
	/** Before binding: choose the program for this terrain draw. null = Chloride's / vanilla's own. */
	@Nullable RenderPipeline selectPipeline(TerrainPass pass, RenderPipeline original);

	/**
	 * Optional: return an already-compiled pipeline (e.g. compiled from a custom ShaderSource) to bind directly without
	 * going through {@code RenderSystem.getCompiledPipelineNullable}. When this returns non-null, Chloride binds it
	 * directly and skips {@link #selectPipeline}. Default returns null.
	 */
	default @Nullable CompiledRenderPipeline selectCompiledPipeline(TerrainPass pass, RenderPipeline original) {
		return null;
	}

	/** After the pipeline and Chloride's bindings are set: bind the pack's textures and UBOs. */
	void afterBind(TerrainPass pass, RenderPass renderPass);
}
