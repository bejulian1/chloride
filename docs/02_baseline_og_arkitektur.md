# 02 – Ekte RTX 2080-baseline og kjernearkitektur (Fase 0B)

**Status:** måling og arkitekturspesifikasjon for Chloride, 6. desember 2026. Minecraft 26.3 (Fabric, Java 25), Vulkan.
Bygger på [doc 01](01_mc263_render_og_lightshade.md) (flyten i 26.3, Lightshade, FRAPI) og
[doc 03](03_ui_better_grass_spec.md) (skjermer, `chloride.json`, Better Grass).

**Clean-room:** ingen kildekode fra Sodium eller OptiFine er åpnet, dekompilert, kopiert eller oversatt. Sodium er målt
som ferdig jar utenfra. Alt design under er skrevet fra bunnen av for 26.3, ut fra Minecrafts egen kode, Fabrics
offentlige API og målingene i del I.

Innhold: **Del I** (kap. 1–6) er baselinen – ekte tall fra RTX 2080. **Del II** (kap. 7–16) er arkitekturen for
Fase 1–3: pakker, eierskap, Java-grensesnitt, mixin-eierskap, kompatibilitet og KPI-mål.

## Kortversjon

Vanilje = Minecraft 26.3 + Fabric API. Sodium = 0.9.3-beta.1. 1920×1080, Vulkan, hodeløst uten `present` (kap. 2).

| Scene | RD | Vanilje: median FPS / 1 % lav / median ms / p99 ms | Sodium: median FPS / 1 % lav / median ms / p99 ms | Sodium ÷ vanilje (FPS) |
|---|--:|---|---|--:|
| A – tett skog, i ro | 12 | 1 419 / 332 / 0,70 / 1,96 | 1 915 / 498 / 0,52 / 1,43 | 1,35 × |
| A – tett skog, i ro | 20 | 769 / 307 / 1,30 / 2,58 | 1 175 / 407 / 0,85 / 1,94 | 1,53 × |
| A – tett skog, i ro | 32 | 471 / 237 / 2,12 / 3,34 | 753 / 374 / 1,33 / 2,24 | 1,60 × |
| B – blokkby og væsker, i ro | 12 | 1 395 / 423 / 0,72 / 1,59 | 1 700 / 524 / 0,59 / 1,33 | 1,22 × |
| B – blokkby og væsker, i ro | 20 | 893 / 289 / 1,12 / 2,20 | 1 124 / 454 / 0,89 / 1,39 | 1,26 × |
| C – flyging inn i nye chunker | 12 | 3 093 / 253 / 0,32 / 2,40 | 4 448 / 464 / 0,22 / 1,11 | 1,44 × |
| C – flyging inn i nye chunker | 20 | 718 / 103 / 1,39 / 6,09 | 1 954 / 255 / 0,51 / 2,57 | 2,72 × |

- **Chunk-mesh-tid (vanilje):** 7,5 ms per seksjon i jungel (median 6,2 ms),
  6,1 ms i blokkbyen. Sodium, anslått utenfra: rundt
  1,0 CPU-ms per seksjon.
- **Hvor tiden går:** alt er GPU-begrenset ved 1080p. GPU per frame i A ved RD 20: vanilje 1,32 ms,
  Sodium 0,89 ms. Rendertrådens CPU: 0,85 mot 0,40 ms. Vaniljens største
  CPU-post er forberedelsen av tegnekall (0,47 ms per frame), ikke tegnekallene selv:
  rundt 40 % av rendertrådens Java-tid er ett hash-oppslag per synlig seksjon. I vaniljens mesher går 17–45 % av tida
  til biomblanding, 17–41 % til jevn belysning og 17–27 % til blokkoppslag (JFR, kap. 5.4).
- **Konklusjon:** vanilje 26.3 er allerede rask i ro. Chloride bygges ved å bytte ut ett ledd om gangen i vaniljens
  renderer – mesher, tegneplan, flate-culling og sprite-animasjon i Fase 1; format, lagring, opplasting og graf i
  Fase 2; Lightshade-bro, dynamiske lys og pakkesertifisering i Fase 3. Målene (kap. 14): aldri tregere enn vanilje
  etter Fase 1, innenfor 5 % av Sodium etter Fase 2, 5 % foran Sodium og jevnere flyging etter Fase 3.

---

# Del I – Ekte baseline på RTX 2080

## 1. Maskin og versjoner

| | |
|---|---|
| Grafikkort | NVIDIA GeForce RTX 2080 (8 GB), driver 610.43.02, Vulkan 1.4.341 |
| Prosessor / minne | AMD Ryzen 7 2700X (8 kjerner / 16 tråder), 46 GB RAM |
| System | Linux 7.0.0-31, JDK 25.0.4.1+1, `-Xms6G -Xmx6G`, G1 (standard) |
| Spill | Minecraft 26.3, Fabric Loader 0.19.5, Fabric API 0.164.0+26.3 (Indigo 9.1.24), Loom 1.18.3 |
| Oppsett «Vanilje» | Minecraft + Fabric API (slik alle tre pakkene kjører) |
| Oppsett «Sodium» | som Vanilje + `sodium-fabric-0.9.3-beta.1+mc26.3.jar` (lokal fil, urørt, standardinnstillinger) |
| Bakende | `--graphicsBackend vulkan`; loggen bekrefter «Vulkan» og «RTX 2080» før hver kjøring |
| Bilde | 1920×1080, ingen synlige vinduer (Xvfb + NVIDIA Vulkan-ICD), lyd dempet (`SDL_AUDIODRIVER=dummy`, hovedvolum 0) |
| Innstillinger | Render Distance 12 / 20 / 32, simulering 8, FOV 70, VSync av, ubegrenset FPS, Smooth Lighting på, Biome Blend 5×5, mipmap 4, fancy skyer, gjennomsiktige blader, klassisk transparens (Improved Transparency av), alle partikler, innfasing 0,75 s, chunk-bygger «Threaded», GUI-skala 2 |

Sodium er behandlet som en **svart boks**: jar-fila er bare lagt i `mods/` og målt utenfra. Den er ikke pakket ut,
dekompilert eller lest. Alt som står om Sodium i dette dokumentet er måletall, trådnavn fra operativsystemet og
tallet F3-linja viser.

## 2. Metode

Måleverktøyet er en liten Fabric-mod (`chloridebench`) + skript i `/tmp/chloride-baseline/` (flyttes til
`tools/bench/` i steg 0, kap. 8). Alt kjøres gjennom `tools/testko/testko.sh`; under måling holder verktøyet begge
plassene i testkøen, slik at ingen andre Minecraft-jobber kjører samtidig.

**Verden.** Frø `2080263`, laget én gang og kopiert frisk før hver kjøring. Tid låst til 12:00, klart vær, ingen
mobber, ingen tilfeldige tick, tilskuermodus. Alle chunker scenene trenger (også RD 32 rundt scene A og hele
flykorridoren) er generert på forhånd, så ingen verdensgenerering blandes inn i tallene.

| Scene | Sted | Innhold |
|---|---|---|
| **A – tett skog** | Jungel ved (3184, 100, 4368), blikk 12° ned | Tett bladverk, lianer, variert terreng – mye CUTOUT og mange små flater |
| **B – kompleks geometri og væsker** | «Blokkby» på 13×13 tomter i lunkent hav ved (4378, 93, 2138) | Gitter av modellblokker (gjerder, trapper, ruter, heller), hus, vanntårn som renner over, lavaskåler bak farget glass, gjennomsiktig 3D-sjakkmønster, hav rundt |
| **C – nye chunker** | Start over scene A i høyde 200, 20° ned, rett østover | 45 s flyging i 30 blokker/s (1 350 blokker) inn i chunker klienten ikke har sett |

**Pass per scene og Render Distance** (alle etter at chunk-lasting og bakgrunnsarbeid har roet seg, pluss 4 s oppvarming):

| Pass | Hva som måles |
|---|---|
| `_fixed` | 12 s med kamera i ro |
| `_reload` | F3+A (`LevelExtractor.allChanged()`): tid til arbeidstrådene er i ro igjen, mesh-tider |
| `_turn` | én full sving (45°/s) rett etter F3+A – resten av omgivelsene bygges |
| `_pan` | 18 s rolig panorering (20°/s), alt er bygd på forhånd |
| `_sync` | 5 s der rendertråden venter på GPU-en etter hver frame (CPU og GPU i serie) |
| `_profile` | 6 s med vaniljens profiler og GPU-tidsstempler påslått |
| `C_…_fly` | flygingen i scene C |

**Tall.** Frametid måles fra start av én `Minecraft.runTick` til neste. *Median FPS* = 1000 / median frametid.
*1 % lav FPS* = 1000 / snittet av de tregeste 1 % av framene. *p99* = 99-persentilen av frametidene. Hver verdi i
tabellene er medianen over de rene kjøringene; oppsettene ble kjørt annenhver gang.

**Chunk-mesh-tid.** For vanilje måles hvert kall til `SectionCompiler.compile` (veggklokke på arbeidstråden) og
trådenes CPU-tid og allokering. For Sodium finnes bare det som kan ses utenfra: CPU-tid og allokering per trådgruppe
og tiden til alt er i ro.

**Viktig forbehold 1 – ingen `present`.** Under Xvfb kopierer NVIDIA-driveren hvert ferdige bilde gjennom prosessoren:
`present` alene tok 115–120 ms per 1080p-bilde (8 FPS uansett oppsett). Det er en egenskap ved hodeløs kjøring, ikke
ved spillet. Verktøyet hopper derfor over swapchain-leddet (`acquire`/blit/`present`) og styrer takten med et
GPU-gjerde: **høyst én frame i GPU-køen**, akkurat som en skjerm uten VSync ville gitt. Alt annet – hele
verdensbildet, GUI, innsending til GPU – kjører som normalt (skjermbilder tatt fra hovedbildet bekrefter at scenene
tegnes). Tallene er altså «uten present»; på en ekte skjerm kommer en liten, omtrent fast kostnad per frame i tillegg,
lik for alle oppsett. Forholdet mellom oppsettene er det som kan stoles på.

**Viktig forbehold 2 – FPS-tallene er svært høye.** Med 1 400–1 900 FPS inneholder 1–1,5 % av framene et klient-tick
(20 per sekund). «1 % lav» i ro måler derfor i praksis hvor lang en frame med tick er (2–3 ms), ikke hakk.
Under flyging (scene C) er 1 %-lav og p99 derimot reelle hakk fra chunk-arbeid.

**Viktig forbehold 3 – delt maskin.** Andre agenter brukte maskinen samtidig (bygg og tester utenom testkøen).
Verktøyet måler derfor fremmed CPU-bruk under hvert pass (opptatte kjerner på maskinen minus egen JVM) og
**forkaster pass med mer enn 1,5 fremmede kjerner** (for pass med tung bygging: mer enn 1,0 kjerne over den roligste
kjøringen av samme pass). Antall rene kjøringer står i hver tabell. Tre fulle kjøringer per oppsett (r1–r3) ble gjort
annenhver gang; rundt 40 % av passene i dem ble forkastet. To ekstra vaniljekjøringer (r4, r5) gikk under 5–14 fremmede
kjerner og ble forkastet nesten i sin helhet, og en fjerde Sodium-kjøring stoppet fordi `/tmp` gikk full. **Mange celler
bygger derfor på én eller to rene kjøringer.** Som kontroll: i de forkastede passene med moderat fremmed last (1,5–4 kjerner)
lå median-FPS i ro og under panorering på samme nivå som i de rene (medianavvik −0,1 %, 7 av 10 innenfor 2 %, verste
−18 %); over 8 fremmede kjerner halveres tallene. p99 og de tunge passene (F3+A, sving, flyging) tåler ikke fremmed
last, og der er tallene mer usikre – særlig vaniljens flyging ved RD 20, som har én ren kjøring.

## 3. Resultater: FPS og frametid i ro og under panorering

**Kamera i ro**

| Scene | RD | Oppsett | Rene kjøringer | Median FPS | 1 % lav FPS | Median frametid (ms) | p99 frametid (ms) | Spenn median FPS |
|---|--:|---|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 1 | 1 419 | 332 | 0,705 | 1,96 | 1 419–1 419 |
| A | 12 | Sodium | 2 | 1 915 | 498 | 0,522 | 1,43 | 1 911–1 920 |
| A | 20 | Vanilje | 2 | 769 | 307 | 1,301 | 2,58 | 765–773 |
| A | 20 | Sodium | 1 | 1 175 | 407 | 0,851 | 1,94 | 1 175–1 175 |
| A | 32 | Vanilje | 1 | 471 | 237 | 2,121 | 3,34 | 471–471 |
| A | 32 | Sodium | 1 | 753 | 374 | 1,328 | 2,24 | 753–753 |
| B | 12 | Vanilje | 2 | 1 395 | 423 | 0,717 | 1,59 | 1 384–1 406 |
| B | 12 | Sodium | 1 | 1 700 | 524 | 0,588 | 1,33 | 1 700–1 700 |
| B | 20 | Vanilje | 2 | 893 | 289 | 1,119 | 2,20 | 887–900 |
| B | 20 | Sodium | 2 | 1 124 | 454 | 0,890 | 1,39 | 1 123–1 125 |

**Rolig panorering (20°/s)**

| Scene | RD | Oppsett | Rene kjøringer | Median FPS | 1 % lav FPS | Median frametid (ms) | p99 frametid (ms) | Spenn median FPS |
|---|--:|---|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 2 | 1 449 | 411 | 0,690 | 1,77 | 1 434–1 465 |
| A | 12 | Sodium | 3 | 1 879 | 470 | 0,532 | 1,35 | 1 871–1 881 |
| A | 20 | Vanilje | 2 | 862 | 299 | 1,160 | 2,49 | 861–862 |
| A | 20 | Sodium | 2 | 1 168 | 412 | 0,856 | 1,91 | 1 167–1 170 |
| B | 12 | Vanilje | 1 | 2 587 | 514 | 0,387 | 1,13 | 2 587–2 587 |
| B | 12 | Sodium | 2 | 3 103 | 611 | 0,322 | 0,87 | 3 097–3 109 |
| B | 20 | Vanilje | 2 | 1 188 | 319 | 0,843 | 2,26 | 1 139–1 238 |
| B | 20 | Sodium | 2 | 1 898 | 525 | 0,527 | 1,19 | 1 892–1 904 |

**Sodium mot vanilje (forholdstall, median FPS)**

| Scene | RD | I ro | Panorering | p99 frametid i ro (Sodium / vanilje) |
|---|--:|--:|--:|--:|
| A | 12 | 1,35 × | 1,30 × | 0,73 × |
| A | 20 | 1,53 × | 1,36 × | 0,75 × |
| A | 32 | 1,60 × | – | 0,67 × |
| B | 12 | 1,22 × | 1,20 × | 0,84 × |
| B | 20 | 1,26 × | 1,60 × | 0,63 × |

