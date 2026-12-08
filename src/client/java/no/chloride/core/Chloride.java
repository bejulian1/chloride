package no.chloride.core;

import no.chloride.api.TerrainShaderHook;
import no.chloride.core.impl.CoreRuntime;
import org.jspecify.annotations.Nullable;

/**
 * Static lookup for hot paths. Always returns something: the module's implementation, or core's vanilla fallback when
 * no module provides the contract, the module is switched off, or the implementation failed earlier in the session.
 */
public final class Chloride {
	private Chloride() {
	}

	@AnyThread
	public static Features features() {
		return CoreRuntime.FEATURES;
	}

	@AnyThread
	public static Stats stats() {
		return CoreRuntime.STATS;
	}

	@AnyThread
	public static SectionSlots slots() {
		return CoreRuntime.SECTIONS;
	}

	/** Fallback: {@code build()} returns null → vanilla's section compiler. */
	@AnyThread
	public static SectionMesher mesher() {
		return CoreRuntime.MESHER.get();
	}

	/** Fallback: {@code prepare()} returns null → vanilla's {@code prepareChunkRenders*}; format {@code block28}. */
	@AnyThread
	public static TerrainDraw terrain() {
		return CoreRuntime.TERRAIN.get();
	}

	/** Phase 2. Fallback: unsupported (every call throws {@link UnsupportedOperationException}); check {@link #hasTerrainStore()}. */
	@AnyThread
	public static TerrainStore store() {
		return CoreRuntime.STORE.get();
	}

	/** True when a module provides a real {@link TerrainStore}. */
	@AnyThread
	public static boolean hasTerrainStore() {
		return CoreRuntime.STORE.isProvided();
	}

	/** Fallback: mirrors {@code LevelRenderer.visibleSections()}, face mask = every bucket. */
	@AnyThread
	public static Visibility visibility() {
		return CoreRuntime.VISIBILITY.get();
	}

	/** Fallback: every sprite counts as visible (vanilla animates everything). */
	@AnyThread
	public static SpriteUsage sprites() {
		return CoreRuntime.SPRITES.get();
	}

	/** Fallback: {@code active() == false}. */
	@AnyThread
	public static LightOverlay lights() {
		return CoreRuntime.LIGHTS.get();
	}

	/** Fallback: vanilla's {@code LevelExtractor.allChanged / setSectionDirty / setBlocksDirty}. */
	@AnyThread
	public static Rebuilds rebuilds() {
		return CoreRuntime.REBUILDS.get();
	}

	/** The per-frame info core fills before {@link FrameHooks.Listener#frameStart}. Render thread only. */
	@RenderThread
	public static FrameInfo frame() {
		return CoreRuntime.FRAME;
	}

	/** The shader loader's hook set through {@code ChlorideApi.setTerrainShaderHook} (Lightshade bridge), or null. gpu calls it. */
	@RenderThread
	public static @Nullable TerrainShaderHook terrainShaderHook() {
		return CoreRuntime.API.shaderHook();
	}
}
