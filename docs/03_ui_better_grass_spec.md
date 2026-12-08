# 03 – UI- og Better Grass-spesifikasjon (Fase 0C)

Status: spesifikasjon for Chloride 0.1.0 (Minecraft 26.3, Fabric, Java 25). Skjelettet i repoet har allerede
konfigurasjonen (`no.chloride.config.ChlorideConfig`), alle språknøkler (`en_us` + `no_no`) og ikonet; selve
skjermene og Better Grass bygges i neste fase etter denne beskrivelsen.

All kode er egen (MIT, clean-room). Oppførselen under er beskrevet fra hvordan spillet *skal se ut*, ikke fra
koden til Sodium eller OptiFine.

Innhold:

1. [Referansen](#1-referansen)
2. [Hovedskjermen – Grafikkinnstillinger](#2-hovedskjermen--grafikkinnstillinger)
3. [Underskjermene](#3-underskjermene)
4. [Shaders...-knappen og Lightshade](#4-shaders-knappen-og-lightshade)
5. [Layoutregler – ingen overlapp på GUI 2 og GUI 3](#5-layoutregler--ingen-overlapp-på-gui-2-og-gui-3)
6. [Verktøytips](#6-verktøytips)
7. [Oppførsel: lagring, Ferdig/Esc, vaniljeskjermen](#7-oppførsel-lagring-ferdigesc-vaniljeskjermen)
8. [`config/chloride.json`](#8-configchloridejson)
9. [Better Grass / Bedre gress](#9-better-grass--bedre-gress)
10. [Better Snow / Bedre snø](#10-better-snow--bedre-snø)
11. [Språk](#11-språk)
12. [Akseptkriterier og tester](#12-akseptkriterier-og-tester)
13. [Innstillingstabell (generert)](#13-innstillingstabell-generert)

---

## 1. Referansen

Referansen er den klassiske «Video Settings»-skjermen slik spillere kjenner den fra eldre Minecraft-versjoner (beskrevet med ord her; repoet inneholder ingen skjermbilder av andres mods): tittel øverst i midten, to
kolonner med vanlige vaniljeknapper (150 px brede, 20 px høye), glidebrytere (slidere) for tallverdier, knapper
som slutter på `...` for underskjermer, én bred `Done`-knapp nederst i midten, mod-versjon nede til venstre og
Minecraft-versjon nede til høyre. Ingen egne farger, paneler eller ikoner – bare vaniljens knappegrafikk på
vaniljens bakgrunn (uskarp verden i spillet, mørk tekstur i hovedmenyen).

Chloride kopierer **oppsettet**, ikke grafikken: alle knapper er vaniljens egne widgets
(`CycleButton`, `AbstractSliderButton`, `Button`), så ressurspakker som endrer knapper endrer også Chloride.

## 2. Hovedskjermen – Grafikkinnstillinger

Tittel: `chloride.screen.video` – «Video Settings» / «Grafikkinnstillinger».

| Rad | Venstre kolonne | Kilde | Høyre kolonne | Kilde |
|---|---|---|---|---|
| 1 | Graphics: Fancy | vanilje `graphicsPreset` (syklus) | Render Distance: 12 chunks | vanilje `renderDistance` (slider) |
| 2 | Smooth Lighting: ON | vanilje `ambientOcclusion` (syklus) | Max Framerate: VSync | vanilje `framerateLimit` + `enableVsync` (slider) |
| 3 | Smooth Light: 100% | `lighting.smoothLightingLevel` (slider 0–100) | View Bobbing: ON | vanilje `bobView` |
| 4 | GUI Scale: Auto | vanilje `guiScale` (syklus) | Entity Shadows: ON | vanilje `entityShadows` |
| 5 | Brightness: Moody | vanilje `gamma` (slider) | Attack Indicator: Crosshair | vanilje `attackIndicator` |
| 6 | Dynamic Lights: OFF | `lighting.dynamicLights` (Av/Rask/Fin) | FOV Effects: ON | vanilje `fovEffectScale` (PÅ = 100 %, AV = 0 %) |
| 7 | Shaders... | åpner Lightshade (kap. 4) | Quality... | underskjerm |
| 8 | Details... | underskjerm | Performance... | underskjerm |
| 9 | Animations... | underskjerm | Other... | underskjerm |
| bunn | Chloride 0.1.0 (grå tekst) | | Minecraft 26.3 (grå tekst) | |
| bunn midt | **Done / Ferdig** (vaniljens `gui.done`) | | | |

Detaljer:

- **Smooth Light** er grået ut (inaktiv) når Smooth Lighting er AV; verdien beholdes.
- **Max Framerate** har posisjonene `VSync, 10, 20, … 250, Unlimited`. Helt til venstre setter `enableVsync=true`
  (og `framerateLimit=260`); alle andre posisjoner setter `enableVsync=false`. Teksten er «Max Framerate: VSync» så
  lenge VSync er på, uansett hvor grensen står.
- **FOV Effects** (OptiFines «Dynamic FOV») er en bryter: PÅ = 1.0, AV = 0.0. Står `options.txt` på en annen verdi
  (f.eks. 0.6 fra vaniljeskjermen), viser knappen prosenten («FOV Effects: 60%») og neste klikk går til AV.
- **Graphics** følger vaniljens regler (Fabulous! gir vaniljens GPU-advarsel; endrer man et valg som presetet styrer,
  blir det «Custom»).
- Knapper for valg som ikke er ferdig implementert ennå (f.eks. Dynamic Lights i 0.1.0) vises, men er inaktive, og
  verktøytipset får linjen `chloride.option.unavailable` («Kommer i en senere versjon.»). Verdien i
  `chloride.json` beholdes.

## 3. Underskjermene

Alle underskjermer bruker samme layoutmotor som hovedskjermen (kap. 5): to kolonner, `Done` nederst i midten
som går tilbake til forrige skjerm, versjonstekstene nederst. «Full bredde» betyr én 310 px knapp over begge
kolonnene.

### 3.1 Quality... / Kvalitet... (`chloride.screen.quality`)

Better Grass står øverst i full bredde – det er skjermens viktigste valg.

| Rad | Venstre | Høyre |
|---|---|---|
| 1 | **Better Grass: Fancy** (full bredde) – `quality.betterGrass` Av / Rask / Fin | |
| 2 | Better Snow: OFF – `quality.betterSnow` | Grass on Paths: OFF – `quality.betterGrassDirtPath` (inaktiv når Better Grass er Av) |
| 3 | Mipmap Levels: 4 – vanilje `mipmapLevels` (slider 0–4) | Mipmap Type: Nearest – `quality.mipmapType` |
| 4 | Texture Filtering: None – vanilje `textureFiltering` | Anisotropic Filtering: 2x – vanilje `maxAnisotropyBit` (inaktiv uten Anisotropic, tips `chloride.option.needs.anisotropic`) |
| 5 | Biome Blend: 5x5 – vanilje `biomeBlendRadius` (slider) | Clear Water: OFF – `quality.clearWater` |
| 6 | Custom Colors: ON – `quality.customColors` | Connected Textures: OFF – `quality.connectedTextures` (inaktiv i 0.1.0, «valgfritt senere») |

### 3.2 Details... / Detaljer... (`chloride.screen.details`)

| Rad | Venstre | Høyre |
|---|---|---|
| 1 | Clouds – vanilje `cloudStatus` | Cloud Height: +0 blocks – `details.cloudHeightOffset` (slider −64…+128) |
| 2 | Cloud Distance – vanilje `cloudRange` | See-Through Leaves – vanilje `cutoutLeaves` |
| 3 | Sky – `details.sky` | Stars – `details.stars` |
| 4 | Sun & Moon – `details.sunMoon` | Fog – `details.fog` |
| 5 | Fog Start: 80% – `details.fogStart` (inaktiv når Fog er AV) | Show Vignette – vanilje `vignette` |
| 6 | Held Item Names – `details.heldItemTooltips` | Dropped Items: Fancy – `details.droppedItems` |
| 7 | Capes – `details.showCapes` | Swamp Colors – `details.swampColors` |
| 8 | Entity Distance – vanilje `entityDistanceScaling` | Chunk Fade – vanilje `chunkSectionFadeInTime` |
| 9 | Weather Effect Radius – vanilje `weatherRadius` | Improved Transparency – vanilje `improvedTransparency` |

### 3.3 Performance... / Ytelse... (`chloride.screen.performance`)

| Rad | Venstre | Høyre |
|---|---|---|
| 1 | Chunk Threads: Auto (8) – `performance.chunkBuilderThreads` (slider Auto, 1…32) | Chunk Builder – vanilje `prioritizeChunkUpdates` |
| 2 | Smart Animations – `performance.smartAnimations` | Chunk Culling – `performance.chunkCulling` |
| 3 | Fog Culling – `performance.fogCulling` | Face Culling – `performance.faceCulling` |
| 4 | Compact Buffers – `performance.compactBuffers` | Smooth World – `performance.smoothWorld` |
| 5 | Smooth FPS – `performance.smoothFps` | Uploads / Frame: 8 – `performance.maxUploadsPerFrame` (inaktiv uten Smooth FPS, tips `chloride.option.needs.smooth_fps`) |
| 6 | **Safe Mode: OFF** (full bredde) – `safeMode` | |

Safe Mode PÅ krever ingen omstart for å slå av funksjoner (alle funksjoner spør
`ChlorideConfig.featuresEnabled()`), men mixins som allerede er lagt inn blir liggende til neste start; de går da
rett gjennom til vaniljekoden.

### 3.4 Animations... / Animasjoner... (`chloride.screen.animations`)

| Rad | Venstre | Høyre |
|---|---|---|
| 1 | **All ON / Alle PÅ** (knapp) | **All OFF / Alle AV** (knapp) |
| 2 | Water – `animations.water` | Lava – `animations.lava` |
| 3 | Fire – `animations.fire` | Portal – `animations.portal` |
| 4 | Other Textures – `animations.otherTextures` | Smoke – `animations.smoke` |
| 5 | Rain Splash – `animations.rainSplash` | Explosions – `animations.explosions` |
| 6 | Other Particles – `animations.particles` | Particles – vanilje `particles` (All / Decreased / Minimal) |

All ON / All OFF setter alle ni Chloride-gruppene (ikke vaniljens Particles) og oppdaterer knappene med en gang.

### 3.5 Other... / Annet... (`chloride.screen.other`)

| Rad | Venstre | Høyre |
|---|---|---|
| 1 | Show FPS – `other.showFps` | Autosave: 5 min – `other.autosaveSeconds` (slider: 30 s, 1, 2, 5, 10, 15, 30 min) |
| 2 | Fullscreen – vanilje `fullscreen` | Fullscreen Resolution – vaniljens videomodus-slider |
| 3 | VSync – vanilje `enableVsync` | Weather – `other.weather` |
| 4 | Debug Profiler – `other.debugProfiler` | Show Tooltips – `ui.showTooltips` |
| 5 | Chloride Menu: ON – `ui.replaceVanillaScreen` | Vanilla Video Settings... (åpner vaniljens skjerm) |
| 6 | **Reset Video Settings...** (full bredde) → bekreftelse (`chloride.reset.title` / `.message`, vaniljens `ConfirmScreen`) | |

Reset setter bare Chloride sine valg tilbake (`ChlorideConfig.resetToDefaults()`); vaniljens `options.txt` røres
ikke (det står i bekreftelsesteksten).

## 4. Shaders...-knappen og Lightshade

- Lightshade lastet (`FabricLoader.isModLoaded("lightshade")`): knappen kaller
  `no.julian.lightshade.LightshadeClient.openMenu(Screen parent)` (offentlig statisk metode i Lightshade) via
  refleksjon, med Chloride-skjermen som `parent`, slik at Lightshades «Done» kommer tilbake hit. Feiler kallet
  (metoden finnes ikke i en annen Lightshade-versjon), logges det én gang og knappen oppfører seg som under.
- Ingen shader-laster: knappen er aktiv, men åpner en vennlig infoskjerm (vaniljens `AlertScreen`) med
  `chloride.shaders.missing.title` / `.message` («Installer Lightshade for å bruke shaderpakker …») og `Done`.
  Verktøytipset sier det samme før man klikker.
- **Åpent punkt for Fase 1:** Lightshade 0.0.1 har i dag `"depends": { "sodium": "=0.9.3-beta.1+mc26.3" }`,
  mens Chloride har `"breaks": { "sodium": "*" }`. De to kan derfor ikke lastes sammen før Lightshade får en
  Chloride-bakdør (eller gjør Sodium valgfri). Det må avklares i `docs/01`/`docs/02`-sporet – Chloride-siden er klar.

## 5. Layoutregler – ingen overlapp på GUI 2 og GUI 3

Alle mål er i skalerte GUI-piksler (`window.getGuiScaledWidth/Height`). Én layoutmotor (`ChlorideLayout`) plasserer
alt; ingen skjerm har egne tall.

### 5.1 Regler

```
kolonnebredde  colW = 150, kolonneavstand gap = 10, blokkbredde = 310
x0             = (w - 310) / 2           venstre kolonne x = x0, høyre kolonne x = x0 + 160
romslig        = h >= 300
headerH        = romslig ? 32 : 16       tittel y = romslig ? 12 : 4 (tekst er 9 px høy)
footerH        = romslig ? 33 : 26
doneY          = h - footerH + (footerH - 20) / 2
areaTop        = headerH, areaBottom = doneY - 4
need(p)        = rader * p - (p - 20)    høyden på knappeblokka ved radavstand p
radavstand p   = 24, men 23, så 22 hvis blokka ikke får plass mellom areaTop og areaBottom
blokktopp      = clamp(h / 6 - 12, areaTop, areaBottom - need(p))
versjonstekst  venstre (2, h - 10), høyre (w - 2 - tekstbredde, h - 10), farge 0xFF808080
Done-bredde    = clamp(w - 2 * (maks(tekstbredde venstre, høyre) + 8), 100, 200), sentrert
```

Hvis selv p = 22 ikke får plass, eller `w < 320`: listemodus – vaniljens rullbare `OptionsList` med de samme
knappene parvis (én kolonne når `w < 320`), og versjonstekstene skjules. Det skjer bare på svært små vinduer
(f.eks. GUI 4 på 1024×768 = 256×192).

Safe Mode-varsel: romslig – en gul linje (`chloride.safe_mode.active`) sentrert under tittelen (y = 22);
kompakt – versjonsteksten nede til venstre tegnes gul, og verktøytipset på den forklarer.

### 5.2 Utregnede eksempler (hovedskjermen, 9 rader)

Tekstbredder med vaniljefonten: «Chloride 0.1.0» ≈ 73 px, «Minecraft 26.3» ≈ 79 px.

| Vindu | GUI | Skalert | Modus | p | Knapperader (y) | Done | Versjonstekst |
|---|---|---|---|---|---|---|---|
| 1280×720 | 2 | 640×360 | romslig | 24 | 48 … 240 (siste bunn 260) | x 220–420, y 333–353 | y 350–359, venstre x 2–75, høyre x 559–638 |
| 1024×768 | 3 | 341×256 | kompakt | 24 | 17 … 209 (siste bunn 229) | x 87–254 (bredde 167), y 233–253 | venstre x 2–75, høyre x 260–339 |
| 1280×720 | 3 (Auto) | 426×240 | kompakt | 22 | 17 … 193 (siste bunn 213) | x 113–313, y 217–237 | venstre x 2–75, høyre x 345–424 |

Kontroll av overlapp:

- Kolonner: venstre 165–315 og høyre 325–475 (640 bred) – 10 px mellomrom. På 341 bred: 15–165 og 175–325.
- Rader: alltid minst 2 px mellom knapper (p − 20 ≥ 2), og siste rad slutter minst 4 px over Done.
- Versjonstekst mot Done: på 341 bred slutter venstre tekst på x 75 og Done starter på x 87; høyre tekst starter
  på x 260 og Done slutter på x 254. Done-bredden krympes (167 px) nettopp for å gi dette mellomrommet. Høyden
  overlapper (tekst 246–255, Done 233–253), men bredden gjør det ikke.
- Tittel mot første rad: kompakt tittel 4–13, første rad starter på 17.
- Knappetekster: `tools/lang.py` måler «etikett: lengste verdi» med vaniljefontens bredder og feiler bygget av
  språkfilene hvis en Chloride-tekst er bredere enn 142 px (302 px for fullbredde). Tre vaniljetekster («Texture
  Filtering: Anisotropic», «Biome Blend: 15x15 (Maximum)», «Fullscreen Resolution: Current») er litt for lange
  allerede i vanilje; de ruller inne i knappen akkurat som på vaniljens egen skjerm.

### 5.3 Underskjermer

Samme regler med sitt eget radantall (Quality 6, Details 9, Performance 6, Animations 6, Other 6). Fullbredde-rader
er én knapp på x0 med bredde 310.

## 6. Verktøytips

- Hver knapp har et verktøytips (vaniljens `Tooltip.create`), vist etter 500 ms med musa stille over knappen;
  vaniljens tooltip-plassering holder det innenfor skjermen.
- Tekst: `chloride.option.<json-sti>.tooltip` for Chloride-valg, `chloride.vanilla.<id>.tooltip` for vaniljevalg,
  `chloride.button.<navn>.tooltip` for navigasjonsknapper.
- Maks tre linjer ved vaniljens tooltip-bredde (170 px) – sjekkes av `tools/lang.py` for begge språk.
- Inaktive knapper får en ekstra linje som forklarer hvorfor (`chloride.option.unavailable`,
  `chloride.option.needs.anisotropic`, `chloride.option.needs.smooth_fps`).
- `ui.showTooltips = false` slår av alle verktøytips.
- Alle tekstene står i tabellen i kap. 13.

## 7. Oppførsel: lagring, Ferdig/Esc, vaniljeskjermen

- **Åpning:** Valg → «Video Settings...» åpner Chloride-skjermen når `ui.replaceVanillaScreen` er PÅ (standard).
  Det gjøres med en liten mixin på stedet der skjermer settes: en `VideoSettingsScreen` byttes mot
  `ChlorideVideoSettingsScreen` med samme forrige skjerm. Knappen «Vanilla Video Settings...» under Other... åpner
  vaniljens skjerm forbi byttet. Er Mod Menu installert, peker Chlorides konfigurasjonsknapp dit også.
- **Endringer gjelder med en gang** (som i vanilje): hver knapp skriver til `ChlorideConfig.get()` eller til
  vaniljens `OptionInstance`.
- **Done og Esc** gjør det samme: `ChlorideConfig.save()`, `options.save()`, og tilbake til forrige skjerm.
- Fra hovedskjermen gjør Done også det vaniljens skjerm gjør når den lukkes: laster teksturene på nytt hvis
  mipmap-nivå, anisotropi eller teksturfiltrering er endret, og bruker valgt fullskjermmodus.
- Endringer som krever ny chunk-bygging (Better Grass, Better Snow, Clear Water, Custom Colors, Biome Blend,
  Smooth Light, Swamp Colors) samles og utløser **én** `LevelExtractor.allChanged()` når skjermen lukkes – ikke ved
  hvert klikk.

## 8. `config/chloride.json`

Bare Chloride sine egne valg ligger her. Valg som vanilje allerede har (Graphics, GUI Scale, Render Distance,
Brightness, Mipmap Levels, Biome Blend, Clouds …) leses og skrives gjennom vaniljens `Options`, slik at
`options.txt` og `chloride.json` aldri er uenige.

Standardfilen slik Chloride 0.1.0 skriver den:

<!-- BEGIN EXAMPLE: chloride.json -->
```json
{
  "configVersion": 1,
  "safeMode": false,
  "ui": {
    "replaceVanillaScreen": true,
    "showTooltips": true
  },
  "lighting": {
    "smoothLightingLevel": 100,
    "dynamicLights": "off"
  },
  "quality": {
    "betterGrass": "fancy",
    "betterSnow": false,
    "mipmapType": "nearest",
    "clearWater": false,
    "connectedTextures": "off",
    "customColors": true,
    "betterGrassDirtPath": false
  },
  "details": {
    "cloudHeightOffset": 0,
    "sky": true,
    "stars": true,
    "sunMoon": true,
    "fog": true,
    "fogStart": 80,
    "heldItemTooltips": true,
    "droppedItems": "fancy",
    "showCapes": true,
    "swampColors": true
  },
  "performance": {
    "chunkBuilderThreads": 0,
    "smartAnimations": true,
    "chunkCulling": true,
    "fogCulling": true,
    "faceCulling": true,
    "compactBuffers": true,
    "smoothWorld": true,
    "smoothFps": false,
    "maxUploadsPerFrame": 8
  },
  "animations": {
    "water": true,
    "lava": true,
    "fire": true,
    "portal": true,
    "otherTextures": true,
    "smoke": true,
    "rainSplash": true,
    "explosions": true,
    "particles": true
  },
  "other": {
    "showFps": false,
    "autosaveSeconds": 300,
    "weather": true,
    "debugProfiler": false
  }
}
```
<!-- END EXAMPLE -->

Lasting og lagring (`ChlorideConfig`):

- Mangler filen: standardverdier, og filen skrives.
- Ødelagt JSON eller feil type: filen kopieres til `chloride.json.broken`, standardverdier brukes, ny fil skrives.
  En advarsel i loggen sier hva som skjedde.
- Ukjent enum-verdi (f.eks. `"betterGrass": "ultra"`): den ene verdien går tilbake til standard, resten beholdes.
- Tall utenfor området klemmes (`smoothLightingLevel` 0–100, `fogStart` 10–100, `cloudHeightOffset` −64…128,
  `chunkBuilderThreads` 0–32, `maxUploadsPerFrame` 1–64, `autosaveSeconds` 30–1800).
- Manglende eller `null`-seksjon: standardverdier for den seksjonen. Ukjente nøkler ignoreres (og forsvinner ved neste
  lagring).
- `configVersion` (nå 1) er for fremtidige migreringer; ukjente versjoner settes til 1.
- Lagring skriver `chloride.json.tmp` og flytter den over den gamle (atomisk når filsystemet tillater det), så en
  krasj midt i lagringen aldri etterlater en halv fil.
- **Safe mode:** `"safeMode": true` i filen, eller `-Dchloride.safeMode=true` på kommandolinja for én oppstart uten å
  endre filen. Da svarer `ChlorideConfig.featuresEnabled()` `false`, og hver funksjon (Better Grass, culling,
  kompakte buffere …) skal gå rett til vaniljekoden. Skjermene virker som vanlig, så man kan slå det av igjen.

## 9. Better Grass / Bedre gress

### 9.1 Hva spilleren ser

| Modus | Sidene på en gressblokk |
|---|---|
| **Av / Off** | Som vanilje: jordside med gresskant øverst. |
| **Rask / Fast** | Alle synlige sider er helt dekket av gresstoppen (samme biomfarge som toppen). |
| **Fin / Fancy** | En side er helt dekket bare når blokka *skrått nedenfor* i den retningen også er gress av samme slag – altså der bakken fortsetter nedover i en skråning eller trapp. Ellers vanlig side. |

Gjelder `grass_block`, `mycelium` og `podzol` (hver med sin egen topptekstur), og `dirt_path` når
`quality.betterGrassDirtPath` er PÅ. Snødekt gress (`snowy=true`) får hel snøtekstur på sidene under samme regel
(i Fin-modus må naboen nedenfor også være snødekt eller en snøblokk).

### 9.2 Naboblokk-sjekken (Fin)

For en blokk på `pos` av slaget `B` og en horisontal retning `d`:

```
dekk siden d  ⇔  modus == FAST
             ∨ (modus == FANCY ∧ sammeSlag(B, state(pos + d + ned)))
```

der `sammeSlag` er sann for samme blokk (gress–gress, mycel–mycel, podsol–podsol), og for snødekt gress også
snø/snølag. Siden må uansett være synlig etter vaniljens vanlige utelating (`shouldRenderFace`) – Better Grass
legger aldri til flater, den bytter bare tekstur på flater som tegnes.

Eksempel (sett fra siden, `G` = gress, `.` = luft):

```
y+0   G .         Fin: østsiden av øvre G dekkes (G på øst+ned)
y-1   G G         Fin: østsiden av nedre høyre G dekkes ikke (luft på øst+ned)
```

### 9.3 Hvordan det tegnes

- Ved ressurslasting bygger Chloride, for hver blokktilstand i Better Grass-lista, ferdige «helgress-sider»: én quad
  per horisontal retning med geometrien til modellens side-quad og UV-ene/fargeindeksen (`tintIndex 0`) til
  modellens topp-quad. Modellen godtas bare hvis den ser ut som vaniljens (én topp-quad med farge, og side-quads med
  `cullface` per retning); ellers hopper Chloride over den blokktilstanden og logger det én gang – ressurspakker med
  egne gressmodeller blir altså stående som de er.
- I Chlorides chunk-bygger: når en side-flate med `cullface = d` på en slik blokk skal tegnes og regelen over er sann,
  sendes helgress-quaden i stedet for modellens side- og overlegg-quader. Lys, myk belysning (AO) og biomfarge regnes
  ut akkurat som for den opprinnelige flaten, fordi hjørnene er de samme.
- Naboen `pos + d + ned` ligger alltid innenfor chunk-byggerens kopi av blokkene (den har 1 blokk margin rundt
  seksjonen), så sjekken er trådsikker og koster ett oppslag per synlig gresside i Fin-modus.
- Når en blokk endres, merker vanilje allerede seksjonene i en blokk radius som skitne, så en side som skal
  endre seg fordi naboen nedenfor forsvant, bygges på nytt uten ekstra kode.
- Bytte av modus (eller Safe Mode) utløser én ny chunk-bygging når skjermen lukkes (kap. 7).
- Off eller Safe Mode: koden går rett gjennom, ingen kostnad.

### 9.4 Datafil

`assets/chloride/better_grass.json` (ressurspakker kan overstyre) lister blokker og hvilken tekstur sidene får:

```json
{
  "blocks": {
    "minecraft:grass_block": { "side": "top", "snowy_side": "minecraft:block/snow" },
    "minecraft:mycelium": { "side": "top", "snowy_side": "minecraft:block/snow" },
    "minecraft:podzol": { "side": "top", "snowy_side": "minecraft:block/snow" },
    "minecraft:dirt_path": { "side": "minecraft:block/grass_block_top", "tint": true, "option": "betterGrassDirtPath" }
  }
}
```

## 10. Better Snow / Bedre snø

Av / På (`quality.betterSnow`). Når en ikke-hel blokk (blomster, gress, bregner, busker, gjerder, murer, glassruter,
skilt …) står på en hel blokk og minst én horisontal nabo er et snølag eller en snøblokk, tegnes et tynt snølag
(som `snow` med `layers=1`) i samme rute under blokka. Det er bare utseende – blokken endres ikke, og ingenting
lagres i verden. Lista ligger i `assets/chloride/better_snow.json` på samme måte som Better Grass. Samme regler for
trådsikkerhet og ny bygging som 9.3.

## 11. Språk

- Alle tekster finnes i `src/main/resources/assets/chloride/lang/en_us.json` og `no_no.json` – 100 % paritet.
- Kilden er én tabell i `tools/lang.py`; `python3 tools/lang.py` skriver begge filene og tabellen i kap. 13, og
  måler knappebredder og verktøytipslengder.
- Gradle-oppgaven `checkLang` (kjøres før `processResources`) feiler bygget hvis en nøkkel finnes på bare ett språk,
  en verdi er tom, eller `%s`-plassholderne er ulike.
- Klienttesten sjekker at hver nøkkel i `chloride.json` har `chloride.option.<sti>` og `.tooltip` i spillets språk.
- Nøkkelskjema: `chloride.screen.*` (titler), `chloride.button.*` (+ `.tooltip`), `chloride.option.<json-sti>`
  (+ `.tooltip`), `chloride.vanilla.<id>.tooltip`, `chloride.value.*`, `chloride.reset.*`, `chloride.shaders.*`,
  `chloride.safe_mode.active`, `chloride.version`, `chloride.minecraft_version`, og Mod Menu sine
  `modmenu.nameTranslation.chloride` / `modmenu.descriptionTranslation.chloride`.

## 12. Akseptkriterier og tester

Skjelettet (0.1.0, nå):

- `./gradlew build` grønn (kompilering, `checkLang`, jar med `LICENSE_chloride`).
- `runGameTest`: serveren starter uten Chloride (klientmod, `environment: client`).
- `runClientGameTest` (hodeløst, Xvfb `:161`, `tools/kjor.sh klient`): entrypoint kjørt, versjon `0.1.0`,
  søstermoddene oppdaget riktig, `config/chloride.json` skrevet, lagre/laste rundtur, ødelagt fil, ukjente
  enum-verdier, tall utenfor området, `null`-seksjoner, språkparitet og at alle valg har navn + verktøytips.

Skjermene og Better Grass (neste fase) – klienttester som skal skrives:

1. Åpne Valg → Video Settings: skjermen er `ChlorideVideoSettingsScreen`; skjermbilde på 1280×720 med GUI 2 og 3,
   og 1024×768 med GUI 3; testen henter alle widgets og sjekker at ingen rektangler overlapper, at alt er innenfor
   skjermen og at Done og versjonstekstene ikke krysser hverandre.
2. Hver underskjerm åpnes og lukkes med Done; Esc tilbake til hovedskjermen.
3. Klikk på Better Grass går Av → Rask → Fin → Av, og `chloride.json` på disk følger etter Done.
4. Shaders... uten Lightshade gir infoskjermen; med Lightshade (`-PextraJars`) åpnes Lightshades skjerm.
5. Better Grass: en trapp og en klippe av gress bygges i en flat verden; skjermbilder for Av/Rask/Fin, og
   beslutningsfunksjonen `BetterGrass.coversSide(level, pos, dir)` sjekkes for alle sider i scenen (Fin: bare
   trappesidene).
6. Safe Mode (`tools/kjor.sh safe`): samme scene ser ut som Av.
7. Sodium i `mods/` samtidig: Fabric Loader stopper med sin vanlige konfliktmelding («Chloride er inkompatibel med
   Sodium») takket være `breaks`.

## 13. Innstillingstabell (generert)

Generert fra `tools/lang.py` – ikke rediger mellom markørene for hånd.

<!-- BEGIN GENERATED: innstillinger (tools/lang.py) -->
| JSON-nøkkel (`config/chloride.json`) | Type / område | Standard | EN | NO | Verktøytips EN | Verktøytips NO |
|---|---|---|---|---|---|---|
| `safeMode` | bool | `false` | Safe Mode | Sikker modus | Turns every Chloride rendering change off. Use it if the game crashes or looks wrong. | Slår av alle Chloride sine grafikkendringer. Bruk den hvis spillet krasjer eller ser feil ut. |
| `ui.replaceVanillaScreen` | bool | `true` | Chloride Menu | Chloride-meny | ON: Options → Video Settings opens this screen. OFF: Minecraft's own screen opens. | PÅ: Valg → Grafikk åpner denne menyen. AV: Minecrafts egen meny åpnes. |
| `ui.showTooltips` | bool | `true` | Show Tooltips | Vis hjelpetekst | Shows a short help text like this one when the mouse rests on a button. | Viser en kort hjelpetekst som denne når musa hviler over en knapp. |
| `lighting.smoothLightingLevel` | int 0–100 (%) | `100` | Smooth Light | Mykt lys | How dark corners and edges get with Smooth Lighting. 100% looks like vanilla, 0% is flat. | Hvor mørke hjørner og kanter blir med Jevn belysning. 100 % er som vanilje, 0 % er flatt. |
| `lighting.dynamicLights` | off \| fast \| fancy | `off` | Dynamic Lights | Dynamisk lys | Held or dropped torches and lanterns light up the area. Fast updates less often. | Fakler og lykter i hånda eller på bakken lyser opp rundt seg. Rask oppdaterer sjeldnere. |
| `quality.betterGrass` | off \| fast \| fancy | `fancy` | Better Grass | Bedre gress | Grass covers the sides of grass blocks. Fast: all sides. Fancy: only where the slope continues. | Gress dekker blokksidene. Rask: alle sider. Fin: bare der bakken skrår videre. |
| `quality.betterGrassDirtPath` | bool | `false` | Grass on Paths | Gress på stier | Better Grass also covers the sides of dirt paths next to grass. | Bedre gress dekker også sidene av jordstier som ligger inntil gress. |
| `quality.betterSnow` | bool | `false` | Better Snow | Bedre snø | Snow is drawn under flowers, grass, fences and walls that stand next to snow. | Snø tegnes under blomster, gress, gjerder og murer som står inntil snø. |
| `quality.mipmapType` | nearest \| bilinear \| trilinear | `nearest` | Mipmap Type | Mipmap-type | How far-away textures are smoothed. Nearest is sharp, Trilinear is softest. | Hvordan teksturer langt unna glattes. Nærmeste er skarpest, Trilineær er mykest. |
| `quality.clearWater` | bool | `false` | Clear Water | Klart vann | Water is easier to see through, so lakes and the sea floor show further down. | Vann blir lettere å se gjennom, så du ser bunnen av sjøer og havet lenger ned. |
| `quality.customColors` | bool | `true` | Custom Colors | Egne farger | Lets resource packs change the colours of grass, leaves, water, sky and fog. | Lar ressurspakker endre fargene på gress, løv, vann, himmel og tåke. |
| `quality.connectedTextures` | off \| fast \| fancy | `off` | Connected Textures | Koblede teksturer | Glass and bookshelves join into one surface (needs a resource pack). Coming later. | Glass og bokhyller flyter sammen til én flate (krever ressurspakke). Kommer senere. |
| `details.cloudHeightOffset` | int −64–128 (blocks) | `0` | Cloud Height | Skyhøyde | Moves the clouds up or down from their normal height. | Flytter skyene opp eller ned fra vanlig høyde. |
| `details.sky` | bool | `true` | Sky | Himmel | Draws the sky colour and the sunrise glow. OFF is slightly faster. | Tegner himmelfargen og soloppgangen. AV er litt raskere. |
| `details.stars` | bool | `true` | Stars | Stjerner | Draws the stars at night. | Tegner stjernene om natta. |
| `details.sunMoon` | bool | `true` | Sun & Moon | Sol og måne | Draws the sun and the moon. | Tegner sola og månen. |
| `details.fog` | bool | `true` | Fog | Tåke | Distance fog that hides the edge of the world. Shaders may draw their own. | Tåke i det fjerne som skjuler kanten av verden. Shadere kan tegne sin egen. |
| `details.fogStart` | int 10–100 (%) | `80` | Fog Start | Tåkestart | Where the fog begins, in percent of the render distance. | Hvor tåka begynner, i prosent av synsavstanden. |
| `details.heldItemTooltips` | bool | `true` | Held Item Names | Navn på gjenstand | Shows the item's name above the hotbar when you switch items. | Viser navnet på gjenstanden over hurtiglinja når du bytter. |
| `details.droppedItems` | fast \| fancy | `fancy` | Dropped Items | Ting på bakken | Fast draws items on the ground as flat pictures. Fancy draws them in 3D. | Rask tegner gjenstander på bakken som flate bilder. Fin tegner dem i 3D. |
| `details.showCapes` | bool | `true` | Capes | Kapper | Shows players' capes. | Viser kappene til spillerne. |
| `details.swampColors` | bool | `true` | Swamp Colors | Sumpfarger | Gives grass, leaves and water in swamps their darker swamp colour. | Gir gress, løv og vann i sumper den mørkere sumpfargen. |
| `performance.chunkBuilderThreads` | int 0–32 (0 = auto) | `0` | Chunk Threads | Chunk-tråder | How many CPU threads build chunk meshes. Auto uses half your cores (1–8). | Prosessortråder som bygger chunk-modeller. Auto bruker halve kjernene (1–8). |
| `performance.smartAnimations` | bool | `true` | Smart Animations | Smarte animasjoner | Only animates textures you can actually see. Saves a lot of time per frame. | Animerer bare teksturer du faktisk ser. Sparer mye tid per bilde. |
| `performance.chunkCulling` | bool | `true` | Chunk Culling | Chunk-utelating | Skips chunks hidden behind hills and solid ground. | Hopper over chunker som er skjult bak åser og fast grunn. |
| `performance.fogCulling` | bool | `true` | Fog Culling | Tåke-utelating | Skips chunks that are completely hidden in the fog. | Hopper over chunker som er helt skjult i tåka. |
| `performance.faceCulling` | bool | `true` | Face Culling | Flate-utelating | Skips block sides that face away from you. | Hopper over blokksider som vender bort fra deg. |
| `performance.compactBuffers` | bool | `true` | Compact Buffers | Kompakte buffere | Stores terrain in a smaller format: less video memory and faster loading. | Lagrer terrenget i et mindre format: mindre skjermminne og raskere lasting. |
| `performance.smoothWorld` | bool | `true` | Smooth World | Jevn verden | Spreads world loading over several ticks in single player to avoid lag spikes. | Sprer verdenslasting over flere tikk i enspiller for å unngå hakking. |
| `performance.smoothFps` | bool | `false` | Smooth FPS | Jevn FPS | Limits chunk uploads per frame for steadier frame times. May load chunks slower. | Begrenser chunk-opplastinger per bilde for jevnere bildetid. Kan laste chunker tregere. |
| `performance.maxUploadsPerFrame` | int 1–64 | `8` | Uploads / Frame | Opplast. / bilde | Chunk uploads allowed per frame when Smooth FPS is on. | Antall chunk-opplastinger per bilde når Jevn FPS er på. |
| `animations.water` | bool | `true` | Water | Vann | Animates still and flowing water. | Animerer stille og rennende vann. |
| `animations.lava` | bool | `true` | Lava | Lava | Animates still and flowing lava. | Animerer stille og rennende lava. |
| `animations.fire` | bool | `true` | Fire | Flammer | Animates fire, soul fire and campfire flames. | Animerer ild, sjeleild og bålflammer. |
| `animations.portal` | bool | `true` | Portal | Portal | Animates Nether and End portals. | Animerer Nether- og End-portaler. |
| `animations.otherTextures` | bool | `true` | Other Textures | Andre teksturer | All other animated blocks: sea lanterns, prismarine, command blocks and more. | Alle andre animerte blokker: havlykter, prismarin, kommandoblokker og mer. |
| `animations.smoke` | bool | `true` | Smoke | Røyk | Smoke from torches, campfires and furnaces. | Røyk fra fakler, bål og smelteovner. |
| `animations.rainSplash` | bool | `true` | Rain Splash | Regnsprut | Splashes where rain hits the ground. | Sprut der regnet treffer bakken. |
| `animations.explosions` | bool | `true` | Explosions | Eksplosjoner | Explosion clouds and flashes. | Eksplosjonsskyer og -glimt. |
| `animations.particles` | bool | `true` | Other Particles | Andre partikler | Every other particle: block breaking, potions, redstone dust and more. | Alle andre partikler: knuste blokker, brygg, rødsteinsstøv og mer. |
| `other.showFps` | bool | `false` | Show FPS | Vis FPS | Shows frames per second in the top left corner, without opening F3. | Viser bilder per sekund øverst til venstre, uten å åpne F3. |
| `other.autosaveSeconds` | int 30–1800 (s) | `300` | Autosave | Autolagring | How often a single-player world saves itself. Vanilla is every 5 minutes. | Hvor ofte en enspillerverden lagrer seg selv. Vanilje er hvert 5. minutt. |
| `other.weather` | bool | `true` | Weather | Vær | Draws rain and snow. OFF only hides it; the weather still happens. | Tegner regn og snø. AV skjuler det bare; været skjer fortsatt. |
| `other.debugProfiler` | bool | `false` | Debug Profiler | Feilsøkingsprofil | Shows the frame-time graph and the profiler pie chart in F3. | Viser grafen over bildetid og profileringskaka i F3. |

Vaniljevalg som vises på Chloride-skjermene (lagres i `options.txt`, ikke i `chloride.json`). Knappetekst og verdier kommer fra vaniljens egne språknøkler; Chloride legger til verktøytipset `chloride.vanilla.<id>.tooltip`:

| id | Vanilje-`Options` | Vaniljens tekstnøkkel | Verktøytips EN | Verktøytips NO |
|---|---|---|---|---|
| `graphics` | `graphicsPreset()` | `options.graphics` | Fast, Fancy or Fabulous! sets many options at once. Changing one by hand makes it Custom. | Rask, Fin eller Fabelaktig! setter mange valg på én gang. Endrer du ett selv, blir det Egendefinert. |
| `smooth_lighting` | `ambientOcclusion()` | `options.ao` | Soft shadows in corners and under blocks. Smooth Light sets how strong they are. | Myke skygger i hjørner og under blokker. Mykt lys bestemmer hvor sterke de er. |
| `gui_scale` | `guiScale()` | `options.guiScale` | Size of menus and the hotbar. Auto picks the biggest size that fits the window. | Størrelsen på menyer og hurtiglinja. Auto velger den største som får plass i vinduet. |
| `brightness` | `gamma()` | `options.gamma` | How bright dark places look. Moody is vanilla's darkest, Bright lights up caves. | Hvor lyse mørke steder ser ut. Dyster er mørkest, Lys lyser opp huler. |
| `render_distance` | `renderDistance()` | `options.renderDistance` | How far you can see, in chunks. Higher looks better but costs FPS and memory. | Hvor langt du ser, i chunker. Høyere ser bedre ut, men koster FPS og minne. |
| `max_framerate` | `framerateLimit() + enableVsync()` | `options.framerateLimit` | Caps the frames per second. Far left is VSync, far right is Unlimited. | Setter et tak på bilder per sekund. Helt til venstre er VSync, helt til høyre Ubegrenset. |
| `view_bobbing` | `bobView()` | `options.viewBobbing` | The camera bobs up and down while you walk. | Kameraet vugger opp og ned når du går. |
| `entity_shadows` | `entityShadows()` | `options.entityShadows` | Round shadows under mobs, players and items. | Runde skygger under skapninger, spillere og gjenstander. |
| `attack_indicator` | `attackIndicator()` | `options.attackIndicator` | Shows when your next hit is fully charged: at the crosshair or the hotbar. | Viser når neste slag er fullt ladet: ved siktet eller ved hurtiglinja. |
| `dynamic_fov` | `fovEffectScale() (ON = 100%, OFF = 0%)` | `options.fovEffectScale` | The view widens when you sprint, fly or drink speed potions. | Synsfeltet blir bredere når du sprinter, flyr eller drikker fartsbrygg. |
| `mipmap_levels` | `mipmapLevels()` | `options.mipmapLevels` | Smooths textures far away. 0 is sharpest, 4 is smoothest. | Glatter teksturer langt unna. 0 er skarpest, 4 er glattest. |
| `texture_filtering` | `textureFiltering()` | `options.textureFiltering` | How textures at a slant are filtered. Anisotropic is sharpest but costs the most. | Hvordan skrå teksturer filtreres. Anisotropisk er skarpest, men koster mest. |
| `anisotropy` | `maxAnisotropyBit()` | `options.maxAnisotropy` | Strength of anisotropic filtering. Only used when Texture Filtering is Anisotropic. | Styrken på anisotropisk filtrering. Brukes bare når Teksturfiltrering er Anisotropisk. |
| `biome_blend` | `biomeBlendRadius()` | `options.biomeBlendRadius` | How softly colours blend between biomes. Higher makes chunk building slower. | Hvor mykt farger glir over mellom biomer. Høyere gjør chunk-bygging tregere. |
| `clouds` | `cloudStatus()` | `options.renderClouds` | Fancy clouds are 3D, Fast clouds are flat, OFF hides them. | Fine skyer er i 3D, raske skyer er flate, AV skjuler dem. |
| `cloud_range` | `cloudRange()` | `options.renderCloudsDistance` | How far away clouds are drawn. | Hvor langt unna skyene tegnes. |
| `leaves` | `cutoutLeaves()` | `options.cutoutLeaves` | See through the gaps in leaves. OFF draws leaves solid and is faster. | Se gjennom hullene i løvet. AV tegner løvet tett og er raskere. |
| `vignette` | `vignette()` | `options.vignette` | Darkens the screen edges slightly. | Gjør kantene av skjermen litt mørkere. |
| `entity_distance` | `entityDistanceScaling()` | `options.entityDistanceScaling` | How far away mobs and items are drawn, relative to normal. | Hvor langt unna skapninger og gjenstander tegnes, i forhold til normalt. |
| `chunk_fade` | `chunkSectionFadeInTime()` | `options.chunkFade` | How long new chunks take to fade in. | Hvor lang tid nye chunker bruker på å tone inn. |
| `weather_radius` | `weatherRadius()` | `options.weatherRadius` | How far around you rain and snow are drawn. | Hvor langt rundt deg regn og snø tegnes. |
| `improved_transparency` | `improvedTransparency()` | `options.improvedTransparency` | Draws glass, water and particles in the right order. Costs FPS. | Tegner glass, vann og partikler i riktig rekkefølge. Koster FPS. |
| `chunk_builder` | `prioritizeChunkUpdates()` | `options.prioritizeChunkUpdates` | When chunks next to you are rebuilt: Threaded never waits, Blocking waits for them. | Når chunker ved siden av deg bygges på nytt: Trådet venter aldri, Blokkerende venter. |
| `particles` | `particles()` | `options.particles` | How many particles vanilla spawns. Chloride's groups switch off whole kinds. | Hvor mange partikler vanilje lager. Chloride sine grupper slår av hele typer. |
| `fullscreen` | `fullscreen()` | `options.fullscreen` | Fills the whole screen. Also toggled with F11. | Fyller hele skjermen. Kan også slås av og på med F11. |
| `fullscreen_resolution` | `Window video mode` | `options.fullscreen.resolution` | Screen resolution in fullscreen. | Skjermoppløsning i fullskjerm. |
| `vsync` | `enableVsync()` | `options.vsync` | Matches the framerate to the monitor to stop tearing. | Tilpasser bildefrekvensen til skjermen for å unngå riving i bildet. |
<!-- END GENERATED -->