Lest på norsk:

- **Skog (A):** vanilje gir 1 419 / 769 / 471 FPS ved
  RD 12 / 20 / 32. Sodium gir 1 915 / 1 175 / 753.
  Forspranget vokser med synsvidden: 1,35 × → 1,53 × → 1,60 ×.
- **Blokkby med væsker (B):** 1 395 mot 1 700 FPS ved RD 12 og
  893 mot 1 124 ved RD 20
  (1,22 × og 1,26 ×).
  Under panorering ved RD 20 øker avstanden til 1,60 ×
  (1 188 mot 1 898 FPS): når blikket sveiper over åpent hav, faller Sodiums
  arbeid per frame mye mer enn vaniljens.
- **p99-frametid i ro** er 25 % lavere med Sodium i A ved RD 20
  (2,58 → 1,94 ms). I ro er dette framene som inneholder et klient-tick
  (forbehold 2), ikke hakk.
- **Vanilje er ikke treg:** 769 FPS i tett jungel ved RD 20 er langt over det en skjerm kan vise.
  Sodiums forsprang i ro er 1,2–1,6 ×, ikke de 3–5 × man husker fra OpenGL-tida.

## 4. Resultater: nye chunker og chunk-meshing

**Scene C – flyging inn i nye chunker (45 s, 30 blokker/s)**

| RD | Oppsett | Rene kjøringer | Median FPS | 1 % lav FPS | 0,1 % lav FPS | Median (ms) | p99 (ms) | Største frame (ms) | Frames > 16,7 ms | Frames > 33 ms | JVM-kjerner i bruk |
|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| 12 | Vanilje | 2 | 3 093 | 253 | 97 | 0,323 | 2,40 | 51,2 | 8 | 8 | 3,59 |
| 12 | Sodium | 2 | 4 448 | 464 | 210 | 0,225 | 1,11 | 56,1 | 5 | 2 | 4,26 |
| 20 | Vanilje | 1 | 718 | 103 | 33 | 1,394 | 6,09 | 82,3 | 11 | 8 | 3,60 |
| 20 | Sodium | 3 | 1 954 | 255 | 96 | 0,512 | 2,57 | 69,0 | 6 | 6 | 4,41 |

**Slik fordeler de tregeste 1 % av framene seg under flyging (ms, snitt av de tregeste)**

| RD | Oppsett | Hele framen | Tick | Uthenting | Tegning (opptak) | Innsending + GPU-kø | Resten | derav chunk-opplasting |
|--:|---|--:|--:|--:|--:|--:|--:|--:|
| 12 | Vanilje | 3,95 | 0,65 | 0,57 | 1,96 | 0,72 | 0,04 | 0,19 |
| 12 | Sodium | 2,16 | 0,42 | 0,54 | 0,38 | 0,78 | 0,04 | 0,00 |
| 20 | Vanilje | 9,75 | 1,42 | 2,33 | 5,79 | 0,17 | 0,06 | 0,21 |
| 20 | Sodium | 3,91 | 0,54 | 1,79 | 0,73 | 0,76 | 0,04 | 0,00 |

**Chunk-meshing**

| Pass | Oppsett | Rene kjøringer | Seksjoner bygd (vanilje teller selv) | Tid per seksjon: snitt / median / p90 / p99 / maks (ms) | Arbeidstråder: CPU-sekunder | CPU-ms per bygd seksjon | Allokert per bygd seksjon (MB) | Til ro etter F3+A (ms) |
|---|---|--:|--:|---|--:|--:|--:|--:|
| A RD 12 F3+A | Vanilje | 1 | 660 | 7,45 / 6,23 / 15,22 / 28,82 / 33 | 4,45 | 6,74 | 0,166 | 910 |
| A RD 12 F3+A | Sodium | 2 | ukjent | – | 7,42 | – | – | 1 415 |
| A RD 12 360°-sving | Vanilje | 2 | 996 | 9,32 / 7,88 / 19,02 / 27,29 / 39 | 9,46 | 9,49 | 0,194 | – |
| A RD 12 360°-sving | Sodium | 1 | ukjent | – | 0,11 | – | – | – |
| A RD 20 F3+A | Vanilje | 1 | 1 434 | 7,40 / 5,97 / 15,38 / 24,01 / 39 | 10,02 | 6,98 | 0,168 | 1 370 |
| A RD 20 F3+A | Sodium | 1 | ukjent | – | 16,27 | – | – | 2 420 |
| A RD 20 360°-sving | Vanilje | 2 | 2 183 | 7,88 / 6,51 / 16,68 / 24,95 / 36 | 17,26 | 7,90 | 0,157 | – |
| A RD 20 360°-sving | Sodium | 2 | ukjent | – | 0,07 | – | – | – |
| A RD 32 F3+A | Vanilje | 1 | 2 683 | 6,71 / 5,46 / 14,11 / 21,28 / 34 | 17,36 | 6,47 | 0,142 | 1 908 |
| A RD 32 F3+A | Sodium | 2 | ukjent | – | 40,40 | – | – | 5 053 |
| A RD 32 360°-sving | Vanilje | 1 | 3 737 | 6,88 / 5,60 / 14,11 / 23,20 / 96 | 25,65 | 6,86 | 0,136 | – |
| A RD 32 360°-sving | Sodium | 2 | ukjent | – | 0,00 | – | – | – |
| B RD 12 F3+A | Vanilje | 2 | 633 | 6,06 / 5,56 / 10,86 / 18,11 / 25 | 3,64 | 5,76 | 0,228 | 854 |
| B RD 12 F3+A | Sodium | 2 | ukjent | – | 9,23 | – | – | 1 464 |
| B RD 12 360°-sving | Vanilje | 2 | 739 | 5,68 / 5,36 / 8,72 / 11,71 / 15 | 4,27 | 5,77 | 0,297 | – |
| B RD 12 360°-sving | Sodium | 3 | ukjent | – | 0,01 | – | – | – |
| B RD 20 F3+A | Vanilje | 2 | 1 440 | 5,58 / 5,06 / 9,11 / 23,94 / 31 | 7,58 | 5,27 | 0,236 | 1 103 |
| B RD 20 F3+A | Sodium | 1 | ukjent | – | 14,72 | – | – | 2 135 |
| B RD 20 360°-sving | Vanilje | 3 | 2 053 | 6,15 / 5,98 / 9,21 / 12,43 / 15 | 12,73 | 6,20 | 0,304 | – |
| B RD 20 360°-sving | Sodium | 1 | ukjent | – | 0,00 | – | – | – |
| C RD 12 flyging | Vanilje | 2 | 13 402 | 5,64 / 5,06 / 10,17 / 18,80 / 52 | 84,3 | 6,29 | 0,542 | – |
| C RD 12 flyging | Sodium | 2 | ukjent | – | 76,3 | – | – | – |
| C RD 20 flyging | Vanilje | 1 | 13 429 | 5,35 / 4,36 / 9,97 / 18,27 / 70 | 90,8 | 6,76 | 0,844 | – |
| C RD 20 flyging | Sodium | 3 | ukjent | – | 96,2 | – | – | – |

Lest på norsk:

- **Det er her forskjellen kjennes.** Under flyging ved RD 20 holder vanilje 718 FPS i median, men
  1 %-lav er 103 FPS og p99 6,09 ms. Sodium: 1 954 FPS,
  1 %-lav 255, p99 2,57 ms – 2,7 × medianen og
  2,5 × 1 %-lav. Ved RD 12 er tallene 3 093 / 253 / 2,40 ms
  mot 4 448 / 464 / 1,11 ms.
- **Begge har enkeltframes på 50–80 ms** under flyging (største frame: vanilje 82 ms, Sodium
  69 ms ved RD 20). Det er søppeltømming: 11 pauser / 516 ms for vanilje og
  6 / 357 ms for Sodium i løpet av 45 s, mens JVM-en allokerer
  540 (vanilje) og 410 MB/s (Sodium).
  Ingen av dem er allokeringsfrie – her kan Chloride slå begge.
- **Vaniljens tregeste frames er rendertrådens egne.** I de tregeste 1 % ved RD 20 går
  5,8 av 9,8 ms til «tegning (opptak)» – forberedelse av tegnekall og
  opplasting mens arbeidstrådene holder på – mot 0,7 av 3,9 ms hos Sodium.
- **Vaniljens mesher bruker 7,5 ms per seksjon i jungel** (median 6,2 ms,
  p99 rundt 29 ms) og 6,1 ms i blokkbyen, og allokerer
  166–228 kB per seksjon. Tallene gjelder
  `SectionCompiler.compile` med Fabric API (Indigo) – slik pakkene faktisk kjører. En kontrollkjøring helt uten Fabric API («bar vanilje», RD 12, én kjøring) ga det samme: median 6,1 ms per seksjon i jungel, like mye vertexdata (127,8 MB) og 1 413 FPS i scene A – Indigo koster altså ikke målbart, og tregheten ligger i vaniljens egen mesher.
- **Sodium sett utenfra:** etter F3+A ved RD 12 / 20 / 32 i scene A bruker byggetrådene
  7,4 / 16,3 / 40,4 CPU-sekunder. Det følger antallet
  seksjoner med innhold hos klienten (6 562 / 15 857 / 36 515) nesten
  rett fram, altså **om lag 1,0 CPU-ms per seksjon hvis alle bygges**
  (antallet Sodium faktisk bygger kan ikke ses utenfra). Vanilje bruker 7,0 CPU-ms per seksjon –
  rundt 7 ganger mer.
- **To ulike strategier.** Vanilje bygger bare det kameraet ser: F3+A er ferdig på
  1,4 s ved RD 20, men en sving etterpå utløser 2 183 nye bygg.
  Sodium bygger alt som er lastet: 2,4 s til ro, men ingenting gjenstår når kameraet snur.
  Under flyging bruker Sodium derfor *flere* kjerner enn vanilje (4,4 mot 3,6) og får likevel
  jevnere bilde.

## 5. Hvor går tiden i Minecraft 26.3 på Vulkan?

### 5.1 CPU mot GPU

**CPU mot GPU per frame**

| Scene | RD | Oppsett | Rendertråd CPU (ms) | GPU (ms, ventetid på gjerde) | GPU (ms, tidsstempler) | Frametid i vanlig pass (ms) | Flaskehals | CPU som andel av GPU |
|---|--:|---|--:|--:|--:|--:|---|--:|
| A | 12 | Vanilje | 0,426 | 0,720 | 0,702 | 0,705 | GPU | 59 % |
| A | 12 | Sodium | 0,297 | 0,529 | 0,520 | 0,522 | GPU | 56 % |
| A | 20 | Vanilje | 0,853 | 1,322 | 1,310 | 1,301 | GPU | 65 % |
| A | 20 | Sodium | 0,396 | 0,894 | 0,870 | 0,851 | GPU | 44 % |
| A | 32 | Vanilje | 1,413 | 2,086 | 2,086 | 2,121 | GPU | 68 % |
| A | 32 | Sodium | 0,478 | 1,503 | 1,450 | 1,328 | GPU | 32 % |
| B | 12 | Vanilje | 0,461 | 0,731 | 0,714 | 0,717 | GPU | 63 % |
| B | 12 | Sodium | 0,284 | 0,608 | 0,584 | 0,588 | GPU | 47 % |
| B | 20 | Vanilje | 0,850 | 1,137 | 1,156 | 1,119 | GPU | 75 % |
| B | 20 | Sodium | 0,351 | 0,912 | 0,883 | 0,890 | GPU | 39 % |

«GPU (ventetid på gjerde)» er tiden fra innsending til GPU-en er ferdig, målt i passet der rendertråden venter på hver
frame. «GPU (tidsstempler)» er spillets egne Vulkan-tidsstempler i profilpasset. De to uavhengige målingene stemmer
innenfor 4 %. «Rendertråd CPU» er alt rendertråden gjør per frame uten ventetid.

- **Alt er GPU-begrenset på denne maskinen ved 1080p.** Frametida i de vanlige passene er lik GPU-tida, i begge oppsett.
- **Sodiums forsprang i ro er derfor først og fremst GPU-arbeid:** 1,32 → 0,89 ms i A ved RD 20
  (32 % mindre), 2,09 → 1,50 ms ved RD 32.
- **CPU-forskjellen er større, men skjult bak GPU-en:** 0,85 → 0,40 ms ved RD 20 og
  1,41 → 0,48 ms ved RD 32. Vaniljens rendertråd vokser nesten rett fram med antall synlige
  seksjoner; Sodiums gjør det knapt. På en maskin med svakere prosessor eller sterkere grafikkort er det CPU-tallet som
  bestemmer bildefrekvensen.

**GPU-tid per frame etter blikkretning og oppløsning** (scene A, seriekoblet pass, én kjøring per oppløsning; «–» = passet ble forkastet på grunn av fremmed last)

| RD | Oppsett | Scene A, 1080p (ms) | Rett opp – ingen terreng, 1080p (ms) | Rett ned, 1080p (ms) | Scene A, 540p (ms) | Rett opp, 540p (ms) | Terreng alene, 1080p (ms) | Terreng alene, 540p (ms) | Seksjoner tegnet |
|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|
| 12 | Vanilje | 0,71 | 0,14 | 0,33 | 0,57 | 0,13 | 0,57 | 0,44 | 681 |
| 12 | Sodium | 0,53 | 0,15 | 0,32 | 0,36 | 0,15 | 0,38 | 0,21 | 608 |
| 20 | Vanilje | 1,31 | 0,20 | – | 1,16 | 0,12 | 1,11 | 1,04 | 1441 |
| 20 | Sodium | 0,86 | 0,15 | 0,32 | 0,69 | 0,16 | 0,71 | 0,53 | 1436 |

- **Terrenget er nesten hele GPU-regningen.** Rett opp, uten terreng i bildet, koster en frame bare 0,20 ms hos vanilje og 0,15 ms hos Sodium (himmel, skyer, GUI, kopiering). Ved RD 20 står terrenget for 85 % av vaniljens GPU-tid.
- **Det er geometri, ikke piksler.** Med en fjerdedel så mange piksler (960×540) faller GPU-tida ved RD 20 bare fra 1,31 til 1,16 ms hos vanilje og fra 0,86 til 0,69 ms hos Sodium. Den delen av terrengkostnaden som følger pikseltallet, er altså liten og omtrent lik i begge oppsett (0,1–0,2 ms); resten – rundt 1,0 ms hos vanilje og 0,5 ms hos Sodium – er arbeid per vertex og trekant. (Grovt anslag: én kjøring per oppløsning, på en maskin med fremmed last.)
- **Sodiums terreng koster 64 % av vaniljens på GPU-en ved RD 20** (0,71 mot 1,11 ms) og 67 % ved RD 12 (0,38 mot 0,57 ms), med omtrent like mange seksjoner i bildet.
- Rett ned – få seksjoner, hele skjermen dekket av terreng – er de to like raske ved RD 12 (0,33 og 0,32 ms): pikselarbeidet er det samme, det er mengden geometri som skiller.
- **Følge:** færre og mindre vertices er veien til høyere bildefrekvens i ro på dette kortet. *Hvorfor* Sodiums geometri er billigere, kan ikke ses utenfra. Chlorides to tiltak er derfor hypoteser som måles direkte: ikke send flater som vender bort fra kameraet (Fase 1, K1.4), og pakk hver vertex tettere enn vaniljens 28 byte (Fase 2, K2.2).

