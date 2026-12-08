package no.chloride.core.impl;

import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import no.chloride.core.FrameInfo;
import no.chloride.core.SpriteUsage;
import no.chloride.core.TerrainDraw;
import no.chloride.core.Visibility;
import no.chloride.core.VisibleSet;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;

/**
 * Wraps vanilla's {@code prepareChunkRendersIndirect}/{@code prepareChunkRenders} in {@code LevelRenderer.render}:
 * {@code Visibility.update → SpriteUsage.onVisibleSet → TerrainDraw.prepare}. null = vanilla prepares as usual. In safe
 * mode nothing of Chloride runs. A service that throws falls back to vanilla for the session.
 */
public final class TerrainPipeline {
	private TerrainPipeline() {
	}

	public static @Nullable ChunkSectionsToRender prepare(Matrix4fc modelView, boolean respectTranslucentOrder) {
		if (CoreRuntime.FEATURES.safeMode()) {
			return null;
		}
		CameraRenderState camera = CoreRuntime.camera();
		if (camera == null) {
			return null;
		}
		FrameInfo frame = CoreRuntime.FRAME;

		Visibility visibility = CoreRuntime.VISIBILITY.get();
		VisibleSet visible;
		try {
			visible = visibility.update(camera, frame);
		} catch (Throwable t) {
			CoreRuntime.VISIBILITY.fail("update", t);
			visible = CoreRuntime.VISIBILITY.get().update(camera, frame);
		}

		SpriteUsage sprites = CoreRuntime.SPRITES.get();
		try {
			sprites.onVisibleSet(visible);
		} catch (Throwable t) {
			CoreRuntime.SPRITES.fail("onVisibleSet", t);
		}

		if (!CoreRuntime.TERRAIN.isProvided()) {
			return null;
		}
		TerrainDraw draw = CoreRuntime.TERRAIN.get();
		try {
			return draw.prepare(visible, modelView, respectTranslucentOrder, frame);
		} catch (Throwable t) {
			CoreRuntime.TERRAIN.fail("prepare", t);
			return null;
		}
	}
}
