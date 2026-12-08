package no.chloride.core;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import no.chloride.config.ChlorideConfig;
import org.jspecify.annotations.Nullable;

/**
 * Decides at start-up – before any Minecraft class is loaded – which modules' mixins are applied, and remembers it.
 * Asked by the shared mixin plugin ({@code no.chloride.compat.guard.ChlorideMixinPlugin}) for every mixin config, and by
 * {@link Features} so that a feature whose hooks were never applied never claims to be on.
 *
 * <p>Rules, in order: a renderer conflict (reported by the plugin) turns every mixin off; a module switched off
 * ({@code -Dchloride.module.<id>=false} or {@code "modules": {"<id>": false}}) has no mixins; in safe mode only the
 * {@link ModuleId#UI} mixins apply, so the settings screens keep working and safe mode can be turned off again. Safe mode
 * switched on while playing does not remove mixins – they then pass straight through to vanilla.
 *
 * <p>Pure Java: touches only the loader, the config file and system properties.
 */
public final class MixinGate {
	/** {@code -Dchloride.module.<id>=false} switches one module off for this launch. */
	public static final String MODULE_PROPERTY_PREFIX = "chloride.module.";

	private static boolean initialized;
	private static boolean safeModeAtStart;
	private static final Set<ModuleId> ENABLED = EnumSet.noneOf(ModuleId.class);
	private static final Set<ModuleId> APPLIED = EnumSet.noneOf(ModuleId.class);
	private static volatile @Nullable String conflict;

	private MixinGate() {
	}

	/** Reads config and system properties once. Safe to call repeatedly and from any thread. */
	public static synchronized void init() {
		if (initialized) {
			return;
		}
		ChlorideConfig file;
		try {
			Path dir = FabricLoader.getInstance().getConfigDir();
			file = ChlorideConfig.read(dir.resolve(ChlorideConfig.FILE_NAME));
		} catch (RuntimeException e) {
			file = new ChlorideConfig();
		}
		init(file, System.getProperties());
	}

	/** For tests: decides from a given config and properties instead of the real ones. */
	static synchronized void init(ChlorideConfig file, java.util.Properties props) {
		safeModeAtStart = file.safeMode || Boolean.parseBoolean(props.getProperty(ChlorideConfig.SAFE_MODE_PROPERTY));
		ENABLED.clear();
		for (ModuleId m : ModuleId.values()) {
			String prop = props.getProperty(MODULE_PROPERTY_PREFIX + m.id());
			boolean on = prop != null ? !prop.equalsIgnoreCase("false") : file.modules.enabled(m.id());
			if (on) {
				ENABLED.add(m);
			}
		}
		initialized = true;
	}

	/** The module is switched on (its entry class is loaded, its features may run). */
	public static synchronized boolean moduleEnabled(ModuleId m) {
		init();
		return ENABLED.contains(m);
	}

	/** Safe mode was on when the game started (then only ui's mixins were applied). */
	public static synchronized boolean safeModeAtStart() {
		init();
		return safeModeAtStart;
	}

	/** Called by the mixin plugin when another chunk renderer is present. Every mixin is then skipped. */
	public static void reportConflict(String reason) {
		if (conflict == null) {
			conflict = reason;
		}
	}

	/** Why Chloride is off (another renderer found), or null. */
	public static @Nullable String conflict() {
		return conflict;
	}

	/** Should the mixins of this module be applied? See the class comment. */
	public static synchronized boolean mixinsAllowed(ModuleId m) {
		init();
		if (conflict != null || !ENABLED.contains(m)) {
			return false;
		}
		return !safeModeAtStart || m == ModuleId.UI;
	}

	/** The plugin records each mixin config it let through. */
	public static synchronized void markApplied(ModuleId m) {
		APPLIED.add(m);
	}

	/** True when the module's mixin config was loaded and allowed (its hooks are in the game). */
	public static synchronized boolean mixinsApplied(ModuleId m) {
		return APPLIED.contains(m);
	}
}
