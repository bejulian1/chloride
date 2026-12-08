# Compatibility

What Chloride 0.1.0+26.3 has been tested with, how, and what it refuses to run next to. Everything here was run on
8 December 2026 on Linux with an NVIDIA GeForce RTX 2080 (driver 610.43.02), Java 25.0.4.1, Fabric Loader 0.19.5
and **Fabric API 0.164.0+26.3**, from this repository's client GameTests (`tools/kjor.sh`). "OpenGL" runs use
Mesa llvmpipe under Xvfb; "Vulkan" runs use the RTX 2080 through Minecraft's Vulkan backend.

## Results at a glance

| Run | Backend | Mods loaded | Tests | Result |
| --- | --- | --: | --- | --- |
| Chloride alone | OpenGL | 53 | all 9 client test classes (1 802 checks) and the safe-mode run | ✅ |
| Lithium 0.26.2 + ImmediatelyFast 1.17.1 + Mod Menu 21.0.2 | OpenGL | 57 | all 9 client test classes | ✅ after the fix below (the first run found it) |
| Lithium + ImmediatelyFast + Mod Menu | Vulkan | 57 | client (28), compatibility (71), F3 (26 checks, terrain texel-sharp up close) | ✅ |
| Full stack: Lithium, ImmediatelyFast, Mod Menu, Lightshade 0.0.2, TickSight, SwiftDraw, QuietFrame, LuxStride 0.1.0 | Vulkan | 62 | client (28 checks), compatibility (74 checks) | ✅ |

In every run: no crash, no mixin errors or warnings from any mod, no Vulkan errors (`VK_ERROR_*`, device lost), and
all of Chloride's mixins applied next to the other mods. "Mods loaded" counts Fabric API's modules and Minecraft
itself, as Fabric Loader does. In the full-stack run Lightshade drew the terrain through Chloride's API, and Mod
Menu's config button opened Chloride's Video Settings screen.

**Found and fixed by these runs.** Fabric API's `LevelTerrainRenderContext.sectionsToRender()` was `null` while
Chloride drew the terrain, because Fabric records the list at the return of vanilla's `prepareChunkRenders*`, which
Chloride's draw plan replaces. Chloride now hands its own list to Fabric's context. After the fix all five level
render events and a HUD element fired every frame with the list present (81 frames in 20 ticks on OpenGL, 20 on
Vulkan, where QuietFrame caps the unfocused test window).

**Not a compatibility issue.** `MeshClientGameTest` has two micro-timing checks (a quiet frame's median under 20 µs,
90 % of idle frames taking the early return) that fail on the Vulkan backend under the test's virtual display with
or without other mods (Chloride alone: median 28.5 µs). They pass on OpenGL with and without the mods above. The
Vulkan compatibility runs therefore run the client, compatibility and F3 test classes.

## Requirements

| Dependency | Declared in `fabric.mod.json` | Notes |
| --- | --- | --- |
| Minecraft | `~26.3` | 26.3 and its hotfixes. Chloride mixes into the renderer, so a new minor version needs a new Chloride. |
| Fabric Loader | `>=0.19.5` | |
| Java | `>=25` | |
| Fabric API | `>=0.164.0` | Tested with 0.164.0+26.3. Chloride uses `fabric-renderer-api-v1` (FRAPI), `fabric-rendering-v1` (block colours, HUD elements), `fabric-rendering-fluids-v1` and `fabric-lifecycle-events-v1`. |

## Fabric API hooks other mods use

Mods on Modrinth often draw through Fabric API instead of mixing into the renderer themselves. These keep working
with Chloride:

| Hook | Status | How it is covered |
| --- | --- | --- |
| **Fabric Renderer API (FRAPI)**: `FabricBakedModel`/`FabricModel`, `QuadEmitter`, `MutableQuadView`, `QuadTransform`, `SpriteFinder` | ✅ | Chloride's mesher implements the FRAPI path (`mesh/FrapiPath`), so custom block models with emitted quads are meshed by Chloride. Covered by `MeshClientGameTest`. |
| **Block colours** (`BlockColorRegistry`, the 26.3 successor of `ColorProviderRegistry`) and `ColorResolverRegistry` | ✅ | A block with a tint factory registered through `BlockColorRegistry` is meshed through Fabric's model path (`mesh/ModelCache`), so the mod's tint is applied. |
| **Fluid rendering** (`FluidRenderingRegistry`, custom fluid handlers) | ✅ | Chloride's fluid path asks Fabric's registry (`mesh/FluidPath`). |
| **Custom chunk section layers / render types** | ✅ | Chloride draws vanilla's `ChunkSectionLayer`s with vanilla's pipelines, and every quad keeps the layer its model material assigns (26.3 stores the layer per quad). |
| **Level render events** (`LevelRenderEvents.START_MAIN`, `AFTER_OPAQUE_TERRAIN`, `BEFORE/AFTER_TRANSLUCENT_TERRAIN`, `END_MAIN`; the 26.3 successor of `WorldRenderEvents`) | ✅ | `CompatClientGameTest` registers a listener on each and checks they fire, and that `LevelTerrainRenderContext.sectionsToRender()` is present, while Chloride's draw plan draws the frame. |
| **HUD** (`HudElementRegistry`, the 26.3 successor of `HudRenderCallback`) | ✅ | Chloride registers its own FPS element this way; the compat test also adds a probe element and checks it is drawn. |
| **Client lifecycle and tick events** | ✅ | Used by Chloride itself. |

