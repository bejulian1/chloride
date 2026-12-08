package no.chloride.mesh.mixin;

import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The block states of one copied section; null means the section holds only air. */
@Mixin(SectionCopy.class)
public interface SectionCopyAccessor {
	@Accessor("section")
	@Nullable PalettedContainer<BlockState> chloride$section();

	/** Debug worlds invent their block states from the position; the mesher leaves those to vanilla. */
	@Accessor("debug")
	boolean chloride$debug();
}
