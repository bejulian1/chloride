package no.chloride.anim;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.List;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * The entry points of the anim mixins. Every hook is a no-op until {@link AnimModule} has started, never throws (an
 * error turns Smart Animations off for the session and vanilla takes over), and costs a field read or two when the
 * sprite involved is not animated.
 */
public final class AnimHooks {
	private static volatile @Nullable SmartSprites sprites;

	private AnimHooks() {
	}

	static void install(SmartSprites s) {
		sprites = s;
	}

	static @Nullable SmartSprites active() {
		SmartSprites s = sprites;
		return s == null || s.broken() ? null : s;
	}

	// ------------------------------------------------------------------ TextureAtlas

	/** End of {@code TextureAtlas.upload}: the atlas' animations are known. */
	public static @Nullable AtlasTrack trackAtlas(Identifier location, AnimatedAtlas atlas, List<TextureAtlasSprite> spriteList,
			List<SpriteContents.AnimationState> states) {
		SmartSprites s = active();
		if (s == null) {
			return null;
		}
		try {
			AtlasTrack t = new AtlasTrack(location, atlas, spriteList, states);
			s.trackChanged(t);
			return t;
		} catch (Throwable e) {
			s.fail("atlas upload", e);
			return null;
		}
	}

	/** Start of {@code uploadAnimationFrames}: plan this tick. False = vanilla decides alone. */
	public static boolean plan(@Nullable AtlasTrack t) {
		SmartSprites s = active();
		if (s == null || t == null) {
			return false;
		}
		try {
			s.plan(t);
			return true;
		} catch (Throwable e) {
			t.planning = false;
			s.fail("plan", e);
			return false;
		}
	}

	// ------------------------------------------------------------------ pins (consumers outside terrain)

	/** An item model is drawn (hand, GUI, item frame, dropped item ...). */
	public static void pinItem(ItemQuads quads) {
		SmartSprites s = active();
		if (s == null || quads.isEmpty()) {
			return;
		}
		try {
			s.pinAll(s.scanner().ofItem(quads));
		} catch (Throwable e) {
			s.fail("pin item", e);
		}
	}

	/** Block model parts drawn by an entity or block entity (TNT, minecart contents, displays, carried blocks ...). */
	public static void pinParts(List<BlockStateModelPart> parts) {
		SmartSprites s = active();
		if (s == null) {
			return;
		}
		try {
			for (int i = 0, n = parts.size(); i < n; i++) {
				s.pinAll(s.scanner().ofPart(parts.get(i)));
			}
		} catch (Throwable e) {
			s.fail("pin parts", e);
		}
	}

	/** A moving block (piston, falling block). */
	public static void pinState(BlockState state) {
		SmartSprites s = active();
		if (s == null) {
			return;
		}
		try {
			s.pinState(state);
		} catch (Throwable e) {
			s.fail("pin block", e);
		}
	}

	/** A sprite looked up or sampled outside terrain (fire on entities and screen, particles, block entity materials). */
	public static void pinSprite(@Nullable TextureAtlasSprite sprite) {
		if (sprite == null || !sprite.contents().isAnimated()) {
			return;
		}
		SmartSprites s = active();
		if (s == null || !RenderSystem.isOnRenderThread()) {
			return;
		}
		try {
			s.pin(sprite);
		} catch (Throwable e) {
			s.fail("pin sprite", e);
		}
	}

	/** The anim module failed somewhere a mixin can see. */
	public static void fail(String where, Throwable e) {
		SmartSprites s = sprites;
		if (s != null) {
			s.fail(where, e);
		}
	}
}
