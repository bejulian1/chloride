package no.chloride.compat.guard;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleId;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * The shared plugin of every Chloride mixin file ({@code chloride.<module>.mixins.json}). Runs before any Minecraft class
 * is loaded and decides per file, through {@link MixinGate}:
 * <ol>
 * <li>another chunk renderer present – a mod id from {@link #CONFLICTING_MODS} is loaded (packs can override
 * {@code breaks} with {@code fabric_loader_dependencies.json}) or one of its known class files is on the class path
 * (re-packed jar with another id) → <b>no</b> Chloride mixin is applied. Pure resource lookups; no foreign code is
 * loaded;</li>
 * <li>module switched off ({@code -Dchloride.module.<id>=false} / {@code "modules"} in the config) → none of its mixins;</li>
 * <li>safe mode at start-up → only ui's mixins (the screens must keep working).</li>
 * </ol>
 */
public final class ChlorideMixinPlugin implements IMixinConfigPlugin {
	/** Mod ids of chunk renderers Chloride cannot run next to. */
	public static final List<String> CONFLICTING_MODS = Arrays.stream(ConflictTable.values()).map(r -> r.id).toList();
	/** Class files that give such a renderer away even under another mod id. */
	public static final List<String> CONFLICTING_CLASSES = Arrays.stream(ConflictTable.values()).map(r -> r.marker).toList();

	private static boolean conflictChecked;

	private ModuleId module;
	private boolean allowed;

	@Override
	public void onLoad(String mixinPackage) {
		checkConflicts();
		module = ModuleId.ofClass(mixinPackage + ".X");
		allowed = module != null && MixinGate.mixinsAllowed(module);
		if (allowed) {
			MixinGate.markApplied(module);
		} else if (MixinGate.conflict() == null) {
			ChlorideConfig.LOG.info("Chloride: mixins of {} are not applied ({})", mixinPackage, reason(module));
		}
	}

	private static synchronized void checkConflicts() {
		if (conflictChecked) {
			return;
		}
		conflictChecked = true;
		ClassLoader classes = ChlorideMixinPlugin.class.getClassLoader();
		ConflictTable.Match match = ConflictTable.detect(FabricLoader.getInstance()::isModLoaded,
				path -> classes.getResource(path) != null);
		if (match != null) {
			MixinGate.reportConflict(match.reason());
			ChlorideConfig.LOG.error("Chloride detected another renderer: {}. All Chloride mixins and rendering features are disabled. "
					+ "Remove Chloride or {} from the mods folder and restart.", match.reason(), match.renderer().displayName);
		}
	}

	private static String reason(ModuleId module) {
		if (module == null) {
			return "not a Chloride module package";
		}
		if (!MixinGate.moduleEnabled(module)) {
			return "module switched off";
		}
		return "safe mode";
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return allowed && ModuleId.ofClass(mixinClassName) == module;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
