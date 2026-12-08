package no.chloride.core;

import java.util.List;
import java.util.Locale;

/**
 * Chloride's parts. Each module lives in {@code no.chloride.<id>}, has its own mixin file
 * {@code chloride.<id>.mixins.json} (mixins in {@code no.chloride.<id>.mixin}) and – except {@link #CORE} – an entry class
 * {@code no.chloride.<id>.<Name>Module} implementing {@link ChlorideModule}, loaded by name. A missing class means the
 * module is not merged yet; core's vanilla fallbacks are used instead.
 *
 * <p>Every module can be switched off for one launch with {@code -Dchloride.module.<id>=false} (Gradle:
 * {@code -Pchloride.module.<id>=false}) or permanently with {@code "modules": {"<id>": false}} in
 * {@code config/chloride.json}: its mixins are not applied, its entry class is not loaded and its {@link Feature}s are off.
 */
public enum ModuleId {
	CORE("Core"),
	COMPAT("Compat"),
	GPU("Gpu"),
	MESH("Mesh"),
	GRAPH("Graph"),
	ANIM("Anim"),
	DETAIL("Detail"),
	UI("Ui");

	/** Load and init order of the modules (core itself is always first and is not in the list). */
	public static final List<ModuleId> INIT_ORDER = List.of(COMPAT, GPU, MESH, GRAPH, ANIM, DETAIL, UI);

	private final String id;
	private final String entryClass;
	private final String mixinPackage;

	ModuleId(String simpleName) {
		this.id = name().toLowerCase(Locale.ROOT);
		this.entryClass = "no.chloride." + id + "." + simpleName + "Module";
		this.mixinPackage = "no.chloride." + id + ".mixin";
	}

	/** {@code core}, {@code gpu}, ... – package name, config key and mixin file name part. */
	public String id() {
		return id;
	}

	/** {@code no.chloride.gpu.GpuModule}; meaningless for {@link #CORE}. */
	public String entryClass() {
		return entryClass;
	}

	/** {@code chloride.gpu.mixins.json} */
	public String mixinConfig() {
		return "chloride." + id + ".mixins.json";
	}

	/** {@code no.chloride.gpu.mixin} */
	public String mixinPackage() {
		return mixinPackage;
	}

	/** The module a class in {@code no.chloride.<id>.**} belongs to, or null for anything else. */
	public static ModuleId ofClass(String className) {
		if (!className.startsWith("no.chloride.")) {
			return null;
		}
		int start = "no.chloride.".length();
		int end = className.indexOf('.', start);
		if (end < 0) {
			return null;
		}
		String pkg = className.substring(start, end);
		for (ModuleId m : values()) {
			if (m.id.equals(pkg)) {
				return m;
			}
		}
		return null;
	}
}
