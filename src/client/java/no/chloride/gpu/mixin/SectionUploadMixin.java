package no.chloride.gpu.mixin;

import com.mojang.blaze3d.vertex.StagingBuffer;
import java.util.Map;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import no.chloride.gpu.GpuHooks;
import no.chloride.gpu.UploadBudget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The frame's chunk upload on a time budget ({@link UploadBudget}): before vanilla's loop over the shared buffers the
 * budget takes what it allows and puts the rest aside, so the loop finds nothing more to copy; after it the time is
 * recorded. Without the budget (safe mode never applies this mixin; switched off it steps aside) the loop is vanilla's.
 */
@Mixin(SectionRenderDispatcher.class)
abstract class SectionUploadMixin {
	@Shadow
	@Final
	private StagingBuffer stagingBuffer;
	@Shadow
	@Final
	private Map<ChunkSectionLayer, Object> chunkUberBuffers;
	@Unique
	private UploadBudget.Lane chloride$gpu$lane;
	@Unique
	private long chloride$gpu$uploadStart;

	@Unique
	private UploadBudget.Lane chloride$gpu$lane() {
		UploadBudget.Lane lane = chloride$gpu$lane;
		if (lane == null) {
			int layers = chunkUberBuffers.size();
			UploadBudget.Staged[] buffers = new UploadBudget.Staged[layers * 2];
			boolean[] vertex = new boolean[layers * 2];
			int i = 0;
			for (Object pair : chunkUberBuffers.values()) {
				SectionUberBuffersAccess access = (SectionUberBuffersAccess) pair;
				buffers[i] = (UploadBudget.Staged) access.chloride$gpu$vertexBuffer();
				vertex[i++] = true;
				buffers[i++] = (UploadBudget.Staged) access.chloride$gpu$indexBuffer();
			}
			chloride$gpu$lane = lane = new UploadBudget.Lane(stagingBuffer, buffers, vertex);
		}
		return lane;
	}

	@Inject(method = "uploadTerrainBuffersToGpu", at = @At("HEAD"))
	private void chloride$gpu$budget(CallbackInfo ci) {
		chloride$gpu$uploadStart = GpuHooks.beforeTerrainUpload(chloride$gpu$lane());
	}

	@Inject(method = "uploadTerrainBuffersToGpu", at = @At("RETURN"))
	private void chloride$gpu$uploaded(CallbackInfo ci) {
		GpuHooks.afterTerrainUpload(chloride$gpu$uploadStart);
	}
}