### 5.2 Rendertråden

**Rendertråden per frame i ro (ms, snitt)**

| Scene | RD | Oppsett | Tick + hendelser | Oppdatering + uthenting | Tegning (opptak av kommandoer) | Innsending + venting på forrige frame | Resten | Allokert per frame (kB) | GC-pauser i passet (antall / ms) |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 0,025 | 0,065 | 0,282 | 0,361 | 0,014 | 193 | 1 / 86 |
| A | 12 | Sodium | 0,018 | 0,050 | 0,148 | 0,313 | 0,016 | 32 | 0 / 0 |
| A | 20 | Vanilje | 0,041 | 0,152 | 0,594 | 0,576 | 0,015 | 379 | 1 / 20 |
| A | 20 | Sodium | 0,034 | 0,074 | 0,229 | 0,564 | 0,017 | 35 | 0 / 0 |
| A | 32 | Vanilje | 0,059 | 0,223 | 1,031 | 0,881 | 0,018 | 691 | 1 / 25 |
| A | 32 | Sodium | 0,050 | 0,092 | 0,276 | 0,952 | 0,017 | 42 | 0 / 0 |
| B | 12 | Vanilje | 0,019 | 0,063 | 0,314 | 0,359 | 0,013 | 203 | 1 / 38 |
| B | 12 | Sodium | 0,019 | 0,062 | 0,150 | 0,362 | 0,016 | 29 | 0 / 0 |
| B | 20 | Vanilje | 0,025 | 0,117 | 0,642 | 0,401 | 0,013 | 430 | 2 / 79 |
| B | 20 | Sodium | 0,024 | 0,078 | 0,194 | 0,603 | 0,015 | 33 | 0 / 38 |

**Rendertråden etter profilnode (ms per frame, vaniljens innebygde profiler, rene `_profile`-pass fra r1–r3)**

| Profilnode | Vanilje A RD 12 | Vanilje B RD 12 | Vanilje A RD 20 | Sodium A RD 12 | Sodium B RD 12 | Sodium A RD 20 | Sodium B RD 20 |
|---|--:|--:|--:|--:|--:|--:|--:|
| Hele framen | 0,695 | 0,728 | 1,313 | 0,541 | 0,566 | 0,848 | 0,853 |
| `extract` (uthenting) | 0,092 | 0,074 | 0,174 | 0,071 | 0,054 | 0,075 | 0,087 |
| – `sectionUpdates` | 0,028 | 0,020 | 0,060 | 0,001 | 0,001 | 0,001 | 0,001 |
| `render` | 0,293 | 0,319 | 0,602 | 0,191 | 0,149 | 0,234 | 0,219 |
| – `level` (verden) | 0,245 | 0,275 | 0,551 | 0,125 | 0,096 | 0,169 | 0,152 |
| – – **`setupFrameGraph` (tegneforberedelse)** | **0,169** | **0,208** | **0,467** | 0,006 | 0,003 | 0,008 | 0,006 |
| – – `executeFrameGraph` (opptak av alle pass) | 0,050 | 0,043 | 0,053 | 0,092 | 0,077 | 0,132 | 0,126 |
| – – – `solidTerrain` | 0,006 | 0,005 | 0,007 | 0,033 | 0,027 | 0,064 | 0,055 |
| – – – `translucentTerrain` | 0,002 | 0,002 | 0,002 | 0,007 | 0,010 | 0,014 | 0,021 |
| – – – `sky` | 0,018 | 0,018 | 0,021 | 0,021 | 0,019 | 0,022 | 0,024 |
| – – `prepareFeatures` | 0,008 | 0,006 | 0,006 | 0,015 | 0,006 | 0,017 | 0,008 |
| – – `compileSections` | 0,007 | 0,007 | 0,013 | 0,002 | 0,002 | 0,002 | 0,002 |
| – – `uploadTerrainBuffers` | 0,004 | 0,004 | 0,005 | 0,000 | 0,000 | 0,000 | 0,000 |
| – – `updateSectionOcclusion` | 0,000 | 0,001 | 0,001 | 0,000 | 0,000 | 0,001 | 0,001 |
| – `gui` | 0,021 | 0,020 | 0,024 | 0,032 | 0,025 | 0,028 | 0,031 |
| `submit` (innsending + venting på forrige frame) | 0,280 | 0,316 | 0,514 | 0,246 | 0,340 | 0,515 | 0,520 |

Vanilje B ved RD 20 mangler: alle profilpassene der var forstyrret av fremmed last. Tallene er utskriften som ble tatt
mens kjøringene r1–r3 pågikk; selve profilfilene ble overskrevet av verktøyet da neste kjøring startet (rettet etterpå).
Kontrollkjøringen r4 gikk under 5–11 fremmede kjerner og viste 2,5–3 × høyere tall i alle noder – den er ikke brukt.
Sodium tegner terrenget inne i de samme passene, så Sodiums egen forberedelse havner under `solidTerrain` i stedet for
`setupFrameGraph`.

- **Vaniljens største enkeltpost er forberedelsen av tegnekall** (`setupFrameGraph`, som inneholder
  `LevelRenderer.prepareChunkRendersIndirect`): 0,17 ms per frame ved RD 12 og
  0,47 ms ved RD 20 i scene A – hver eneste frame, også når ingenting har endret seg.
  Hos Sodium står samme post i 0,008 ms, og terrengtrekkene (`solidTerrain`, der Sodium gjør sitt eget
  arbeid) i 0,064 ms – til sammen 0,07 ms mot vaniljens 0,47 ms.
- **Vanilje lager 193 / 379 / 691 kB søppel per frame**
  på rendertråden (RD 12 / 20 / 32), Sodium 32–42 kB. Det er lister, grupper og
  små objekter per synlig seksjon i tegneforberedelsen og uthentingen.
- Selve opptaket av terrengtrekkene (`solidTerrain` + `translucentTerrain`) koster under 0,02 ms i vanilje: multi-draw
  indirect gjør at **antall tegnekall ikke er problemet** – det er arbeidet med å *lage lista* som koster.
- Synlighetsgrafen (`updateSectionOcclusion`) er nær null på rendertråden; den går asynkront.

### 5.3 Tråder, allokering og grafikkminne

**Tråder: CPU-kjerner i bruk og allokering**

| Pass | Oppsett | Rendertråd | Servertråd | Mesh-/arbeidstråder | Hele JVM | Rendertråd allokering (MB/s) | Arbeidstråder allokering (MB/s) |
|---|---|--:|--:|--:|--:|--:|--:|
| A_rd12_fixed | Vanilje | 0,58 | 0,03 | 0,01 | 1,00 | 252 | 6 |
| A_rd12_fixed | Sodium | 0,54 | 0,03 | 0,06 | 0,79 | 57 | 8 |
| A_rd20_fixed | Vanilje | 0,62 | 0,04 | 0,00 | 0,73 | 269 | 3 |
| A_rd20_fixed | Sodium | 0,47 | 0,04 | 0,03 | 0,58 | 37 | 2 |
| A_rd20_pan | Vanilje | 0,64 | 0,04 | 0,00 | 0,78 | 270 | 1 |
| A_rd20_pan | Sodium | 0,56 | 0,04 | 0,91 | 1,60 | 43 | 24 |
| B_rd20_pan | Vanilje | 0,93 | 0,02 | 0,00 | 1,07 | 398 | 0 |
| B_rd20_pan | Sodium | 0,58 | 0,02 | 0,93 | 1,59 | 51 | 27 |
| A_rd32_fixed | Vanilje | 0,63 | 0,08 | 0,00 | 0,76 | 305 | 0 |
| A_rd32_fixed | Sodium | 0,37 | 0,08 | 0,00 | 0,49 | 30 | 0 |
| C_rd12_fly | Vanilje | 0,94 | 0,12 | 1,87 | 3,59 | 353 | 162 |
| C_rd12_fly | Sodium | 0,90 | 0,13 | 2,49 | 4,26 | 130 | 237 |
| C_rd20_fly | Vanilje | 0,96 | 0,13 | 2,02 | 3,60 | 289 | 252 |
| C_rd20_fly | Sodium | 0,76 | 0,13 | 3,06 | 4,41 | 106 | 304 |

**nvidia-smi under passene (snitt)**

| Pass | Oppsett | GPU-belastning (%) | Grafikkminne brukt (MiB, hele kortet) | Effekt (W) |
|---|---|--:|--:|--:|
| A_rd12_fixed | Vanilje | 92 | 1 174 | 241 |
| A_rd12_fixed | Sodium | 93 | 1 163 | 241 |
| A_rd20_fixed | Vanilje | 95 | 1 309 | 240 |
| A_rd20_fixed | Sodium | 96 | 1 502 | 242 |
| A_rd32_fixed | Vanilje | 96 | 1 591 | 240 |
| A_rd32_fixed | Sodium | 97 | 2 300 | 241 |
| B_rd12_fixed | Vanilje | 95 | 1 205 | 240 |
| B_rd12_fixed | Sodium | 95 | 1 195 | 241 |
| B_rd20_fixed | Vanilje | 93 | 1 247 | 238 |
| B_rd20_fixed | Sodium | 96 | 1 254 | 242 |
| C_rd20_fly | Vanilje | 45 | 1 710 | 148 |
| C_rd20_fly | Sodium | 82 | 1 438 | 225 |

**Scenestørrelse**

| Scene | RD | Oppsett | Chunker hos klienten | Seksjoner med innhold | Seksjoner tegnet (F3-tallet) |
|---|--:|---|--:|--:|--:|
| A | 12 | Vanilje | 585 | 6 562 | 683 |
| A | 12 | Sodium | 585 | 6 562 | 608 |
| A | 20 | Vanilje | 1 505 | 15 857 | 1 434 |
| A | 20 | Sodium | 1 505 | 15 857 | 1 436 |
| A | 32 | Vanilje | 3 649 | 36 515 | 2 771 |
| A | 32 | Sodium | 3 649 | 36 515 | 3 009 |
| B | 12 | Vanilje | 585 | 4 908 | 628 |
| B | 12 | Sodium | 585 | 4 908 | 586 |
| B | 20 | Vanilje | 1 505 | 12 339 | 1 403 |
| B | 20 | Sodium | 1 505 | 12 339 | 1 450 |

- I ro bruker begge under én kjerne. Under panorering bruker Sodium en hel ekstra kjerne
  (trådene «Chunk Render Task Executor» og «Sodium Async Cull Thread») selv om alt er bygd – vanilje gjør ingenting der.
- Grafikkminnet er likt innenfor måleusikkerheten ved RD 12–20 (tallet gjelder hele kortet, også skrivebordet).
- Vanilje tegner 1 434 seksjoner i A ved RD 20; Sodium oppgir 1 436.
  Synlighetsmengdene er altså omtrent like store – forskjellen i GPU-tid kommer av *hvor mye som tegnes per seksjon*.

### 5.4 Hvor i vaniljekoden tiden går (JFR – bare vanilje)

Én ekstra vaniljekjøring (RD 12, kort plan) ble tatt opp med Java Flight Recorder. Opptaket viser *fordelingen* av
CPU-prøver i Java-kode per tråd; den tåler støy fra andre prosesser godt. Sodium ble ikke tatt opp (svart boks).

**Rendertråden, kamera i ro** (andel av Java-prøvene; tid inne i driveren kommer i tillegg):

| Kode | Scene A | Scene B | Flyging (C) |
|---|---:|---:|---:|
| `LevelRenderer.prepareChunkRendersIndirect` (tegneforberedelsen) | 56 % | 71 % | 48 % |
| – herav `HashMap.get` i `UberGpuBuffer.getAllocation`, kalt fra `SectionRenderDispatcher.getRenderSectionSlice` | 39 % | 43 % | 39 % |
| `GameRenderer.extract` (uthenting av verdensbildet) | 23 % | 16 % | 25 % |
| `FrameGraphBuilder.execute` (selve opptaket av alle pass) | 4,5 % | 4,4 % | 3,6 % |
| `Minecraft.tick` | 3,9 % | 2,1 % | 3,6 % |

- **Rundt 40 % av rendertrådens Java-tid er ett hash-oppslag per synlig seksjon og lag, hver frame** – vanilje slår
  opp hvor i fellesbufferen hver seksjon ligger, selv om ingenting har flyttet seg. Det er hovedforklaringen på at
  `setupFrameGraph` vokser med Render Distance.
- **86 % av søppelet på rendertråden i ro kommer fra samme sted:** `RenderSectionBufferSlice` (28 %),
  `DynamicGpuData.IndexedDraw` (22 %), listetabeller (15 %), `ChunkSectionInfo` (12 %) og en ny kopi av
  `ChunkSectionLayer.values()` per seksjon (10 %) – til sammen rundt 200 MB i sekundet ved RD 12.

**Mesh-trådene, inne i `SectionCompiler.compile`:**

| Kode | Jungel (A) etter F3+A | Blokkby (B) etter F3+A | Flyging (C) |
|---|---:|---:|---:|
| Biomfarger: `BlockTintCache.getColor` → `ClientLevel.calculateBlockTint` → `BiomeManager.getBiome` | 45 % | 37 % | 17 % |
| Jevn belysning (AO) og lys (`AoCalculator`, `BlockModelLighter.Cache`) | 30 % | 17 % | 41 % |
| Lesing av blokktilstander (`RenderSectionRegion.getBlockState` → `PalettedContainer.get`) | 17 % | 22 % | 27 % |
| Væsker (`FluidRenderer.tesselate`, inkl. vannfarge) | < 1 % | 54 % | 9 % |

(Radene overlapper: AO og væsker leser blokktilstander, væsker henter biomfarge.)

- **Biomblandingen er vaniljemesherens dyreste enkeltdel.** Med Biome Blend 5×5 gjør `calculateBlockTint` 25 kall til
  `BiomeManager.getBiome` for hver nye posisjon i et 16×16-lag, og hvert lag (hver høyde) i en chunk fylles for seg.
  En jungel med blader i mange høyder betaler dette om og om igjen. I tillegg er to tredeler av det mesh-trådene
  allokerer på haugen i jungelen `Integer`-objekter fra `Biome.getFoliageColor`.
- **Jevn belysning er nummer to**, og blokkoppslag gjennom region → seksjonskopi → palett er nummer tre.
- **Alle lange frames i opptaket er G1-pauser:** de lengste framene i `_pan`, `_fixed` og flygingen (43–162 ms) faller
  sammen med hver sin unge søppeltømming (42–106 ms). Pausene er forlenget av at andre prosesser brukte kjernene, men
  årsaken er entydig: søppel fra tegneforberedelsen (rendertråden) og mesheren fyller den unge generasjonen.

