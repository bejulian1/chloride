<p align="center">
  <img src="docs/images/banner.png" alt="Chloride: clean-room terrain renderer for Minecraft 26.3 on Fabric and Vulkan, MIT licensed" width="100%">
</p>

<p align="center">
  <img alt="Version 0.1.0+26.3" src="https://img.shields.io/badge/version-0.1.0%2B26.3-78E6C8">
  <img alt="Minecraft 26.3" src="https://img.shields.io/badge/Minecraft-26.3-62B47A">
  <img alt="Fabric Loader 0.19.5 or newer" src="https://img.shields.io/badge/Fabric%20Loader-%E2%89%A50.19.5-DBD0B4">
  <img alt="Java 25" src="https://img.shields.io/badge/Java-25-E76F00">
  <img alt="Vulkan" src="https://img.shields.io/badge/Vulkan-renderer-A0C8FF">
  <a href="LICENSE"><img alt="MIT License" src="https://img.shields.io/badge/license-MIT-72DD8F"></a>
</p>

<p align="center"><b>English</b> · <a href="README.no.md">Norsk</a> (the game screens are in English and Norwegian)</p>

**Chloride** is a terrain renderer for Minecraft 26.3 on Fabric. It replaces the way the game decides which chunk
sections to draw, builds their meshes and sends them to the GPU, and it adds a classic two-column **Video Settings**
screen with Better Grass, Better Snow, animation switches and more. It is written from scratch under the MIT licence
(a *clean-room* implementation: no code from Sodium, OptiFine or any other renderer), and it is measured on real
hardware against Sodium on Minecraft's **Vulkan** backend.

Chloride takes Sodium's place in a mod list: install one or the other, not both.

## Features

- **Own BFS visibility graph.** A breadth-first walk through chunk sections from the camera, with exact frustum and
  fog clipping while you move. In flight it draws 6–16 % fewer sections than the earlier designs did, and it only
  builds sections that vanilla's own strict visibility search lists.
- **Multi-draw indirect drawing.** A persistent `DrawPlan` keeps one indirect command per section and patches only
  what changed: preparing a frame takes a median of 1.2–1.5 µs in flight at render distance 20.
- **Fade Lane.** Sections fading in get their own short lane of instance data. A flying frame that changes nothing
  uploads a median of **192 bytes instead of 38 032** (≈ 200×), measured by the GPU client test.
- **Budgeted uploads and a visible-first build queue.** Mesh uploads get a budget of 0.75 ms per frame, visible
  sections are built first, empty (air) sections are skipped, and reloading all chunks (F3 + A) is bulk-built: 760 ms
  at render distance 20.
- **Classic two-column Video Settings** in **English and Norwegian**: *Quality*, *Details*, *Performance*,
  *Animations*, *Other* and *Shaders...*, built from vanilla's own widgets, with tooltips. Vanilla options stay in
  `options.txt`; Chloride's own live in `config/chloride.json`. *Vanilla Video Settings...* is always one click away.
- **Better Grass** (Off / Fast / Fancy) and **Better Snow**, done in the mesher when a section is built, with no
  cost per frame.
- **Smart Animations:** animated textures (water, lava, fire, portals ...) are only updated while they are on screen,
  and each group can be switched off.
- **F3 line** in the right column: `Chloride 0.1.0+26.3 (block28, multidraw)`, plus an optional detail entry with
  live counters (F3 + F6).
- **Fabric Renderer API (FRAPI)** support, so mods with custom block models (`FabricBakedModel`, `QuadEmitter`,
  `ColorProviderRegistry`/`BlockColorRegistry`, custom fluid renderers) keep working.
- **Lightshade API v1.1** (`no.chloride.api`): shader loaders can replace the terrain pipelines, bind their own
  resources, draw shadow passes and open their menu from *Shaders...*. See
  [docs/LIGHTSHADE_ADAPTER_SPEC.md](docs/LIGHTSHADE_ADAPTER_SPEC.md).
- **Mod Menu config button:** the gear icon next to Chloride opens the Video Settings screen.
- **Safe mode and fallbacks.** `"safeMode": true` (or `-Dchloride.safeMode=true` for one launch) turns every
  rendering change off while the screens keep working. If any module fails, vanilla does its job instead.

<p align="center">
  <img src="docs/images/video-settings.png" alt="Chloride's two-column Video Settings screen in game" width="80%">
  <br><sub><i>The Video Settings screen in game (English). Captured by the client GameTest suite.</i></sub>
</p>

<p align="center">
  <img src="docs/images/better-grass.png" alt="Better Grass off and Fancy side by side: the grass top continues down the sides of the grass blocks" width="100%">
  <br><sub><i>Better Grass Off vs Fancy, same camera, from the mesh client test.</i></sub>
</p>

<p align="center">
  <img src="docs/images/f3-line.png" alt="F3 right column with the line Chloride 0.1.0+26.3 (block28, multidraw) under Terrain Rendering" width="62%">
  <br><sub><i>The F3 line on an RTX 2080 with Vulkan 1.4.341.</i></sub>
</p>

## Benchmarks (RTX 2080, Vulkan)

