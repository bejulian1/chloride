package no.chloride.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.oit.OitStage;
import no.chloride.api.TerrainPass;
import no.chloride.api.TerrainShaderHook;
import no.chloride.core.Chloride;
import org.jspecify.annotations.Nullable;

/** Where the gpu module's mixins land: plain static calls, so the mixin classes stay free of logic. */
public final class GpuHooks {
	/** {@code -Dchloride.gpu.vanillaBuckets=true}: see {@link VanillaBuckets}. Off by default. */
	public static final String VANILLA_BUCKETS_PROPERTY = "chloride.gpu.vanillaBuckets";

	/** Read by the upload mixin on the mesh workers. */
	public static volatile boolean sortVanillaBuckets = Boolean.getBoolean(VANILLA_BUCKETS_PROPERTY);

	private static volatile @Nullable DrawPlan plan;
	private static volatile @Nullable UploadBudget budget;
	private static final TerrainPass[] PASSES = new TerrainPass[ChunkSectionLayer.values().length * TerrainPass.Stage.values().length * 2];
	/** The format id the cached passes were made for. */
	private static String passesFormat = BlockFormat28.ID;
	private static volatile @Nullable String formatIdOverride;

	private GpuHooks() {
	}

	static void install(DrawPlan drawPlan, UploadBudget uploadBudget) {
		plan = drawPlan;
		budget = uploadBudget;
	}

	/** The upload budget, or null when the gpu module is not running (safe mode, module switched off). */
	public static @Nullable UploadBudget uploadBudget() {
		return budget;
	}

	/** The draw plan, or null when the gpu module is not running (safe mode, module switched off). */
	public static @Nullable DrawPlan plan() {
		return plan;
	}

	// ------------------------------------------------------------------ RenderSectionGpuMixin

	public static void indexBufferMoved(SectionRenderDispatcher.RenderSection section, CompiledSectionMesh mesh, ChunkSectionLayer layer) {
		DrawPlan p = plan;
		if (p == null) {
			return;
		}
		if (RenderSystem.isOnRenderThread()) {
			p.indexBufferMoved(section, mesh, layer);
		} else {
			p.invalidateFromAnyThread();   // vanilla uploads on the render thread; should that ever change, vanilla prepares until the next reload
		}
	}

	public static void beforeUpload(ChunkSectionLayer layer, CompiledSectionMesh mesh, @Nullable ByteBuffer vertexBuffer, @Nullable ByteBuffer indexBuffer) {
		if (vertexBuffer != null && indexBuffer == null && !layer.translucent()) {
			VanillaBuckets.sort(layer, mesh, vertexBuffer);
		}
	}

	public static void stagedOnRenderThread(Object key) {
		UploadBudget b = budget;
		if (b != null) {
			b.stagedOnRenderThread(key);
		}
	}

	public static boolean enterForcedUpload() {
		UploadBudget b = budget;
		return b != null && b.enterForced();
	}

	public static void exitForcedUpload(boolean before) {
		UploadBudget b = budget;
		if (b != null) {
			b.exitForced(before);
		}
	}

	// ------------------------------------------------------------------ SectionUploadMixin

	/** Returns the start time for {@link #afterTerrainUpload}, 0 when the gpu module is not running. */
	public static long beforeTerrainUpload(UploadBudget.Lane lane) {
		UploadBudget b = budget;
		return b != null ? b.begin(lane) : 0L;
	}

	public static void afterTerrainUpload(long start) {
		UploadBudget b = budget;
		if (b != null && start != 0L) {
			b.end(start);
		}
	}

	// ------------------------------------------------------------------ DrawIndirectMixin / DrawSeparateMixin

	public static boolean hasShaderHook() {
		return Chloride.terrainShaderHook() != null;
	}

	public static RenderPipeline selectPipeline(ChunkSectionLayer layer, RenderPipeline original, boolean multiDraw) {
		TerrainShaderHook hook = Chloride.terrainShaderHook();
		if (hook == null) {
			return original;
		}
		RenderPipeline chosen = hook.selectPipeline(pass(layer, original, multiDraw), original);
		return chosen != null ? chosen : original;
	}

