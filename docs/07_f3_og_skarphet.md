# 07 – F3-linjen og den uskarpe terrenggrafikken (spilltest 2026-12-07)

Julian spilltestet Eventyrverk-pakken i Prism (Vulkan, RTX 2080) og meldte to ting som angår Chloride:

1. **«Legg inn i F3-menyen navn på render».**
2. **«Feil med grafikken, vil ikke rendre inn»:** gress og blokker rett foran spilleren var helt uskarpe, mens
   samme blokk i hånda var skarp. Innstillingene var Texture Filtering RGSS (`textureFiltering:1`),
   Mipmap Levels 4, `maxAnisotropyBit:1`, Chloride `mipmapType: "nearest"` og Lightshade på med pakken `daylight`.

## 1. F3: Chloride-linjen

Chloride legger to egne oppføringer inn i Minecrafts liste over F3-oppføringer (`DebugScreenEntries`). Derfor viser og
slår F3 + F6 dem av og på på samme måte som vaniljens egne:

| Oppføring | Standard | Innhold |
|---|---|---|
| `chloride:renderer_chloride` | vist med F3 i profilene *default* og *performance* | `Chloride 0.1.0+26.3 (block28, multidraw)` |
| `chloride:renderer_chloride_details` | av (slås på med F3 + F6) | Chlorides tellere: tegneplan, meshing, synlighet, animasjoner |

![F3 på RTX 2080 Vulkan](bilder/07_vk_chloride_f3.png)

Hvordan linjen leses:

- `block28` er vertex-formatet. `multidraw` betyr at Chloride selv tegnet forrige bilde. `vanilla draw` betyr at
  vaniljen tok bildet (planen var av, enheten mangler multi-draw indirect, eller planen har trådt til side etter en feil).
- `, shaders` betyr at en shaderlaster bytter ut terrengprogrammene (Lightshade med en pakke på).
- `, 6/7 modules` vises bare når en modul er slått av.
- I safe mode står det `Chloride 0.1.0+26.3 (safe mode, vanilla renderer)`.

Minecraft deler gruppene ut etter oppføringens navn: første halvdel havner i venstre kolonne, resten i høyre. Med
standardprofilen (memory, position | renderer_chloride, system) åpner Chloride-gruppen høyre kolonne, rett under
`Terrain Rendering`. En profil spilleren har redigert selv med F3 + F6, blir stående akkurat slik den ble lagret.
Kroken ligger i ui-modulen, så linjen finnes også i safe mode.

## 2. Uskarpt terreng: rotårsak

**Feilen ligger i Lightshade 0.0.2, ikke i Chloride.**

Slik velger Minecraft 26.3 tekstur for terreng: `LevelRenderer` lager `chunkLayerSampler` med **LINEAR/LINEAR**
uansett innstilling. Anisotropi brukes bare når Texture Filtering = Anisotropic. Skarpheten kommer fra shaderen:
`terrain.fsh` kaller `sampleNearest`/`sampleRGSS` (`texture_sampling.glsl`), som flytter UV-en til midten av
texelen med `TextureSize` fra `TerrainUniform`. En terrengshader som sampler `Sampler0` direkte gjennom denne
LINEAR-sampleren, gir bilineær uskarphet på alt som er nær.

Dette gjør Chloride:

- `DrawPlan` skriver `TerrainUniform` med vaniljens `writeTerrainTransform(modelView, atlasbredde, atlashøyde)` og
  gir vaniljens `ChunkSectionsToRender.DrawIndirect` vaniljens sampler. Chloride lager ingen sampler, endrer ingen
  filtrering eller mip-nivå og rører ikke UV-ene. `block28` er vaniljens BLOCK-format.
- `TextureAtlasMixin` (anim) styrer bare når animasjonsbilder kopieres inn i atlaset.
- `mipmapType` (`nearest`/`bilinear`/`trilinear`) er ikke koblet til noe i renderingen. Innstillingen kan derfor ikke
  gjøre bildet uskarpt. Den lar seg heller ikke koble rent til 26.3-API-et: `GpuDevice.createSampler` har ikke noe valg
  for mip-filter, og Vulkan-backenden velger alltid lineær mip-modus når `maxLod > 0.25`. Se punkt 4.

Lightshade 0.0.2 (commit `95b081d`, jaren i Prism, sha256 `737b8abf…64fe`) tegner terreng gjennom
`packs/common/shaders/terrain.fsh` med `textureGrad(u_BlockTex, lsUV, dFdx(lsUV), dFdy(lsUV))` rett på `Sampler0`.
Det er nettopp den bilineære uskarpheten fra skjermbilde 3.

## 3. Beviset (RTX 2080, Vulkan 1.4.341, NVIDIA 610.43.02)

`RendererF3ClientGameTest` plasserer en diamantmalm 1,5 blokker foran øyet med Julians innstillinger (RGSS,
mipmap 4, aniso-bit 1, `mipmapType` nearest). Testen måler hvor stor andel av vannrette nabopiksler inne i
flaten som er helt like. Ved nearest-sampling er nesten alle like. Den samme målingen på en uskarp kopi av bildet
gir 0,22–0,23, så målingen skiller skarpt fra uskarpt. Grensen for skarp er ≥ 0,80.

| Oppsett (samme Chloride-bygg, samme scene) | Like nabopiksler | Farger i området | Resultat |
|---|---|---|---|
| Chloride alene | **0,928** | 179 | skarp, bestått |
| Chloride + Lightshade 0.0.2 (`daylight`) | **0,033** | 13 419 | uskarp, testen feiler |

| Chloride alene | Chloride + Lightshade 0.0.2 |
|---|---|
| ![skarp](bilder/07_vk_chloride_alene_skarp.png) | ![uskarp](bilder/07_vk_chloride_lightshade002_uskarp.png) |

Ingen av kjøringene hadde `VK_ERROR` eller `NullPointerException`. Vulkan-kjøringene ble gjort med en privat kopi
der gametest-manifestet bare har denne testen. Spillet ble startet direkte i 1280×720 (aldri endret størrelse, se
Vulkan-resize-fella), med bare NVIDIA-ICD og gjennom testkøen. Den vanlige `tools/kjor.sh klient`/`safe` kjører
testen på llvmpipe som en del av hele suiten. I safe mode måler den vaniljens egen tegnevei.

## 4. Videre

- **Lightshade:** `terrain.fsh` må velge texel slik vaniljens `sampleNearest`/`sampleRGSS` gjør, med `TextureSize`
  fra `TerrainUniform` og `UseRgss`. Den parallelle Lightshade-agenten har en slik retting under arbeid
  (`lsBlockTexel`). Kjør `RendererF3ClientGameTest` med Lightshade på som regresjonsvakt.
- **Chloride `mipmapType`:** innstillingen gjør ingenting i dag. Enten fjernes den, eller så må den implementeres i
  shaderen (velge mip-nivå i `textureLod`), siden sampler-API-et ikke kan uttrykke valget. Det er et produktvalg:
  «nearest» ville gitt mer flimring på avstand enn vaniljen.
