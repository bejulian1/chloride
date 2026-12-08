package no.chloride.mesh;

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.block.dispatch.WeightedVariants;
import net.minecraft.client.renderer.block.dispatch.multipart.MultiPartModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.core.Direction;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.Weighted;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import no.chloride.mesh.mixin.MultiPartModelAccessor;
import no.chloride.mesh.mixin.WeightedVariantsAccessor;
import org.jspecify.annotations.Nullable;

/**
 * What the mesher knows about block states and their models, remembered per context so each state and each model part
 * is analysed once: which path draws the state, its quads with their geometry worked out, its tint sources and its
 * Better Grass and Better Snow roles. Dropped whenever models, colours or the rule tables change.
 */
final class ModelCache {
	/** The state draws no block model. */
	static final int NONE = 0;
	/** A vanilla model whose parts are the same at every position. */
	static final int STATIC = 1;
	/** A vanilla model that picks its parts by position. */
	static final int DYNAMIC = 2;
	/** Any other model: drawn through the renderer API so it looks exactly as its mod intends. */
	static final int FRAPI = 3;

	private static final Direction[] DIRECTIONS = Direction.values();
	private static final QuadInfo[] NO_QUADS = new QuadInfo[0];
	private static final PartInfo[] NO_PARTS = new PartInfo[0];

	/** One model part: its quads by cull face (index 6 = never culled). */
	static final class PartInfo {
		final QuadInfo[][] faces = new QuadInfo[7][];
		final boolean ambientOcclusion;

		PartInfo(BlockStateModelPart part) {
			this.ambientOcclusion = part.useAmbientOcclusion();
			for (int f = 0; f < 7; f++) {
				List<BakedQuad> quads = part.getQuads(f < 6 ? DIRECTIONS[f] : null);
				if (quads.isEmpty()) {
					faces[f] = NO_QUADS;
				} else {
					QuadInfo[] infos = new QuadInfo[quads.size()];
					for (int i = 0; i < infos.length; i++) {
						infos[i] = new QuadInfo(quads.get(i));
					}
					faces[f] = infos;
				}
			}
		}
	}

	/** What a Better Grass side is drawn with. */
	record Cover(TextureAtlasSprite sprite, int tintIndex, ChunkSectionLayer layer) {
	}

	static final class StateInfo {
		final BlockState state;
		final int kind;
		final BlockStateModel model;
		final PartInfo[] parts;
		final List<BlockTintSource> tints;
		final boolean hasOffset;
		final boolean forceOpaque;
		/** In the snow tag: snow layers, snow blocks, powder snow. */
		final boolean snow;
		final boolean catchesSnow;
		final BetterGrass.@Nullable Entry grass;
		final boolean snowy;
		final @Nullable Cover cover;
		private @Nullable Reference2ObjectOpenHashMap<PartInfo, QuadInfo[][]> covered;

		StateInfo(BlockState state, int kind, BlockStateModel model, PartInfo[] parts, List<BlockTintSource> tints, boolean forceOpaque,
				BetterGrass.@Nullable Entry grass, @Nullable Cover cover) {
			this.state = state;
			this.kind = kind;
			this.model = model;
			this.parts = parts;
			this.tints = tints;
			this.hasOffset = state.hasOffsetFunction();
			this.forceOpaque = forceOpaque;
			this.snow = state.is(BlockTags.SNOW);
			this.catchesSnow = BetterSnow.catchesSnow(state);
			this.grass = cover == null ? null : grass;
			this.snowy = BetterGrass.isSnowy(state);
			this.cover = cover;
		}

		/**
		 * The part's four side faces as Better Grass draws them (index = face − 2): plain side quads take the cover
		 * sprite, and tinted overlays lying on top of them are left out.
		 */
		QuadInfo[][] covered(PartInfo part) {
			Reference2ObjectOpenHashMap<PartInfo, QuadInfo[][]> map = covered;
			if (map == null) {
				covered = map = new Reference2ObjectOpenHashMap<>();
			}
			QuadInfo[][] faces = map.get(part);
			if (faces == null) {
				faces = cover(part, cover);
				map.put(part, faces);
			}
			return faces;
		}

