package no.chloride.gpu.mixin;

import com.mojang.blaze3d.vertex.StagingBuffer;
import java.nio.ByteBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** How full the chunk staging memory is: what waits for a later frame holds it, so the upload budget must know. */
@Mixin(StagingBuffer.class)
public interface StagingBufferAccess {
	@Accessor("nextWriteOffset")
	int chloride$gpu$nextWriteOffset();

	@Invoker("getWriteBuffer")
	ByteBuffer chloride$gpu$writeBuffer();
}
