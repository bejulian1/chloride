package bench.mixin;

import bench.Probe;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.lang.management.ManagementFactory;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Times the whole call to SectionCompiler.compile from its only caller, so vanilla's mesher and a mesher that takes the call over at
 * its head (Chloride) are measured at exactly the same boundary: wall time, the thread's CPU time and the thread's allocated bytes.
 */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask", priority = 1500)
public abstract class SectionCompilerMixin {
	private static final com.sun.management.ThreadMXBean BENCH_TMX = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

	@WrapOperation(method = "doTask", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/chunk/SectionCompiler;compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;"))
	private SectionCompiler.Results bench$compile(SectionCompiler compiler, SectionPos pos, RenderSectionRegion region, VertexSorting sorting,
			SectionBufferBuilderPack builders, Operation<SectionCompiler.Results> original) {
		long alloc0 = BENCH_TMX.getCurrentThreadAllocatedBytes();
		long cpu0 = BENCH_TMX.getCurrentThreadCpuTime();
		long t0 = System.nanoTime();
		SectionCompiler.Results r = original.call(compiler, pos, region, sorting, builders);
		long ns = System.nanoTime() - t0;
		long cpu = BENCH_TMX.getCurrentThreadCpuTime() - cpu0;
		long alloc = BENCH_TMX.getCurrentThreadAllocatedBytes() - alloc0;
		long bytes = 0;
		if (r != null) {
			for (MeshData m : r.renderedLayers.values()) {
				bytes += m.vertexBuffer().remaining();
			}
		}
		Probe.meshCalls.increment();
		Probe.meshWallNs.add(ns);
		Probe.meshCpuNs.add(cpu);
		Probe.meshAllocBytes.add(alloc);
		Probe.meshDone(ns, bytes, RenderSystem.isOnRenderThread());
		return r;
	}
}
