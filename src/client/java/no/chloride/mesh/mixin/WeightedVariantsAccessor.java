package no.chloride.mesh.mixin;

import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.minecraft.util.random.WeightedList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the mesher check that every entry of a weighted model is a plain vanilla model. */
@Mixin(WeightedVariants.class)
public interface WeightedVariantsAccessor {
	@Accessor("list")
	WeightedList<BlockStateModel> chloride$list();
}
