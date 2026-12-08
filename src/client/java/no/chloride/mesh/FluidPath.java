package no.chloride.mesh;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import no.chloride.core.Chloride;
import no.chloride.core.QuadData;
import org.jspecify.annotations.Nullable;

/**
 * Water, lava and modded fluids.
 *
 * <p>A fluid no mod has given a render handler of its own is meshed here, straight from the context's snapshot:
 * which faces show, the surface heights at the four corners, the flow direction for the texture, light and tint. It
 * makes the quads the game makes, in the game's order, without allocating anything per block. A fluid with a
 * registered handler still goes through vanilla's fluid renderer, and through it to that handler; its vertices are
 * caught and sorted into the face buckets like the rest.
 */
final class FluidPath implements FluidRenderer.Output, VertexConsumer {
	/** How high a source block of fluid stands under air: 8/9 of a block. */
	private static final float SOURCE_HEIGHT = 0.8888889F;
	/** How far the faces are pulled in from the block's edges. */
	private static final float INSET = 0.001F;
	private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

	private final MeshBuildContext ctx;
	private final BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
	private @Nullable FluidRenderer renderer;
	private @Nullable FluidStateModelSet models;
	private ChunkSectionLayer layer = ChunkSectionLayer.TRANSLUCENT;
	private int vertex;
	private boolean pending;
	private int quads;

	// the kind of fluid drawn last
	private @Nullable Fluid kind;
	private boolean plain;
	private boolean knownFlow;
	private ChunkSectionLayer kindLayer = ChunkSectionLayer.TRANSLUCENT;
	private @Nullable BlockTintSource tintSource;
	private @Nullable TextureAtlasSprite still, flowing, overlay;
	private int stillId = -1, flowingId = -1, overlayId = -1;

	// the block being drawn
	private float baseY, bottom;
	private int tint, sideLight;
	private @Nullable CardinalLighting cardinal;
	private float sum, weight;
	private double flowX, flowZ;

	FluidPath(MeshBuildContext ctx) {
		this.ctx = ctx;
	}

	void configure(FluidStateModelSet models) {
		if (this.models != models) {
			this.models = models;
			this.renderer = new FluidRenderer(models);
			this.kind = null;
		}
	}

	/** Forgets what depends on the loaded resources. */
	void reset() {
		kind = null;
		still = null;
		flowing = null;
		overlay = null;
		tintSource = null;
	}

	void tesselate(BlockState state, FluidState fluid, int cell) {
		Fluid type = fluid.getType();
		if (type != kind) {
			prepare(type, fluid);
		}
		quads = 0;
		if (plain) {
			draw(state, fluid, type, cell);
		} else {
			vertex = 0;
			pending = false;
			renderer.tesselate(ctx.view, ctx.pos, this, state, fluid);
			flush();
		}
		if (quads > 0) {
			ctx.markAnimated(stillId);
			ctx.markAnimated(flowingId);
			ctx.markAnimated(overlayId);
		}
	}

	private void prepare(Fluid type, FluidState fluid) {
		kind = type;
		// A handler a mod registered decides everything about how its fluid is drawn; only the default is known here.
		plain = FluidRenderingRegistry.getOverride(type) == null;
		// The flow direction is the fluid's own business; only the four vanilla fluids are known to use the standard rule.
		knownFlow = type == Fluids.WATER || type == Fluids.FLOWING_WATER || type == Fluids.LAVA || type == Fluids.FLOWING_LAVA;
		FluidModel model = models.get(fluid);
		kindLayer = model.layer();
		tintSource = model.tintSource();
		still = model.stillMaterial().sprite();
		flowing = model.flowingMaterial().sprite();
		overlay = model.overlayMaterial() != null ? model.overlayMaterial().sprite() : null;
		stillId = animatedId(model.stillMaterial());
		flowingId = animatedId(model.flowingMaterial());
		overlayId = animatedId(model.overlayMaterial());
	}

	private static int animatedId(Material.@Nullable Baked material) {
		if (material == null) {
			return -1;
		}
		TextureAtlasSprite sprite = material.sprite();
		return sprite.contents().isAnimated() ? Chloride.sprites().animatedId(sprite) : -1;
	}

	// ---------------------------------------------------------------- the own mesher

	private static boolean same(Fluid type, BlockState state) {
		return state.getFluidState().getType().isSame(type);
	}

