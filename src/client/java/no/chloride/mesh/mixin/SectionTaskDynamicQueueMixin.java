package no.chloride.mesh.mixin;

import java.util.List;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionTaskDynamicQueue;
import net.minecraft.world.phys.Vec3;
import no.chloride.mesh.BuildQueue;
import no.chloride.mesh.BuilderThreads;
import no.chloride.mesh.QueueAccess;
import no.chloride.mesh.TaskHeap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The builders' task queue as two heaps ({@link TaskHeap}) instead of a list scanned in full under the lock for every
 * task taken. Same choice of the next task as vanilla. While Chloride's queue stands aside (safe mode, test switch)
 * new tasks go to vanilla's list again and whatever is left in the heaps is still handed out first.
 *
 * <p>{@code size()} also counts the dirty sections Chloride holds back for a later frame, so "the queue is empty"
 * (used by {@code LevelRenderer.hasRenderedAllSections}) still means "nothing visible is waiting to be built".
 */
@Mixin(SectionTaskDynamicQueue.class)
abstract class SectionTaskDynamicQueueMixin implements QueueAccess.TaskQueue {
	@Shadow
	@Final
	private List<SectionRenderDispatcher.RenderSection.SectionTask> tasks;
	@Unique
	private final TaskHeap chloride$heap = new TaskHeap();

	@Override
	public int chloride$waitingTasks() {
		return chloride$heap.size() + tasks.size();
	}

	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void chloride$add(SectionRenderDispatcher.RenderSection.SectionTask task, CallbackInfo ci) {
		if (BuilderThreads.capped()) {
			chloride$heap.add(task);
			ci.cancel();
		}
	}

	@Inject(method = "poll", at = @At("HEAD"), cancellable = true)
	private void chloride$poll(Vec3 cameraPos, CallbackInfoReturnable<SectionRenderDispatcher.RenderSection.SectionTask> cir) {
		if (chloride$heap.size() > 0) {
			SectionRenderDispatcher.RenderSection.SectionTask task = chloride$heap.poll(cameraPos);
			if (task != null) {
				cir.setReturnValue(task);
			}
		}
	}

	@Inject(method = "size", at = @At("HEAD"), cancellable = true)
	private void chloride$size(CallbackInfoReturnable<Integer> cir) {
		cir.setReturnValue(chloride$heap.size() + tasks.size() + BuildQueue.heldBack());
	}

	@Inject(method = "clear", at = @At("HEAD"))
	private void chloride$clear(CallbackInfo ci) {
		chloride$heap.clear();
	}
}
