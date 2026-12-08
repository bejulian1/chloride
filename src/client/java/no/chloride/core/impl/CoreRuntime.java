package no.chloride.core.impl;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.ChlorideModule;
import no.chloride.core.Feature;
import no.chloride.core.FrameHooks;
import no.chloride.core.FrameInfo;
import no.chloride.core.LightOverlay;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleContext;
import no.chloride.core.ModuleId;
import no.chloride.core.Rebuilds;
import no.chloride.core.SectionEvents;
import no.chloride.core.SectionMesher;
import no.chloride.core.SectionSlots;
import no.chloride.core.SpriteUsage;
import no.chloride.core.Stats;
import no.chloride.core.TerrainDraw;
import no.chloride.core.TerrainStore;
import no.chloride.core.Visibility;
import org.jspecify.annotations.Nullable;

/**
 * Core's state: the service registry with its vanilla fallbacks, the switchboard, stats, slots and frame hooks, and the
 * module loader. A0-internal – modules use {@link no.chloride.core.Chloride} and {@link ModuleContext}.
 */
public final class CoreRuntime {
	public static final FeaturesImpl FEATURES = new FeaturesImpl();
	public static final Stats STATS = new StatsImpl();
	public static final SectionTracker SECTIONS = new SectionTracker();
	static final FrameHooksImpl FRAME_HOOKS = new FrameHooksImpl();
	public static final FrameInfo FRAME = new FrameInfo();
	public static final ChlorideApiImpl API = new ChlorideApiImpl();

	public static final ServiceSlot<SectionMesher> MESHER = new ServiceSlot<>(SectionMesher.class, new Fallbacks.VanillaMesher(),
			Feature.OWN_MESHER, Feature.BETTER_GRASS, Feature.BETTER_SNOW);
	public static final ServiceSlot<TerrainDraw> TERRAIN = new ServiceSlot<>(TerrainDraw.class, new Fallbacks.VanillaTerrainDraw(),
			Feature.DRAW_PLAN, Feature.FACE_CULLING, Feature.COMPACT_FORMAT, Feature.SMOOTH_UPLOAD);
	public static final ServiceSlot<TerrainStore> STORE = new ServiceSlot<>(TerrainStore.class, new Fallbacks.NoTerrainStore(),
			Feature.COMPACT_FORMAT, Feature.SMOOTH_UPLOAD);
	public static final ServiceSlot<Visibility> VISIBILITY = new ServiceSlot<>(Visibility.class, new Fallbacks.VanillaVisibility(),
			Feature.FOG_CULLING, Feature.OWN_GRAPH);
	public static final ServiceSlot<SpriteUsage> SPRITES = new ServiceSlot<>(SpriteUsage.class, new Fallbacks.AllSprites(),
			Feature.SPRITE_CULLING);
	public static final ServiceSlot<LightOverlay> LIGHTS = new ServiceSlot<>(LightOverlay.class, new Fallbacks.NoLights(),
			Feature.DYNAMIC_LIGHTS);
	public static final ServiceSlot<Rebuilds> REBUILDS = new ServiceSlot<>(Rebuilds.class, new Fallbacks.VanillaRebuilds());

	private static final List<ServiceSlot<?>> SERVICES = List.of(MESHER, TERRAIN, STORE, VISIBILITY, SPRITES, LIGHTS, REBUILDS);

	/** What happened to each module at start-up. */
	public enum ModuleState {
		/** Entry class found and {@code init} ran. */
		LOADED,
		/** No entry class yet (module not merged): core's fallbacks are used. */
		MISSING,
		/** Switched off ({@code -Dchloride.module.<id>=false} or config). */
		OFF,
		/** {@code init} threw: its services were reverted and its features vetoed. */
		FAILED
	}

	private static final Map<ModuleId, ModuleState> STATES = new EnumMap<>(ModuleId.class);
	private static volatile boolean started;
	private static boolean registrationOpen;
	private static @Nullable CameraRenderState camera;

	private CoreRuntime() {
	}

	public static boolean started() {
		return started;
	}

	public static @Nullable ModuleState state(ModuleId m) {
		return STATES.get(m);
	}

	public static FrameHooks frameHooks() {
		return FRAME_HOOKS;
	}

	/** Every contract: who provides it, or {@code fallback}. */
	public static Map<String, String> services() {
		Map<String, String> out = new LinkedHashMap<>();
		for (ServiceSlot<?> s : SERVICES) {
			out.put(s.contract().getSimpleName(), s.isProvided() ? s.provider().id() : (s.failed() ? "fallback (failed)" : "fallback"));
		}
		return out;
	}

	/**
	 * Render thread, once, from {@code ChlorideMod.onInitializeClient} after the config is loaded: applies a renderer
	 * conflict, loads and initialises every module in {@link ModuleId#INIT_ORDER}, then closes registration.
	 */
	public static synchronized void start(ClassLoader loader) {
		if (started) {
			return;
		}
		MixinGate.init();
		STATES.put(ModuleId.CORE, MixinGate.moduleEnabled(ModuleId.CORE) ? ModuleState.LOADED : ModuleState.OFF);
		String conflict = MixinGate.conflict();
		if (conflict != null) {
			for (Feature f : Feature.values()) {
				FEATURES.veto(f, conflict);
			}
		}
		FEATURES.refreshModules();
		registrationOpen = true;
		for (ModuleId m : ModuleId.INIT_ORDER) {
			STATES.put(m, load(m, loader));
		}
		registrationOpen = false;
		started = true;

		List<String> states = new ArrayList<>();
		for (ModuleId m : ModuleId.values()) {
			states.add(m.id() + "=" + STATES.get(m).name().toLowerCase(java.util.Locale.ROOT)
					+ (MixinGate.mixinsApplied(m) ? "" : " (no mixins)"));
		}
		ChlorideConfig.LOG.info("Chloride: modules {}", String.join(", ", states));
		ChlorideConfig.LOG.info("Chloride: services {}", services());
	}

