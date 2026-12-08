package no.chloride.anim.mixin;

import net.minecraft.client.renderer.texture.SpriteContents;
import no.chloride.anim.AnimFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Gives every animation its index in the atlas' track and a way to re-copy a frame that was skipped. */
@Mixin(SpriteContents.AnimationState.class)
abstract class AnimationStateMixin implements AnimFrame {
	@Shadow
	private boolean isDirty;

	@Unique
	private int chloride$index = -1;

	@Override
	public int chloride$index() {
		return chloride$index;
	}

	@Override
	public void chloride$setIndex(int index) {
		chloride$index = index;
	}

	@Override
	public void chloride$forceDirty() {
		isDirty = true;
	}
}
