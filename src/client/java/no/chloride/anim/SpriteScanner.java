package no.chloride.anim;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.jspecify.annotations.Nullable;

/**
 * Which animated block-atlas sprites a block state, a model part or an item model can show, as indices into the block
 * atlas' {@link AtlasTrack}. Answers are cached per (identity of the) object until the block atlas is rebuilt; almost
 * every answer is the shared empty array. Render thread only.
 *
 * <p>The answer for a block state is a superset: every variant of a weighted model (several seeds), every face, the
 * particle texture and the fluid's still, flowing and overlay textures.
 */
final class SpriteScanner {
	static final int[] NONE = new int[0];
	private static final Direction[] FACES = {null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
	private static final int VARIANT_SEEDS = 8;
	/** Item models are long-lived, but a mod could build quads per frame; never let the cache grow without bound. */
	private static final int MAX_ITEM_ENTRIES = 8192;

	private final Reference2ObjectOpenHashMap<BlockState, int[]> states = new Reference2ObjectOpenHashMap<>();
	private final Reference2ObjectOpenHashMap<BlockStateModelPart, int[]> parts = new Reference2ObjectOpenHashMap<>();
	private final Reference2ObjectOpenHashMap<ItemQuads, int[]> items = new Reference2ObjectOpenHashMap<>();
	private final List<BlockStateModelPart> scratchParts = new ArrayList<>();
	private final IntArrayList scratch = new IntArrayList();
	private @Nullable AtlasTrack track;

	/** The block atlas changed: every cached index is void. */
	void reset(@Nullable AtlasTrack blockTrack) {
		track = blockTrack;
		states.clear();
		parts.clear();
		items.clear();
	}

	int cachedStates() {
		return states.size();
	}

	int[] ofState(BlockState state) {
		int[] cached = states.get(state);
		if (cached == null) {
			cached = computeState(state);
			states.put(state, cached);
		}
		return cached;
	}

	int[] ofPart(BlockStateModelPart part) {
		int[] cached = parts.get(part);
		if (cached == null) {
			scratch.clear();
			addPart(part);
			cached = finish();
			parts.put(part, cached);
		}
		return cached;
	}

	int[] ofItem(ItemQuads quads) {
		int[] cached = items.get(quads);
		if (cached == null) {
			if (items.size() >= MAX_ITEM_ENTRIES) {
				items.clear();
			}
			scratch.clear();
			for (BakedQuad q : quads.all()) {
				add(q.materialInfo().sprite());
			}
			cached = finish();
			items.put(quads, cached);
		}
		return cached;
	}

	private int[] computeState(BlockState state) {
		AtlasTrack t = track;
		if (t == null) {
			return NONE;
		}
		scratch.clear();
		ModelManager models = Minecraft.getInstance().getModelManager();
		if (state.getRenderShape() == RenderShape.MODEL) {
			BlockStateModel model = models.getBlockStateModelSet().get(state);
			if (model != null) {
				add(model.particleMaterial());
				for (int seed = 0; seed < VARIANT_SEEDS; seed++) {
					scratchParts.clear();
					model.collectParts(RandomSource.create(seed), scratchParts);
					for (BlockStateModelPart part : scratchParts) {
						addPart(part);
					}
				}
				scratchParts.clear();
			}
		}
		FluidState fluid = state.getFluidState();
		if (!fluid.isEmpty()) {
			FluidModel fm = models.getFluidStateModelSet().get(fluid);
			if (fm != null) {
				add(fm.stillMaterial());
				add(fm.flowingMaterial());
				add(fm.overlayMaterial());
			}
		}
		return finish();
	}

	private void addPart(BlockStateModelPart part) {
		add(part.particleMaterial());
		for (Direction d : FACES) {
			for (BakedQuad q : part.getQuads(d)) {
				add(q.materialInfo().sprite());
			}
		}
	}

	private void add(Material.@Nullable Baked material) {
		if (material != null) {
			add(material.sprite());
		}
	}

	private void add(@Nullable TextureAtlasSprite sprite) {
		AtlasTrack t = track;
		if (sprite == null || t == null || !sprite.contents().isAnimated()) {
			return;
		}
		int i = t.indexOf(sprite);
		if (i >= 0 && !scratch.contains(i)) {
			scratch.add(i);
		}
	}

	private int[] finish() {
		return scratch.isEmpty() ? NONE : scratch.toIntArray();
	}
}
