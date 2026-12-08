package no.chloride.detail.mixin;

import net.minecraft.server.MinecraftServer;
import no.chloride.detail.Details;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Autosave interval of the integrated server (singleplayer). Chloride is client-only, so a dedicated server never sees this. */
@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
	@Inject(method = "computeNextAutosaveInterval", at = @At("RETURN"), cancellable = true)
	private void chloride$autosave(CallbackInfoReturnable<Integer> cir) {
		int vanilla = cir.getReturnValueI();
		int ours = Details.autosaveTicks(vanilla);
		if (ours != vanilla) {
			cir.setReturnValue(ours);
		}
	}
}
