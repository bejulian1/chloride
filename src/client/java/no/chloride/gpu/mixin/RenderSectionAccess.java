package no.chloride.gpu.mixin;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** When the section's first mesh went up: the start of its fade-in, which the draw plan keeps in its own table. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public interface RenderSectionAccess {
	@Accessor("uploadedTime")
	long chloride$gpu$uploadedTime();
}
