package no.chloride.gpu.mixin;

import com.mojang.blaze3d.vertex.UberGpuBuffer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A layer's two shared buffers, for the upload budget. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$SectionUberBuffers")
public interface SectionUberBuffersAccess {
	@Accessor("vertexBuffer")
	UberGpuBuffer<SectionMesh> chloride$gpu$vertexBuffer();

	@Accessor("indexBuffer")
	UberGpuBuffer<SectionMesh> chloride$gpu$indexBuffer();
}
