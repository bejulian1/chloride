package no.chloride.core.impl;

import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.SectionPos;
import no.chloride.api.ChlorideApi;
import no.chloride.api.ShadowTerrain;
import no.chloride.api.TerrainFormatInfo;
import no.chloride.api.TerrainShaderHook;
import no.chloride.api.TerrainVisibility;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.TerrainVertexFormat;
import org.jspecify.annotations.Nullable;

/**
 * The public API on top of the core contract: the format comes from {@link Chloride#terrain()}, shadows go through
 * {@code TerrainDraw.drawSections}, visibility through {@link Chloride#visibility()}. Found by {@code ChlorideApi.get()}
 * through {@code META-INF/services}; its state is static, so the service instance and core's are the same API.
 */
public final class ChlorideApiImpl implements ChlorideApi {
	private static final CopyOnWriteArrayList<Runnable> FORMAT_LISTENERS = new CopyOnWriteArrayList<>();
	private static volatile @Nullable TerrainShaderHook hook;
	private static volatile @Nullable TerrainVertexFormat lastFormat;
	private static volatile @Nullable TerrainFormatInfo lastInfo;

	private static final ShadowTerrain SHADOWS = (pass, layer, volume) -> Chloride.terrain().drawSections(pass, layer,
			(slot, x, y, z) -> volume.intersects(x, y, z, x + 16, y + 16, z + 16));

	private static final TerrainVisibility VISIBILITY = new TerrainVisibility() {
		@Override
		public boolean isSectionDrawn(int sectionX, int sectionY, int sectionZ) {
			return Chloride.visibility().isSectionDrawn(SectionPos.asLong(sectionX, sectionY, sectionZ));
		}

		@Override
		public boolean isBoxVisible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
			return Chloride.visibility().isBoxVisible(minX, minY, minZ, maxX, maxY, maxZ);
		}
	};

	/** Public for {@link java.util.ServiceLoader}. */
	public ChlorideApiImpl() {
	}

	@Override
	public int version() {
		return VERSION;
	}

	@Override
	public TerrainFormatInfo terrainFormat() {
		TerrainVertexFormat f = Chloride.terrain().format();
		TerrainFormatInfo info = lastInfo;
		if (info == null || f != lastFormat) {
			info = new TerrainFormatInfo(f.id(), f.vertexBytes(), f.vanillaFormat(), f.glslInclude(), true);
			lastInfo = info;
			lastFormat = f;
		}
		return info;
	}

	@Override
	public void addFormatListener(Runnable listener) {
		FORMAT_LISTENERS.add(listener);
	}

	@Override
	public void setTerrainShaderHook(@Nullable TerrainShaderHook newHook) {
		hook = newHook;
	}

	@Override
	public ShadowTerrain shadowTerrain() {
		return SHADOWS;
	}

	@Override
	public TerrainVisibility visibility() {
		return VISIBILITY;
	}

	/** The hook set by the shader loader (gpu reads it through {@code Chloride.terrainShaderHook()}). */
	public @Nullable TerrainShaderHook shaderHook() {
		return hook;
	}

	/** Render thread, once per frame: tell the shader loader when the terrain format object changed. */
	void checkFormat() {
		TerrainVertexFormat now = Chloride.terrain().format();
		TerrainVertexFormat before = lastFormat;
		if (before == null) {
			lastFormat = now;
			return;
		}
		if (now == before) {
			return;
		}
		lastFormat = now;
		lastInfo = null;
		ChlorideConfig.LOG.info("Chloride: terrain format is now {}", now.id());
		for (Runnable r : FORMAT_LISTENERS) {
			try {
				r.run();
			} catch (Throwable t) {
				FORMAT_LISTENERS.remove(r);
				ChlorideConfig.LOG.error("Chloride: a terrain format listener failed and was removed", t);
			}
		}
	}
}