		private static QuadInfo[][] cover(PartInfo part, Cover cover) {
			QuadInfo[][] out = new QuadInfo[4][];
			List<QuadInfo> list = new ArrayList<>();
			for (int f = 2; f < 6; f++) {
				QuadInfo[] quads = part.faces[f];
				boolean plain = false;
				for (QuadInfo q : quads) {
					plain |= q.onSideFace(f) && q.tintIndex == -1;
				}
				list.clear();
				for (QuadInfo q : quads) {
					if (!q.onSideFace(f)) {
						list.add(q);
					} else if (q.tintIndex == -1 || !plain) {
						list.add(q.retextured(cover.sprite(), cover.tintIndex(), cover.layer()));
					}
				}
				out[f - 2] = list.toArray(NO_QUADS);
			}
			return out;
		}
	}

	private final Reference2ObjectOpenHashMap<BlockState, StateInfo> states = new Reference2ObjectOpenHashMap<>();
	private final Reference2ObjectOpenHashMap<BlockStateModelPart, PartInfo> parts = new Reference2ObjectOpenHashMap<>();
	private final ArrayList<BlockStateModelPart> scratch = new ArrayList<>();
	private final RandomSource random = RandomSource.createThreadLocalInstance(0L);
	private @Nullable BlockStateModelSet models;
	private @Nullable BlockColors colors;
	private int epoch = -1;
	private boolean cutoutLeaves;
	private @Nullable BlockState lastState;
	private @Nullable StateInfo lastInfo;
	private @Nullable StateInfo snowLayer;

	/** Forgets everything when the models, the colours or the rule tables are no longer the ones it was built from. */
	void configure(BlockStateModelSet models, BlockColors colors, boolean cutoutLeaves, int epoch) {
		if (this.models != models || this.colors != colors || this.cutoutLeaves != cutoutLeaves || this.epoch != epoch) {
			this.models = models;
			this.colors = colors;
			this.cutoutLeaves = cutoutLeaves;
			this.epoch = epoch;
			states.clear();
			parts.clear();
			lastState = null;
			lastInfo = null;
			snowLayer = null;
		}
	}

	StateInfo get(BlockState state) {
		if (state == lastState) {
			return lastInfo;
		}
		StateInfo info = states.get(state);
		if (info == null) {
			info = create(state);
			states.put(state, info);
		}
		lastState = state;
		lastInfo = info;
		return info;
	}

	/** A single snow layer, what Better Snow draws. */
	StateInfo snowLayer() {
		StateInfo info = snowLayer;
		if (info == null) {
			snowLayer = info = get(Blocks.SNOW.defaultBlockState());
		}
		return info;
	}

	PartInfo part(BlockStateModelPart part) {
		PartInfo info = parts.get(part);
		if (info == null) {
			info = new PartInfo(part);
			parts.put(part, info);
		}
		return info;
	}