Measured on 7 December 2026 with the harness in [`tools/bench`](tools/bench): **AMD Ryzen 7 2700X, NVIDIA GeForce RTX
2080 (driver 610.43.02), Vulkan, 1920 × 1080, Java 25.0.4.1, `-Xmx6G`, G1 unless noted**, Fabric Loader 0.19.5,
Fabric API 0.164.0+26.3, seed 2080263, headless and muted, every run a fresh game with a fresh copy of the world.
Scene **A** is a dense forest/jungle, **B** a block city with glass, water and lava, **C** a 45-second flight into
new chunks at 30 blocks/s. *Pan* turns the camera at 20°/s.

Each cell is **median FPS / 1 % low FPS / p99 frame time (ms)**, all from the same session. Δ is the change in median
FPS from Sodium 0.9.3-beta.1 to Chloride.

| Scene | RD | Camera | Vanilla | Sodium 0.9.3-beta.1 | **Chloride** | Δ FPS |
|---|--:|---|---|---|---|--:|
| A Forest | 20 | still | 801 / 339 / 2.25 | 1 208 / 419 / 1.74 | **1 300 / 469 / 1.73** | **+7.6 %** |
| A Forest | 20 | pan | 886 / 342 / 2.21 | 1 183 / 453 / 1.60 | **1 325 / 421 / 1.76** | **+12.0 %** |
| A Forest | 32 | still | – | 767 / 421 / 1.98 | **897 / 438 / 1.91** | **+16.9 %** |
| A Forest | 32 | pan | – | 701 / 342 / 2.39 | **891 / 390 / 2.11** | **+27.1 %** |
| B Block city | 20 | still | 900 / 401 / 1.82 | 1 132 / 506 / 1.41 | **1 081 / 530 / 1.39** | −4.5 % |
| B Block city | 20 | pan | 1 375 / 376 / 1.77 | 1 928 / 514 / 1.11 | **1 896 / 519 / 1.27** | −1.7 % |
| C Flight | 12 | flying | – | 4 592 / 452 / 1.10 | **4 829 / 456 / 1.01** | **+5.2 %** |
| C Flight | 20 | flying | 899 / 117 / 5.36 | 1 988 / 262 / 2.51 | **1 973 / 226 / 2.38** | −0.8 % |
| C Flight, ZGC | 20 | flying | – | 1 999 / 266 / 2.65 | **1 986 / 250 / 2.46** | −0.7 % |

What the numbers say, including where Sodium is still ahead:

- **Forest (A): Chloride is faster than Sodium** at both render distances, most when the camera moves at RD 32
  (+27 %). P99 under panning at RD 20 is 10 % worse than Sodium's.
- **Block city (B): Sodium is still faster** (−4.5 % at rest, −1.7 % panning, p99 14 % worse panning). This is GPU
  time; Chloride's own section storage and compact vertex format, planned for the next phase, target it.
- **Flight (C): a tie on median FPS, better p99, worse 1 % lows with G1** (226 vs 262). With **ZGC** the GC spikes
  disappear for both: 0 frames over 16.7 ms, largest frame 16.5 ms (Sodium 16.6 ms).
- **About half of Sodium's CPU use in flight:** 2.75–3.10 JVM cores against 5.75–5.85 at RD 20, and 20 % less
  allocation (399–409 vs 498–507 MB/s).
- **Pixel check:** without Better Grass, scene A at RD 20 matches vanilla to within 0–29 pixels of 2 million
  (≤ 0.001 %), with 0 hole pixels in all eight checked images.

These are the Phase 2.5 numbers (commit `405304a`), the last round measured side by side with Sodium. The fixes after
it (Phase 2.6/2.7: no holes after raising the render distance, F3 + A at RD 20 from 3 757 ms to **760 ms**) were
measured against Phase 2.5 in one shared world: RD 20 and flight stay within 3 %, **A at RD 32 at rest is 6 % slower**
(772–776 vs 820 FPS), and F3 + A at RD 32 takes 1.8–2.1 s (target 1.6 s). Everything, including per-run numbers,
section counts and the method, is in
[docs/06_fase25_rtx2080_benchmark.md](docs/06_fase25_rtx2080_benchmark.md) (Norwegian). One machine and one world:
your GPU, CPU and mods will give different numbers.

## Installation

| | Version |
| --- | --- |
| Minecraft | **26.3** (Vulkan recommended; the OpenGL backend works too) |
| Fabric Loader | **0.19.5** or newer |
| Fabric API | **0.164.0+26.3** or newer for 26.3 |
| Java | **25** |

1. Install Fabric Loader for Minecraft 26.3 (or create a Fabric instance in Prism Launcher, the Modrinth App or
   another launcher).
2. Put `chloride-0.1.0+26.3.jar` and Fabric API in the instance's `mods/` folder. **Remove Sodium** and Sodium
   add-ons; Chloride replaces them (see below).
3. Recommended JVM arguments: `-XX:+UseZGC` and 4–6 GB of heap (`-Xmx6G`). ZGC removed every frame over 16.7 ms in
   the flight benchmark.
