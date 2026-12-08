package no.chloride.mesh.mixin;

import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * What the build queue needs to give a section that holds nothing but air the empty mesh itself, on the render thread,
 * the way a build task whose result is empty does – without a region copy and without a builder thread.
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public interface RenderSectionInvoker {
	/**
	 * Cancels the section's running tasks and makes a new build task (which is never scheduled). Everything that tracks
	 * "the newest build of this section" sees it, so a build started earlier that finishes later counts as overtaken.
	 */
	@Invoker("createCompileTask")
	SectionRenderDispatcher.RenderSection.SectionTask chloride$newTask(@Nullable RenderSectionRegion region);

	/** Publishes a mesh (section events, the visibility graph's update) and returns the one it replaced. */
	@Invoker("setSectionMesh")
	SectionMesh chloride$publish(SectionMesh mesh);

	/** Frees a replaced mesh's place in the shared buffers. The caller holds the dispatcher's copy lock. */
	@Invoker("releaseSectionMesh")
	void chloride$release(SectionMesh mesh);
}