	/** Whether the block's shape covers a fluid face of the given height that looks in the given direction. */
	private static boolean covers(Direction direction, float height, BlockState state) {
		VoxelShape cover = state.getFaceOcclusionShape(direction.getOpposite());
		if (cover == Shapes.empty()) {
			return false;
		}
		if (cover == Shapes.block()) {
			return direction != Direction.UP || height == 1.0F;
		}
		return Shapes.blockOccludes(Shapes.box(0.0, 0.0, 0.0, 1.0, height, 1.0), cover, direction);
	}

	private void draw(BlockState state, FluidState fluid, Fluid type, int cell) {
		BlockState[] states = ctx.states;
		BlockState down = states[cell - Win.DY], up = states[cell + Win.DY];
		BlockState north = states[cell - Win.DZ], south = states[cell + Win.DZ];
		BlockState west = states[cell - Win.DX], east = states[cell + Win.DX];
		// A side is hidden by the same fluid beside it, or by the block the fluid sits in (a waterlogged block).
		boolean renderUp = !same(type, up);
		boolean renderDown = !same(type, down) && !covers(Direction.UP, 1.0F, state) && !covers(Direction.DOWN, SOURCE_HEIGHT, down);
		boolean renderNorth = !same(type, north) && !covers(Direction.SOUTH, 1.0F, state);
		boolean renderSouth = !same(type, south) && !covers(Direction.NORTH, 1.0F, state);
		boolean renderWest = !same(type, west) && !covers(Direction.EAST, 1.0F, state);
		boolean renderEast = !same(type, east) && !covers(Direction.WEST, 1.0F, state);
		if (!(renderUp || renderDown || renderEast || renderWest || renderNorth || renderSouth)) {
			return;
		}
		BlockPos pos = ctx.pos;
		tint = tintSource != null ? tintSource.colorInWorld(state, ctx.view, pos) : -1;
		CardinalLighting cardinal = ctx.view.cardinalLighting();
		this.cardinal = cardinal;

		float heightSelf = height(type, cell, state);
		float heightNorthEast, heightNorthWest, heightSouthEast, heightSouthWest;
		if (heightSelf >= 1.0F) {
			heightNorthEast = 1.0F;
			heightNorthWest = 1.0F;
			heightSouthEast = 1.0F;
			heightSouthWest = 1.0F;
		} else {
			float heightNorth = height(type, cell - Win.DZ, north);
			float heightSouth = height(type, cell + Win.DZ, south);
			float heightEast = height(type, cell + Win.DX, east);
			float heightWest = height(type, cell - Win.DX, west);
			heightNorthEast = corner(type, heightSelf, heightNorth, heightEast, cell - Win.DZ + Win.DX);
			heightNorthWest = corner(type, heightSelf, heightNorth, heightWest, cell - Win.DZ - Win.DX);
			heightSouthEast = corner(type, heightSelf, heightSouth, heightEast, cell + Win.DZ + Win.DX);
			heightSouthWest = corner(type, heightSelf, heightSouth, heightWest, cell + Win.DZ - Win.DX);
		}

		float x = pos.getX() & 15;
		float y = pos.getY() & 15;
		float z = pos.getZ() & 15;
		baseY = y;
		bottom = renderDown ? INSET : 0.0F;
		int lightHere = LightCoordsUtil.max(ctx.lightAt(state, cell), ctx.lightAt(up, cell + Win.DY));

		if (renderUp && !covers(Direction.UP, Math.min(Math.min(heightNorthWest, heightSouthWest), Math.min(heightSouthEast, heightNorthEast)), up)) {
			heightNorthWest -= INSET;
			heightSouthWest -= INSET;
			heightSouthEast -= INSET;
			heightNorthEast -= INSET;
			flow(fluid, type, cell);
			float u00, u01, u10, u11, v00, v01, v10, v11;
			if (flowX == 0.0 && flowZ == 0.0) {
				TextureAtlasSprite sprite = still;
				u00 = sprite.getU0();
				v00 = sprite.getV0();
				u01 = u00;
				v01 = sprite.getV1();
				u10 = sprite.getU1();
				v10 = v01;
				u11 = u10;
				v11 = v00;
			} else {
				// The flowing texture is turned to point the way the fluid runs.
				float angle = (float) Mth.atan2(flowZ, flowX) - (float) (Math.PI / 2);
				float s = Mth.sin(angle) * 0.25F;
				float c = Mth.cos(angle) * 0.25F;
				TextureAtlasSprite sprite = flowing;
				u00 = sprite.getU(0.5F + (-c - s));
				v00 = sprite.getV(0.5F + (-c + s));
				u01 = sprite.getU(0.5F + (-c + s));
				v01 = sprite.getV(0.5F + (c + s));
				u10 = sprite.getU(0.5F + (c + s));
				v10 = sprite.getV(0.5F + (c - s));
				u11 = sprite.getU(0.5F + (c - s));
				v11 = sprite.getV(0.5F + (-c - s));
			}
			int color = ARGB.scaleRGB(tint, cardinal.up());
			quad(x + 0.0F, y + heightNorthWest, z + 0.0F, u00, v00, x + 0.0F, y + heightSouthWest, z + 1.0F, u01, v01, x + 1.0F, y + heightSouthEast, z + 1.0F, u10, v10,
					x + 1.0F, y + heightNorthEast, z + 0.0F, u11, v11, color, lightHere, seenFromBelow(type, cell + Win.DY));
		}

		if (renderDown) {
			TextureAtlasSprite sprite = still;
			float u0 = sprite.getU0(), u1 = sprite.getU1(), v0 = sprite.getV0(), v1 = sprite.getV1();
			int light = LightCoordsUtil.max(ctx.lightAt(down, cell - Win.DY), ctx.lightAt(state, cell));
			int color = ARGB.scaleRGB(tint, cardinal.down());
			quad(x, y + bottom, z, u0, v0, x + 1.0F, y + bottom, z, u1, v0, x + 1.0F, y + bottom, z + 1.0F, u1, v1, x, y + bottom, z + 1.0F, u0, v1, color, light, false);
		}

		sideLight = lightHere;
		side(Direction.NORTH, renderNorth, north, heightNorthWest, heightNorthEast, x, z + INSET, x + 1.0F, z + INSET);
		side(Direction.EAST, renderEast, east, heightNorthEast, heightSouthEast, x + 1.0F - INSET, z, x + 1.0F - INSET, z + 1.0F);
		side(Direction.SOUTH, renderSouth, south, heightSouthEast, heightSouthWest, x + 1.0F, z + 1.0F - INSET, x, z + 1.0F - INSET);
		side(Direction.WEST, renderWest, west, heightSouthWest, heightNorthWest, x + INSET, z + 1.0F, x + INSET, z);
	}

