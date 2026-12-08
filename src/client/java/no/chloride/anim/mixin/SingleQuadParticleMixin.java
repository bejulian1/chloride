package no.chloride.anim.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import no.chloride.anim.AnimHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pin: a particle that samples an animated block texture (block breaking on lava, magma, sea lanterns ...). */
@Mixin(SingleQuadParticle.class)
abstract class SingleQuadParticleMixin {
	@Shadow
	protected TextureAtlasSprite sprite;

	@Inject(method = "extract", at = @At("HEAD"))
	private void chloride$pinSprite(QuadParticleRenderState state, Camera camera, float partialTickTime, CallbackInfo ci) {
		AnimHooks.pinSprite(sprite);
	}
}
