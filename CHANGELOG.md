# Changelog

All notable changes to Chloride are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/) with the Minecraft version as build metadata (`0.1.0+26.3`).

## [Unreleased]

## [0.1.0+26.3] – first public release candidate

The first version, developed in phases on one reference machine (Ryzen 7 2700X, RTX 2080, Vulkan). Each phase has a
benchmark report in `docs/` (Norwegian).

### Added

**Phase 0: research and scaffold**
- Study of the Minecraft 26.3 render path on Vulkan, the Fabric Renderer API and Lightshade's needs
  (`docs/01`), an RTX 2080 Vulkan baseline against vanilla and Sodium, and the architecture (`docs/02`).
- Fabric Loom 26.3 project, the benchmark harness (`tools/bench`: a small Fabric mod that drives the camera and
  times every frame, plus run and analysis scripts).

**Phase 1: modules and the frozen core contract**
- `no.chloride.core`: features with safe mode and vetoes, the service registry with vanilla fallbacks, stats,
  `MixinGate`; one mixin file per module behind a shared plugin; the `checkModuleBorders` build check.
- **ui:** the classic two-column Video Settings screen with *Quality*, *Details*, *Performance*, *Animations*,
  *Other* and *Shaders...* sub-screens, in English and Norwegian with full language parity (`checkLang`).
- **mesh:** Chloride's own section mesher, **Better Grass** (Off / Fast / Fancy) and **Better Snow**, the FRAPI path
  for `FabricBakedModel`s and the Fabric fluid-rendering path.
- **gpu:** the `DrawPlan`: one multi-draw indirect command per section, patched in place.
- **graph:** section visibility, frustum and fog culling.
- **anim** and **detail:** smart animations (animated textures are only updated while visible) with per-group
  switches; sky, stars, fog, clouds, weather, dropped items and particle switches.
- **compat** and **api:** the renderer conflict guard (`breaks` plus detection of repackaged Sodium, Nvidium,
  VulkanMod and Canvas), companion detection, and the public `no.chloride.api` for shader loaders (API v1).
- A client GameTest suite per module, run headless.

**Phase 2: own visibility graph and incremental drawing**
- Chloride's own BFS visibility graph over chunk sections.
- Incremental `DrawPlan` updates, a budgeted upload queue and a visible-first build queue.
- Translated FPS HUD (with 1 % low).
- **API v1.1:** `TerrainShaderHook.selectCompiledPipeline`, so a shader loader can bind its own compiled terrain
  pipeline directly; `ShadowTerrain.draw` binds the frame's globals and buffers itself.

**Phase 2.5: performance**
- Exact frustum and fog clipping while the camera moves: 6–16 % fewer sections drawn in flight than Phases 1 and 2.
- **Fade Lane:** fading-in sections get their own short lane of instance data. A flying frame that changes nothing
  uploads a median of 192 bytes instead of 38 032.
- `DrawPlan.prepare` down to a median of 1.2–1.5 µs in flight (Phase 2: 32.9 µs).
- Upload budget of 0.75 ms per frame; empty (air) sections are no longer built; bulk building for F3 + A.

**F3 line and sharpness check**
- `Chloride 0.1.0+26.3 (block28, multidraw)` in the right column of F3 (`chloride:renderer_chloride`, on in the
  default and performance profiles), plus `chloride:renderer_chloride_details` with live counters (F3 + F6).
- `RendererF3ClientGameTest` measures terrain sharpness up close (RGSS), and showed that the blur seen with
  Lightshade 0.0.2 comes from the shader pack sampling the atlas through the linear sampler, not from Chloride.

**Release preparation**
- Mod Menu integration: the config button opens the Video Settings screen (optional; nothing is loaded without
  Mod Menu).
- `fabric.mod.json`: contact links, `suggests` for Lightshade, Mod Menu and the sister mods, `breaks` extended to
  Iris, Reese's Sodium Options, Sodium Extra and Indium (they need Sodium), `minecraft ~26.3`, `fabric-api >=0.164.0`.
- Compatibility test with Fabric API 0.164.0+26.3, Lithium, ImmediatelyFast, Mod Menu, Lightshade and the sister
  mods, including Fabric's level render events and HUD elements firing while Chloride draws
  ([docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)).
- `-PclientTests=...` to run selected client test classes, `-Pvulkan` for client tests on the Vulkan backend.
- New icon and banner (`tools/render_art.py`), README, contributing guide with the clean-room policy, security
  policy, issue and pull request templates.

### Fixed

- **Fabric API render context:** while Chloride drew the terrain, `LevelTerrainRenderContext.sectionsToRender()` was
  empty for mods listening to `LevelRenderEvents.START_MAIN`/`AFTER_OPAQUE_TERRAIN`, because Fabric API records the list
  at the return of vanilla's `prepareChunkRenders*`, which Chloride's draw plan replaces. Chloride now hands its own
  list to Fabric's context (`core/impl/FabricContextBridge`, soft: it switches itself off if Fabric changes shape).
  Found by the new compatibility test.
- **Phase 2.5:** the 11 % drop in median FPS that Phase 2 had in flight (1 679 → 1 973 FPS at RD 20); a zeroing bug in
  the draw plan.
- **Phase 2.6:** a missing distant section after raising the render distance from 12 to 20 (a hole in the horizon);
  F3 + A at RD 20 from 3 757 ms to 754 ms.
- **Phase 2.7:** Phase 2.6's fix drew sections inside caves that vanilla would not show (up to +128 % sections at
  RD 32). The root cause was vanilla's incremental occlusion search dropping distant neighbours while chunks arrive
  with the camera still; Chloride now refreshes vanilla's own search once building goes quiet, so it only builds what
  vanilla's strict search lists. 0 holes in the client test's 24 positions; F3 + A at RD 20 760 ms.

### Known issues

- Sodium is still 4.5 % faster in the block-city scene at rest (GPU time); A at RD 32 at rest is 6 % slower than
  Phase 2.5 after the Phase 2.7 fix.
- F3 + A at RD 32 takes 1.8–2.1 s (target 1.6 s).
- Dynamic Lights is not implemented (shown greyed out); the *Mipmap Type* setting has no effect yet.
- Lightshade 0.0.2 makes nearby terrain blurry (fixed on Lightshade's side after 0.0.2).

[Unreleased]: https://github.com/bejulian1/chloride/compare/v0.1.0+26.3...HEAD
[0.1.0+26.3]: https://github.com/bejulian1/chloride/releases/tag/v0.1.0+26.3
