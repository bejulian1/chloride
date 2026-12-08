package no.chloride.core.mixin;

import net.minecraft.client.Minecraft;
import no.chloride.core.impl.CoreRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@code FrameHooks}: frame start and client tick. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
	@Inject(method = "renderFrame", at = @At("HEAD"))
	private void chloride$frameStart(boolean advanceGameTime, CallbackInfo ci) {
		CoreRuntime.frameStart();
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void chloride$clientTick(CallbackInfo ci) {
		CoreRuntime.clientTick();
	}
}
