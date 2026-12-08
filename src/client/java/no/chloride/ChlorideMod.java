package no.chloride;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.MixinGate;
import no.chloride.core.impl.CoreRuntime;

/**
 * Chloride's client entrypoint: loads {@code config/chloride.json}, notes which of the sister mods are installed (so
 * the settings screens can link to them and features can step aside for them), then starts core: the service registry
 * with its vanilla fallbacks and the modules, loaded by name in the order compat, gpu, mesh, graph, anim, detail, ui
 * ({@code no.chloride.<id>.<Name>Module}; a module that is not merged yet is simply missing and vanilla does its job).
 */
public final class ChlorideMod implements ClientModInitializer {
	public static final String MOD_ID = "chloride";

	/** Mods Chloride knows about and works next to. */
	public enum Companion {
		LIGHTSHADE("lightshade", "Lightshade"),
		SKARPBLIKK("claude_skarpblikk", "Skarpblikk"),
		LYSSNAR("claude_lyssnar", "Lyssnar"),
		LETTFOT("claude_optimalisering", "Lettfot"),
		KVIKKSTEG("claude_kvikksteg", "Kvikksteg");

		public final String modId;
		public final String displayName;

		Companion(String modId, String displayName) {
			this.modId = modId;
			this.displayName = displayName;
		}
	}

	private static final Map<Companion, String> COMPANIONS = new EnumMap<>(Companion.class);
	private static String version = "0.1.0";
	private static String fullVersion = "0.1.0+26.3";
	private static boolean initialized;

	@Override
	public void onInitializeClient() {
		FabricLoader loader = FabricLoader.getInstance();
		fullVersion = loader.getModContainer(MOD_ID)
				.map(c -> c.getMetadata().getVersion().getFriendlyString())
				.orElse(fullVersion);
		version = shortVersion(fullVersion);
		ChlorideConfig.load(loader.getConfigDir());
		detectCompanions(loader);
		CoreRuntime.start(ChlorideMod.class.getClassLoader());
		initialized = true;

		ChlorideConfig.LOG.info("Chloride {}", version);
		ChlorideConfig.LOG.info("Chloride: companions {}", describeCompanions());
		if (ChlorideConfig.safeModeActive()) {
			ChlorideConfig.LOG.warn("Chloride: safe mode is on – every rendering change is off ({})",
					ChlorideConfig.get().safeMode ? "config/chloride.json" : "-D" + ChlorideConfig.SAFE_MODE_PROPERTY);
		}
		if (MixinGate.conflict() != null) {
			ChlorideConfig.LOG.error("Chloride: off – {}", MixinGate.conflict());
		}
	}

	static void detectCompanions(FabricLoader loader) {
		COMPANIONS.clear();
		for (Companion c : Companion.values()) {
			Optional<ModContainer> mod = loader.getModContainer(c.modId);
			mod.ifPresent(m -> COMPANIONS.put(c, m.getMetadata().getVersion().getFriendlyString()));
		}
	}

	/** Chloride's version without the Minecraft suffix, e.g. {@code 0.1.0} (shown as "Chloride 0.1.0"). */
	public static String version() {
		return version;
	}

	/** Chloride's version as the jar names it, e.g. {@code 0.1.0+26.3} (shown on the F3 screen). */
	public static String fullVersion() {
		return fullVersion;
	}

	public static boolean isInitialized() {
		return initialized;
	}

	public static boolean isLoaded(Companion c) {
		return COMPANIONS.containsKey(c);
	}

	/** The installed version of a sister mod, if it is installed. */
	public static Optional<String> companionVersion(Companion c) {
		return Optional.ofNullable(COMPANIONS.get(c));
	}

	/** {@code Lightshade 0.0.1, Skarpblikk –, ...} for the log. */
	public static String describeCompanions() {
		StringJoiner j = new StringJoiner(", ");
		for (Companion c : Companion.values()) {
			j.add(c.displayName + " " + COMPANIONS.getOrDefault(c, "–"));
		}
		return j.toString();
	}

	static String shortVersion(String full) {
		int plus = full.indexOf('+');
		return plus > 0 ? full.substring(0, plus) : full;
	}
}
