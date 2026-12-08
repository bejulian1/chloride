package no.chloride.mesh.mixin;

import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Whether a build task was cancelled (the section was ordered again, reset or the queue cleared). */
@Mixin(SectionRenderDispatcher.RenderSection.SectionTask.class)
public interface SectionTaskAccessor {
	@Accessor("isCancelled")
	AtomicBoolean chloride$cancelled();
}
