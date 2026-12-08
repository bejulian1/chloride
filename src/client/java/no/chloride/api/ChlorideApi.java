package no.chloride.api;

import org.jspecify.annotations.Nullable;

/**
 * Entry point of the API. Exists when the mod id {@code chloride} is loaded; get it with {@link #get()}.
 */
public interface ChlorideApi {
	int VERSION = 1;

	/** The running Chloride. Throws {@link IllegalStateException} when Chloride is not loaded. */
	static ChlorideApi get() {
		return ApiHolder.INSTANCE;
	}

	/** {@link #VERSION} of the running Chloride. */
	int version();

	/** The terrain vertex format in use now. */
	TerrainFormatInfo terrainFormat();

	/** Called (render thread) when the format changes: setting, safe mode, reload. The shader loader must compile again. */
	void addFormatListener(Runnable listener);

	/** At most one active hook (the shader loader). null removes it. */
	void setTerrainShaderHook(@Nullable TerrainShaderHook hook);

	ShadowTerrain shadowTerrain();

	TerrainVisibility visibility();
}
