package no.chloride.mesh.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The 3×3×3 section copies behind a render region, so the mesher can read each block state exactly once. */
@Mixin(RenderSectionRegion.class)
public interface RenderSectionRegionAccessor {
	@Accessor("minSectionX")
	int chloride$minSectionX();

	@Accessor("minSectionY")
	int chloride$minSectionY();

	@Accessor("minSectionZ")
	int chloride$minSectionZ();

	@Accessor("sections")
	SectionCopy[] chloride$sections();

	@Accessor("level")
	ClientLevel chloride$level();
}
