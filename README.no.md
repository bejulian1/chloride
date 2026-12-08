<p align="center">
  <img src="docs/images/banner.png" alt="Chloride: clean-room terrengrenderer for Minecraft 26.3 på Fabric og Vulkan, MIT-lisens" width="100%">
</p>

<p align="center"><a href="README.md">English</a> · <b>Norsk</b></p>

# Chloride (norsk)

**Chloride** er en terrengrenderer for Minecraft 26.3 på Fabric. Den bestemmer selv hvilke chunk-seksjoner som skal
tegnes, bygger meshene og sender dem til GPU-en, og den gir spillet en klassisk **Video Settings**-skjerm i to
kolonner med Bedre gress, Bedre snø, animasjonsbrytere og mer. Alt er skrevet fra bunnen av under MIT-lisensen
(*clean-room*: ingen kode fra Sodium, OptiFine eller andre renderere) og er målt mot Sodium på Minecrafts
**Vulkan**-backend.

Chloride erstatter Sodium: installer den ene eller den andre, ikke begge.

## Norsk i spillet

Alle Chlorides skjermer, knapper og verktøytips finnes på **norsk** (`no_no`) og engelsk (`en_us`), med full
paritet som bygget sjekker. Velg *Norsk bokmål* under *Options → Language*, så følger Video Settings, F3-linjen og
FPS-visningen med.

## Installasjon

| | Versjon |
| --- | --- |
| Minecraft | **26.3** (Vulkan anbefales; OpenGL fungerer også) |
| Fabric Loader | **0.19.5** eller nyere |
| Fabric API | **0.164.0+26.3** eller nyere for 26.3 |
| Java | **25** |

1. Legg `chloride-0.1.0+26.3.jar` og Fabric API i `mods/`-mappa. **Fjern Sodium** og Sodium-tillegg.
2. Anbefalte JVM-argumenter: `-XX:+UseZGC` og 4–6 GB minne (`-Xmx6G`).
3. Start spillet. *Options → Video Settings* åpner nå Chlorides skjerm. Med Mod Menu åpner tannhjulet samme skjerm.

Valgfritt: **Lightshade** (shaderpakker på Vulkan, bruker Chlorides API), **Mod Menu**, og søstermoddene
**TickSight**, **SwiftDraw**, **QuietFrame** og **LuxStride**. Se [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

## Ytelse

På RTX 2080 med Vulkan er Chloride 8–27 % raskere enn Sodium 0.9.3-beta.1 i skogscenen, likt i flyging og 2–5 %
tregere i blokkbyen, og bruker omtrent halvparten så mye prosessor i flyging. Hele tabellen står i
[README.md](README.md#benchmarks-rtx-2080-vulkan); metoden og alle målingene i
[docs/06_fase25_rtx2080_benchmark.md](docs/06_fase25_rtx2080_benchmark.md).

## Dokumentasjon

Designdokumentene i [`docs/`](docs) er skrevet på norsk: forskning og render-løpet i 26.3 (01), baseline og
arkitektur (02), UI og Bedre gress (03), benchmarkrapportene for hver fase (04–06) og F3-linjen og skarphet (07).
Bidrag: [CONTRIBUTING.md](CONTRIBUTING.md) (på engelsk). Lisens: [MIT](LICENSE).