## 6. Hva tallene betyr for Chloride

| # | Funn | Følge for arkitekturen |
|---|---|---|
| F1 | Vanilje 26.3 på Vulkan har allerede multi-draw indirect, delte buffere og asynkron synlighet. Sodium er 1,2–1,6 × i ro. | Ikke riv ut vaniljens renderer. Bytt ut ledd for ledd, med vanilje som reserve (kap. 7). |
| F2 | Alt er GPU-begrenset ved 1080p; terrenget står for det aller meste av GPU-tida, og Sodium bruker 32 % mindre. | GPU-arbeid per seksjon er første mål for bildefrekvens i ro. To hypoteser som måles av K1.4 og K2.2: ikke tegn flater som vender bort (Fase 1), mindre vertexformat (Fase 2). |
| F3 | Vaniljens tegneforberedelse koster 0,47 ms og 379 kB søppel per frame ved RD 20, uansett om noe er endret. Rundt 40 % av rendertrådens Java-tid er hash-oppslag av bufferplass per seksjon (kap. 5.4). | Varig tegneplan som bare skrives om når synlig mengde eller bufferplassering endres (`gpu.DrawPlan`): plasseringen huskes i flate tabeller per seksjonsplass, uten oppslag og uten objekter per frame. |
| F4 | Vaniljens mesher: 7,5 ms og 166 kB per jungelseksjon; Sodium anslagsvis rundt 1 ms. | Egen allokeringsfri mesher er den største CPU-gevinsten (`mesh`), men må beholde FRAPI-veien. |
| F5 | Flyging: vanilje 1 %-lav 103 FPS ved RD 20, Sodium 255. Vaniljens tregeste frames ligger på rendertråden. | Rask mesher + billig tegneplan + opplasting med budsjett. Dette er hoved-KPI-en (K1.7, K2.4, K3.2). |
| F6 | Begge har 50–80 ms-frames under flyging; i vanilje faller de sammen med G1-pauser (kap. 5.4). | Allokeringsfri varm sti er et sted Chloride kan bli *bedre* enn Sodium (K2.4: ingen frame over 33 ms). |
| F7 | Sodium ser ut til å bygge alt som er lastet (CPU-tida følger antall lastede seksjoner, og ingenting bygges ved sving) og bruker flere kjerner; vanilje bygger bare det synlige og må bygge når kameraet snur. | Fase 2-køen: synlig først, deretter resten i bakgrunnen med lav prioritet – raskt til ro *og* ingenting igjen ved sving. |
| F8 | Antall tegnekall og synlighetsgrafen koster nesten ingenting i vanilje. | Egen graf og «færre draw calls» gir lite alene; de prioriteres etter mesher, tegneplan og format (Fase 2). |
| F9 | I vaniljens mesher går 17–45 % av tida til biomblanding, 17–41 % til jevn belysning og 17–27 % til blokkoppslag (kap. 5.4). | `mesh.color.BiomeBlend` (ett biomoppslag per kolonne + separabel sum), `LightWindow` og `BlockWindow` er de tre delene hurtigveien må ha fra første dag (kap. 11.3). |

# Del II – Kjernearkitektur for Fase 1–3

## 7. Strategi: vanilje er verten, Chloride bytter ut ett ledd om gangen

Målingene i del I gir fire føringer som styrer hele arkitekturen:

1. **Vanilje 26.3 på Vulkan er ikke treg i ro.** Den har allerede multi-draw indirect, store delte buffere og en
   asynkron synlighetsgraf. En «skriv alt på nytt først»-plan ville brukt måneder på å komme *opp* til vanilje.
2. **Gevinsten ligger på fire avgrensede steder** (kap. 6): GPU-arbeid per vertex (format + flater som vender bort),
   rendertrådens forberedelse av tegnekall, mesh-tid og allokering i arbeidstrådene, og hakk når nye chunker kommer inn.
3. **Alt som i dag virker sammen med vanilje må fortsatt virke**: FRAPI-modeller (Flora), Lightshade sine pass,
   Skarpblikk sine synlighetsoppslag, OIT («Improved Transparency»), F3-visninger.
4. **Seks agenter skal bygge samtidig.** Da må hvert ledd kunne byttes ut alene, bak en bryter, med vanilje som reserve.

Derfor: **Chloride river ikke ut vaniljens chunk-renderer. Den erstatter innmaten i ett ledd om gangen** – først
mesheren, tegneplanen, flate-cullingen og sprite-animasjonen (Fase 1), deretter lagring, format, opplasting og
synlighetsgraf (Fase 2). Vaniljens ramme (`LevelRenderer.render`, framegraph, `ChunkSectionsToRender`,
`SectionRenderDispatcher`-køen i Fase 1) blir stående som vert. Hvert ledd har tre egenskaper:

- **Bryter:** `Features.on(Feature.X)` – av betyr at vaniljekoden kjører uendret (samme regel som Safe Mode i doc 03).
- **Reserve:** kaster leddet et unntak, logges det én gang, leddet slås av for resten av økten, og vanilje tar over.
- **Måling:** leddet teller arbeidet sitt i `Stats`, slik at måleverktøyet (kap. 15) kan bevise KPI-ene.

## 8. Pakker, filer og eierskap

Kildetreet følger skjelettet som finnes (`src/client/java`, `src/main/resources`, `src/gametest`).

| Agent | Pakke(r) | Eier også | Kort ansvar |
|---|---|---|---|
| **A0 – leder/integrator** (før og etter de parallelle løpene) | `no.chloride` (`ChlorideMod`), `no.chloride.core.**` | `build.gradle`, `fabric.mod.json`, `chloride.accesswidener`, `chloride.core.mixins.json`, `tools/bench/**`, `docs/02…` | Kontrakten (kap. 10), sentrale kroker, modullasting, grensesjekk, måleverktøy, sammenfletting |
| **A1 – config + ui** | `no.chloride.config`, `no.chloride.ui.**` | `tools/lang.py`, `assets/chloride/lang/*.json`, `chloride.ui.mixins.json`, `docs/03…` | Innstillinger, to-kolonners skjermer (doc 03), NO/EN, `Shaders...` |
| **A2 – graph** | `no.chloride.graph.**` | `chloride.graph.mixins.json` | Synlig mengde: frustum, flatemasker, tåke-culling, seksjonsokklusjon |
| **A3 – mesh** | `no.chloride.mesh.**` | `chloride.mesh.mixins.json`, `assets/chloride/better_grass.json`, `better_snow.json` | Allokeringsfri mesher, blokk-/væske-/lyscache, AO, biomblanding, Better Grass/Snow, FRAPI |
| **A4 – gpu** | `no.chloride.gpu.**` | `chloride.gpu.mixins.json`, `assets/chloride/shaders/**` | Tegneplan, vertexformat, arenaer, opplasting, pipelines |
| **A5 – anim + detail** | `no.chloride.anim.**`, `no.chloride.detail.**` | `chloride.anim.mixins.json`, `chloride.detail.mixins.json` | Sprite-animasjon bare for synlige teksturer, detaljbrytere, FPS-visning, dynamiske lys (Fase 3) |
| **A6 – compat** | `no.chloride.compat.**`, `no.chloride.api.**` | `chloride.compat.mixins.json`, `docs/compat.md` | Sodium-stopp, mixin-port, Lightshade-bro (offentlig API), Skarpblikk/Lyssnar/Lettfot/Kvikksteg-prøver |

Regler som hindrer filkrangel:

1. **Én agent – én pakkerot.** En agent skriver bare i sine pakker, sin mixin-fil
   (`src/client/resources/chloride.<modul>.mixins.json`), sine tester
   (`src/gametest/java/no/chloride/test/<modul>/**`) og sitt notat `docs/moduler/<modul>.md`.
2. **Importregel (maskinsjekket):** kode i `no.chloride.<modul>` får importere `no.chloride.core.**`,
   `no.chloride.config.ChlorideConfig` (bare lesing) og Minecraft/Fabric – **aldri en annen modul**. Unntak:
   `ui` får lese alle modulers `Stats`-linjer gjennom `core`. Gradle-oppgaven `checkModuleBorders` (A0, steg 0) feiler
   bygget på brudd; den er en ren import-skanning.
3. **Delte filer har én eier.** `fabric.mod.json`, `build.gradle`, access widener og `ChlorideMod` eies av A0;
   språkfilene av A1. Trenger en annen agent en linje der, skrives den som «ønsket endring i delt fil» øverst i
   modulnotatet, og eieren legger den inn. (Alle språknøkler for valgene finnes allerede; nye tekster er sjeldne.)
4. **Mixin-eierskap er entydig** (kap. 12). Trenger to moduler samme sted i vaniljekoden, ligger kroken i
   `core.mixin` og sender videre til et grensesnitt.
5. **Moduler lastes ved navn.** `ChlorideMod` har en fast liste
   (`compat, gpu, mesh, graph, anim, detail, ui` – `ChlorideConfig` er lastet før) og laster `no.chloride.<modul>.<Modul>Module` med
   `Class.forName`. Mangler klassen (modulen er ikke flettet inn ennå), logges det, og `core` sin vaniljereserve brukes.
   Hver gren bygger og kjører derfor med bare `core` + egen modul.
6. **Grener:** `fase1/<modul>` i eget worktree. A0 fletter i rekkefølgen compat → gpu → mesh → graph → anim/detail → ui
   og kjører måleverktøyet etter hver fletting.

### Steg 0 (A0 alene, før de seks starter)

Leveres som én commit, «kontrakten»:

- `no.chloride.core` slik kap. 10 beskriver, med vaniljereserver (no-op) for alle tjenester.
- `core.mixin` med de sentrale krokene (kap. 12) og tomme mixin-filer for hver modul, alle med
  `"plugin": "no.chloride.compat.guard.ChlorideMixinPlugin"` (A0 legger inn en minimal port; A6 eier fila etterpå).
- Modullasting i `ChlorideMod`, `checkModuleBorders`, og `runBench`-oppgaven: måleverktøyet fra denne fasen
  (`/tmp/chloride-baseline/` – ligger på tmpfs og forsvinner ved omstart) flyttet til `tools/bench/` med
  konfigurasjonen `chloride` i tillegg til `vanilla` og `sodium`.
- Én ende-til-ende-prøve: spillet starter hodeløst med tomme moduler, og en seksjon tegnes av vaniljekoden.

## 9. Dataflyt og tråder

```
                    ARBEIDSTRÅDER (mesh)                         RENDERTRÅD
 skitten seksjon ─► RenderSectionRegion (kopi 3×3×3) ─► SectionMesher.build ──► MeshTarget (ferdige vertices
 (vanilje-køen       │ mesh: BlockWindow 18³, LightWindow,        │              per lag, 7 flatebøtter)
  i Fase 1,          │ modellklasse: hurtigvei / FRAPI-vei         │ MeshMeta (antall per lag×flate,
  egen kø Fase 2)    │ Better Grass/Snow, AO, biomfarge            │ forbindelser, animerte sprites)
                                                                   ▼
                                           opplasting (vanilje-uberbuffer Fase 1 · egne arenaer Fase 2)
                                                                   ▼
                                    SectionEvents.onMeshPublished(slot, meta)  ──► graph, gpu, anim lagrer sitt
 hver frame (LevelRenderer.render):
   Visibility.update(kamera) ─► VisibleSet (plasser forfra og bakover + flatemaske, versjon)
   SpriteUsage.onVisibleSet  ─► hvilke animerte sprites må tegnes i atlaset
   TerrainDraw.prepare       ─► ChunkSectionsToRender (indirekte kommandoer skrives bare når versjon endres)
   vaniljens framegraph tegner: solid/cutout ─► (Lightshade/OIT-kroker) ─► translucent
```

Trådregler (gjelder alle moduler):

- **Rendertråden** eier alle `renderpearl`-kall, `VisibleSet`, tegneplanen og all publisering.
- **Arbeidstråder** leser bare kopien de får (`RenderSectionRegion` + egne vinduer). De leser aldri `ClientLevel`,
  `LevelChunkSection` eller Kvikkstegs hurtiglager direkte. Unntak som vanilje selv gjør trådsikkert:
  `region.getBlockTint` (biomfarge) og lysmotoren bak `region.getLightEngine()`.
- **Ingen låser i den varme løkka.** Arbeid krysser tråder som ferdige, uforanderlige resultater. Foreldede resultater
  avvises med `SectionSlots.generation(slot)`.
- **«Allokeringsfri» betyr:** ingen Java-objekter per blokk, flate eller quad. Per bygd seksjon er det lov med ett
  `MeshMeta`, lista over blokkenheter og det vaniljekontrakten krever i Fase 1 (`Results`, `MeshData`,
  `VisibilitySet`). Måles som allokerte byte per seksjon (K1.6).

## 10. Kontrakten: `no.chloride.core`

Alt under er **frosset fra steg 0**. Endringer går gjennom A0 og gjelder alle. Typene er Java 25, Mojang-navn.
`@RenderThread` / `@AnyThread` er dokumentasjonsmerker i `core`.

### 10.1 Moduler, tjenester, brytere

```java
package no.chloride.core;

public interface ChlorideModule {
	/** Rendertråd, én gang, fra ChlorideMod.onInitializeClient, i rekkefølgen compat, gpu, mesh, graph, anim, detail, ui. */
	void init(ModuleContext ctx);
}

public interface ModuleContext {
	Features features();
	Stats stats();
	FrameHooks frameHooks();
	SectionSlots slots();
	SectionEvents sectionEvents();
	/** Nøyaktig én implementasjon per kontrakt; et nytt kall for samme kontrakt kaster IllegalStateException. */
	<T> void provide(Class<T> contract, T implementation);
}

/** Statisk oppslag for varme stier. Returnerer alltid noe: modulens implementasjon eller core sin vaniljereserve. */
public final class Chloride {
	public static Features features();
	public static Stats stats();
	public static SectionSlots slots();
	public static SectionMesher mesher();      // reserve: build() returnerer null  → vaniljekompilatoren
	public static TerrainDraw terrain();       // reserve: prepare() returnerer null → vaniljens prepareChunkRenders*
	public static Visibility visibility();     // reserve: speiler LevelRenderer.visibleSections, flatemaske = alle
	public static SpriteUsage sprites();       // reserve: alt regnes som synlig
	public static LightOverlay lights();       // reserve: active() == false
	public static Rebuilds rebuilds();
}

public enum Feature {
	VIDEO_SCREEN,     // ui.replaceVanillaScreen
	OWN_MESHER,       // alltid på når ikke Safe Mode / veto
	BETTER_GRASS,     // quality.betterGrass != OFF
	BETTER_SNOW,      // quality.betterSnow
	DRAW_PLAN,        // alltid på når ikke Safe Mode / veto
	FACE_CULLING,     // performance.faceCulling
	FOG_CULLING,      // performance.fogCulling
	OWN_GRAPH,        // performance.chunkCulling            (Fase 2)
	COMPACT_FORMAT,   // performance.compactBuffers          (Fase 2)
	SMOOTH_UPLOAD,    // performance.smoothFps + maxUploadsPerFrame (Fase 2)
	SPRITE_CULLING,   // performance.smartAnimations
	DETAILS,          // details.* og animations.* (ett samlet veto-punkt)
	DYNAMIC_LIGHTS,   // lighting.dynamicLights != OFF       (Fase 3)
	FPS_HUD           // other.showFps
}

public interface Features {
	/** config ∧ ¬Safe Mode ∧ ¬veto ∧ ¬«slått av etter feil». Billig; kan leses per frame og per oppgave. */
	@AnyThread boolean on(Feature f);
	/** compat ved oppstart, eller et ledd som har feilet: slår funksjonen av for resten av økten. */
	void veto(Feature f, String reason);
	/** Øker hver gang et svar som påvirker ferdig bygd geometri endres → Rebuilds.all() er allerede bestilt. */
	int geometryEpoch();
	/** For skjermen «Annet»/F3: hvorfor en funksjon er av. */
	@Nullable String vetoReason(Feature f);
}

public interface Rebuilds {
	@RenderThread void all();                                   // = Minecraft.levelExtractor.allChanged()
	@RenderThread void section(int sectionX, int sectionY, int sectionZ);
	@RenderThread void blocks(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);
}
```