	private StateInfo create(BlockState state) {
		BlockStateModel model = models.get(state);
		List<BlockTintSource> tints = colors.getTintSources(state);
		boolean forceOpaque = ModelBlockRenderer.forceOpaque(cutoutLeaves, state);
		if (state.getRenderShape() != RenderShape.MODEL) {
			return new StateInfo(state, NONE, model, NO_PARTS, tints, forceOpaque, null, null);
		}
		int kind = FRAPI;
		PartInfo[] fixed = NO_PARTS;
		Class<?> type = model.getClass();
		if (type == SingleVariant.class) {
			BlockStateModelPart part = partOf(model);
			if (part != null) {
				kind = STATIC;
				fixed = new PartInfo[] {part(part)};
			}
		} else if (type == WeightedVariants.class) {
			if (plainWeighted(model)) {
				kind = DYNAMIC;
			}
		} else if (type == MultiPartModel.class) {
			scratch.clear();
			random.setSeed(0L);
			model.collectParts(random, scratch);
			List<BlockStateModel> selected = ((MultiPartModelAccessor) model).chloride$models();
			if (selected != null) {
				boolean plain = true;
				boolean allFixed = true;
				for (BlockStateModel sub : selected) {
					if (sub.getClass() == SingleVariant.class) {
						plain &= partOf(sub) != null;
					} else if (sub.getClass() == WeightedVariants.class) {
						plain &= plainWeighted(sub);
						allFixed = false;
					} else {
						plain = false;
					}
				}
				if (plain && allFixed) {
					kind = STATIC;
					fixed = new PartInfo[selected.size()];
					for (int i = 0; i < fixed.length; i++) {
						fixed[i] = part(partOf(selected.get(i)));
					}
				} else if (plain) {
					kind = DYNAMIC;
				}
			}
		}
		if (kind != FRAPI && tints.isEmpty() && BlockColorRegistry.getFactory(state) != null) {
			kind = FRAPI;
		}
		BetterGrass.Entry grass = BetterGrass.entry(state.getBlock());
		Cover cover = grass == null ? null : cover(state, model, grass, fixed);
		return new StateInfo(state, kind, model, fixed, tints, forceOpaque, grass, cover);
	}

	/** The part of a plain single-variant model, or null when the part is not a plain baked one. */
	private @Nullable BlockStateModelPart partOf(BlockStateModel single) {
		scratch.clear();
		single.collectParts(random, scratch);
		if (scratch.size() != 1) {
			return null;
		}
		BlockStateModelPart part = scratch.getFirst();
		return part.getClass() == SimpleModelWrapper.class && ((SimpleModelWrapper) part).quads().getClass() == QuadCollection.class ? part : null;
	}

	private boolean plainWeighted(BlockStateModel weighted) {
		for (Weighted<BlockStateModel> entry : ((WeightedVariantsAccessor) weighted).chloride$list().unwrap()) {
			BlockStateModel sub = entry.value();
			if (sub.getClass() != SingleVariant.class || partOf(sub) == null) {
				return false;
			}
		}
		return true;
	}

	/** What Better Grass draws on the sides of this state, or null when it cannot tell (then the state stays as it is). */
	private @Nullable Cover cover(BlockState state, BlockStateModel model, BetterGrass.Entry entry, PartInfo[] fixed) {
		String name = BetterGrass.isSnowy(state) && entry.snowySide() != null ? entry.snowySide() : entry.side();
		if (BetterGrass.isSnowy(state) && entry.snowySide() == null) {
			return null;
		}
		if (BetterGrass.TOP.equals(name)) {
			for (PartInfo part : fixed) {
				for (QuadInfo q : part.faces[Direction.UP.ordinal()]) {
					return new Cover(q.sprite, q.tintIndex, q.layer);
				}
			}
			scratch.clear();
			random.setSeed(0L);
			model.collectParts(random, scratch);
			for (int i = 0; i < scratch.size(); i++) {
				List<BakedQuad> top = scratch.get(i).getQuads(Direction.UP);
				if (!top.isEmpty()) {
					BakedQuad.MaterialInfo material = top.getFirst().materialInfo();
					return new Cover(material.sprite(), material.tintIndex(), material.layer());
				}
			}
			return null;
		}
		Identifier id = Identifier.tryParse(name);
		if (id == null) {
			return null;
		}
		TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
		TextureAtlasSprite sprite = atlas.getSprite(id);
		if (sprite == null || sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation())) {
			return null;
		}
		return new Cover(sprite, entry.tint() && !BetterGrass.isSnowy(state) ? QuadInfo.TINT_GRASS : -1, ChunkSectionLayer.SOLID);
	}
}
