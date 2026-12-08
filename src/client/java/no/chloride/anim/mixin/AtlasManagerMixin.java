package no.chloride.anim.mixin;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.client.resources.model.sprite.SpriteId;
import no.chloride.anim.AnimHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Pin: a sprite looked up by id at render time. This is how fire on burning entities, the fire and block-in-wall screen
 * overlays and block entity materials find their textures, so they keep animating without a hook per renderer.
 */
@Mixin(AtlasManager.class)
abstract class AtlasManagerMixin {
	@Inject(method = "get", at = @At("RETURN"))
	private void chloride$pinLookup(SpriteId sprite, CallbackInfoReturnable<TextureAtlasSprite> cir) {
		AnimHooks.pinSprite(cir.getReturnValue());
	}
}
