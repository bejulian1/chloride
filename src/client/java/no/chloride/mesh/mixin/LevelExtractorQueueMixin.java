package no.chloride.mesh.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.phys.Vec3;
import no.chloride.mesh.BuildQueue;
import no.chloride.mesh.QueueAccess;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The build queue's place in the frame: vanilla's {@code sectionUpdates} pass walks the list returned here – nothing
 * when Chloride's queue ({@link BuildQueue}) has already chosen the sections, vanilla's own visible list when it stands
 * aside. Also tells the queue the camera position and when vanilla rebuilt its visible list.
 */
@Mixin(LevelExtractor.class)
abstract class LevelExtractorQueueMixin implements QueueAccess.Extractor {
	@Shadow
	private @Nullable ClientLevel level;
	@Shadow
	private @Nullable SectionUpdateTracker sectionUpdateTracker;
	@Shadow
	@Final
	private LevelRenderState levelRenderState;

	@Override
	public @Nullable SectionUpdateTracker chloride$tracker() {
		return sectionUpdateTracker;
	}

	@Inject(method = "extract", at = @At("HEAD"))
	private void chloride$camera(DeltaTracker deltaTracker, Camera camera, float worldPartialTicks, CallbackInfo ci) {
		Vec3 pos = camera.position();
		BuildQueue.camera(pos.x, pos.y, pos.z);
	}

	@WrapOperation(method = "extract", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> chloride$sectionUpdates(LevelRenderer renderer,
			Operation<ObjectArrayList<SectionRenderDispatcher.RenderSection>> original) {
		ObjectArrayList<SectionRenderDispatcher.RenderSection> list = original.call(renderer);
		ClientLevel lvl = level;
		SectionUpdateTracker tracker = sectionUpdateTracker;
		if (lvl == null || tracker == null) {
			return list;
		}
		boolean chunksAdded = levelRenderState.chunkLoadingRenderState != null && levelRenderState.chunkLoadingRenderState.addedLoadedChunks != null
				&& !levelRenderState.chunkLoadingRenderState.addedLoadedChunks.isEmpty();
		return BuildQueue.sectionUpdates(lvl, tracker, renderer, list, chunksAdded, levelRenderState.sectionUpdateRenderStates);
	}

	/** Vanilla makes a region cache in every frame for its pass; while the queue does the work it is never used. */
	@WrapOperation(method = "extract", at = @At(value = "NEW", target = "()Lnet/minecraft/client/renderer/chunk/RenderRegionCache;"))
	private RenderRegionCache chloride$noCacheWhenUnused(Operation<RenderRegionCache> original) {
		return BuildQueue.active() ? BuildQueue.unusedCache() : original.call();
	}

	@Inject(method = "applyFrustum", at = @At("TAIL"))
	private void chloride$visibleListRebuilt(Frustum frustum, CallbackInfo ci) {
		BuildQueue.vanillaListChanged();
	}
}
