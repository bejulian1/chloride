package no.chloride.anim.mixin;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import no.chloride.anim.ParticleGroups;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The four particle switches of the Animations screen: a group switched off creates no new particles. */
@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
	@Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
	private void chloride$particleGroup(ParticleOptions options, double x, double y, double z, double xa, double ya, double za,
			CallbackInfoReturnable<Particle> cir) {
		if (!ParticleGroups.allows(options)) {
			cir.setReturnValue(null);
		}
	}

	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void chloride$blockParticles(Particle particle, CallbackInfo ci) {
		if (!ParticleGroups.allows(particle)) {
			ci.cancel();
		}
	}
}
