package no.chloride.api;

import java.util.ServiceLoader;

/** Finds Chloride's implementation through {@code META-INF/services/no.chloride.api.ChlorideApi}. */
final class ApiHolder {
	static final ChlorideApi INSTANCE = ServiceLoader.load(ChlorideApi.class, ChlorideApi.class.getClassLoader())
			.findFirst()
			.orElseThrow(() -> new IllegalStateException("Chloride is not loaded"));

	private ApiHolder() {
	}
}
