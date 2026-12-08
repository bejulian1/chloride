package no.chloride.anim.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.world.item.ItemDisplayContext;
import no.chloride.anim.AnimHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pins for everything drawn outside terrain that samples the block atlas: items (every place an item is drawn ends in
 * {@code submitItem}), block models drawn by entities and block entities, and moving blocks. Every world and GUI submit
 * goes through {@code SubmitNodeCollection} (the storage only forwards to it).
 */
@Mixin(SubmitNodeCollection.class)
abstract class SubmitNodeCollectionMixin {
	@Inject(method = "submitItem", at = @At("HEAD"))
	private void chloride$pinItem(PoseStack poseStack, ItemDisplayContext displayContext, int lightCoords, int overlayCoords, int outlineColor,
			int[] tintLayers, ItemQuads quads, ItemStackRenderState.FoilType foilType, CallbackInfo ci) {
		AnimHooks.pinItem(quads);
	}

	@Inject(method = "submitBlockModel", at = @At("HEAD"))
	private void chloride$pinBlockModel(PoseStack poseStack, RenderType renderType, List<BlockStateModelPart> modelParts, int[] tintLayers,
			int lightCoords, int overlayCoords, int outlineColor, CallbackInfo ci) {
		AnimHooks.pinParts(modelParts);
	}

	@Inject(method = "submitMovingBlock", at = @At("HEAD"))
	private void chloride$pinMovingBlock(PoseStack poseStack, MovingBlockRenderState state, int outlineColor, CallbackInfo ci) {
		AnimHooks.pinState(state.blockState);
	}
}