4. Start the game. *Options → Video Settings* now opens Chloride's screen.

Optional companions: **[Lightshade](https://github.com/bejulian1/lightshade)** (Vulkan shader packs, uses Chloride's
API), **Mod Menu** (config button), and the sister performance mods **TickSight**, **SwiftDraw**, **QuietFrame** and
**LuxStride**.

## Compatibility

Chloride was started together with **Fabric API 0.164.0+26.3, Lithium 0.26.2, ImmediatelyFast 1.17.1, Mod Menu
21.0.2, Lightshade 0.0.2, TickSight, SwiftDraw, QuietFrame and LuxStride**, on Vulkan and OpenGL, with its client
tests running. The results, what is supported and what is not tested are in
**[docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)**.

| Mod | Status |
| --- | --- |
| Fabric API (incl. FRAPI, block colour registry, fluid rendering, level render events, HUD and lifecycle events) | ✅ Required, tested with 0.164.0+26.3 |
| Lithium, ImmediatelyFast, Mod Menu | ✅ Tested together, no mixin conflicts |
| Lightshade Shader Loader | ✅ Uses Chloride API v1.1; *Shaders...* opens its menu |
| TickSight, SwiftDraw, QuietFrame, LuxStride | ✅ Tested together |
| Sodium, Iris, Reese's Sodium Options, Sodium Extra, Indium, Nvidium, VulkanMod, Canvas | ⛔ Fabric refuses to start with any of them (`breaks`). If a modpack overrides that, Chloride still detects Sodium, Nvidium, VulkanMod and Canvas (even repackaged) and switches itself off with a message |

Chloride is client-only. On a server it does nothing and is not needed.

## Configuration

Everything is in the game: *Options → Video Settings*. The file `config/chloride.json` holds Chloride's own
settings; vanilla's stay in `options.txt`. Useful switches for troubleshooting:

- `"safeMode": true` in the file, or `-Dchloride.safeMode=true` as a JVM argument for one launch: every rendering
  change off, the F3 line says `safe mode, vanilla renderer`.
- `-Dchloride.module.<name>=false` (`gpu`, `mesh`, `graph`, `anim`, `detail`, `ui`, `compat`) switches one module
  off; vanilla takes over its job.

## Building from source

```bash
git clone https://github.com/bejulian1/chloride.git
cd chloride
export JAVA_HOME=/path/to/jdk-25
./gradlew build            # → build/libs/chloride-0.1.0+26.3.jar
```

The build checks module borders and English/Norwegian language parity before compiling, and runs the server
GameTest. The client GameTests (about 1 800 checks) run headless with `tools/kjor.sh klient`; see
[CONTRIBUTING.md](CONTRIBUTING.md).

## API for shader loaders and other mods

`no.chloride.api.ChlorideApi.get()` (API version 1, currently 1.1) gives:

- `terrainFormat()`: the active vertex format and a GLSL include with `chl_position()`, `chl_uv()`, `chl_color()`,
  `chl_light()` and `chl_fade()`, so a shader pack works with every format Chloride ships;
- `setTerrainShaderHook(...)`: replace or pre-compile the terrain pipeline per pass (`selectCompiledPipeline` /
  `selectPipeline`) and bind your own resources in `afterBind`;
- `shadowTerrain().draw(pass, layer, volume)`: draw terrain into your shadow maps;
- `visibility()`: the camera's visible sections;
- the `chloride:shader_menu` entrypoint (`ShaderMenuProvider`) for the *Shaders...* button.

The contract, including threading and reload rules, is in
[docs/LIGHTSHADE_ADAPTER_SPEC.md](docs/LIGHTSHADE_ADAPTER_SPEC.md) and the Javadoc of
[`no.chloride.api`](src/client/java/no/chloride/api).

## Known limitations

- **Dynamic Lights** is shown greyed out; it is planned, not implemented.
- The compact vertex format and Chloride's own section storage are not in 0.1.0 (`block28`, vanilla's block format,
  is used), so the block-city scene is still GPU-bound behind Sodium.
- The *Mipmap Type* setting is stored but has no effect yet: Minecraft 26.3's Vulkan sampler API offers no choice of
  mip filter ([docs/07](docs/07_f3_og_skarphet.md)).
- F3 + A at render distance 32 takes 1.8–2.1 s.

## Documentation

The design documents are in Norwegian: research and the Minecraft 26.3 render path (01), baseline and architecture
(02), the UI and Better Grass specification (03), benchmark reports for each phase (04–06), and the F3 line and the
sharpness investigation (07). [CHANGELOG.md](CHANGELOG.md) lists what each phase delivered.

## License

[MIT](LICENSE) © 2026 Julian. Chloride is a clean-room implementation: no code was copied or translated from Sodium,
OptiFine or any other renderer. See [CONTRIBUTING.md](CONTRIBUTING.md) for the policy and
[CONTRIBUTORS.md](CONTRIBUTORS.md) for credits.

Minecraft is a trademark of Mojang Synergies AB. Chloride is not affiliated with Mojang, Microsoft, the Fabric
project, CaffeineMC (Sodium) or sp614x (OptiFine).