	private void side(Direction direction, boolean render, BlockState beside, float height0, float height1, float x0, float z0, float x1, float z1) {
		if (!render || covers(direction, Math.max(height0, height1), beside)) {
			return;
		}
		TextureAtlasSprite sprite = flowing;
		boolean overlaid = false;
		if (overlay != null) {
			// Against glass, ice and leaves the fluid shows its overlay texture, and only from the outside.
			Block block = beside.getBlock();
			if (FluidRenderingRegistry.isBlockTransparent(block) || block instanceof LeavesBlock) {
				sprite = overlay;
				overlaid = true;
			}
		}
		float u0 = sprite.getU(0.0F);
		float u1 = sprite.getU(0.5F);
		float v01 = sprite.getV((1.0F - height0) * 0.5F);
		float v02 = sprite.getV((1.0F - height1) * 0.5F);
		float v1 = sprite.getV(0.5F);
		float shade = direction.getAxis() == Direction.Axis.Z ? cardinal.north() : cardinal.west();
		int color = ARGB.scaleRGB(tint, cardinal.up() * shade);
		float y = baseY;
		quad(x0, y + height0, z0, u0, v01, x1, y + height1, z1, u1, v02, x1, y + bottom, z1, u1, v1, x0, y + bottom, z0, u0, v1, color, sideLight, !overlaid);
	}

