package no.chloride.mesh;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.jspecify.annotations.Nullable;

/**
 * The world as block models, tint sources and the fluid renderer see it while a section is built. Block states, light
 * and biome colours near the section come from the context's snapshot; everything else is passed on to the region.
 */
final class MeshView implements BlockAndTintGetter {
	private final MeshBuildContext ctx;

	MeshView(MeshBuildContext ctx) {
		this.ctx = ctx;
	}

	@Override
	public BlockState getBlockState(BlockPos pos) {
		int cell = ctx.cellOf(pos.getX(), pos.getY(), pos.getZ());
		return cell >= 0 ? ctx.states[cell] : ctx.region.getBlockState(pos);
	}

	@Override
	public FluidState getFluidState(BlockPos pos) {
		return getBlockState(pos).getFluidState();
	}

	@Override
	public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
		return ctx.region.getBlockEntity(pos);
	}

	@Override
	public int getBrightness(LightLayer layer, BlockPos pos) {
		int cell = ctx.cellOf(pos.getX(), pos.getY(), pos.getZ());
		if (cell < 0) {
			return ctx.region.getBrightness(layer, pos);
		}
		int raw = ctx.rawLight(cell);
		return layer == LightLayer.SKY ? raw >> 20 & 15 : raw >> 4 & 15;
	}

	@Override
	public int getBlockTint(BlockPos pos, ColorResolver resolver) {
		int x = pos.getX(), y = pos.getY(), z = pos.getZ();
		if (ctx.inSection(x, y, z)) {
			return ctx.blend.get(resolver, x, y, z);
		}
		return ctx.region.getBlockTint(pos, resolver);
	}

	@Override
	public CardinalLighting cardinalLighting() {
		return ctx.region.cardinalLighting();
	}

	@Override
	public LevelLightEngine getLightEngine() {
		return ctx.region.getLightEngine();
	}

	@Override
	public int getHeight() {
		return ctx.region.getHeight();
	}

	@Override
	public int getMinY() {
		return ctx.region.getMinY();
	}

	@Override
	public @Nullable Object getBlockEntityRenderData(BlockPos pos) {
		return ctx.region.getBlockEntityRenderData(pos);
	}

	@Override
	public boolean hasBiomes() {
		return ctx.region.hasBiomes();
	}

	@Override
	public Holder<Biome> getBiomeFabric(BlockPos pos) {
		return ctx.region.getBiomeFabric(pos);
	}
}