`ui` kaller `Chloride.rebuilds().all()` én gang når en skjerm lukkes etter endringer som krever ny bygging (doc 03
kap. 7). Merk: i 26.3 heter utløseren `LevelExtractor.allChanged()` (det F3+A kaller), ikke `LevelRenderer.allChanged()`.

### 10.2 Seksjoner: plasser og hendelser

Alle moduler holder egne flate tabeller (`int[]`, `long[]`) indeksert med samme **plassnummer**.

```java
public interface SectionSlots {
	int NONE = -1;
	int capacity();                       // vokser bare; lyttere får onCapacity
	@AnyThread int slotOf(long sectionNode);         // SectionPos.asLong; NONE hvis ikke sporet
	long nodeOf(int slot);
	int originX(int slot);  int originY(int slot);  int originZ(int slot);   // blokk-koordinat for minste hjørne
	/** Øker hver gang plassen får en ny seksjon. Asynkrone resultater bærer (slot, generation) og avvises ved avvik. */
	@AnyThread int generation(int slot);
}

public interface SectionEvents {
	void addListener(Listener listener);

	interface Listener {
		@RenderThread default void onCapacity(int newCapacity) {}
		@RenderThread default void onSlotAssigned(int slot, long sectionNode) {}
		@RenderThread default void onSlotCleared(int slot) {}
		/** Meshet er ferdig lastet opp og er det som tegnes fra og med denne framen. meta == null: seksjonen er tom. */
		@RenderThread default void onMeshPublished(int slot, @Nullable MeshMeta meta) {}
		/** F3+A, ressursreload, eller en innstilling som krever ny bygging. Alt bygd innhold er foreldet. */
		@RenderThread default void onAllChanged() {}
		@RenderThread default void onLevelChanged(@Nullable ClientLevel level) {}
	}
}
```

Fase 1: plass = `SectionRenderDispatcher.RenderSection.index` (vaniljens `ViewArea`-tabell); `core.mixin` melder
`onSlotAssigned/Cleared` fra `RenderSection.setSectionNode/reset` og `onMeshPublished` der vanilje bytter
seksjonsmesh. Fase 2: `gpu` sin egen seksjonstabell deler ut plassene – grensesnittet er det samme.

### 10.3 Mesh-kontrakten (mesh ⇄ gpu ⇄ graph ⇄ anim)

```java
public interface SectionMesher {
	/** Én per arbeidstråd; holder alle gjenbrukte buffere. close() når tråden stopper eller verden byttes. */
	MeshContext newContext();

	/**
	 * Bygger én seksjon. Leser bare `region`. Skriver ferdige vertices i target.format() til `target`.
	 * Returnerer et nytt MeshMeta, eller null = «bygg denne seksjonen med vaniljekompilatoren» (ukjent situasjon/feil).
	 * Kaster aldri. Ingen allokering per blokk/quad.
	 */
	@AnyThread @Nullable MeshMeta build(MeshContext ctx, SectionPos pos, RenderSectionRegion region, MeshTarget target);
}

public interface MeshContext extends AutoCloseable {
	@Override void close();
}

/** Hvor mesheren legger resultatet. Fase 1: pakker vaniljens SectionBufferBuilderPack. Fase 2: gpu sin staging. */
public interface MeshTarget {
	TerrainVertexFormat format();
	/**
	 * Kalles høyst én gang per lag og bygging, med eksakt størrelse (quads × 4 × format().vertexBytes()).
	 * Returnerer adressen mesheren kopierer lagets vertices til: de sju flatebøttene etter hverandre.
	 */
	long reserve(ChunkSectionLayer layer, int bytes);
}

public final class MeshMeta {
	public static final int LAYERS = 3;          // ChunkSectionLayer.ordinal(): SOLID, CUTOUT, TRANSLUCENT
	/** Flatebøtter i lagringsrekkefølge. Ikke Direction-rekkefølge – se forklaringen under. */
	public static final int WEST = 0, NORTH = 1, DOWN = 2, UNASSIGNED = 3, UP = 4, SOUTH = 5, EAST = 6;
	public static final int FACES = 7;
	public static int bucketOf(Direction d);     // Direction → bøtteindeks

	public static final int HAS_TRANSLUCENT = 1, HAS_BLOCK_ENTITIES = 2, BUILT_BY_VANILLA = 4, HAS_CUSTOM_MODELS = 8;

	/** quads[layer * FACES + face]. Bøttene ligger i denne rekkefølgen i lagets vertexdata. */
	public final int[] quads = new int[LAYERS * FACES];
	/** Hvilke seksjonsflater som ser hverandre: bit (a * 6 + b), samme innhold som vaniljens VisibilitySet. */
	public long connectivity;
	/** Bitsett over SpriteUsage.animatedId(...) for animerte sprites i meshet. Delt tom tabell når ingen. */
	public long[] animatedSprites = NO_SPRITES;
	public int flags;

	public int quads(ChunkSectionLayer layer, int face) { return quads[layer.ordinal() * FACES + face]; }
	public int firstQuad(ChunkSectionLayer layer, int face);    // sum av bøttene foran i samme lag
	public int totalQuads(ChunkSectionLayer layer);
}
```

Bøtterekkefølgen `−X, −Z, −Y, uten retning, +Y, +Z, +X` er valgt med vilje: fra et kamera utenfor seksjonen er
nøyaktig én bøtte per akse synlig, pluss `UNASSIGNED`. Med denne «nøstede» rekkefølgen danner de synlige bøttene i
snitt 2,0 sammenhengende områder (ett til tre), mot 3,0 med `Direction`-rekkefølge – altså færre indirekte kommandoer.

Regler for flatebøtter: et quad legges i en retningsbøtte bare når alle fire hjørner ligger i ett akseparallelt plan og
normalen peker langs aksen; alt annet (kryssmodeller, skrå quads, FRAPI-quads uten kjent retning, alt i TRANSLUCENT
når kamerasortert indeksbuffer brukes) går i `UNASSIGNED`, som alltid tegnes. Et mesh bygd av vaniljekompilatoren
(reserve) får alt i `UNASSIGNED` og flagget `BUILT_BY_VANILLA`. Dermed er tegneplanen alltid riktig, også for reserven.

```java
/** Eies av gpu, brukes av mesh (skriving) og compat (shader-dekoding). Tilstandsløs og trådsikker. */
public interface TerrainVertexFormat {
	String id();                         // "block28" (Fase 1 = DefaultVertexFormat.BLOCK) · "compact" (Fase 2)
	int vertexBytes();
	VertexFormat vanillaFormat();        // til RenderPipeline-bygging
	/** Skriver quadets fire hjørner (4 × vertexBytes) til addr. */
	@AnyThread void writeQuad(long addr, QuadData quad);
	/** GLSL-include som dekoder formatet til posisjon/UV/farge/lys: alltid chloride:include/terrain_vertex.glsl. */
	Identifier glslInclude();
}

/** Ett gjenbrukt objekt per MeshContext. Feltene fylles av mesheren og leses av writeQuad. */
public final class QuadData {
	public final float[] x = new float[4], y = new float[4], z = new float[4];   // seksjonslokale blokk-koordinater
	public final float[] u = new float[4], v = new float[4];                     // atlas-UV
	public final int[] color = new int[4];     // ARGB, ferdig multiplisert med tint, retningsskygge og AO
	public final int[] light = new int[4];     // pakket lyskart-koordinat som LightCoordsUtil.pack(blokk, himmel)
	public int face;                           // bøtteindeks: MeshMeta.WEST … MeshMeta.EAST, eller MeshMeta.UNASSIGNED
	public ChunkSectionLayer layer;
}
```

Hjørnerekkefølge og vikling er som i vaniljens `BakedQuad` (mot klokka sett forfra), slik at den delte
sekvensielle quad-indeksbufferen (`RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS)`) kan brukes.

### 10.4 Synlighet (graph → gpu, anim, compat)

```java
public interface Visibility {
	/** Én gang per frame, før TerrainDraw.prepare. Returnerer mengden som gjelder for denne framen. */
	@RenderThread VisibleSet update(CameraRenderState camera, FrameInfo frame);
	@RenderThread VisibleSet current();
	/** Sann bare når seksjonen er bygd, lastet opp og med i current(). For entitets-culling og Skarpblikk. */
	@RenderThread boolean isSectionDrawn(long sectionNode);
	/** Konservativ: usann bare når boksen sikkert er skjult (utenfor frustum eller bak tett terreng). */
	@RenderThread boolean isBoxVisible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
	@RenderThread void invalidate();
}

/** Uforanderlig til neste Visibility.update. Tabellene eies av graph; les bare [0, count). */
public interface VisibleSet {
	/** Endres hvis og bare hvis medlemmer, rekkefølge eller en flatemaske er endret. */
	int version();
	int count();
	int[] slots();          // forfra og bakover (nærmest kamera først)
	byte[] faceMasks();     // bit b: bøtte b (MeshMeta-indeks) kan vende mot kamera · bit MeshMeta.UNASSIGNED er alltid satt
}
```

Flatemasken for en seksjon med minste hjørne `(ox, oy, oz)`: bøtte WEST (normal −X) tegnes når `camX < ox + 16`,
EAST når `camX > ox`, og tilsvarende for Y og Z. Den endrer seg bare når kameraet krysser en seksjonsgrense, så
`version()` er stabil mens kameraet står stille eller beveger seg inne i én seksjon uten å snu forbi frustumgrensa.

### 10.5 Tegning og lagring (gpu)

```java
public interface TerrainDraw {
	TerrainVertexFormat format();

	/**
	 * Kalles der vanilje kaller prepareChunkRendersIndirect/prepareChunkRenders. Returnerer det framegraphen skal tegne,
	 * eller null = la vanilje forberede selv (bryter av, enheten mangler multi-draw indirect, feil).
	 */
	@RenderThread @Nullable ChunkSectionsToRender prepare(VisibleSet visible, Matrix4fc modelView,
			boolean respectTranslucentOrder, FrameInfo frame);

	/**
	 * Tegner opplastet geometri for seksjonene `filter` godtar, i ett lag, med kallerens pipeline og egne bindinger.
	 * Chloride binder vertex-/indeks-/seksjonsdatabuffer og sender tegnekallene. Brukes av skyggepass (kap. 13.1).
	 * Returnerer antall tegnede seksjoner.
	 */
	@RenderThread int drawSections(RenderPass pass, ChunkSectionLayer layer, SectionFilter filter);

	interface SectionFilter {
		boolean test(int slot, int originX, int originY, int originZ);
	}
}

/** Fase 2 (signaturene fryses nå): egen lagring og opplasting. Fase 1 bruker vaniljens uberbuffere. */
public interface TerrainStore {
	/** Arbeidstråd: lån en stagingblokk (native, fra et basseng) som mesheren skriver til. */
	@AnyThread StagedMesh stage();
	/** Arbeidstråd → rendertråd. Avvises stille hvis generation ikke lenger stemmer. */
	@AnyThread void submit(int slot, int generation, StagedMesh mesh, MeshMeta meta);
	/** Én gang per frame: last opp innenfor budsjettet og publiser (SectionEvents.onMeshPublished). */
	@RenderThread void uploadPending(long budgetBytes, int budgetSections);
	@RenderThread void remove(int slot);
	long gpuBytesUsed();  long gpuBytesReserved();
}

public interface StagedMesh extends MeshTarget, AutoCloseable {
	@Override void close();      // tilbake til bassenget
}
```

### 10.6 Sprite-animasjon (anim) og lysoverlegg (detail)

```java
public interface SpriteUsage {
	/** Arbeidstråd: liten, stabil id for en animert sprite i blokk-atlaset, eller -1 for statiske. Gjelder til neste ressursreload. */
	@AnyThread int animatedId(TextureAtlasSprite sprite);
	int animatedCount();
	/** Rendertråd, når som helst: denne spriten samples nå utenfor terrenget (gjenstand, partikkel, GUI, blokkenhet). Holder den levende i 2 s. */
	@RenderThread void pin(TextureAtlasSprite sprite);
	/** Kalles av core etter Visibility.update. anim samler MeshMeta.animatedSprites for de synlige plassene når versjonen er ny. */
	@RenderThread void onVisibleSet(VisibleSet visible);
	/** compat: en shaderpakke tegner terreng utenfor kamerafrustum (skygger) → regn alle bygde seksjoner som brukere. */
	@RenderThread void setWholeWorldScope(boolean on);
}

/** Dynamiske lys (Fase 3). Mesheren spør bare når active(). */
public interface LightOverlay {
	boolean active();
	/** Arbeidstråd: ekstra blokklys 0..15 fra et uforanderlig øyeblikksbilde. */
	@AnyThread int blockLight(int x, int y, int z);
}
```

### 10.7 Frame-kroker og målinger

```java
public interface FrameHooks {
	void addListener(Listener listener);

	interface Listener {
		@RenderThread default void frameStart(FrameInfo frame) {}          // Minecraft.renderFrame, først
		@RenderThread default void beforeLevelRender(FrameInfo frame) {}   // LevelRenderer.render, først – ingen åpne renderpass
		@RenderThread default void afterLevelRender(FrameInfo frame) {}
		@RenderThread default void clientTick() {}                          // Minecraft.tick, sist
		@RenderThread default void resourcesReloaded() {}
	}
}

/** Ett gjenbrukt objekt, fylt av core før frameStart. */
public final class FrameInfo {
	public long index, nanoTime;
	public double cameraX, cameraY, cameraZ;
	public int renderDistanceChunks;
	public float fogEndBlocks;            // avstand der tåka er helt tett; Float.MAX_VALUE uten tåke
	public boolean improvedTransparency;  // OIT
	public boolean shaderPackActive;      // satt av compat
}

public interface Stats {
	/** Faste id-er, se tabellen under. Tellere nullstilles ikke; måleverktøyet leser differanser. */
	LongAdder counter(String id);
	/** Ringbuffer med de siste 4096 varighetene (ns) → median/p99. */
	DurationRing timer(String id);
	/** Linjer til F3 og FPS-visningen. */
	void appendDebug(List<String> lines);
}
```

