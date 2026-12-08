package no.chloride.gpu.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.util.Util;
import no.chloride.gpu.GpuHooks;
import no.chloride.gpu.UploadBudget;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Two places where vanilla moves mesh data without publishing a mesh: a re-sorted translucent index buffer gets a new
 * place ({@code indexBufferUploadCallback}), and – only when the opt-in bucket sorter for vanilla-built meshes is on –
 * the vertex data on its way into the shared buffers ({@code addSectionBuffersToUberBuffer}).
 *
 * <p>And what the upload budget must know: a section the render thread builds itself goes up first; when the staging
 * memory is full and vanilla uploads on the spot, that upload takes everything; and which waiting meshes were overtaken
 * ({@link UploadBudget.Owner}). For the last one the section keeps a floor: the start time of the newest build whose
 * result it has shown, or the time it was reset. A mesh built before the floor that is not the section's mesh is
 * outdated. Vanilla stamps every mesh with its build task's start time ({@code Util.getNanos()}); a mesh without a
 * stamp (0) is never called outdated.
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
abstract class RenderSectionGpuMixin implements UploadBudget.Owner {
	@Shadow
	@Final
	public AtomicReference<SectionMesh> sectionMesh;
	@Unique
	private volatile long chloride$gpu$floor;
	/** Just before the newest build task was made: no later than its start time, no earlier than any older task's. */
	@Unique
	private volatile long chloride$gpu$created;

	@Shadow
	private void releaseSectionMesh(SectionMesh oldMesh) {
		throw new AssertionError();
	}

	@Unique
	private void chloride$gpu$raise(long nanos) {
		synchronized (sectionMesh) {   // build threads publish empty sections themselves
			if (nanos > chloride$gpu$floor) {
				chloride$gpu$floor = nanos;
			}
		}
	}

	@Inject(method = "createCompileTask", at = @At("HEAD"))
	private void chloride$gpu$taskCreated(CallbackInfoReturnable<?> cir) {
		chloride$gpu$created = Util.getNanos();
	}

	@Inject(method = "reset", at = @At("HEAD"))
	private void chloride$gpu$sectionReset(CallbackInfo ci) {
		chloride$gpu$raise(Util.getNanos());
	}

	/** A built mesh carries its task's start time; the shared empty mesh comes from a task no newer than the newest one. */
	@Inject(method = "setSectionMesh", at = @At("HEAD"))
	private void chloride$gpu$published(SectionMesh mesh, CallbackInfoReturnable<SectionMesh> cir) {
		chloride$gpu$raise(mesh instanceof CompiledSectionMesh ? mesh.getCompileTaskStartTime() : chloride$gpu$created);
	}

	@Override
	public boolean chloride$gpu$outdated(Object mesh) {
		if (!(mesh instanceof SectionMesh built) || sectionMesh.get() == mesh) {
			return false;
		}
		long start = built.getCompileTaskStartTime();
		return start != 0L && start < chloride$gpu$floor;
	}

	@Override
	public void chloride$gpu$discard(Object mesh) {
		releaseSectionMesh((SectionMesh) mesh);
	}

	@Inject(method = "indexBufferUploadCallback", at = @At("TAIL"))
	private void chloride$indexBufferUploaded(CompiledSectionMesh sectionMesh, ChunkSectionLayer layer, boolean sortedIndexBuffer, CallbackInfo ci) {
		if (sortedIndexBuffer) {
			GpuHooks.indexBufferMoved((SectionRenderDispatcher.RenderSection) (Object) this, sectionMesh, layer);
		}
	}

	@Inject(method = "addSectionBuffersToUberBuffer", at = @At("HEAD"))
	private void chloride$beforeUpload(ChunkSectionLayer layer, CompiledSectionMesh key, @Nullable ByteBuffer vertexBuffer, @Nullable ByteBuffer indexBuffer,
			CallbackInfoReturnable<Boolean> cir) {
		if (GpuHooks.sortVanillaBuckets) {
			GpuHooks.beforeUpload(layer, key, vertexBuffer, indexBuffer);
		}
		((UploadBudget.Owned) (Object) key).chloride$gpu$ownedBy(this);
		if (RenderSystem.isOnRenderThread()) {
			GpuHooks.stagedOnRenderThread(key);
		}
	}

	@WrapOperation(method = "addSectionBuffersToUberBuffer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadTerrainBuffersToGpu()V"))
	private void chloride$forcedUpload(SectionRenderDispatcher dispatcher, Operation<Void> original) {
		boolean before = GpuHooks.enterForcedUpload();
		try {
			original.call(dispatcher);
		} finally {
			GpuHooks.exitForcedUpload(before);
		}
	}
}
