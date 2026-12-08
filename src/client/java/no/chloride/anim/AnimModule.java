package no.chloride.anim;

import no.chloride.core.ChlorideModule;
import no.chloride.core.ModuleContext;
import no.chloride.core.SpriteUsage;
import org.jspecify.annotations.Nullable;

/**
 * Module A5 (anim): Smart Animations ({@link SmartSprites}) – animated textures are only copied into the block atlas
 * when they are on screen or in use elsewhere – plus the nine switches of the Animations screen (five texture groups in
 * {@link AnimGroup}, four particle groups in {@link ParticleGroups}).
 *
 * <p>Hooks ({@code chloride.anim.mixins.json}): {@code TextureAtlas.upload/uploadAnimationFrames},
 * {@code SpriteContents.AnimationState}, and the pins on {@code SubmitNodeCollection.submitItem/submitBlockModel/
 * submitMovingBlock}, {@code AtlasManager.get}, {@code TextureAtlas.getSprite}, {@code SingleQuadParticle.extract};
 * the particle switches on {@code ParticleEngine.createParticle/add}.
 */
public final class AnimModule implements ChlorideModule {
	private static @Nullable SmartSprites instance;

	@Override
	public void init(ModuleContext ctx) {
		SmartSprites sprites = new SmartSprites(ctx.features(), ctx.slots(), ctx.stats());
		ctx.provide(SpriteUsage.class, sprites);
		ctx.sectionEvents().addListener(sprites);
		ctx.frameHooks().addListener(sprites);
		ctx.stats().addDebugSource(sprites::debugLines);
		instance = sprites;
		AnimHooks.install(sprites);
	}

	/** The running Smart Animations, or null before init / when the module is off. */
	public static @Nullable SmartSprites sprites() {
		return instance;
	}
}