Faste `Stats`-id-er (måleverktøyet og KPI-ene bruker dem):

| Id | Eier | Betydning |
|---|---|---|
| `mesh.sections`, `mesh.nanos`, `mesh.quads`, `mesh.fallback.sections`, `mesh.fallback.blocks` | mesh | Bygde seksjoner, CPU-tid (trådens `nanoTime` rundt `build`), quads, reserve-bruk |
| `mesh.alloc.bytes` | mesh | `ThreadMXBean.getThreadAllocatedBytes`-differanse rundt `build` (bare når `-Dchloride.bench=true`) |
| `gpu.plan.rebuilds`, `gpu.plan.nanos`, `gpu.draw.commands`, `gpu.draw.quads`, `gpu.culled.quads` | gpu | Hvor ofte planen skrives om, tid i `prepare`, indirekte kommandoer og quads per frame, quads spart av flate-culling |
| `gpu.upload.bytes`, `gpu.upload.nanos`, `gpu.vram.bytes` | gpu | Opplasting per frame og brukt grafikkminne for terreng |
| `graph.visible`, `graph.update.nanos`, `graph.fogculled` | graph | Synlige seksjoner, tid i `update`, seksjoner fjernet av tåke-culling |
| `anim.sprites.total`, `anim.sprites.drawn` | anim | Animerte sprites totalt og tegnet per tick |

## 11. Modulene

Hver modul leverer `<Modul>Module`, egne tester og `docs/moduler/<modul>.md`. Under står ansvar og innhold per fase.

### 11.1 `config` + `ui` (A1)

- **Ansvar:** alt i doc 03. `ChlorideConfig` finnes; `ui` bygger hovedskjerm og fem underskjermer med vaniljens
  widgets, verktøytips, NO/EN, `Shaders...`.
- **Kobling til resten:** bare gjennom `Chloride.features()`, `Chloride.rebuilds()` og `Stats`. `ui` vet ikke hva en
  mesher er. `Features`-implementasjonen ligger i `core` og leser `ChlorideConfig.get()`; A1 sørger for at hvert valg
  som styrer en `Feature` kaller `ChlorideConfig.save()` og – for geometrivalg – `rebuilds().all()` ved lukking.
- **`Shaders...`:** først Fabric-entrypointet `chloride:shader_menu` (`no.chloride.api.ShaderMenuProvider`), deretter
  reserven fra doc 03 (refleksjon mot `LightshadeClient.openMenu(Screen)`), ellers infoskjermen.
- **Valg som ikke er bygd ennå** vises inaktive med `chloride.option.unavailable` (doc 03). Tabellen i kap. 14 sier
  hvilken fase som slår på hvilket valg; A1 styrer det fra én tabell `ui.OptionAvailability`.
- **Vetolinje:** når `Features.vetoReason(f) != null`, er knappen inaktiv og verktøytipset viser grunnen
  (f.eks. «Slått av: Sodium funnet»).
- **Fase 1:** alle skjermer, alle vaniljevalg virker, Chloride-valg som har en `Feature` i Fase 1 virker.
  **Fase 2:** Performance-skjermen komplett. **Fase 3:** Dynamic Lights, ev. Connected Textures.

### 11.2 `graph` (A2)

- **Ansvar:** `Visibility`. Leverer hver frame en `VisibleSet` som er *minst like stram* som vaniljens og aldri
  utelater noe synlig.
- **Fase 1 – oppå vaniljegrafen:** `VanillaBackedVisibility` leser `LevelRenderer.visibleSections` (allerede
  forfra-og-bakover) når vanilje har bygd lista på nytt (krok i `LevelExtractor.applyFrustum`), og legger til:
  (a) flatemasker (kap. 10.4), (b) tåke-culling: seksjoner helt bak `FrameInfo.fogEndBlocks` fjernes
  (`FOG_CULLING`), (c) `version()` som bare øker ved reell endring, (d) `isSectionDrawn`/`isBoxVisible` med
  vaniljens data. Ingen endring i vaniljens graf – Skarpblikk og Lightshade ser nøyaktig det samme som før.
- **Fase 2 – egen graf (`OWN_GRAPH`):** flat tabell per plass med `connectivity` fra `MeshMeta`, bredde-først fra
  kameraseksjonen med inngangsretning, inkrementell oppdatering når en seksjon publiseres, frustumtest hver frame mot
  flate `int`-tabeller (ingen 2°-kvantisering, ingen objektgraf), høydegrenser per kolonne. Vaniljens
  `SectionOcclusionGraph` holdes i live som reserve og for moder som leser den.
- **Skal ikke:** røre GPU, bygge mesh, eller lese `ClientLevel` utenfor rendertråden.
- **Prøver:** tilfeldig genererte huler/vegger der mengden sammenlignes med en sakte fasit (strålekast); «ingenting
  synlig mangler» er et hardt krav, «strammere enn vanilje» måles.

### 11.3 `mesh` (A3)

- **Ansvar:** `SectionMesher`, Better Grass/Snow, FRAPI-kompatibilitet, biomblanding, jevn belysning (AO).
- **Vert i Fase 1:** `mesh.mixin.SectionCompilerMixin` – `@Inject` ved `HEAD` i `SectionCompiler.compile`,
  avbrytbar. Når `OWN_MESHER` er på, kalles `Chloride.mesher().build(...)` med et `MeshTarget` som pakker
  `SectionBufferBuilderPack`; resultatet gjøres om til `SectionCompiler.Results` (`MeshData` per lag,
  `VisibilitySet`, blokkenheter, og vaniljens `MeshData.sortQuads` for TRANSLUCENT). `null` → metoden avbrytes ikke,
  og vanilje + Fabrics `SectionCompilerMixin` kjører som i dag. Det er en injeksjon, ingen overskriving, så Fabrics
  egne injeksjonsmål i `compile` består.
- **To veier per blokk:**
  1. **Hurtigvei** – modeller Chloride kjenner ved klasse (vaniljens bakte modellklasser, klassifisert én gang per
     ressursreload i `mesh.model.ModelClasses`): deler hentes med `BlockStateModel.collectParts`, flater utelates
     med `Block.shouldRenderFace` via et flatt 18³-vindu av blokktilstander (`BlockWindow`, fylt én gang per
     seksjon fra regionen), lys og AO fra `LightWindow` (lat utfylling, samme formler og samme resultat som
     `BlockModelLighter`), tint fra `BlockColors` med cache per blokk, og biomfarge fra egen `mesh.color.BiomeBlend`
     (kap. 5.4: biomfargene er 17–45 % av vaniljens mesh-tid): for hvert lag (høyde) som trenger farge, hentes
     biomet og fargeløserens farge (`ColorResolver.getColor(biom, x, z)`) **én gang per kolonne** i et
     (16+2r)²-vindu, og blandingen regnes som to endimensjonale summer (først langs x, så langs z) per fargeløser. Det gir (16+2r)² biomoppslag per lag i stedet for 256·(2r+1)² –
     16 ganger færre ved 5×5 – og **samme sum og dermed samme farge som vanilje, bit for bit**. Vinduet ligger i
     `MeshContext` (primitive tabeller, ingen `Integer`), og nabolag med bare ett biom tar en snarvei uten summering.
     Ukjente `ColorResolver`-e (mods) går gjennom `region.getBlockTint` som i dag.
  2. **FRAPI-vei** – alle andre modellklasser (f.eks. Floras innpakkede gress og blader) og alle blokker der en mod
     har registrert noe Chloride ikke kjenner: `Renderer.get().altModelBlockRenderer(ao, true, blockColors)` og
     `Renderer.get().quadEmitter(consumer)` én gang per `MeshContext`, deretter
     `AltModelBlockRenderer.tesselateBlock(emitter, x, y, z, region, pos, state, model, seed)` per blokk –
     nøyaktig de offentlige kallene Fabrics egen `SectionCompilerMixin` bruker. Forbrukeren kopierer det ferdig belyste
     `MutableQuadView` til `QuadData` før emitteren gjenbrukes. Modellen får samme verden, posisjon, seed og
     cull-predikat som i vanilje.
  Væsker: `FluidRenderer.tesselate` med en lagbevisst utgang i Fase 1 (da virker `FluidRenderHandler` fra
  `fabric-rendering-fluids-v1` uendret); egen væskemesher med høyde-cache i Fase 2, fortsatt med delegasjon til
  registrerte `FluidRenderHandler`-e.
- **Better Grass/Snow:** én felles regel `mesh.grass.GrassRule` (doc 03 kap. 9.2, doc 01 kap. 5) og to påføringer:
  i hurtigveien byttes side-quadet direkte; i FRAPI-veien legges en `QuadTransform` på emitteren rundt modellens
  `emitQuads`, slik at Floras dusker og Pynt-lag passerer urørt. Tabellene bygges ved ressursreload.
  Av/Safe Mode: ingen kode i løkka.
- **Flatebøtter og forbindelser:** mesheren sorterer quads i sju bøtter per lag mens den bygger (egne native
  skrivebuffere per lag×bøtte i `MeshContext`), kopierer dem samlet til `MeshTarget`, og regner `connectivity` med
  egen flomfylling over et 4096-bits bitsett (samme regler som `VisGraph`: under 256 tette blokker er alt åpent).
- **Fase 2:** egen oppgavekø med prioritet: synlig og nært først, spillerendringer synkront som vanilje, og deretter
  **resten av de lastede seksjonene i bakgrunnen** med lav prioritet og tak på antall kjerner (funn F7: da er F3+A
  raskt ferdig for det man ser, og ingenting gjenstår når kameraet snur). Egen
  kamerasortering av TRANSLUCENT uten ny bygging, væskemesher, mesh rett til `TerrainStore.stage()`.
  **Fase 3:** `LightOverlay` i lysvinduet, ev. Connected Textures.
- **Skal ikke:** kalle `renderpearl`, kjenne vertexformatets bytes (bare `writeQuad`), eller cache geometri på
  `BlockState` alene for modeller på FRAPI-veien.
- **Prøver:** «gullbilde»-prøver (kap. 15) mot vaniljekompilatoren i 12 faste småscener; quad-for-quad-sammenligning
  av hurtigveien mot vanilje for alle vaniljens blokktilstander (antall, lag, posisjon, UV, farge ± 1, lys).

### 11.4 `gpu` (A4)

- **Ansvar:** `TerrainDraw`, `TerrainVertexFormat`, senere `TerrainStore`.
- **Fase 1 – tegneplan på vaniljens buffere (`DRAW_PLAN`, `FACE_CULLING`):**
  - `BlockFormat28` (`id "block28"`) skriver `DefaultVertexFormat.BLOCK` – vaniljens og Lightshades shadere virker uendret.
  - `DrawPlan`: flate tabeller per plass og lag (`baseVertex`, quads per bøtte, vertexbuffer-id), oppdatert i
    `onMeshPublished` fra `SectionRenderDispatcher.getRenderSectionSlice`. `prepare` skriver indirekte kommandoer
    (20 byte: `indexCount, instanceCount, firstIndex, baseVertex, firstInstance`) til en **egen, varig**
    `GpuBuffer` (`USAGE_INDIRECT_PARAMETERS | USAGE_COPY_DST`) og seksjonsdata (16 byte: origo + innfasing) til en
    egen vertexbuffer – **bare når** `VisibleSet.version()`, en publisering eller en pågående innfasing krever det.
    Ellers gjenbrukes forrige frames buffere, og `prepare` koster et par sammenligninger.
  - Flate-culling: per synlig seksjon og lag slås nabobøtter som skal tegnes sammen til så få kommandoer som mulig
    (kap. 10.3: i snitt to områder per seksjon og lag). Et lite, ikke-synlig mellomrom kan tas med når det sparer en
    kommando. Bare for lag uten egen sortert indeksbuffer.
  - Resultatet er en vanlig `ChunkSectionsToRender.DrawIndirect` (offentlig konstruktør) – framegraph, OIT, wireframe
    og Lightshades kroker rundt passene ser ingen forskjell.
- **Fase 2 – egen lagring (`COMPACT_FORMAT`, `SMOOTH_UPLOAD`):**
  - `CompactFormat` (mål ≤ 16 byte/vertex: posisjon 3×16 bit seksjonslokal, farge RGBA8, UV 2×16 bit, lys 2×8 bit,
    materialbiter) med egne pipelines og `assets/chloride/shaders/core/terrain.{vsh,fsh}` + include
    `chloride:include/terrain_vertex.glsl`. Endelig bitoppsett bestemmes av A4 og dokumenteres i `docs/moduler/gpu.md`;
    alt annet ser bare `TerrainVertexFormat`.
  - Arenaer per lag med egen fri-liste, komprimering i bakgrunnen innenfor budsjett, opplasting gjennom en varig
    kartlagt stagingbuffer med byte- og seksjonsbudsjett per frame (`maxUploadsPerFrame`).
  - `ChlorideSectionsToRender extends ChunkSectionsToRender` (krever access widener-linjer for konstruktøren – A0),
    med egen `render(...)` som binder Chlorides pipeline. Fortsatt samme vei gjennom vaniljens framegraph.
- **Fase 3:** `drawSections` ferdig for skygger, minnetak og F3-linjer, finjustering mot Lightshade.
- **Skal ikke:** avgjøre synlighet, lese blokker, eller sende inn kommandoer midt i en frame (`CommandEncoder.submit`).

### 11.5 `anim` + `detail` (A5)

- **`anim` (`SPRITE_CULLING`, `animations.*`):** krok i `TextureAtlas.cycleAnimationFrames/uploadAnimationFrames`.
  Den logiske klokka (`AnimationState.tick`) går alltid; **tegningen til atlaset** hoppes over for sprites som verken
  er i den synlige terrengmengden (`onVisibleSet`), festet med `pin`, eller i en kategori brukeren har slått av
  (da fryses de). En sprite som blir synlig igjen, tegnes med riktig fase før første terrengpass i samme frame
  (`beforeLevelRender`). `pin`-kroker for kjente forbrukere utenfor terrenget: gjenstander i hånd/GUI/verden,
  blokkbrudd- og blokkpartikler, ild på entiteter og skjerm, blokkenheter som bruker blokk-atlaset. Ukjent atlas
  eller ukjent forbruker → tegn som vanilje. Med aktiv shaderpakke: `setWholeWorldScope(true)`.
