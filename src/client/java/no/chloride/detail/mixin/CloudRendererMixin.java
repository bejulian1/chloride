package no.chloride.detail.mixin;

import net.minecraft.client.renderer.CloudRenderer;
import no.chloride.detail.Details;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Cloud Height: moves the cloud layer up or down from the dimension's height. */
@Mixin(CloudRenderer.class)
abstract class CloudRendererMixin {
	@ModifyVariable(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private float chloride$cloudHeight(float bottomY) {
		return Details.cloudHeight(bottomY);
	}
}
