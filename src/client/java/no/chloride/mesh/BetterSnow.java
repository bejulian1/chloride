package no.chloride.mesh;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import no.chloride.config.ChlorideConfig;

/**
 * Better Snow: a thin layer of snow drawn under plants, fences, walls and panes that stand on solid ground right next
 * to snow, so a snowfield has no bare holes around them. Only a picture; the world itself is untouched.
 *
 * <p>Plants, fences, fence gates, walls and panes take part by default; an optional
 * {@code assets/chloride/better_snow.json} ({@code {"blocks": ["minecraft:id", "#minecraft:tag", ...]}}) adds more.
 */
public final class BetterSnow {
	private static final Identifier FILE = Identifier.fromNamespaceAndPath("chloride", "better_snow.json");

	private record Table(Set<Block> blocks, List<TagKey<Block>> tags) {
	}

	private static volatile Table table = new Table(Set.of(), List.of());

	private BetterSnow() {
	}

	/** Render thread, after a resource reload. Returns the number of warnings logged (0 or 1). */
	static int reload(ResourceManager resources) {
		int problems = 0;
		Set<Block> blocks = Collections.newSetFromMap(new IdentityHashMap<>());
		List<TagKey<Block>> tags = new ArrayList<>();
		Optional<Resource> file = resources.getResource(FILE);
		if (file.isPresent()) {
			try (Reader reader = file.get().openAsReader()) {
				JsonArray list = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("blocks");
				for (JsonElement e : list) {
					String name = e.getAsString();
					Identifier id = Identifier.tryParse(name.startsWith("#") ? name.substring(1) : name);
					if (id == null) {
						continue;
					}
					if (name.startsWith("#")) {
						tags.add(TagKey.create(Registries.BLOCK, id));
					} else {
						BuiltInRegistries.BLOCK.getOptional(id).ifPresent(blocks::add);
					}
				}
			} catch (Exception e) {
				ChlorideConfig.LOG.warn("[Chloride mesh] could not read {}, using the built-in Better Snow list", FILE, e);
				blocks.clear();
				tags.clear();
				problems++;
			}
		}
		table = new Table(blocks, tags);
		return problems;
	}

	/** Whether a block of this state gets snow under it when it stands beside snow: a listed block that is not itself solid, snow or wet. */
	static boolean catchesSnow(BlockState state) {
		if (state.isAir() || state.isSolidRender() || !state.getFluidState().isEmpty() || state.is(BlockTags.SNOW)) {
			return false;
		}
		Block block = state.getBlock();
		if (block instanceof VegetationBlock || block instanceof FenceBlock || block instanceof FenceGateBlock || block instanceof WallBlock
				|| block instanceof IronBarsBlock) {
			return true;
		}
		Table t = table;
		if (t.blocks.contains(block)) {
			return true;
		}
		for (TagKey<Block> tag : t.tags) {
			if (state.is(tag)) {
				return true;
			}
		}
		return false;
	}

	/** Whether snow can lie on this block: solid, and not one of the blocks snow never settles on. */
	static boolean carriesSnow(BlockState below) {
		return below.isSolidRender() && !below.is(BlockTags.CANNOT_SUPPORT_SNOW_LAYER);
	}

	/**
	 * The decision for one position, read straight from a level: what the mesher decides for the same block, for tests
	 * and tools.
	 */
	public static boolean addsSnow(BlockGetter level, BlockPos pos) {
		if (!catchesSnow(level.getBlockState(pos)) || !carriesSnow(level.getBlockState(pos.below()))) {
			return false;
		}
		for (Direction side : Direction.Plane.HORIZONTAL) {
			if (level.getBlockState(pos.relative(side)).is(BlockTags.SNOW)) {
				return true;
			}
		}
		return false;
	}
}