- **`detail` (`DETAILS`):** brytere fra doc 03 kap. 3.2–3.5 som ikke er vaniljevalg: himmel, stjerner, sol/måne, tåke
  av/start, skyhøyde, vær, trær (vaniljens `cutoutLeaves`), vignett (vanilje), navn på holdt gjenstand, slupne
  gjenstander, kapper, sumpfarger, partikkelgrupper, autolagring. Hver bryter er én liten, uavhengig krok som går
  rett gjennom når valget står på standard. FPS-visning (`FPS_HUD`) med 1 %-lav og `Stats`-linje.
- **Fase 3 – dynamiske lys:** `detail.light.DynamicLights` implementerer `LightOverlay`; lyskilder (holdt gjenstand,
  brennende entiteter, slupne lyskilder) samles per tick, berørte seksjoner bestilles med `Rebuilds.section`
  (Rask: hvert 500. ms, Fin: hver tick, med tak per frame).
- **Skal ikke:** endre `ChunkSectionsToRender`, terrengpipelines eller mesh.

### 11.6 `compat` + `api` (A6)

Se kap. 13. A6 eier også «samkjøringsmatrisen»: hodeløse oppstarts- og bildeprøver med hver søstermod alene og alle
sammen, i Eventyrverk-, Steinverk- og Allverk-oppsett.

## 12. Mixin-eierskap

Én vaniljemetode har én eier. `@Inject`/`@WrapOperation`/`@ModifyExpressionValue` foretrekkes; `@Overwrite` og
`@Redirect` er forbudt (de kolliderer med Fabric, Lightshade og søstermoddene). Alle mixin-filer bruker
`ChlorideMixinPlugin`, som slår alt av ved konflikt (kap. 13.6) og enkeltfiler av ved veto.

| Vaniljemål | Eier | Formål | Andre som er der i dag |
|---|---|---|---|
| `Minecraft.renderFrame` (HEAD), `Minecraft.tick` (TAIL), `Minecraft.reloadResourcePacks` (ferdig) | core | `FrameHooks` | Lightshade (`MinecraftReloadMixin`) |
| `LevelRenderer.render`: HEAD/RETURN + innpakking av kallene til `prepareChunkRendersIndirect` og `prepareChunkRenders` | core | `beforeLevelRender`, og `TerrainPipeline`: `Visibility.update` → `SpriteUsage.onVisibleSet` → `TerrainDraw.prepare` | Lightshade (`LevelRendererMixin`: HEAD/RETURN, pass-kroker) – bare injeksjoner, ingen overlapp i mål |
| `LevelExtractor.allChanged` (HEAD) | core | `SectionEvents.onAllChanged` | Skarpblikk, Flora (kaller den) |
| `SectionRenderDispatcher.RenderSection.setSectionNode/reset` og stedet der seksjonsmesh byttes | core | plasser og `onMeshPublished` (Fase 1) | – |
| `SectionCompiler.Results`, `CompiledSectionMesh` (nytt felt via grensesnitt) | core | bærer `MeshMeta` fra bygging til publisering | – |
| `SectionCompiler.compile` (HEAD, avbrytbar) | mesh | vert for egen mesher | Fabric (`SectionCompilerMixin`, andre injeksjonspunkt) |
| `LevelExtractor.applyFrustum` (TAIL) | graph | oppdage at vanilje bygde synlighetslista på nytt | Skarpblikk (`extract`), Lightshade (`isEntityVisible`) |
| `SectionOcclusionGraph.*` (Fase 2) | graph | egen graf | – |
| `LevelRenderer` (tilgang til `visibleSections`, `viewArea`) | graph (accessor) | lesing | Skarpblikk leser det samme |
| `SectionRenderDispatcher` (tilgang), `ChunkSectionsToRender` (Fase 2, access widener) | gpu | tegneplan, egen lagring | – |
| `TextureAtlas.upload/clearTextureData/uploadAnimationFrames` og `SpriteContents.AnimationState` | anim | `TextureAtlasMixin` kobler sprite til animasjon ved atlasopplasting og velger bilder som skal kopieres. `AnimationStateMixin` gir animasjonen en indeks og kan merke et hoppet bilde for ny kopiering. | – |
| `TextureAtlas.getSprite` og `AtlasManager.get` (RETURN) | anim | `TextureAtlasMixin` og `AtlasManagerMixin` holder den returnerte spriten aktiv ved oppslag, også for ildoverlegg og blokkenhetsmaterialer. | – |
| `SubmitNodeCollection.submitItem/submitBlockModel/submitMovingBlock` (HEAD) | anim | `SubmitNodeCollectionMixin` holder sprites aktive for gjenstander i verden og i GUI, innsendte blokkmodeller og blokker i bevegelse. | Lettfot og Skarpblikk har kroker tidligere i tegneforløpet. |
| `SingleQuadParticle.extract` (HEAD) | anim | `SingleQuadParticleMixin` holder partikkelens gjeldende sprite aktiv når partikkelen skal tegnes. | – |
| `ParticleEngine.createParticle/add` (HEAD, avbrytbare) | anim | `ParticleEngineMixin` håndhever bryterne for partikkelgrupper, også for blokkpartikler som legges til direkte. | – |
| `SkyRenderer`, `FogRenderer`, `CloudRenderer`, `WeatherEffectRenderer`, `Gui`, slupne gjenstander, kapper, biomfarger, autolagring | detail | detaljbrytere | Lightshade (`CloudRendererMixin`, `WeatherEffectRendererMixin`) – begge *avbryter*; resultatet er det samme uansett rekkefølge |
| Stedet der `VideoSettingsScreen` settes | ui | bytte til Chloride-skjermen | Lightshade (`OptionsScreenMixin` legger til sin knapp – urørt) |
| `LevelRenderer.isSectionCompiledAndVisible` (Fase 2) | compat | holde vaniljeoppslaget sant når `gpu` eier lagringen | Skarpblikk leser det |

Kontrollert mot søstermoddenes kilder: Lyssnar (lysmotor-klasser), Kvikksteg (server/verden) og Lettfot
(`PalettedContainer`, `BlockStateBase`, `EntityRenderer`, `ItemFrameRenderer`, `GuiRenderState` m.fl.) har **ingen**
mål felles med tabellen over, bortsett fra de merkede injeksjonsstedene.

## 13. Kompatibilitet

### 13.1 Lightshade-broen: `no.chloride.api` (offentlig, versjonert)

Lightshade 0.0.1 er hardt bundet til Sodium (manifest, én mixin, refleksjon inn i lastede regioner, to
GLSL-includes). Broen under dekker nøyaktig de fire behovene – utledet fra Lightshades egen kildekode, ikke fra Sodium.

```java
package no.chloride.api;

public interface ChlorideApi {
	int VERSION = 1;
	static ChlorideApi get();                       // finnes når mod-id "chloride" er lastet
	int version();
	TerrainFormatInfo terrainFormat();
	/** Kalles (rendertråd) når formatet byttes: innstilling, Safe Mode, reload. Shaderlasteren må kompilere på nytt. */
	void addFormatListener(Runnable listener);
	/** Høyst én aktiv krok (shaderlasteren). null fjerner den. */
	void setTerrainShaderHook(@Nullable TerrainShaderHook hook);
	ShadowTerrain shadowTerrain();
	TerrainVisibility visibility();
}

public record TerrainFormatInfo(
		String id,                    // "block28" | "compact"
		int vertexBytes,
		VertexFormat vertexFormat,    // binding 0
		Identifier glslInclude,       // chloride:include/terrain_vertex.glsl
		boolean instancedSectionData  // binding 1: ivec3 origo + float innfasing (som vaniljens CHUNK_DATA_INSTANCED)
) {}

public interface TerrainShaderHook {
	/** Før binding: velg program for dette terrengtrekket. null = Chlorides/vaniljens eget. */
	@Nullable RenderPipeline selectPipeline(TerrainPass pass, RenderPipeline original);
	/** Etter at pipeline og Chlorides bindinger er satt: bind pakkens teksturer og UBO-er. */
	void afterBind(TerrainPass pass, RenderPass renderPass);
}

public record TerrainPass(ChunkSectionLayer layer, Stage stage, boolean multiDraw, String formatId) {
	public enum Stage { OPAQUE, CLASSIC_TRANSLUCENT, OIT_DEPTH_BOUNDS, OIT_TRANSMITTANCE, OIT_ACCUMULATE, WIREFRAME }
}

public interface ShadowTerrain {
	/**
	 * Rendertråd, inne i en frame. Tegner all *opplastet* geometri i laget (SOLID eller CUTOUT) for seksjoner som
	 * skjærer volumet – også bak kameraet – med kallerens pipeline (må bruke terrainFormat()). Chloride binder
	 * vertex-, indeks- og seksjonsdatabuffer; kalleren har satt pipeline og egne uniformer. Returnerer antall seksjoner.
	 */
	int draw(RenderPass pass, ChunkSectionLayer layer, Volume volume);

	interface Volume {
		boolean intersects(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
	}
}

public interface TerrainVisibility {
	boolean isSectionDrawn(int sectionX, int sectionY, int sectionZ);
	boolean isBoxVisible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
}

/** Fabric-entrypoint "chloride:shader_menu". */
public interface ShaderMenuProvider {
	Component name();
	void open(Screen parent);
}
```

GLSL-siden: `chloride:include/terrain_vertex.glsl` definerer alltid de samme funksjonene –
`vec3 chl_position()` (seksjonslokal + origo − kamera), `vec2 chl_uv()`, `vec4 chl_color()`, `ivec2 chl_light()`,
`float chl_fade()` – uansett om formatet er `block28` eller `compact`. En shaderpakke som bare bruker dem, overlever
formatbyttet i Fase 2 uten endring.

Hva Lightshade må gjøre (eget løp i Lightshade-repoet, starter når Fase 1 har levert API-et):
`depends.sodium` → valgfri; backend-valg ved oppstart; `SodiumRenderMixin` erstattes av `TerrainShaderHook`;
`ShadowMaps` bruker `ShadowTerrain.draw`; `terrain.vsh`/skyggeshader bruker Chlorides include; entrypoint
`chloride:shader_menu`. Til det finnes: Chloride + Lightshade 0.0.1 kan ikke lastes sammen (Lightshade krever Sodium,
Chloride nekter Sodium) – det er riktig oppførsel, og `Shaders...` viser infoskjermen.

### 13.2 Skarpblikk (`claude_skarpblikk`)

Leser `isSectionCompiledAndVisible`, `viewArea`, innfasing og `visibleSections`. **Fase 1:** vaniljens strukturer er
urørte og sanne → ingen endring. Tåke-culling i `graph` fjerner bare seksjoner fra *tegneplanen*, ikke fra vaniljens
liste, så Skarpblikk blir aldri strengere enn bildet. **Fase 2:** `compat` holder vaniljeoppslagene sanne når
`gpu`/`graph` eier dataene, og Skarpblikk kan i tillegg bruke `ChlorideApi.visibility()` der den i dag har et
valgfritt Sodium-håndtak. Krav: en entitet skjules aldri bak en seksjon som ikke er ferdig innfaset.

### 13.3 Lyssnar (`claude_lyssnar`)

Endrer lysmotorens innmat. Chloride leser lys bare gjennom `region.getLightEngine()` inne i én byggeoppgave og
beholder ingen lysdata mellom oppgaver. Lysendringer merker seksjoner skitne på vanlig måte. Prøve: lik AO i
gullbildene med og uten Lyssnar.

### 13.4 Lettfot 2.0 (`claude_optimalisering`)

Klientdelen rører GUI-lag, rammer, kart og `EntityRenderer`; `PalettedContainer`/`BlockStateBase` på verdenssiden.
Ingen felles mål med terrengleddene. `anim` sine `pin`-kroker ligger som injeksjoner i samme klasser som Lettfot og
Skarpblikk bruker; A6 kjører alle tre sammen. Chloride tar ikke over noe Lettfot gjør (ingen GUI-/entitetsbatching).

### 13.5 Kvikksteg (`claude_kvikksteg`)

Har et hurtiglager for blokklesing i `LevelChunkSection`. Mesheren leser bare regionkopien (`SectionCopy`), som
vanilje lager på rendertråden – aldri levende seksjoner fra en arbeidstråd.

### 13.6 Sodium og andre renderere: automatisk sikkerhetsstopp

Tre lag, slik at spillet aldri starter med to chunk-renderere og aldri krasjer i en løkke:

1. **Lasteren:** `"breaks": { "sodium": "*" }` (finnes). Fabric Loader stopper oppstarten med en lesbar melding.
   A6 vurderer å legge til andre kjente totalrenderere etter prøving.
2. **Mixin-porten** (`compat.guard.ChlorideMixinPlugin`, kjører før noen Minecraft-klasse lastes): slår av **alle**
   Chlorides mixiner når (a) en mod-id fra konfliktlista er lastet (noen pakker overstyrer `breaks` med
   `fabric_loader_dependencies.json`), eller (b) en kjent klassefil for en annen renderer finnes på klassestien
   (ombygd jar med annen id). Sjekken er et rent ressursoppslag – ingen fremmed kode lastes eller leses.
3. **Kjøretid:** `Conflicts.active()` → `Features.veto` på alle funksjoner med grunn «Sodium funnet», én loggblokk,
   og en vennlig `AlertScreen` første gang tittelskjermen vises (NO/EN): «Chloride er slått av fordi Sodium også
   ligger i mods-mappa. Fjern én av dem.» Chloride-skjermen virker, alle Chloride-valg er grå med samme grunn.

Det samme veto-systemet brukes for mykere tilfeller (f.eks. en annen mod som erstatter atlas-animasjon →
bare `SPRITE_CULLING` vetoes). Lista ligger i `compat.guard.ConflictTable` med mod-id, hvilke `Feature`-er og grunn.

## 14. Faseplan og KPI-mål

Alle mål måles med `tools/bench` (kap. 15) på referansemaskinen i kap. 1, 1920×1080, samme verden og samme pass som
i del I. **Vanilje og Sodium måles på nytt samme dag**, og målene er forholdstall mot dem – absolutte FPS-tall på en
maskin som deles med andre jobber flytter seg noen prosent fra dag til dag. Hvert mål er medianen av minst tre rene
kjøringer. «Vanilje» = Minecraft 26.3 + Fabric API uten Chloride; «Sodium» = 0.9.3-beta.1.

Forkortelser: **F** = median frametid i `_fixed` og `_pan`; **P99** = 99-persentilen av frametidene; **CPUprep** =
rendertrådens tid i tegneforberedelsen (profilnoden `setupFrameGraph`); **GPU** = GPU-tid per frame fra `_sync`-passet
(kap. 5.1); **1 %-lav** = 1000 / snittet av de tregeste 1 % av framene.

### Fase 1 – «Aldri tregere enn vanilje, raskere der det er billig»

Innhold: alle seks moduler ende til ende på vaniljens buffere og format (`block28`).

