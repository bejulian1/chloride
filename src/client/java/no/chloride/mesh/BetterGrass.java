package no.chloride.mesh;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import no.chloride.config.ChlorideConfig;
import org.jspecify.annotations.Nullable;

/**
 * Better Grass: the sides of grass-like blocks drawn with the texture of their top (or with snow when the block is
 * snowy). Off looks exactly like vanilla. Fast covers every side. Fancy covers a side only where the ground continues
 * downhill on that side, so cliffs keep their dirt.
 *
 * <p>Which blocks take part is a table: built-in defaults, replaced entry by entry by an optional
 * {@code assets/chloride/better_grass.json} from any resource pack. Better Grass never adds a face; it only changes the
 * texture of side faces the model draws anyway.
 */
public final class BetterGrass {
	/** In the table: the side takes the sprite of the block's own top face. */
	static final String TOP = "top";
	static final String OPTION_DIRT_PATH = "betterGrassDirtPath";
	private static final Identifier FILE = Identifier.fromNamespaceAndPath("chloride", "better_grass.json");

	/**
	 * One block's rule: {@code side} is "top" or a sprite id, {@code snowySide} the sprite for the snowy form (may be
	 * absent), {@code tint} asks for the biome's grass colour on a sprite that has no tint of its own, and
	 * {@code option} names a config switch that must be on.
	 */
	record Entry(String side, @Nullable String snowySide, boolean tint, @Nullable String option) {
	}

	private static volatile Map<Block, Entry> table = defaults();

	private BetterGrass() {
	}

	private static Map<Block, Entry> defaults() {
		Map<Block, Entry> map = new IdentityHashMap<>();
		map.put(Blocks.GRASS_BLOCK, new Entry(TOP, "minecraft:block/snow", false, null));
		map.put(Blocks.MYCELIUM, new Entry(TOP, "minecraft:block/snow", false, null));
		map.put(Blocks.PODZOL, new Entry(TOP, "minecraft:block/snow", false, null));
		map.put(Blocks.DIRT_PATH, new Entry("minecraft:block/grass_block_top", null, true, OPTION_DIRT_PATH));
		return map;
	}

	/**
	 * Render thread, after a resource reload: the defaults plus the table file of the loaded packs, when there is one.
	 * Returns the number of warnings logged (0 or 1).
	 */
	static int reload(ResourceManager resources) {
		int problems = 0;
		Map<Block, Entry> map = defaults();
		Optional<Resource> file = resources.getResource(FILE);
		if (file.isPresent()) {
			try (Reader reader = file.get().openAsReader()) {
				JsonObject blocks = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("blocks");
				for (Map.Entry<String, JsonElement> e : blocks.entrySet()) {
					Identifier id = Identifier.tryParse(e.getKey());
					Optional<Block> block = id == null ? Optional.empty() : BuiltInRegistries.BLOCK.getOptional(id);
					if (block.isEmpty()) {
						continue;
					}
					JsonObject o = e.getValue().getAsJsonObject();
					if (!o.has("side")) {
						map.remove(block.get());
						continue;
					}
					map.put(block.get(), new Entry(o.get("side").getAsString(), o.has("snowy_side") ? o.get("snowy_side").getAsString() : null,
							o.has("tint") && o.get("tint").getAsBoolean(), o.has("option") ? o.get("option").getAsString() : null));
				}
			} catch (Exception e) {
				ChlorideConfig.LOG.warn("[Chloride mesh] could not read {}, using the built-in Better Grass table", FILE, e);
				map = defaults();
				problems++;
			}
		}
		table = map;
		return problems;
	}

	static @Nullable Entry entry(Block block) {
		return table.get(block);
	}

	/** Whether the entry's config switch (if it names one) is on. */
	static boolean enabled(Entry entry, ChlorideConfig config) {
		return entry.option() == null || (OPTION_DIRT_PATH.equals(entry.option()) && config.quality.betterGrassDirtPath);
	}

	static boolean isSnowy(BlockState state) {
		return state.hasProperty(BlockStateProperties.SNOWY) && state.getValue(BlockStateProperties.SNOWY);
	}

	/**
	 * The rule itself. A side is covered when the mode is Fast, or when the mode is Fancy and the ground continues on
	 * that side: for a plain block the block diagonally below is the same kind; for a snowy block that block is snowy or
	 * snow, or snow lies right beside it.
	 */
	static boolean covers(ChlorideConfig.Mode mode, boolean snowy, boolean sameKindBelow, boolean snowBelow, boolean snowBeside) {
		return switch (mode) {
			case OFF -> false;
			case FAST -> true;
			case FANCY -> snowy ? (snowBelow || snowBeside) : sameKindBelow;
		};
	}

	/**
	 * The decision for one side of the block at a position, read straight from a level: what the mesher decides for the
	 * same block, for tests and tools. False for blocks Better Grass does not handle and for the top and bottom.
	 */
	public static boolean coversSide(ChlorideConfig.Mode mode, BlockGetter level, BlockPos pos, Direction side) {
		BlockState state = level.getBlockState(pos);
		Entry entry = entry(state.getBlock());
		if (entry == null || side.getAxis().isVertical() || !enabled(entry, ChlorideConfig.get())) {
			return false;
		}
		boolean snowy = isSnowy(state);
		BlockState beside = level.getBlockState(pos.relative(side));
		BlockState below = level.getBlockState(pos.relative(side).below());
		boolean sameKind = below.getBlock() == state.getBlock();
		return covers(mode, snowy, sameKind, (sameKind && isSnowy(below)) || below.is(BlockTags.SNOW), beside.is(BlockTags.SNOW));
	}
}
