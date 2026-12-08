package no.chloride.detail.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import no.chloride.detail.Details;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Weather off: no rain or snow columns are drawn. The weather itself (sky, sounds, game) is untouched. */
@Mixin(WeatherEffectRenderer.class)
abstract class WeatherEffectRendererMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void chloride$weather(ClientLevel level, float partialTicks, Vec3 cameraPos, WeatherRenderState renderState, CallbackInfo ci) {
		if ((!renderState.rainColumns.isEmpty() || !renderState.snowColumns.isEmpty()) && Details.hideWeather()) {
			renderState.rainColumns.clear();
			renderState.snowColumns.clear();
		}
	}
}
