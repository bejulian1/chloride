package no.chloride.mesh.mixin;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** {@code ViewArea.getRenderSection(long)}: the section at a position, or null outside the view area. */
@Mixin(ViewArea.class)
public interface ViewAreaAccessor {
	@Invoker("getRenderSection")
	SectionRenderDispatcher.@Nullable RenderSection chloride$section(long sectionNode);
}