	/**
	 * API v1.1: asked before {@link #selectPipeline}. A pipeline the hook has compiled itself is bound directly, and
	 * {@code selectPipeline} is not asked for that draw. null (the default of the interface) = the old way.
	 */
	public static @Nullable CompiledRenderPipeline selectCompiledPipeline(ChunkSectionLayer layer, RenderPipeline original, boolean multiDraw) {
		TerrainShaderHook hook = Chloride.terrainShaderHook();
		return hook != null ? hook.selectCompiledPipeline(pass(layer, original, multiDraw), original) : null;
	}

	/** @param override the pipeline override of this draw (wireframe, an OIT stage) or null for the layer's own */
	public static void afterBind(ChunkSectionLayer layer, @Nullable RenderPipeline override, boolean multiDraw, RenderPass renderPass) {
		TerrainShaderHook hook = Chloride.terrainShaderHook();
		if (hook != null) {
			hook.afterBind(pass(layer, override != null ? override : layer.pipeline(multiDraw), multiDraw), renderPass);
		}
	}

	/**
	 * The id of the vertex format the terrain is drawn with now ({@code "block28"}, later {@code "compact"}): what the
	 * running {@code TerrainDraw} says, not a constant, so a hook always decodes the format that is really bound.
	 */
	public static String formatId() {
		String forced = formatIdOverride;
		return forced != null ? forced : Chloride.terrain().format().id();
	}

	/** For tests: pretend another format is active (null = ask the terrain draw again). */
	public static void setFormatIdOverride(@Nullable String id) {
		formatIdOverride = id;
	}

	/**
	 * Which terrain draw a vanilla pipeline stands for. The few possible passes are created once per format: when the
	 * active format changes, the cached ones are dropped. Render thread.
	 */
	static TerrainPass pass(ChunkSectionLayer layer, RenderPipeline vanillaPipeline, boolean multiDraw) {
		String format = formatId();
		if (!format.equals(passesFormat)) {
			java.util.Arrays.fill(PASSES, null);
			passesFormat = format;
		}
		TerrainPass.Stage stage = stage(layer, vanillaPipeline);
		int at = (layer.ordinal() * TerrainPass.Stage.values().length + stage.ordinal()) * 2 + (multiDraw ? 1 : 0);
		TerrainPass pass = PASSES[at];
		if (pass == null) {
			PASSES[at] = pass = new TerrainPass(layer, stage, multiDraw, format);
		}
		return pass;
	}

	private static TerrainPass.Stage stage(ChunkSectionLayer layer, RenderPipeline pipeline) {
		if (pipeline == layer.pipeline(true) || pipeline == layer.pipeline(false)) {
			return layer.translucent() ? TerrainPass.Stage.CLASSIC_TRANSLUCENT : TerrainPass.Stage.OPAQUE;
		}
		if (pipeline == RenderPipelines.WIREFRAME || pipeline == RenderPipelines.WIREFRAME_MULTIDRAW) {
			return TerrainPass.Stage.WIREFRAME;
		}
		if (is(pipeline, OitStage.DEPTH_BOUNDS)) {
			return TerrainPass.Stage.OIT_DEPTH_BOUNDS;
		}
		if (is(pipeline, OitStage.TRANSMITTANCE)) {
			return TerrainPass.Stage.OIT_TRANSMITTANCE;
		}
		if (is(pipeline, OitStage.ACCUMULATE)) {
			return TerrainPass.Stage.OIT_ACCUMULATE;
		}
		return layer.translucent() ? TerrainPass.Stage.CLASSIC_TRANSLUCENT : TerrainPass.Stage.OPAQUE;
	}

	private static boolean is(RenderPipeline pipeline, OitStage stage) {
		return pipeline == RenderPipelines.OIT_TERRAIN.getPipeline(stage) || pipeline == RenderPipelines.OIT_TERRAIN_MULTIDRAW.getPipeline(stage);
	}
}
