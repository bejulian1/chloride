package no.chloride.core.impl;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import no.chloride.config.ChlorideConfig;
import org.jspecify.annotations.Nullable;

/**
 * Hands the section list Chloride prepared to Fabric API's level render context.
 *
 * <p>Fabric API (fabric-rendering-v1) records the terrain list for {@code LevelTerrainRenderContext.sectionsToRender()}
 * with an injection at the <em>return</em> of vanilla's {@code LevelRenderer.prepareChunkRenders*}. When Chloride's draw
 * plan prepares the frame, vanilla's method is not called, so without this bridge the context would report no list to
 * mods that listen to {@code LevelRenderEvents.START_MAIN} or {@code AFTER_OPAQUE_TERRAIN}.
 *
 * <p>Soft by design: the context is found once, by type name, on the field Fabric's mixin adds to {@code LevelRenderer},
 * and its public {@code setSectionsToRender} is called through a method handle. Without Fabric's rendering module, or if
 * a later Fabric API changes the shape, the bridge logs once and does nothing; Chloride keeps drawing either way.
 */
public final class FabricContextBridge {
	private static final String CONTEXT_CLASS = "net.fabricmc.fabric.impl.client.rendering.level.LevelRenderContextImpl";

	private static volatile boolean resolved;
	private static @Nullable MethodHandle getContext;
	private static @Nullable MethodHandle setSections;
	private static boolean failed;

	private FabricContextBridge() {
	}

	/** Called on the render thread with the list Chloride returns instead of vanilla's. */
	public static void publish(LevelRenderer renderer, ChunkSectionsToRender sections) {
		if (!resolved) {
			resolve();
		}
		MethodHandle get = getContext;
		MethodHandle set = setSections;
		if (get == null || set == null || failed) {
			return;
		}
		try {
			Object context = get.invoke(renderer);
			if (context != null) {
				set.invoke(context, sections);
			}
		} catch (Throwable t) {
			failed = true;
			ChlorideConfig.LOG.warn("Chloride: cannot hand the terrain list to Fabric API's render context; "
					+ "LevelTerrainRenderContext.sectionsToRender() stays empty while Chloride draws", t);
		}
	}

	/** True once the bridge found Fabric's context (for tests and the log). */
	public static boolean active() {
		if (!resolved) {
			resolve();
		}
		return getContext != null && setSections != null && !failed;
	}

	private static synchronized void resolve() {
		if (resolved) {
			return;
		}
		try {
			Class<?> contextType = Class.forName(CONTEXT_CLASS, false, LevelRenderer.class.getClassLoader());
			Field field = null;
			for (Field f : LevelRenderer.class.getDeclaredFields()) {
				if (!Modifier.isStatic(f.getModifiers()) && f.getType() == contextType) {
					field = f;
					break;
				}
			}
			if (field == null) {
				ChlorideConfig.LOG.info("Chloride: Fabric API's level render context not found on LevelRenderer; no bridge needed");
			} else {
				field.setAccessible(true);
				MethodHandles.Lookup lookup = MethodHandles.lookup();
				getContext = lookup.unreflectGetter(field);
				setSections = lookup.findVirtual(contextType, "setSectionsToRender",
						MethodType.methodType(void.class, ChunkSectionsToRender.class));
			}
		} catch (ClassNotFoundException e) {
			ChlorideConfig.LOG.info("Chloride: Fabric API's rendering module is not installed; no render-context bridge");
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			getContext = null;
			setSections = null;
			ChlorideConfig.LOG.warn("Chloride: Fabric API's render context changed shape; LevelTerrainRenderContext.sectionsToRender() "
					+ "stays empty while Chloride draws", e);
		} finally {
			resolved = true;
		}
	}
}