	/** One face, and the same face turned around when it can be seen from behind. */
	private void quad(float x0, float y0, float z0, float u0, float v0, float x1, float y1, float z1, float u1, float v1, float x2, float y2, float z2, float u2,
			float v2, float x3, float y3, float z3, float u3, float v3, int color, int light, boolean bothWays) {
		QuadData q = ctx.quad;
		q.layer = kindLayer;
		for (int i = 0; i < 4; i++) {
			q.color[i] = color;
			q.light[i] = light;
		}
		q.x[0] = x0;
		q.y[0] = y0;
		q.z[0] = z0;
		q.u[0] = u0;
		q.v[0] = v0;
		q.x[2] = x2;
		q.y[2] = y2;
		q.z[2] = z2;
		q.u[2] = u2;
		q.v[2] = v2;
		for (int pass = 0; pass < (bothWays ? 2 : 1); pass++) {
			int a = pass == 0 ? 1 : 3, b = pass == 0 ? 3 : 1;
			q.x[a] = x1;
			q.y[a] = y1;
			q.z[a] = z1;
			q.u[a] = u1;
			q.v[a] = v1;
			q.x[b] = x3;
			q.y[b] = y3;
			q.z[b] = z3;
			q.u[b] = u3;
			q.v[b] = v3;
			q.face = QuadInfo.bucket(q.x, q.y, q.z);
			ctx.sink.put(q);
			quads++;
		}
	}

	/** How high the fluid stands in a cell: 1 under more of the same, 0 where it could flow to, -1 against something solid. */
	private float height(Fluid type, int cell, BlockState state) {
		FluidState fluid = state.getFluidState();
		if (type.isSame(fluid.getType())) {
			return same(type, ctx.states[cell + Win.DY]) ? 1.0F : fluid.getOwnHeight();
		}
		return !state.isSolid() ? 0.0F : -1.0F;
	}

	/** The surface height at a corner: the weighted mean of the up to four cells that meet there. */
	private float corner(Fluid type, float self, float alongZ, float alongX, int diagonal) {
		if (alongX >= 1.0F || alongZ >= 1.0F) {
			return 1.0F;
		}
		sum = 0.0F;
		weight = 0.0F;
		if (alongX > 0.0F || alongZ > 0.0F) {
			float across = height(type, diagonal, ctx.states[diagonal]);
			if (across >= 1.0F) {
				return 1.0F;
			}
			weigh(across);
		}
		weigh(self);
		weigh(alongX);
		weigh(alongZ);
		return sum / weight;
	}

	/** Nearly full cells count ten times, so a source block's surface stays flat next to a trickle. */
	private void weigh(float height) {
		if (height >= 0.8F) {
			sum += height * 10.0F;
			weight += 10.0F;
		} else if (height >= 0.0F) {
			sum += height;
			weight++;
		}
	}

