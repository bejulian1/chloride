package no.chloride.anim.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import no.chloride.anim.AnimFrame;
import no.chloride.anim.AnimHooks;
import no.chloride.anim.AnimatedAtlas;
import no.chloride.anim.AtlasTrack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Smart Animations in the atlas: remembers which sprite each animation belongs to when the atlas is uploaded, lets
 * {@code SmartSprites} answer {@code needsToDraw()} during the per-tick copy, and can copy single animations outside the
 * tick to catch them up. The animation clocks ({@code AnimationState.tick}) are never touched. Injections and operation
 * wraps only.
 */
@Mixin(TextureAtlas.class)
abstract class TextureAtlasMixin extends AbstractTexture implements AnimatedAtlas {
	@Shadow
	@Final
	private Identifier location;
	@Shadow
	private int maxMipLevel;
	@Shadow
	private GpuTextureView[] mipViews;

	@Unique
	private @Nullable AtlasTrack chloride$track;
	@Unique
	private @Nullable List<TextureAtlasSprite> chloride$pendingSprites;
	@Unique
	private @Nullable List<SpriteContents.AnimationState> chloride$pendingStates;

	@Inject(method = "upload", at = @At("HEAD"))
	private void chloride$beginUpload(SpriteLoader.Preparations preparations, CallbackInfo ci) {
		chloride$track = null;
		chloride$pendingSprites = new ArrayList<>();
		chloride$pendingStates = new ArrayList<>();
	}

	@WrapOperation(method = "upload", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;createAnimationState(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;I)Lnet/minecraft/client/renderer/texture/SpriteContents$AnimationState;"))
	private SpriteContents.@Nullable AnimationState chloride$collect(TextureAtlasSprite sprite, GpuBufferSlice uboSlice, int spriteUboSize,
			Operation<SpriteContents.AnimationState> original) {
		SpriteContents.AnimationState state = original.call(sprite, uboSlice, spriteUboSize);
		if (state != null && chloride$pendingSprites != null && chloride$pendingStates != null) {
			chloride$pendingSprites.add(sprite);
			chloride$pendingStates.add(state);
		}
		return state;
	}

	@Inject(method = "upload", at = @At("RETURN"))
	private void chloride$endUpload(SpriteLoader.Preparations preparations, CallbackInfo ci) {
		List<TextureAtlasSprite> sprites = chloride$pendingSprites;
		List<SpriteContents.AnimationState> states = chloride$pendingStates;
		chloride$pendingSprites = null;
		chloride$pendingStates = null;
		if (sprites != null && states != null) {
			chloride$track = AnimHooks.trackAtlas(location, this, sprites, states);
		}
	}

	@Inject(method = "clearTextureData", at = @At("HEAD"))
	private void chloride$cleared(CallbackInfo ci) {
		chloride$track = null;
	}

	@Inject(method = "uploadAnimationFrames", at = @At("HEAD"))
	private void chloride$plan(CallbackInfo ci) {
		AnimHooks.plan(chloride$track);
	}

	@Inject(method = "uploadAnimationFrames", at = @At("RETURN"))
	private void chloride$planDone(CallbackInfo ci) {
		AtlasTrack t = chloride$track;
		if (t != null) {
			t.endPlan();
		}
	}

	@WrapOperation(method = "uploadAnimationFrames", at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;anyMatch(Ljava/util/function/Predicate;)Z"))
	private boolean chloride$anyToDraw(Stream<SpriteContents.AnimationState> stream, Predicate<SpriteContents.AnimationState> test,
			Operation<Boolean> original) {
		AtlasTrack t = chloride$track;
		return t != null && t.planning() ? t.anyDraw() : original.call(stream, test);
	}

	@WrapOperation(method = "uploadAnimationFrames", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/texture/SpriteContents$AnimationState;needsToDraw()Z"))
	private boolean chloride$needsToDraw(SpriteContents.AnimationState state, Operation<Boolean> original) {
		boolean vanilla = original.call(state);
		AtlasTrack t = chloride$track;
		return t == null ? vanilla : t.answer(((AnimFrame) state).chloride$index(), vanilla);
	}

	/** Pin: a sprite looked up by name at render time (mods, block entities, overlays). */
	@Inject(method = "getSprite", at = @At("RETURN"))
	private void chloride$pinLookup(Identifier id, CallbackInfoReturnable<TextureAtlasSprite> cir) {
		AnimHooks.pinSprite(cir.getReturnValue());
	}

	@Override
	public @Nullable AtlasTrack chloride$track() {
		return chloride$track;
	}

	@Override
	public void chloride$drawNow(int[] indices, int count) {
		AtlasTrack t = chloride$track;
		if (t == null || this.texture == null || count <= 0) {
			return;
		}
		for (int level = 0; level <= maxMipLevel; level++) {
			int mip = level;
			try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder()
					.createRenderPass(() -> "Chloride catch-up " + location + " mip " + mip, mipViews[level], Optional.empty())) {
				RenderSystem.bindDefaultUniforms(pass);
				for (int k = 0; k < count; k++) {
					SpriteContents.AnimationState state = t.state(indices[k]);
					state.drawToAtlas(pass, state.getDrawUbo(level));
				}
			}
		}
	}
}
