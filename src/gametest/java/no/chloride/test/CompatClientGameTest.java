package no.chloride.test;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.network.chat.Component;
import no.chloride.api.ChlorideApi;
import no.chloride.api.ShaderMenus;
import no.chloride.api.ShaderMenuProvider;
import no.chloride.api.TerrainPass;
import no.chloride.api.TerrainShaderHook;
import no.chloride.compat.LightshadeMenu;
import no.chloride.compat.guard.ConflictTable;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;
import no.chloride.core.MixinGate;
import no.chloride.core.ModuleId;

public final class CompatClientGameTest implements FabricClientGameTest {
	private static final List<String> PERFORMANCE_MODS = List.of(
			"claude_skarpblikk", "claude_lyssnar", "claude_optimalisering", "claude_kvikksteg");
	private int checks;

	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(client -> {
			FabricLoader loader = FabricLoader.getInstance();
			guard(loader);
			if (Boolean.getBoolean("chloride.test.performanceMods")) {
				check(MixinGate.conflict() == null && MixinGate.mixinsApplied(ModuleId.COMPAT),
						"coexistence run starts with compat active and no renderer conflict");
			}
			if (Boolean.getBoolean("chloride.test.lightshade")) {
				check(loader.isModLoaded("lightshade"), "required Lightshade JAR actually loaded");
			}
			for (String id : expectedMods()) {
				check(loader.isModLoaded(id), "required JAR actually loaded: " + id + " (-Dchloride.test.expectMods)");
			}
			if (!expectedMods().isEmpty()) {
				check(MixinGate.conflict() == null, "the expected mods are not treated as a renderer conflict: " + MixinGate.conflict());
				for (ModuleId module : ModuleId.values()) {
					check(!MixinGate.moduleEnabled(module) || MixinGate.mixinsApplied(module), "mixins of " + module + " applied next to " + expectedMods());
				}
			}
			if (MixinGate.conflict() != null) {
				for (Feature feature : Feature.values()) {
					check(!Chloride.features().on(feature) && MixinGate.conflict().equals(Chloride.features().vetoReason(feature)),
							"runtime conflict veto: " + feature);
				}
				for (ModuleId module : ModuleId.values()) {
					check(!MixinGate.mixinsApplied(module), "conflict blocked mixins of " + module);
				}
				return;
			}
			if (MixinGate.moduleEnabled(ModuleId.COMPAT)) {
				companions(loader);
				menus(loader);
			}
			api();
		});
		modMenu(context);
		// a conflict run instead checks the dialog on the title screen below
		if (MixinGate.conflict() == null) try (var world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			if (Boolean.getBoolean("chloride.test.performanceMods") || Boolean.getBoolean("chloride.test.lightshade") || !expectedMods().isEmpty()) {
				check(context.computeOnClient(mc -> mc.level != null && !mc.levelRenderer.visibleSections().isEmpty()),
						"companion mods rendered terrain in an integrated world");
			}
			if (Boolean.getBoolean("chloride.test.lightshade")) {
				check(context.computeOnClient(mc -> Chloride.terrainShaderHook() != null),
						"Lightshade shader pack has an active terrain hook in the rendered world");
			}
			fabricHooks(context);
		}
		if (MixinGate.conflict() != null && MixinGate.moduleEnabled(ModuleId.COMPAT)) {
			context.waitForScreen(AlertScreen.class);
			check(context.computeOnClient(mc -> mc.gui.screen().getNarrationMessage().getString().contains(MixinGate.conflict())),
					"conflict dialog identifies the renderer");
			context.clickScreenButton("gui.back");
			context.waitTicks(4);
			check(context.computeOnClient(mc -> mc.gui.screen() instanceof TitleScreen), "conflict dialog closes once");
		}
		ChlorideConfig.LOG.info("[Chloride compat test] {} checks passed", checks);
	}

	private void guard(FabricLoader loader) {
		Set<String> breaks = loader.getModContainer("chloride").orElseThrow().getMetadata().getDependencies().stream()
				.filter(dep -> dep.getKind() == ModDependency.Kind.BREAKS)
				.map(ModDependency::getModId).collect(Collectors.toSet());
		check(breaks.containsAll(List.of("sodium", "vulkanmod", "nvidium", "canvas")), "manifest blocks all four renderers");
		check(breaks.containsAll(List.of("iris", "reeses-sodium-options", "sodium-extra", "indium")), "manifest blocks the Sodium-only add-ons");
		var metadata = loader.getModContainer("chloride").orElseThrow().getMetadata();
		Set<String> depends = dependencies(metadata, ModDependency.Kind.DEPENDS);
		check(depends.containsAll(List.of("fabricloader", "minecraft", "java", "fabric-api")), "manifest depends on loader, game, Java and Fabric API: " + depends);
		Set<String> suggests = dependencies(metadata, ModDependency.Kind.SUGGESTS);
		check(suggests.containsAll(List.of("lightshade", "modmenu")) && !suggests.contains("sodium"), "manifest suggests Lightshade and Mod Menu: " + suggests);
		check(metadata.getLicense().contains("MIT") && metadata.getContact().get("sources").orElse("").startsWith("https://github.com/"),
				"manifest names the MIT licence and the source repository");
		for (ConflictTable r : ConflictTable.values()) {
			var id = ConflictTable.detect(r.id::equals, path -> { throw new AssertionError("unexpected resource lookup"); });
			check(id != null && id.renderer() == r && id.evidence().equals(r.id), "guard detects mod ID " + r.id);
			var marker = ConflictTable.detect(other -> false, r.marker::equals);
			check(marker != null && marker.renderer() == r && marker.evidence().equals(r.marker), "guard detects repackaged " + r.id);
		}
		check(ConflictTable.detect(PERFORMANCE_MODS::contains, path -> false) == null, "all four siblings can coexist");
	}

	// Fabric API hooks other mods rely on, counted while Chloride draws the terrain (registered once per JVM)
	private static final java.util.concurrent.atomic.AtomicLongArray HOOKS = new java.util.concurrent.atomic.AtomicLongArray(7);
	private static final String[] HOOK_NAMES = {"LevelRenderEvents.START_MAIN", "LevelRenderEvents.AFTER_OPAQUE_TERRAIN",
			"LevelRenderEvents.BEFORE_TRANSLUCENT_TERRAIN", "LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN", "LevelRenderEvents.END_MAIN",
			"HudElementRegistry element", "LevelTerrainRenderContext.sectionsToRender() present"};
	private static boolean hooksRegistered;

	/**
	 * The Fabric API rendering hooks that Modrinth mods use (minimaps, waypoints, outlines, HUD mods) still fire while
	 * Chloride's draw plan draws the terrain: the level render events around the terrain passes, a HUD element, and
	 * the terrain context's section list.
	 */
	private void fabricHooks(ClientGameTestContext context) {
		context.runOnClient(mc -> {
			if (hooksRegistered) {
				return;
			}
			hooksRegistered = true;
			net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.START_MAIN.register(c -> {
				HOOKS.incrementAndGet(0);
				if (c.sectionsToRender() != null) {
					HOOKS.incrementAndGet(6);
				}
			});
			net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register(c -> HOOKS.incrementAndGet(1));
			net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BEFORE_TRANSLUCENT_TERRAIN.register(c -> HOOKS.incrementAndGet(2));
			net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register(c -> HOOKS.incrementAndGet(3));
			net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.END_MAIN.register(c -> HOOKS.incrementAndGet(4));
			net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
					net.minecraft.resources.Identifier.fromNamespaceAndPath("chloride_test", "compat_probe"), (graphics, delta) -> HOOKS.incrementAndGet(5));
		});
		long[] before = new long[HOOKS.length()];
		for (int i = 0; i < before.length; i++) {
			before[i] = HOOKS.get(i);
		}
		context.waitTicks(20);
		boolean drawing = context.computeOnClient(mc -> Chloride.terrain().drawing());
		boolean expectDrawing = MixinGate.conflict() == null && !Chloride.features().safeMode() && !MixinGate.safeModeAtStart()
				&& Chloride.features().on(Feature.DRAW_PLAN);
		StringBuilder counts = new StringBuilder();
		for (int i = 0; i < before.length; i++) {
			long n = HOOKS.get(i) - before[i];
			counts.append(HOOK_NAMES[i]).append('=').append(n).append(i + 1 < before.length ? ", " : "");
			check(n > 0, "Fabric API hook fires with Chloride " + (drawing ? "drawing" : "stepped aside") + ": " + HOOK_NAMES[i]);
		}
		if (expectDrawing) {
			check(drawing, "Chloride's draw plan drew the frames in which the Fabric hooks fired");
		}
		ChlorideConfig.LOG.info("[Chloride compat test] Fabric API hooks over 20 ticks ({}): {}", drawing ? "multidraw" : "vanilla draw", counts);
	}

	private static Set<String> dependencies(net.fabricmc.loader.api.metadata.ModMetadata metadata, ModDependency.Kind kind) {
		return metadata.getDependencies().stream().filter(dep -> dep.getKind() == kind).map(ModDependency::getModId).collect(Collectors.toSet());
	}

	/** {@code -Dchloride.test.expectMods=lithium,immediatelyfast}: third-party mods the run must have loaded next to Chloride. */
	private static List<String> expectedMods() {
		String list = System.getProperty("chloride.test.expectMods", "");
		return java.util.Arrays.stream(list.split(",")).map(String::trim).filter(id -> !id.isEmpty()).toList();
	}

	/**
	 * Mod Menu's config button: when Mod Menu is installed, Chloride's {@code "modmenu"} entrypoint gives a factory that
	 * opens the Video Settings screen, and Done goes back to the screen the button was clicked on. Mod Menu's types are
	 * reached by reflection, so the test compiles and runs without Mod Menu (then only the absence is checked).
	 */
	private void modMenu(ClientGameTestContext context) {
		FabricLoader loader = FabricLoader.getInstance();
		if (!loader.isModLoaded("modmenu")) {
			check(Boolean.getBoolean("chloride.test.modMenu") == false, "Mod Menu JAR required by -Dchloride.test.modMenu is loaded");
			ChlorideConfig.LOG.info("[Chloride compat test] Mod Menu not installed: the optional entrypoint stays unloaded");
			return;
		}
		Object entry = loader.getEntrypointContainers("modmenu", Object.class).stream()
				.filter(c -> c.getProvider().getMetadata().getId().equals("chloride"))
				.map(c -> c.getEntrypoint()).findFirst().orElse(null);
		check(entry != null && entry.getClass().getName().equals("no.chloride.ui.ModMenuEntry"), "Chloride registers a Mod Menu entrypoint: " + entry);
		boolean chlorideScreen = MixinGate.conflict() == null && Chloride.features().on(Feature.VIDEO_SCREEN);
		Screen parent = context.computeOnClient(mc -> {
			try {
				// the parent is Mod Menu's own list, as when the player clicks the cog there
				return (Screen) Class.forName("com.terraformersmc.modmenu.api.ModMenuApi")
						.getMethod("createModsScreen", Screen.class).invoke(null, new TitleScreen());
			} catch (ReflectiveOperationException e) {
				throw new AssertionError("Mod Menu API changed: " + e);
			}
		});
		Screen opened = context.computeOnClient(mc -> {
			try {
				// Mod Menu's own lookup: the screen its cog button opens for the mod id "chloride"
				Class<?> modMenu = Class.forName("com.terraformersmc.modmenu.ModMenu");
				check(Boolean.TRUE.equals(modMenu.getMethod("hasConfigScreen", String.class).invoke(null, "chloride")),
						"Mod Menu shows a config button for Chloride");
				Object screen = modMenu.getMethod("getConfigScreen", String.class, Screen.class)
						.invoke(null, "chloride", parent);
				return (Screen) screen;
			} catch (ReflectiveOperationException e) {
				Object factory;
				try {
					factory = entry.getClass().getMethod("getModConfigScreenFactory").invoke(entry);
					return (Screen) factory.getClass().getMethod("create", Screen.class).invoke(factory, parent);
				} catch (ReflectiveOperationException e2) {
					throw new AssertionError("cannot reach the config screen factory: " + e2);
				}
			}
		});
		check(opened != null && (chlorideScreen ? opened instanceof no.chloride.ui.ChlorideVideoSettingsScreen
				: opened instanceof net.minecraft.client.gui.screens.options.VideoSettingsScreen),
				"Mod Menu's config button opens " + (chlorideScreen ? "Chloride's" : "vanilla's") + " Video Settings: " + opened);
		context.runOnClient(mc -> mc.gui.setScreen(opened));
		context.waitTicks(2);
		check(context.computeOnClient(mc -> mc.gui.screen() == opened || mc.gui.screen() instanceof no.chloride.ui.ChlorideVideoSettingsScreen),
				"the Video Settings screen stays open");
		context.clickScreenButton("gui.done");
		context.waitTicks(2);
		check(context.computeOnClient(mc -> mc.gui.screen() == parent), "Done returns to Mod Menu's list");
		context.runOnClient(mc -> mc.gui.setScreen(new TitleScreen()));
		context.waitTicks(1);
		ChlorideConfig.LOG.info("[Chloride compat test] Mod Menu {}: the config button opens {}", loader.getModContainer("modmenu").orElseThrow()
				.getMetadata().getVersion().getFriendlyString(), opened.getClass().getSimpleName());
	}

	private void companions(FabricLoader loader) {
		Map<String, Long> snapshot = Chloride.stats().snapshot();
		for (String id : List.of("claude_skarpblikk", "claude_lyssnar", "claude_optimalisering", "claude_kvikksteg", "claude_flora", "lightshade")) {
			long expected = loader.isModLoaded(id) ? 1L : 0L;
			check(snapshot.getOrDefault("compat.loaded." + id, -1L) == expected, "companion status: " + id);
		}
		if (Boolean.getBoolean("chloride.test.performanceMods")) {
			for (String id : PERFORMANCE_MODS) {
				check(loader.isModLoaded(id), "required JAR actually loaded: " + id);
			}
		}
		for (Feature feature : Feature.values()) {
			if (MixinGate.moduleEnabled(feature.owner()) && MixinGate.mixinsApplied(feature.owner())) {
				String reason = Chloride.features().vetoReason(feature);
				check(reason == null, feature + " unexpectedly vetoed: " + reason);
			}
		}
	}

	private void menus(FabricLoader loader) {
		Screen parent = new TitleScreen();
		if (loader.isModLoaded("lightshade") || !loader.getEntrypointContainers("chloride:shader_menu", ShaderMenuProvider.class).isEmpty()) {
			Minecraft client = Minecraft.getInstance();
			Screen previous = client.gui.screen();
			try {
				check(ShaderMenus.available() && ShaderMenus.open(parent) && client.gui.screen() != previous, "installed shader loader opens its screen");
			} finally {
				client.gui.setScreen(previous);
			}
			return;
		}
		check(!ShaderMenus.available() && !ShaderMenus.open(parent), "missing provider requests the information screen");
		try {
			LightshadeMenu bridge = new LightshadeMenu(MenuFixture.class);
			check(bridge.name().getString().equals("Lightshade"), "reflective bridge identifies the menu");
			int[] attempts = {0};
			ShaderMenuProvider incompatible = new ShaderMenuProvider() {
				@Override
				public Component name() {
					return bridge.name();
				}

				@Override
				public void open(Screen screen) {
					attempts[0]++;
					throw new NoSuchMethodError("intentional incompatible test provider");
				}
			};
			Runnable removeIncompatible = ShaderMenus.register(incompatible);
			Runnable unregister = ShaderMenus.register(bridge);
			try {
				check(ShaderMenus.available() && ShaderMenus.open(parent) && MenuFixture.parent == parent, "openMenu receives the exact parent");
				check(ShaderMenus.open(parent) && attempts[0] == 1, "failed provider is skipped on later clicks");
			} finally {
				removeIncompatible.run();
				unregister.run();
				MenuFixture.parent = null;
			}
			check(!ShaderMenus.open(parent), "removed menu no longer handles a click");
		} catch (NoSuchMethodException e) {
			throw new AssertionError(e);
		}
	}

	public static final class MenuFixture {
		static Screen parent;

		public static void openMenu(Screen screen) {
			parent = screen;
		}
	}

	private void api() {
		var api = ChlorideApi.get();
		check(api.version() == 1, "stable API major version");
		var format = api.terrainFormat();
		check(format.id().equals(Chloride.terrain().format().id())
				&& format.vertexBytes() == format.vertexFormat().getVertexSize()
				&& format.glslInclude().toString().equals("chloride:include/terrain_vertex.glsl"), "API describes the active terrain format");
		check(api.visibility() != null && api.shadowTerrain() != null, "visibility and shadow services are available");
		TerrainShaderHook original = Chloride.terrainShaderHook();
		TerrainShaderHook hook = new TerrainShaderHook() {
			@Override
			public RenderPipeline selectPipeline(TerrainPass pass, RenderPipeline pipeline) {
				return null;
			}

			@Override
			public void afterBind(TerrainPass pass, RenderPass renderPass) {
			}
		};
		try {
			var layer = ChunkSectionLayer.SOLID;
			var pass = new TerrainPass(layer, TerrainPass.Stage.OPAQUE, false, format.id());
			check(hook.selectCompiledPipeline(pass, layer.pipeline(false)) == null,
					"a v1 hook inherits the v1.1 fallback to selectPipeline");
			api.setTerrainShaderHook(hook);
			check(Chloride.terrainShaderHook() == hook, "registered hook reaches the renderer");
			api.setTerrainShaderHook(null);
			check(Chloride.terrainShaderHook() == null, "pack can release its hook");
		} finally {
			api.setTerrainShaderHook(original);
		}
	}

	private void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
		checks++;
	}
}