	/** Whether the top face can be seen from below: some cell around the one above is neither this fluid nor solid. */
	private boolean seenFromBelow(Fluid type, int above) {
		BlockState[] states = ctx.states;
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				BlockState state = states[above + dx * Win.DX + dz * Win.DZ];
				if (!same(type, state) && !state.isSolidRender()) {
					return true;
				}
			}
		}
		return false;
	}

	/** The horizontal direction the fluid runs in, into {@link #flowX} and {@link #flowZ}; both zero for still fluid. */
	private void flow(FluidState fluid, Fluid type, int cell) {
		if (!knownFlow) {
			Vec3 flow = fluid.getFlow(ctx.view, ctx.pos);
			flowX = flow.x;
			flowZ = flow.z;
			return;
		}
		BlockState[] states = ctx.states;
		double x = 0.0, y = 0.0, z = 0.0;
		for (Direction direction : SIDES) {
			int beside = cell + Win.STEP[direction.ordinal()];
			BlockState besideState = states[beside];
			FluidState besideFluid = besideState.getFluidState();
			if (!besideFluid.isEmpty() && !besideFluid.getType().isSame(type)) {
				continue;
			}
			// It runs towards lower fluid beside it, and towards an edge it can pour over.
			float besideHeight = besideFluid.getOwnHeight();
			float drop = 0.0F;
			if (besideHeight == 0.0F) {
				if (!besideState.is(BlockTags.BLOCKS_FLUID_FLOW)) {
					FluidState below = states[beside - Win.DY].getFluidState();
					if (below.isEmpty() || below.getType().isSame(type)) {
						besideHeight = below.getOwnHeight();
						if (besideHeight > 0.0F) {
							drop = fluid.getOwnHeight() - (besideHeight - SOURCE_HEIGHT);
						}
					}
				}
			} else if (besideHeight > 0.0F) {
				drop = fluid.getOwnHeight() - besideHeight;
			}
			if (drop != 0.0F) {
				x += direction.getStepX() * drop;
				z += direction.getStepZ() * drop;
			}
		}
		if (fluid.getValue(FlowingFluid.FALLING)) {
			// Falling fluid that runs down a wall points mostly down, which leaves little of the sideways pull.
			for (Direction direction : SIDES) {
				int beside = cell + Win.STEP[direction.ordinal()];
				if (wall(type, beside, direction, 0) || wall(type, beside + Win.DY, direction, 1)) {
					double length = Math.sqrt(x * x + y * y + z * z);
					if (length < 1.0E-5F) {
						x = 0.0;
						y = 0.0;
						z = 0.0;
					} else {
						x = x / length;
						y = y / length;
						z = z / length;
					}
					x = x + 0.0;
					y = y + -6.0;
					z = z + 0.0;
					break;
				}
			}
		}
		double length = Math.sqrt(x * x + y * y + z * z);
		if (length < 1.0E-5F) {
			flowX = 0.0;
			flowZ = 0.0;
		} else {
			flowX = x / length;
			flowZ = z / length;
		}
	}

	/** Whether the cell beside a falling fluid is a wall for it: not the fluid itself, not ice, and sturdy on that side. */
	private boolean wall(Fluid type, int cell, Direction direction, int up) {
		BlockState state = ctx.states[cell];
		if (same(type, state)) {
			return false;
		}
		if (state.getBlock() instanceof IceBlock) {
			return false;
		}
		BlockPos pos = ctx.pos;
		return state.isFaceSturdy(ctx.view, scratch.set(pos.getX() + direction.getStepX(), pos.getY() + up, pos.getZ() + direction.getStepZ()), direction);
	}

	// ---------------------------------------------------------------- fluids with a handler of their own: through vanilla's renderer

	@Override
	public VertexConsumer getBuilder(ChunkSectionLayer layer) {
		flush();
		this.layer = layer;
		return this;
	}

	@Override
	public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
		flush();
		QuadData q = ctx.quad;
		int i = vertex;
		q.x[i] = x;
		q.y[i] = y;
		q.z[i] = z;
		q.color[i] = color;
		q.u[i] = u;
		q.v[i] = v;
		q.light[i] = light;
		endVertex();
	}

	private void endVertex() {
		if (++vertex == 4) {
			vertex = 0;
			QuadData q = ctx.quad;
			q.layer = layer;
			q.face = QuadInfo.bucket(q.x, q.y, q.z);
			ctx.sink.put(q);
			quads++;
		}
	}

	/** Ends a vertex that was given piece by piece. */
	private void flush() {
		if (pending) {
			pending = false;
			endVertex();
		}
	}

	@Override
	public VertexConsumer addVertex(float x, float y, float z) {
		flush();
		QuadData q = ctx.quad;
		q.x[vertex] = x;
		q.y[vertex] = y;
		q.z[vertex] = z;
		q.color[vertex] = -1;
		q.u[vertex] = 0.0F;
		q.v[vertex] = 0.0F;
		q.light[vertex] = 0;
		pending = true;
		return this;
	}

	@Override
	public VertexConsumer setColor(int red, int green, int blue, int alpha) {
		return setColor((alpha & 0xFF) << 24 | (red & 0xFF) << 16 | (green & 0xFF) << 8 | (blue & 0xFF));
	}

	@Override
	public VertexConsumer setColor(int color) {
		if (pending) {
			ctx.quad.color[vertex] = color;
		}
		return this;
	}

	@Override
	public VertexConsumer setUv(float u, float v) {
		if (pending) {
			ctx.quad.u[vertex] = u;
			ctx.quad.v[vertex] = v;
		}
		return this;
	}

	@Override
	public VertexConsumer setUv1(int u, int v) {
		return this;
	}

	@Override
	public VertexConsumer setUv2(int u, int v) {
		if (pending) {
			ctx.quad.light[vertex] = (u & 0xFFFF) | (v & 0xFFFF) << 16;
		}
		return this;
	}

	@Override
	public VertexConsumer setUv3(float u, float v) {
		return this;
	}

	@Override
	public VertexConsumer setNormal(float x, float y, float z) {
		return this;
	}

	@Override
	public VertexConsumer setLineWidth(float width) {
		return this;
	}
}
