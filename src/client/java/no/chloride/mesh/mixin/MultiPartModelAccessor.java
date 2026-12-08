package no.chloride.mesh.mixin;

import java.util.List;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the mesher check that every selected sub-model of a multipart model is a plain vanilla model. */
@Mixin(MultiPartModel.class)
public interface MultiPartModelAccessor {
	/** The models selected for this model's block state; null until the model has been asked for its parts once. */
	@Accessor("models")
	@Nullable List<BlockStateModel> chloride$models();
}
