# Contributing to Chloride

Thanks for helping! Bug reports with an F3 screenshot, benchmark runs on other GPUs, translations, compatibility
fixes and code are all welcome. By taking part you agree to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## Clean-room policy (read this first)

Chloride is an **MIT-licensed clean-room renderer**. Every line of code and every image in this repository must be
original work that you have the right to license under MIT.

- **Never copy, translate, port or paraphrase code from Sodium, OptiFine, Iris, Embeddium, Nvidium, VulkanMod,
  Canvas or any other renderer**, whatever their licence. That includes shaders, mixin bodies, data layouts copied
  field by field, and "rewritten" versions of their methods.
- Don't read another renderer's source to solve the problem you are working on. Work from Minecraft's own code (which
  Loom decompiles for you), the Fabric API documentation, public papers, and measurements.
- Describing what another mod *does* from the player's side ("OptiFine has a Smooth FPS switch") is fine;
  reproducing *how* it does it is not.
- No screenshots, textures or icons from other mods or from Mojang's marketing material. In-game screenshots that
  show only vanilla content and Chloride's own screens are fine.
- AI-assisted contributions follow the same rule: don't feed other renderers' code to an assistant.

If you have read another renderer's internals in depth recently, please say so in your pull request, and pick a
different area to work on. When in doubt, open an issue first and ask.

## Reporting bugs and ideas

- **Bugs:** use the *Bug report* issue form. The most useful things are the F3 screen (the `Chloride ...` line in the
  right column), your GPU, driver and OS, the full mod list, and the end of `logs/latest.log`.
- **Ideas:** use the *Feature request* form.
- **Security issues:** don't open an issue; see [SECURITY.md](SECURITY.md).

## Development setup

You need a **JDK 25** and Git. Gradle, Minecraft 26.3, Fabric Loader 0.19.5 and Fabric API 0.164.0+26.3 are
downloaded by the Gradle wrapper and Fabric Loom on the first build. Mod Menu's API is a compile-only dependency.

```bash
export JAVA_HOME=/path/to/jdk-25
./gradlew build          # module-border check, language check, compile, jar in build/libs/
```

The client tests start Minecraft. `tools/kjor.sh` runs them headless on a private Xvfb display (Linux), so no window
appears on your desktop and the sound is muted:

```bash
tools/kjor.sh bygg       # ./gradlew build, including the server GameTest (Chloride must not load on a server)
tools/kjor.sh klient     # every client GameTest (about 15–20 minutes, ~1 800 checks)
tools/kjor.sh safe       # the client tests with safe mode on
tools/kjor.sh vulkan -PclientTests=ChlorideClientTest,RendererF3ClientGameTest   # on Minecraft's Vulkan backend
```

Useful Gradle properties (see the top of `build.gradle`):

| Property | Effect |
| --- | --- |
| `-PclientTests=A,B` | Run only these client test classes, e.g. `ChlorideClientTest,CompatClientGameTest` |
| `-PextraJars=a.jar,b.jar` | Put more mod jars on the dev runtime (compatibility runs) |
| `-Pchloride.<key>=<value>` | Passed to the game as `-Dchloride.<key>=<value>`, e.g. `-Pchloride.safeMode=true` |
| `-Pchloride.test.expectMods=lithium,immediatelyfast` | The compatibility test fails unless these mods actually loaded |
| `-Pvulkan` | Start the client test on Vulkan at 1280×720 |

Set `TESTKO` to a queue script if several people or agents share one machine; `tools/kjor.sh` then runs every
Minecraft start through it. Logs go to `build/resultat/<run>.log`, screenshots to
`build/run/clientGameTest/screenshots/`.

The client tests contain a few timing checks (for example how long the draw plan takes to prepare). They are
sensitive to a busy machine: if only a timing check fails while the CPU load is high, rerun on a quiet machine before
digging in.

## Code layout and module borders

All code lives in `src/client/java/no/chloride` (Chloride is client-only; `src/main` only holds `fabric.mod.json`,
the language files and the icon). The code is split into modules that are built and tested separately:

| Package | Owns |
| --- | --- |
| `core` | The contract every module uses: features, settings access, stats, the service registry, `MixinGate` |
| `compat` | Conflict guard (other renderers), companion detection, shader-menu bridge |
| `graph` | BFS section visibility, frustum and fog culling |
| `mesh` | Section meshing, Better Grass and Better Snow, FRAPI and fluid paths, the build queue |
| `gpu` | Vertex format, multi-draw indirect `DrawPlan`, upload budget, fade lane |
| `anim` | Smart animations (only animate textures that are on screen) |
| `detail` | Sky, fog, clouds, weather and particle switches, FPS HUD |
| `ui` | Video Settings screens, F3 lines, Mod Menu entrypoint |
| `api` | The public API for shader loaders (`ChlorideApi`, `TerrainShaderHook`, ...) |
| `config` | `config/chloride.json` |

`checkModuleBorders` runs before every compile and fails the build on a crossing:

- A module (`compat`, `gpu`, `mesh`, `graph`, `anim`, `detail`, `ui`) may use **itself**, `core` (but not
  `core.impl` or `core.mixin`), `config`, `api` and `ChlorideMod`. Modules talk to each other only through `core`.
- `core` may use `core.**`, `config` and `api`. `config` and `api` use only themselves.
- Each `chloride.<module>.mixins.json` must name the package `no.chloride.<module>.mixin` and the shared plugin
  `no.chloride.compat.guard.ChlorideMixinPlugin`, so safe mode, module switches and the renderer conflict guard
  apply to every mixin.
- GameTests in `src/gametest/.../test/<module>/` follow the same rule; tests directly in `test/` may use anything.

Other rules:

- **Language parity:** every key exists in both `en_us.json` and `no_no.json`, with the same `%s`/`%d`
  placeholders and no empty values (`checkLang`).
- **Vanilla first:** if a module is switched off, fails or is vetoed, vanilla must do its job. New features get an
  entry in `core.Feature` so safe mode and the conflict guard can switch them off.
- **Public API:** `no.chloride.api` is used by other mods (Lightshade). Keep it backwards-compatible: add default
  methods, never change or remove existing ones within API version 1. See
  [docs/LIGHTSHADE_ADAPTER_SPEC.md](docs/LIGHTSHADE_ADAPTER_SPEC.md).
- Code, comments and commit messages are in English. The design documents in `docs/` are in Norwegian; English
  summaries are welcome.

## Pull requests

1. Fork, branch from `main`, keep the change focused.
2. Run `tools/kjor.sh bygg`, and `tools/kjor.sh klient` (or the test classes you touched with `-PclientTests`).
3. Add an entry under *Unreleased* in [CHANGELOG.md](CHANGELOG.md).
4. For performance changes, include numbers: before/after F3 counters or `tools/bench` output, with hardware.
5. Fill in the pull request template, including the clean-room box.

By submitting a contribution you agree that it is licensed under the [MIT License](LICENSE).
