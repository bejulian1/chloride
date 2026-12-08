package no.chloride.anim;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.List;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;

/**
 * The animated sprites of one texture atlas, in the order of the atlas' own animation list, with the per-tick draw plan.
 * Built once per atlas upload (resource reload) and then only read and planned on the render thread. The lookup tables
 * are never changed after construction, so {@link #indexOf} may be called from any thread.
 *
 * <p>For the block atlas the index of a sprite here is its {@code SpriteUsage.animatedId}.
 */
public final class AtlasTrack {
	public final Identifier location;
	public final boolean blockAtlas;
	final AnimatedAtlas atlas;
	final TextureAtlasSprite[] sprites;
	final SpriteContents.AnimationState[] states;
	final AnimGroup[] groups;
	private final Reference2IntOpenHashMap<TextureAtlasSprite> index;
	private final Object2IntOpenHashMap<Identifier> byName;

	/** This tick's plan: {@code draw[i]} answers the atlas' {@code needsToDraw()} for animation i. */
	final boolean[] draw;
	/** The atlas shows an older frame than the animation clock (a draw was skipped); drawn again before it is used. */
	final boolean[] stale;
	int staleCount;
	/** True between the start and the end of one {@code uploadAnimationFrames}. */
	boolean planning;
	boolean anyDraw;

	/** Per animation: how many times its frame was copied into the atlas (ticks + catch-ups). For tests and F3. */
	final long[] drawCount;
	/** Per animation: how many times a copy vanilla would have made was skipped. */
	final long[] skipCount;
	int lastWanted, lastDrawn, lastSkipped, lastForced;

	public AtlasTrack(Identifier location, AnimatedAtlas atlas, List<TextureAtlasSprite> sprites, List<SpriteContents.AnimationState> states) {
		this.location = location;
		this.blockAtlas = TextureAtlas.LOCATION_BLOCKS.equals(location);
		this.atlas = atlas;
		int n = sprites.size();
		this.sprites = sprites.toArray(new TextureAtlasSprite[0]);
		this.states = states.toArray(new SpriteContents.AnimationState[0]);
		this.groups = new AnimGroup[n];
		this.index = new Reference2IntOpenHashMap<>(Math.max(4, n * 2));
		this.index.defaultReturnValue(-1);
		this.byName = new Object2IntOpenHashMap<>(Math.max(4, n * 2));
		this.byName.defaultReturnValue(-1);
		for (int i = 0; i < n; i++) {
			TextureAtlasSprite s = this.sprites[i];
			index.put(s, i);
			byName.put(s.contents().name(), i);
			groups[i] = AnimGroup.of(s.contents().name());
			((AnimFrame) this.states[i]).chloride$setIndex(i);
		}
		this.draw = new boolean[n];
		this.stale = new boolean[n];
		this.drawCount = new long[n];
		this.skipCount = new long[n];
	}

	public int size() {
		return sprites.length;
	}

	/** Index of an animated sprite of this atlas, or -1. Any thread. */
	public int indexOf(TextureAtlasSprite sprite) {
		return index.getInt(sprite);
	}

	/** Index by texture name ({@code minecraft:block/water_still}), or -1. */
	public int indexOf(Identifier name) {
		return byName.getInt(name);
	}

	public TextureAtlasSprite sprite(int i) {
		return sprites[i];
	}

	public AnimGroup group(int i) {
		return groups[i];
	}

	public long drawCount(int i) {
		return drawCount[i];
	}

	public long skipCount(int i) {
		return skipCount[i];
	}

	public boolean isStale(int i) {
		return stale[i];
	}

	/** Answer for one animation while planning; outside a plan (or unknown index) the vanilla answer stands. */
	public boolean answer(int i, boolean vanilla) {
		return planning && i >= 0 && i < draw.length ? draw[i] : vanilla;
	}

	/** Between the start and the end of one {@code uploadAnimationFrames} with a plan. */
	public boolean planning() {
		return planning;
	}

	/** The plan copies at least one animation this tick. */
	public boolean anyDraw() {
		return anyDraw;
	}

	public void endPlan() {
		planning = false;
	}

	public SpriteContents.AnimationState state(int i) {
		return states[i];
	}
}
