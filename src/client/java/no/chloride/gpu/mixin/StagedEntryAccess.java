package no.chloride.gpu.mixin;

import com.mojang.blaze3d.vertex.StagingBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A staged buffer's place in the staging memory: its size, and the handle that gives the place back. */
@Mixin(targets = "com.mojang.blaze3d.vertex.UberGpuBuffer$StagedAllocationEntry")
public interface StagedEntryAccess {
	@Accessor("buffer")
	StagingBuffer.BufferHandle chloride$gpu$buffer();
}
