package no.chloride.detail.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.world.level.MoonPhase;
import no.chloride.detail.Details;
import org.joml.Vector3fc;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sky, Sun &amp; Moon and Stars. Each part is skipped on its own; the render pass and everything else of the sky stay as
 * vanilla (and as a shader pack expects them). With the sky off the fog colour shows instead of the sky gradient.
 */
@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
	@Inject(method = "renderSkyDisc", at = @At("HEAD"), cancellable = true)
	private void chloride$sky(RenderPass renderPass, Vector3fc skyColor, CallbackInfo ci) {
		if (Details.hideSky()) {
			ci.cancel();
		}
	}

	@Inject(method = "renderDarkDisc", at = @At("HEAD"), cancellable = true)
	private void chloride$darkDisc(RenderPass renderPass, CallbackInfo ci) {
		if (Details.hideSky()) {
			ci.cancel();
		}
	}

	@Inject(method = "renderSunriseAndSunset", at = @At("HEAD"), cancellable = true)
	private void chloride$sunrise(RenderPass renderPass, PoseStack poseStack, float sunAngle, Vector4fc color, CallbackInfo ci) {
		if (Details.hideSky()) {
			ci.cancel();
		}
	}

	@Inject(method = "renderSun", at = @At("HEAD"), cancellable = true)
	private void chloride$sun(RenderPass renderPass, float rainBrightness, PoseStack poseStack, CallbackInfo ci) {
		if (Details.hideSunMoon()) {
			ci.cancel();
		}
	}

	@Inject(method = "renderMoon", at = @At("HEAD"), cancellable = true)
	private void chloride$moon(RenderPass renderPass, MoonPhase moonPhase, float rainBrightness, PoseStack poseStack, CallbackInfo ci) {
		if (Details.hideSunMoon()) {
			ci.cancel();
		}
	}

	@Inject(method = "renderStars", at = @At("HEAD"), cancellable = true)
	private void chloride$stars(RenderPass renderPass, float starBrightness, PoseStack poseStack, CallbackInfo ci) {
		if (Details.hideStars()) {
			ci.cancel();
		}
	}
}