	private static ModuleState load(ModuleId m, ClassLoader loader) {
		if (!MixinGate.moduleEnabled(m)) {
			return ModuleState.OFF;
		}
		Class<?> type;
		try {
			type = Class.forName(m.entryClass(), true, loader);
		} catch (ClassNotFoundException e) {
			return ModuleState.MISSING;
		}
		List<ServiceSlot<?>> before = new ArrayList<>();
		for (ServiceSlot<?> s : SERVICES) {
			if (s.provider() != null) {
				before.add(s);
			}
		}
		try {
			ChlorideModule module = (ChlorideModule) type.getDeclaredConstructor().newInstance();
			module.init(new Context(m));
			return ModuleState.LOADED;
		} catch (Throwable t) {
			ChlorideConfig.LOG.error("Chloride: module {} failed to start – its features are off for this session", m.id(), t);
			for (ServiceSlot<?> s : SERVICES) {
				if (s.provider() == m && !before.contains(s)) {
					s.revert();
				}
			}
			for (Feature f : Feature.values()) {
				if (f.owner() == m) {
					FEATURES.veto(f, "module " + m.id() + " failed to start: " + t);
				}
			}
			return ModuleState.FAILED;
		}
	}

	/** A module context; after start-up its {@code provide} throws (tests check the rule with it). */
	public static ModuleContext context(ModuleId m) {
		return new Context(m);
	}

	private record Context(ModuleId module) implements ModuleContext {
		@Override
		public no.chloride.core.Features features() {
			return FEATURES;
		}

		@Override
		public Stats stats() {
			return STATS;
		}

		@Override
		public FrameHooks frameHooks() {
			return FRAME_HOOKS;
		}

		@Override
		public SectionSlots slots() {
			return SECTIONS;
		}

		@Override
		public SectionEvents sectionEvents() {
			return SECTIONS;
		}

		@Override
		public <T> void provide(Class<T> contract, T implementation) {
			if (!registrationOpen) {
				throw new IllegalStateException("provide() is only allowed during ChlorideModule.init");
			}
			for (ServiceSlot<?> s : SERVICES) {
				if (s.contract() == contract) {
					s.provide(module, implementation);
					ChlorideConfig.LOG.info("Chloride: {} provides {}", module.id(), contract.getSimpleName());
					return;
				}
			}
			throw new IllegalArgumentException(contract.getName() + " is not a Chloride service contract");
		}
	}

	// ------------------------------------------------------------------ hooks (core.mixin)

	/** {@code Minecraft.renderFrame}, first. */
	public static void frameStart() {
		FrameInfo f = FRAME;
		f.index++;
		f.nanoTime = System.nanoTime();
		Minecraft mc = Minecraft.getInstance();
		f.renderDistanceChunks = mc.options.getEffectiveRenderDistance();
		f.improvedTransparency = mc.gameRenderer.useImprovedTransparency();
		SECTIONS.drain();
		FRAME_HOOKS.frameStart(f);
	}

	/** {@code LevelRenderer.render}, first. */
	public static void beforeLevelRender(CameraRenderState cameraState) {
		camera = cameraState;
		FrameInfo f = FRAME;
		if (cameraState.pos != null) {
			f.cameraX = cameraState.pos.x;
			f.cameraY = cameraState.pos.y;
			f.cameraZ = cameraState.pos.z;
		}
		f.fogEndBlocks = fogEnd(cameraState.fogData);
		SECTIONS.drain();
		API.checkFormat();
		FRAME_HOOKS.beforeLevelRender(f);
	}

	public static void afterLevelRender() {
		FRAME_HOOKS.afterLevelRender(FRAME);
	}

	public static void clientTick() {
		if (FEATURES.checkGeometry() && Minecraft.getInstance().level != null) {
			ChlorideConfig.LOG.info("Chloride: geometry settings changed (epoch {}) – rebuilding chunks", FEATURES.geometryEpoch());
			try {
				REBUILDS.get().all();
			} catch (Throwable t) {
				REBUILDS.fail("all", t);
				REBUILDS.get().all();
			}
		}
		FRAME_HOOKS.clientTick();
	}

	public static void resourcesReloaded() {
		FRAME_HOOKS.resourcesReloaded();
	}

	public static void levelChanged(@Nullable ClientLevel level) {
		Visibility v = VISIBILITY.get();
		try {
			v.invalidate();
		} catch (Throwable t) {
			VISIBILITY.fail("invalidate", t);
		}
		SECTIONS.levelChanged(level);
	}

	/** The camera of the current {@code LevelRenderer.render}, for {@link TerrainPipeline}. */
	static @Nullable CameraRenderState camera() {
		return camera;
	}

	static float fogEnd(@Nullable FogData fog) {
		if (fog == null) {
			return Float.MAX_VALUE;
		}
		float end = Math.min(positiveOrMax(fog.environmentalEnd), positiveOrMax(fog.renderDistanceEnd));
		return end;
	}

	private static float positiveOrMax(float v) {
		return v > 0 && Float.isFinite(v) ? v : Float.MAX_VALUE;
	}
}
