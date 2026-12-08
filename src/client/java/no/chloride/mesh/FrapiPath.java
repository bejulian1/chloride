package no.chloride.mesh;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.renderer.v1.Renderer;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadAtlas;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadTransform;
import net.fabricmc.fabric.api.client.renderer.v1.render.AltModelBlockRenderer;
import net.fabricmc.fabric.api.client.renderer.v1.sprite.SpriteFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.data.AtlasIds;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import no.chloride.core.Chloride;
import no.chloride.core.QuadData;
import no.chloride.mesh.ModelCache.Cover;
import no.chloride.mesh.ModelCache.StateInfo;
import org.jspecify.annotations.Nullable;

/**
 * Block models that are not plain vanilla models (connected textures, models built in code, anything a mod replaced):
 * they are drawn by the installed renderer through the renderer API, exactly as without Chloride, and only their
 * finished quads are caught here and put into the face buckets. The model reads the world from the context's snapshot.
 */
final class FrapiPath implements Consumer<MutableQuadView> {
	private final MeshBuildContext ctx;
	private final GrassModel grassModel = new GrassModel();
	private @Nullable AltModelBlockRenderer renderer;
	private @Nullable QuadEmitter emitter;
	private boolean ambientOcclusion;
	private @Nullable BlockColors colors;
	private @Nullable SpriteFinder sprites;

	FrapiPath(MeshBuildContext ctx) {
		this.ctx = ctx;
	}

	void configure(boolean ambientOcclusion, BlockColors colors) {
		if (renderer == null || this.ambientOcclusion != ambientOcclusion || this.colors != colors) {
			this.ambientOcclusion = ambientOcclusion;
			this.colors = colors;
			this.renderer = Renderer.get().altModelBlockRenderer(ambientOcclusion, true, colors);
			this.emitter = Renderer.get().quadEmitter(this);
		}
	}

	/** Forgets what depends on the loaded resources. */
	void reset() {
		sprites = null;
		renderer = null;
	}

	void draw(StateInfo info, int lx, int ly, int lz, boolean betterGrass) {
		BlockStateModel model = info.model;
		if (betterGrass && grassModel.prepare(info)) {
			model = grassModel;
		}
		try {
			renderer.tesselateBlock(emitter, lx, ly, lz, ctx.view, ctx.pos, info.state, model, info.state.getSeed(ctx.pos));
		} finally {
			grassModel.delegate = null;
		}
	}

	@Override
	public void accept(MutableQuadView view) {
		QuadData q = ctx.quad;
		for (int i = 0; i < 4; i++) {
			q.x[i] = view.x(i);
			q.y[i] = view.y(i);
			q.z[i] = view.z(i);
			q.u[i] = view.u(i);
			q.v[i] = view.v(i);
			q.color[i] = view.color(i);
			q.light[i] = view.lightmap(i);
		}
		q.layer = view.chunkLayer();
		q.face = QuadInfo.bucket(q.x, q.y, q.z);
		ctx.sink.put(q);
		if (view.animated() && view.atlas() == QuadAtlas.BLOCK && Chloride.sprites().animatedCount() > 0) {
			SpriteFinder finder = sprites;
			if (finder == null) {
				sprites = finder = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).spriteFinder();
			}
			TextureAtlasSprite sprite = finder.find(view);
			if (sprite != null) {
				ctx.markAnimated(Chloride.sprites().animatedId(sprite));
			}
		}
	}

	/**
	 * Better Grass for a model that is not a plain vanilla one: the model draws as always, and its side quads are
	 * given the cover texture on the way out, before the renderer lights and tints them.
	 */
	private final class GrassModel implements BlockStateModel, QuadTransform {
		@Nullable BlockStateModel delegate;
		private Cover cover;
		private final boolean[] covers = new boolean[4];
		private final boolean[] plainSeen = new boolean[4];

		boolean prepare(StateInfo info) {
			boolean any = false;
			for (int f = 2; f < 6; f++) {
				covers[f - 2] = ctx.grassCovers(info, f);
				plainSeen[f - 2] = false;
				any |= covers[f - 2];
			}
			if (!any) {
				return false;
			}
			delegate = info.model;
			cover = info.cover;
			return true;
		}

		@Override
		public void collectParts(RandomSource random, List<BlockStateModelPart> output) {
			delegate.collectParts(random, output);
		}

		@Override
		public Material.Baked particleMaterial() {
			return delegate.particleMaterial();
		}

		@Override
		public int materialFlags() {
			return delegate.materialFlags();
		}

		@Override
		public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random,
				Predicate<Direction> cullTest) {
			emitter.pushTransform(this);
			try {
				delegate.emitQuads(emitter, level, pos, state, random, cullTest);
			} finally {
				emitter.popTransform();
			}
		}

		@Override
		public boolean transform(MutableQuadView quad) {
			Direction cull = quad.cullFace();
			if (cull == null || cull.ordinal() < 2 || !covers[cull.ordinal() - 2]) {
				return true;
			}
			int f = cull.ordinal();
			int axis = f < 4 ? 2 : 0;
			boolean positive = (f & 1) == 1;
			for (int i = 0; i < 4; i++) {
				float depth = quad.posByIndex(i, axis);
				if (positive ? depth < 0.9999F : depth > 1.0E-4F) {
					return true;
				}
			}
			if (quad.tintIndex() != -1 && plainSeen[f - 2]) {
				return false;
			}
			if (quad.tintIndex() == -1) {
				plainSeen[f - 2] = true;
			}
			TextureAtlasSprite sprite = cover.sprite();
			for (int i = 0; i < 4; i++) {
				float across = switch (f) {
					case 2 -> 1.0F - quad.x(i);
					case 3 -> quad.x(i);
					case 4 -> quad.z(i);
					default -> 1.0F - quad.z(i);
				};
				quad.uv(i, sprite.getU(clamp(across)), sprite.getV(clamp(1.0F - quad.y(i))));
			}
			quad.chunkLayer(cover.layer());
			quad.animated(sprite.contents().isAnimated());
			if (cover.tintIndex() == QuadInfo.TINT_GRASS) {
				quad.tintIndex(-1);
				int grass = ctx.grassTint();
				for (int i = 0; i < 4; i++) {
					quad.color(i, ARGB.multiply(quad.color(i), grass));
				}
			} else {
				quad.tintIndex(cover.tintIndex());
			}
			return true;
		}

		private static float clamp(float f) {
			return f < 0.0F ? 0.0F : (f > 1.0F ? 1.0F : f);
		}
	}
}
