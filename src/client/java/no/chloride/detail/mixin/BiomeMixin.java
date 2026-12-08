package no.chloride.detail.mixin;

import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import no.chloride.detail.Details;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Swamp Colors off: biomes with the swamp grass modifier (swamp, mangrove swamp, and mod biomes that use it) get the
 * grass and foliage colour of their temperature and rainfall and the default water colour, like every other biome.
 * Read by the chunk builders on worker threads; the answers are pure.
 */
@Mixin(Biome.class)
abstract class BiomeMixin {
	@Shadow
	@Final
	private BiomeSpecialEffects specialEffects;

	@Shadow
	private int getGrassColorFromTexture() {
		throw new AssertionError();
	}

	@Shadow
	private int getFoliageColorFromTexture() {
		throw new AssertionError();
	}

	@Unique
	private boolean chloride$swamp() {
		return specialEffects.grassColorModifier() == BiomeSpecialEffects.GrassColorModifier.SWAMP && Details.plainSwamps();
	}

	@Inject(method = "getGrassColor", at = @At("HEAD"), cancellable = true)
	private void chloride$grass(double x, double z, CallbackInfoReturnable<Integer> cir) {
		if (chloride$swamp()) {
			cir.setReturnValue(specialEffects.grassColorOverride().orElseGet(this::getGrassColorFromTexture));
		}
	}

	@Inject(method = "getFoliageColor", at = @At("HEAD"), cancellable = true)
	private void chloride$foliage(CallbackInfoReturnable<Integer> cir) {
		if (chloride$swamp()) {
			cir.setReturnValue(getFoliageColorFromTexture());
		}
	}

	@Inject(method = "getWaterColor", at = @At("HEAD"), cancellable = true)
	private void chloride$water(CallbackInfoReturnable<Integer> cir) {
		if (chloride$swamp()) {
			cir.setReturnValue(Details.DEFAULT_WATER_COLOR);
		}
	}
}
