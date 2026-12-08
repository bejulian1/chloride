package no.chloride.mesh.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.TracingExecutor;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionTaskDynamicQueue;
import no.chloride.mesh.BuildQueue;
import no.chloride.mesh.BuilderThreads;
import no.chloride.mesh.QueueAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * At most {@code performance.chunkBuilderThreads} builders at once ({@link BuilderThreads}). Vanilla hands one job to
 * the background pool per queued section and lets each job go on with the next section; here a new job is only
 * started while fewer builders than the limit are running, and a builder that stops while tasks still wait hands over
 * to a new one.
 */
@Mixin(SectionRenderDispatcher.class)
abstract class SectionRenderDispatcherMixin implements QueueAccess.Dispatcher {
	@Shadow
	@Final
	private SectionTaskDynamicQueue queue;
	@Shadow
	@Final
	private TracingExecutor executor;
	@Shadow
	private volatile boolean closed;
	@Unique
	private final AtomicInteger chloride$builders = new AtomicInteger();

	@Shadow
	private void runTask() {
		throw new AssertionError();
	}

	@Override
	public int chloride$waitingTasks() {
		return ((QueueAccess.TaskQueue) queue).chloride$waitingTasks();
	}

	@Override
	public int chloride$activeBuilders() {
		return chloride$builders.get();
	}

	@Override
	public void chloride$kick() {
		int waiting = chloride$waitingTasks();
		while (!closed && waiting > chloride$builders.get() && BuilderThreads.tryStart(chloride$builders)) {
			executor.execute(() -> runTask());
		}
	}

	@Inject(method = "schedule", at = @At("HEAD"))
	private void chloride$scheduled(SectionRenderDispatcher.RenderSection.SectionTask task, CallbackInfo ci) {
		BuildQueue.taskScheduled();
	}

	@WrapOperation(method = "schedule", at = @At(value = "INVOKE", target = "Lnet/minecraft/TracingExecutor;execute(Ljava/lang/Runnable;)V"))
	private void chloride$startBuilder(TracingExecutor pool, Runnable job, Operation<Void> original) {
		if (BuilderThreads.tryStart(chloride$builders)) {
			original.call(pool, job);
		}
	}

	@Inject(method = "runTask", at = @At("HEAD"))
	private void chloride$roundStart(CallbackInfo ci) {
		BuilderThreads.roundStart();
	}

	@WrapOperation(method = "runTask", at = @At(value = "INVOKE", target = "Lnet/minecraft/TracingExecutor;execute(Ljava/lang/Runnable;)V"))
	private void chloride$goOn(TracingExecutor pool, Runnable job, Operation<Void> original) {
		BuilderThreads.continued();
		original.call(pool, job);
	}

	@WrapOperation(method = "runTask", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionTaskDynamicQueue;add(Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection$SectionTask;)V"))
	private void chloride$requeue(SectionTaskDynamicQueue q, SectionRenderDispatcher.RenderSection.SectionTask task, Operation<Void> original) {
		BuilderThreads.requeued();
		original.call(q, task);
	}

	@Inject(method = "runTask", at = @At("RETURN"))
	private void chloride$roundEnd(CallbackInfo ci) {
		if (BuilderThreads.roundEnd(chloride$builders, !closed && chloride$waitingTasks() > 0) && !closed
				&& BuilderThreads.tryStart(chloride$builders)) {
			executor.execute(() -> runTask());
		}
	}
}