| Agent | Leveranse i Fase 1 |
|---|---|
| A0 | Steg 0, `TerrainPipeline`, fletting, måling etter hver fletting |
| A1 | Hele doc 03-grensesnittet; valg uten funksjon ennå vises inaktive |
| A2 | `VanillaBackedVisibility`: flatemasker, tåke-culling, stabil versjon, `isSectionDrawn`/`isBoxVisible` |
| A3 | Mesher v1: hurtigvei + FRAPI-vei, `BlockWindow`/`LightWindow`, AO, biomblanding, flatebøtter, Better Grass (Av/Rask/Fin) og Better Snow, reserve til vanilje |
| A4 | `BlockFormat28`, `DrawPlan` med varige kommandobuffere, flate-culling, `drawSections` |
| A5 | Sprite-culling med `pin`-kroker, animasjonsgrupper, detaljbrytere, FPS-visning |
| A6 | Tre-lags Sodium-stopp, `ConflictTable`, `no.chloride.api` v1 (krok + skygger + synlighet + meny) på `block28`, samkjøringsmatrise |

| KPI | Mål Fase 1 | Målt i dag (del I) |
|---|---|---|
| **K1.1 Ingen tilbakegang** | F og P99 ≤ 1,02 × vanilje i **alle** pass (A, B, C × RD 12/20/32) – hard port for hver fletting | – |
| **K1.2 Rendertrådens CPU i ro** | ≤ 0,60 × vanilje ved RD 20 og ≤ 0,50 × ved RD 32 (scene A) | vanilje 0,85 / 1,41 ms · Sodium 0,40 / 0,48 ms |
| **K1.3 Tegneforberedelse** | CPUprep ≤ 0,03 ms i `_fixed` ved RD 20 og ≤ 0,25 × vanilje i `_pan`; søppel per frame på rendertråden ≤ 0,40 × vanilje | vanilje 0,47 ms og 379 kB per frame ved RD 20 |
| **K1.4 GPU med flate-culling** | `gpu.culled.quads` ≥ 30 % av SOLID+CUTOUT i scene A; GPU ≤ 0,88 × vanilje og F ≤ 0,90 × vanilje i A ved RD 20 og 32 | vanilje GPU 1,32 ms, Sodium 0,89 ms ved RD 20 |
| **K1.5 Mesh-tid** | ≤ 0,50 × vaniljens CPU-ms per seksjon i scene A og B | vanilje 6,7 ms (A) / 5,8 ms (B) · Sodium anslagsvis 1,0 ms |
| **K1.6 Allokering i mesheren** | ≤ 0,25 × vaniljens allokerte byte per seksjon | vanilje 166 kB (A) / 228 kB (B) |
| **K1.7 Flyging (scene C, RD 20)** | P99 ≤ 0,75 × vanilje, 1 %-lav ≥ 1,3 × vanilje, ikke flere frames over 16,7 ms enn vanilje | vanilje p99 6,09 ms, 1 %-lav 103 FPS · Sodium 2,57 ms, 255 FPS |
| **K1.8 Reserve** | `mesh.fallback.blocks` < 1 % av blokkene i scene A/B (ren vanilje); 0 seksjoner til vaniljekompilatoren | – |
| **K1.9 Animasjon** | `anim.sprites.drawn` ≤ animerte sprites som faktisk er i bildet + festede; ingen synlig frossen tekstur i bildeprøvene | – |
| **K1.10 Riktig bilde** | Gullbilder: ≤ 0,1 % avvikende piksler mot vanilje i 12 småscener og scene A/B (Better Grass Av) | – |
| **K1.11 Sameksistens** | Oppstart + scene A med hver av Skarpblikk, Lyssnar, Lettfot, Kvikksteg alene og alle sammen, uten feil i loggen; Sodium i `mods/` → rolig stopp | – |

### Fase 2 – «På høyde med Sodium»

Innhold: Chloride eier lagring, format, opplasting, kø og graf.

| Agent | Leveranse i Fase 2 |
|---|---|
| A0 | Access widener, `SectionSlots` fra `gpu`, ytelsesport i CI-skriptet |
| A1 | Performance-skjermen komplett (Compact Buffers, Smooth FPS, Uploads/Frame, Chunk Culling, Chunk Threads) |
| A2 | Egen graf (`OWN_GRAPH`), frustum hver frame, høydegrenser, okklusjon for entiteter via `isBoxVisible` |
| A3 | Egen byggekø med prioritet, egen væskemesher, egen TRANSLUCENT-sortering, mesh rett til `TerrainStore` |
| A4 | `CompactFormat`, egne pipelines og shadere, arenaer, budsjettert opplasting, `ChlorideSectionsToRender` |
| A5 | Sprite-culling for partikkel- og gjenstandsatlas der forbrukerne er kjente; finpuss av detaljbrytere |
| A6 | Vaniljeoppslagene holdes sanne (Skarpblikk), GLSL-include for `compact`, Lightshade-løpet (i Lightshade-repoet) mot API v1 |

| KPI | Mål Fase 2 | Målt i dag (del I) |
|---|---|---|
| **K2.1 Frametid i ro** | F ≤ 1,05 × Sodium i alle A/B-pass ved RD 12/20/32 | Sodium 0,52 / 0,85 / 1,33 ms (A), 0,59 / 0,89 ms (B) |
| **K2.2 GPU** | GPU ≤ 1,05 × Sodium; høyst 64 byte vertexdata per quad (vanilje: 112) | Sodium 0,89 ms, vanilje 1,32 ms (A, RD 20) |
| **K2.3 Rendertrådens CPU** | ≤ 1,10 × Sodium i ro; under panorering ikke flere JVM-kjerner i bruk enn Sodium | Sodium 0,40 ms (RD 20), 0,48 ms (RD 32) |
| **K2.4 Flyging** | P99 ≤ 1,10 × Sodium og 1 %-lav ≥ 0,90 × Sodium i C ved RD 12 og 20; **ingen frame over 33 ms** etter oppvarming | Sodium RD 20: p99 2,57 ms, 1 %-lav 255 FPS, 6 frames over 33 ms, største 69 ms |
| **K2.5 Mesh** | ≤ 1,5 CPU-ms per seksjon i scene A; samlet allokering under flyging ≤ 0,5 × Sodium | vanilje 6,7 ms · Sodium anslagsvis 1,0 ms og 410 MB/s |
| **K2.6 Full ombygging (F3+A)** | Det synlige ferdig ≤ 1,0 × vaniljens tid; alt lastet ferdig ≤ 1,2 × Sodiums tid | vanilje 1,4 s (bare synlig) · Sodium 2,4 s (alt), A ved RD 20 |
| **K2.7 Minne** | `gpu.vram.bytes` ≤ 0,60 × det vanilje bruker på terreng ved RD 20; Java-heap i ro ≤ vanilje | vanilje: 28 byte per vertex |
| **K2.8 Opplasting** | Med Smooth FPS: ingen frame der opplasting tar mer enn 1,0 ms av rendertråden | – |
| **K2.9 Riktig bilde** | Som K1.10, også med `compact`, OIT på/av og Better Grass Rask/Fin mot fasitbilder | – |

### Fase 3 – «Forbi Sodium, klar for pakkene»

Innhold: Lightshade på Chloride, dynamiske lys, sertifisering og utgivelse 1.0.

| Agent | Leveranse i Fase 3 |
|---|---|
| A0 | Utgivelsesløp, 30-minutters utholdenhetsprøve, endelig måle­rapport |
| A1 | Dynamic Lights-valget, ev. Connected Textures, hjelpetekster |
| A2 | Skygge-/vilkårlig-volum-spørringer for `ShadowTerrain`, finjustering av grafen |
| A3 | `LightOverlay` i lysvinduet, ev. sammenkoblede teksturer |
| A4 | `drawSections` optimalisert for kaskader, minnetak, F3-linjer |
| A5 | Dynamiske lys (Rask/Fin) |
| A6 | Lightshade 0.1 på Chloride (begge pakker, klassisk + OIT), Eventyrverk/Steinverk/Allverk-sertifisering, fjerning av Sodium fra pakkene |

| KPI | Mål Fase 3 | Målt i dag (del I) |
|---|---|---|
| **K3.1 Frametid i ro** | F ≤ 0,95 × Sodium ved RD 20 og 32 (A og B), ≤ 1,00 × ved RD 12 | Sodium: se K2.1 |
| **K3.2 Flyging** | P99 ≤ 0,90 × Sodium, 1 %-lav ≥ 1,10 × Sodium, største frame ≤ 25 ms | Sodium RD 20: 2,57 ms, 255 FPS, 69 ms |
| **K3.3 Lightshade** | Lightshade + Chloride: F ≤ 1,03 × (Lightshade 0.0.1 + Sodium) i scene A ved RD 12 og 20 med Daylight; skygger bak kameraet til stede | måles som egen baseline i Fase 2 |
| **K3.4 Dynamiske lys** | Av: ingen målbar kostnad. Fin, én fakkel i hånda under flyging i C: P99 ≤ 1,25 × uten | – |
| **K3.5 Pakkene** | Eventyrverk, Steinverk og Allverk starter, laster en verden og består bildeprøvene uten Sodium; Steinverk på Fabric API 0.161.0 prøvd for seg | doc 01 kap. 4 |
| **K3.6 Utholdenhet** | 30 min flyging ved RD 20: ingen krasj, minnevekst under 5 % etter de første 5 min, ingen frame over 50 ms etter oppvarming | – |

### Rekkefølge og avhengigheter

```
Steg 0 (A0) ─► Fase 1: A1 ∥ A2 ∥ A3 ∥ A4 ∥ A5 ∥ A6 ─► fletting + K1.* ─► Fase 2: A1…A6 ∥ ─► K2.* ─► Fase 3 ─► K3.* ─► 1.0
```

Ingen agent venter på en annen innen en fase: alt en modul trenger fra en annen, finnes som grensesnitt med
vaniljereserve fra steg 0. Kryssende behov som dukker opp underveis, løses med en kontraktsendring hos A0 – aldri med
en import på tvers.

## 15. Prøving og måling

- **Måleverktøyet** (`tools/bench`, fra denne fasen): samme verden (frø 2080263), scener, pass og analyse som i del I,
  kjørt hodeløst gjennom `tools/testko/testko.sh`. Ny konfigurasjon `chloride`, og `Stats`-tellerne tas med i
  resultatlinjene. Verktøyet avviser pass der fremmed last på maskinen er over grensen (kap. 2).
- **Gullbilder:** verktøyet kan allerede lagre hovedbildet som PNG uten vindu. Tolv småscener (trapper av gress i
  fire retninger, vannkant, lava bak farget glass, bladverk, snøkant, biomgrense, seksjonshjørner, gjennomsiktig
  sjakkmønster, blokkenheter, FRAPI-modell fra Flora, innfasing, OIT på/av) bygges med kommandoer i en flat verden og
  sammenlignes piksel for piksel mot vaniljebildet (K1.10) eller mot innsjekkede fasitbilder (Better Grass).
- **Enhetsprøver uten spill** for ren logikk: flatemasker, forbindelsesfylling, `GrassRule`, arena-allokator,
  kommandosammenslåing, konfliktdeteksjon.
- **Klient-GameTests** per modul under `src/gametest/java/no/chloride/test/<modul>/`, kjørt med `tools/kjor.sh klient`.
- **Port for fletting:** `build` grønn, `checkModuleBorders` grønn, modulens prøver grønne, K1.1 holdt.

## 16. Risiko og åpne punkter

| Risiko | Tiltak |
|---|---|
| Hurtigveiens lys/AO avviker fra vanilje i kanttilfeller | Quad-for-quad-prøve mot vanilje for alle blokktilstander; avvik → blokka går FRAPI-veien til den er rettet |
| En FRAPI-mod forventer å bli kalt i vaniljens `SectionCompiler`-løkke (egne mixiner der) | `ConflictTable` kan veto `OWN_MESHER` per mod; da bygger vanilje, resten av Chloride virker |
| Flate-culling gir flere indirekte kommandoer enn den sparer | Sammenslåing av nabobøtter; K1.4 måler netto GPU-tid; bryter finnes |
| Tegneplanen blir foreldet når vaniljens uberbuffer flytter data | Planen leser plassering på nytt ved hver publisering; i Fase 2 eier `gpu` plasseringen selv |
| Lightshade krever Sodium til Lightshade-løpet er ferdig | Pakkene beholder Sodium + Lightshade til K3.3 er nådd; Chloride uten shader kan rulles ut tidligere |
| Måletall uten skjerm (ingen `present`) | Alle KPI-er er forholdstall i samme oppsett; én manuell kontroll på ekte skjerm per fase (Julian) |
| Fremmed last på maskinen | Flere kjøringer, automatisk avvisning, ev. nattkjøring |
| Maskinvare uten multi-draw indirect eller med avvikende driver | `prepare` returnerer `null` → vanilje; `TerrainStore` har en vei med `multiDrawIndexed` (Fase 2) |

Åpne punkter som A0 avklarer med Julian før steg 0: (1) om `breaks` skal utvides til flere renderere enn Sodium,
(2) om Lightshade-løpet startes parallelt med Fase 2, (3) om Steinverk løftes til Fabric API 0.164.0 før Fase 3.


---

## Vedlegg A – slik gjentas målingene

Alt ligger i `/tmp/chloride-baseline/` (tmpfs – **forsvinner ved omstart**; steg 0 flytter det til `tools/bench/`).

| Fil | Innhold |
|---|---|
| `bench/` | Loom-prosjektet `chloridebench` (måle-mod: tilstandsmaskin, frame-kroker, mesh-tidtaking, verdensbygging) |
| `run.sh prepare` | Lager verdenen (`world-pristine/`) og `out/scenes.properties` |
| `run.sh bench <vanilla\|sodium\|bare> <id> [full\|quick\|split]` | Én hodeløs kjøring gjennom testkøen |
| `matrix.sh "<oppsett:id[:plan]> …"` | Flere kjøringer etter hverandre; holder begge køplassene og venter på rolig maskin |
| `report.py`, `prof.py`, `split.py`, `analyze.py --raw` | Tabellene i dette dokumentet fra `out/results-*.jsonl`, profil-ZIP-ene og nvidia-smi-loggene |
| `run.sh bench vanilla <id> quick -Pjfr=<fil>` + `jfrx.py` | JFR-opptak av vanilje og fordelingen i kap. 5.4 (brukes aldri på Sodium) |
| `out/frames/*.csv` | Rå frametider med segmenter for hvert pass |
| `out/shots/*.png` | Bilder av scenene tatt fra hovedbildet (bevis på at de tegnes uten vindu) |
| `harness.tar.gz` | Skript, måle-mod, dokumentdeler, logger og resultatfiler samlet i én fil (2,5 MB) – det som bør kopieres til `tools/bench/` |

Kjøringene bak tabellene: 256 passmålinger, 146 forkastet (fremmed last > 1.5 kjerner); kjøringer: vanilla: 5, sodium: 3.