## Mixin overlap (static check)

Chloride applies 58 mixins to 47 Minecraft classes. The mixin targets of the other tested jars were read from their
`@Mixin` annotations and compared with Chloride's:

| Mod | Mixins | Shared target classes | Same methods? |
| --- | --: | --- | --- |
| Lithium 0.26.2 | 291 | `Biome` | No. Lithium overwrites `getTemperature` and wraps `shouldFreeze`; Chloride injects at the head of `getGrassColor`, `getFoliageColor` and `getWaterColor` (swamp colours switch). |
| ImmediatelyFast 1.17.1 | 22 | `Minecraft`, `DebugScreenEntries` | No. ImmediatelyFast hooks `Minecraft.<init>`, `setLevel` and `onResourceLoadFinished`, Chloride `renderFrame` and `tick`. Both add their own F3 entry at the end of `DebugScreenEntries.<clinit>`; the entries have different ids and both show. |
| Mod Menu 21.0.2 | 2 | none | – |
| TickSight 0.1.0 | 17 | `Minecraft`, `CompiledSectionMesh`, `RenderSection`, `LevelExtractor` | Additive injections; tested live (below). |
| SwiftDraw 0.1.0 | 20 | `Minecraft`, `SubmitNodeCollection`, `TextureAtlas` | Additive injections; tested live. |
| QuietFrame 0.1.0 | 5 | `Minecraft` | Tested live. |
| LuxStride 0.1.0 | 9 | none | – |
| Lightshade 0.0.2 | 8 | `Minecraft`, `LevelRenderer`, `LevelExtractor`, `CloudRenderer`, `WeatherEffectRenderer` | Lightshade's terrain integration goes through Chloride's API, not through competing injections. Tested live. |

## Incompatible mods

These replace or extend the same renderer. Chloride declares them in `breaks`, so Fabric Loader refuses to start
and names both mods instead of crashing later with a mixin error:

| Mod (Fabric mod id) | Why |
| --- | --- |
| Sodium (`sodium`) | Another terrain renderer; install one of the two. |
| Iris (`iris`) | Requires Sodium. Use Lightshade for shader packs with Chloride. |
| Reese's Sodium Options (`reeses-sodium-options`) | Sodium's options screen; requires Sodium. Chloride has its own Video Settings. |
| Sodium Extra (`sodium-extra`) | Sodium add-on; requires Sodium. Most of its switches exist in Chloride's *Details*, *Animations* and *Other* screens. |
| Indium (`indium`) | FRAPI for Sodium; not needed, Chloride implements FRAPI itself. (No 26.x release.) |
| Nvidium (`nvidium`) | Mesh-shader renderer on top of Sodium. |
| VulkanMod (`vulkanmod`) | Replaces the whole renderer. |
| Canvas (`canvas`) | Replaces the whole renderer. |

The mod ids were checked against the 26.3 releases on Modrinth (Indium and Canvas: their last releases). A modpack
can override `breaks` with `config/fabric_loader_dependencies.json`. Chloride then still looks for Sodium, Nvidium,
VulkanMod and Canvas by mod id and by a known class file (so a repackaged copy is found too), turns all its mixins
off, and shows a message on the title screen. Vanilla then renders as if Chloride were not installed.

## Not tested

Popular mods that were **not** part of these runs, so their status is unknown: Distant Horizons, Entity Culling,
More Culling, Continuity (connected textures, a FRAPI user), Polytone, Dynamic FPS, FerriteCore, ModernFix, Bobby,
and minimap mods (Xaero's, JourneyMap). Reports are welcome: use the bug report form with the F3 screen and the log.

## How to repeat these runs

```bash
export JAVA_HOME=/path/to/jdk-25
J=/path/to/jars
# OpenGL (llvmpipe): every client test with Lithium, ImmediatelyFast and Mod Menu on the class path
LOGG=kompat-gl tools/kjor.sh klient "-PextraJars=$J/lithium-fabric-0.26.2+mc26.3.jar,$J/ImmediatelyFast-Fabric-1.17.1+26.3.jar,$J/modmenu-21.0.2.jar" \
    -Pchloride.test.expectMods=lithium,immediatelyfast,modmenu -Pchloride.test.modMenu=true
# Vulkan: the full stack, smoke and compatibility tests
LOGG=kompat-vk tools/kjor.sh vulkan "-PextraJars=<all jars, comma-separated>" -PclientTests=ChlorideClientTest,CompatClientGameTest \
    -Pchloride.test.expectMods=lithium,immediatelyfast,modmenu,lightshade,ticksight,swiftdraw,quietframe,luxstride \
    -Pchloride.test.modMenu=true -Pchloride.test.lightshade=true
```

`-Pchloride.test.expectMods` makes the compatibility test fail unless every listed mod actually loaded, all of
Chloride's mixins were applied next to them, and no renderer conflict was reported.
