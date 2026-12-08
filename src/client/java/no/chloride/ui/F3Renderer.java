package no.chloride.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import no.chloride.ChlorideMod;
import no.chloride.core.Chloride;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleId;
import org.jspecify.annotations.Nullable;

/**
 * Chloride on the F3 screen, as two entries of Minecraft's own debug entry list – so F3 + F6 shows and switches them like
 * vanilla's:
 * <ul>
 * <li>{@link #ID} {@code chloride:renderer_chloride}, shown with F3 in the default and the performance profile: one line
 * naming the renderer, e.g. {@code Chloride 0.1.0+26.3 (block28, multidraw)};</li>
 * <li>{@link #DETAILS_ID} {@code chloride:renderer_chloride_details}, off until switched on with F3 + F6: Chloride's
 * counters (draw plan, meshing, visibility, animations).</li>
 * </ul>
 * Both write into one group. Minecraft deals the groups out by entry path, the first half to the left column and the rest
 * to the right; with the default profile (memory, position, renderer_chloride, system) Chloride's group opens the right
 * column, right under {@code Terrain Rendering}. The ui module hooks it in ({@code chloride.ui.mixins.json}), so the
 * line is there in safe mode too and says so.
 */
public final class F3Renderer implements DebugScreenEntry {
	public static final Identifier ID = Identifier.fromNamespaceAndPath("chloride", "renderer_chloride");
	public static final Identifier DETAILS_ID = Identifier.fromNamespaceAndPath("chloride", "renderer_chloride_details");
	private static final Identifier GROUP = ID;

	private static volatile @Nullable List<String> lastLeft;
	private static volatile @Nullable List<String> lastRight;

	private final boolean details;

	private F3Renderer(boolean details) {
		this.details = details;
	}

	/** Called once from {@code DebugScreenEntries}' static initialiser with its own map's {@code put}. */
	public static void register(BiConsumer<Identifier, DebugScreenEntry> registry) {
		registry.accept(ID, new F3Renderer(false));
		registry.accept(DETAILS_ID, new F3Renderer(true));
	}

	@Override
	public void display(DebugScreenDisplayer displayer, @Nullable Level level, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
		if (details) {
			List<String> lines = new ArrayList<>();
			Chloride.stats().appendDebug(lines);
			displayer.addToGroup(GROUP, lines);
		} else {
			displayer.addToGroup(GROUP, headline());
		}
	}

	/** Like vanilla's version and renderer lines: shown with Reduced Debug Info too (it tells nothing about the world). */
	@Override
	public boolean isAllowed(boolean reducedDebugInfo) {
		return true;
	}

	/** The renderer line for the running game. Render thread. */
	public static String headline() {
		int on = 0;
		for (ModuleId m : ModuleId.INIT_ORDER) {
			on += MixinGate.moduleEnabled(m) ? 1 : 0;
		}
		boolean safe = Chloride.features().safeMode() || MixinGate.safeModeAtStart();
		return headline(ChlorideMod.fullVersion(), safe, Chloride.terrain().format().id(), Chloride.terrain().drawing(),
				Chloride.terrainShaderHook() != null, on, ModuleId.INIT_ORDER.size());
	}

	/**
	 * {@code Chloride <version> (<format>, multidraw | vanilla draw[, shaders][, <on>/<all> modules])}, or
	 * {@code Chloride <version> (safe mode, vanilla renderer)}.
	 *
	 * @param drawing  Chloride's draw plan drew the last frame (else vanilla prepared it: plan off, device without
	 *                 multi-draw indirect, or stepped aside after an error)
	 * @param shaders  a shader loader replaces the terrain programs (Lightshade with a pack on)
	 */
	public static String headline(String version, boolean safeMode, String format, boolean drawing, boolean shaders, int modulesOn, int modules) {
		StringBuilder sb = new StringBuilder("Chloride ").append(version).append(" (");
		if (safeMode) {
			return sb.append("safe mode, vanilla renderer)").toString();
		}
		sb.append(format).append(", ").append(drawing ? "multidraw" : "vanilla draw");
		if (shaders) {
			sb.append(", shaders");
		}
		if (modulesOn < modules) {
			sb.append(", ").append(modulesOn).append('/').append(modules).append(" modules");
		}
		return sb.append(')').toString();
	}

	// ------------------------------------------------------------------ inspection (tests)

	/** Called with each column the F3 screen draws ({@code DebugScreenOverlay.extractLines}); the list is not kept by vanilla. */
	public static void columnDrawn(boolean left, List<String> lines) {
		if (left) {
			lastLeft = lines;
		} else {
			lastRight = lines;
		}
	}

	/** The lines of the left or right F3 column drawn last, or an empty list before the first F3 frame. */
	public static List<String> lastColumn(boolean left) {
		List<String> l = left ? lastLeft : lastRight;
		return l == null ? List.of() : List.copyOf(l);
	}
}
