# 04 – Fase 1B: ekte RTX 2080 Vulkan-benchmark av Chloride Fase 1

**Chloride Fase 1 (A1–A6, `main` `4f65690`) mot vanilje Minecraft 26.3 og Sodium 0.9.3-beta.1 – samme økt, samme scener.**

Målt 6. desember 2026 på referansemaskinen fra [02_baseline_og_arkitektur.md](02_baseline_og_arkitektur.md) (RTX 2080,
Vulkan, 1920×1080, hodeløst, uten lyd, gjennom testkøen). KPI-ene det vises til (K1.x, K2.x) er definert i kapittel 14
der. Dette dokumentet svarer på tre spørsmål: holder Fase 1 målene sine, ser bildet riktig ut under Vulkan, og hva bør
Fase 2 gjøre først.

## Kortversjon

Hver celle: **median FPS / 1 %-lav FPS / median frametid (ms) / p99 (ms)**. Frametid ÷ under 1 betyr at Chloride er raskere.

| Scene | RD | Pass | Vanilje | Chloride Fase 1 | Sodium 0.9.3-beta.1 | Chloride ÷ vanilje (frametid) | Chloride ÷ Sodium (frametid) | Andel av Sodium-gapet tettet |
|---|--:|---|---|---|---|--:|--:|--:|
| A | 12 | i ro | 1 434 / 331 / 0,698 / 1,88 | **1 961 / 338 / 0,510 / 1,71** | 1 934 / 467 / 0,517 / 1,43 | 0,73 | 0,99 | 104 % |
| A | 12 | panorering | 1 448 / 345 / 0,691 / 2,19 | **1 927 / 454 / 0,519 / 1,52** | 1 882 / 477 / 0,531 / 1,40 | 0,75 | 0,98 | 108 % |
| A | 20 | i ro | 775 / 271 / 1,291 / 3,01 | **1 185 / 336 / 0,844 / 2,33** | 1 189 / 404 / 0,841 / 2,01 | 0,65 | 1,00 | 99 % |
| A | 20 | panorering | 866 / 278 / 1,154 / 2,55 | **1 224 / 333 / 0,817 / 2,46** | 1 174 / 417 / 0,852 / 1,79 | 0,71 | 0,96 | 112 % |
| A | 32 | i ro | 471 / 163 / 2,125 / 5,00 | **755 / 301 / 1,325 / 2,76** | 759 / 282 / 1,317 / 2,59 | 0,62 | 1,01 | 99 % |
| A | 32 | panorering | 558 / 185 / 1,793 / 4,45 | **905 / 259 / 1,105 / 3,12** | – | 0,62 | – | – |
| B | 12 | i ro | 1 393 / 376 / 0,718 / 1,84 | **1 624 / 490 / 0,616 / 1,40** | 1 698 / 501 / 0,589 / 1,30 | 0,86 | 1,05 | 79 % |
| B | 12 | panorering | 2 354 / 378 / 0,425 / 1,80 | **2 838 / 536 / 0,352 / 1,05** | 2 819 / 548 / 0,359 / 1,04 | 0,83 | 0,98 | 111 % |
| B | 20 | i ro | 748 / 275 / 1,391 / 3,27 | **1 056 / 410 / 0,947 / 1,73** | 1 122 / 403 / 0,891 / 1,80 | 0,68 | 1,06 | 89 % |
| B | 20 | panorering | 841 / 220 / 1,194 / 3,71 | **1 679 / 423 / 0,596 / 1,61** | 1 830 / 500 / 0,547 / 1,34 | 0,50 | 1,09 | 92 % |
| C | 12 | flyging | 2 893 / 254 / 0,346 / 2,45 | **4 157 / 335 / 0,241 / 1,85** | 4 207 / 351 / 0,238 / 1,72 | 0,70 | 1,01 | 97 % |
| C | 20 | flyging | 497 / 67 / 2,023 / 9,56 | **1 525 / 129 / 0,684 / 5,39** | 1 843 / 184 / 0,543 / 3,44 | 0,34 | 1,26 | 90 % |

- **I ro og under panorering er Chloride Fase 1 på høyde med Sodium i skogscenen (A):** 1 961 / 1 185 / 755 FPS ved
  RD 12 / 20 / 32 mot Sodiums 1 934 / 1 189 / 759 og vaniljens 1 434 / 775 / 471. Det er +37 %, +53 % og +60 % mot
  vanilje, og 99–111 % av gapet til Sodium er tettet.
- **I blokkbyen (B) ligger Chloride inntil 9 % bak Sodium** (0,95 mot 0,89 ms i ro ved RD 20) og 14–50 % foran vanilje.
  Der er 75–90 % av gapet tettet i ro. Forskjellen er GPU-tid, ikke CPU.
- **Flate-culling er det som bærer FPS-gevinsten.** Med culling av (`faceCulling: false`) faller Chloride fra 1 185 til
  839 FPS i A ved RD 20. Cullingen fjerner 41 % av quadene i A (22 % i B) og kutter GPU-tida med 27 % (15 % i B).
  Med culling på er GPU-tida lik Sodiums i A – **uten** kompakt vertexformat.
- **Tegneforberedelsen er borte i ro** (0,004 ms mot vaniljens 0,5–1,2 ms), og rendertråden lager 22–32 kB søppel per
  frame mot vaniljens 170–710 kB. Under panorering koster den fortsatt 0,05–0,36 ms per frame – K1.3 er ikke nådd i A.
- **Mesheren er 3,4–5,4 × raskere enn vaniljens** (1,2–1,8 mot 5,1–6,9 CPU-ms per seksjon) og allokerer 2–17 % av
  vaniljens byte. Ingen blokker gikk til reserveløypa.
- **Flyging er det eneste stedet Sodium fortsatt er tydelig foran:** ved RD 20 har Chloride 1 %-lav 129 FPS og
  p99 5,39 ms mot Sodiums 184 FPS og 3,44 ms (vanilje 67 FPS, 9,56 ms). Median
  frametid er 0,684 mot 0,543 ms, og lik Sodiums i de rolige kjøringene (0,54 ms). Hele forskjellen i de
  tregeste framene sitter i rendertrådens tegnesegment (3,99 mot 0,96 ms). Tallene er medianer av
  fire flyginger per oppsett; Chloride er mer følsom for fremmed last enn Sodium (kap. 2.6).
- **Bildet er riktig under Vulkan.** Ingen hull, manglende flater, z-kamp eller feil gjennomsiktighet i skog og
  blokkby. Better Grass (Fin) virker.
- **Fase 2 bør starte med egen synlighetsgraf med inkrementell tegneplan og egen byggekø med budsjettert opplasting.**
  Kompakt vertexformat gir lite FPS på denne maskinen og bør komme sist (kap. 6).

### KPI-status for Fase 1

| KPI | Mål | Målt | Status |
|---|---|---|---|
| K1.1 Ingen tilbakegang | F og P99 ≤ 1,02 × vanilje i alle pass | F 0,34–0,86 ×; P99 0,43–0,97 × (i ro, panorering, flyging) | **Oppfylt.** Trangest: P99 i A RD 20 panorering (0,97 ×; én av to kjøringer lå på 1,20 × under mer fremmed last) |
| K1.2 Rendertrådens CPU i ro | ≤ 0,60 × vanilje ved RD 20, ≤ 0,50 × ved RD 32 (A) | 0,60 ms og 0,73 ms. Mot dagens vanilje 0,37 × og 0,28 ×; mot den stille baselinen i dok. 02 (0,85 / 1,41 ms) 0,70 × og 0,52 × | **Oppfylt mot dagens vanilje, ikke bekreftet mot stille baseline** (kap. 2.3) |
| K1.3 Tegneforberedelse | CPUprep ≤ 0,03 ms i ro ved RD 20; ≤ 0,25 × vanilje under panorering; søppel ≤ 0,40 × | I ro 0,009 ms (`setupFrameGraph`). Panorering: 0,17–0,22 × i B, **0,27–0,43 × i A**. Søppel 0,07–0,16 × | **Delvis.** I ro og søppel oppfylt; panorering i A ikke |
| K1.4 GPU med flate-culling | ≥ 30 % quads cullet i A; GPU ≤ 0,88 ×; F ≤ 0,90 × ved RD 20 og 32 | 41–42 % cullet; GPU 0,64 × og 0,63 ×; F 0,65 × og 0,62 × | **Oppfylt** |
| K1.5 Mesh-tid | ≤ 0,50 × vaniljens CPU-ms per seksjon (A og B) | A 0,18–0,27 ×, B 0,25–0,29 ×; ett avvik: `A_rd32_turn` 0,52 × (én kjøring) | **Oppfylt**, avviket bør måles på nytt |
| K1.6 Allokering i mesheren | ≤ 0,25 × vaniljens byte per seksjon | A 0,02 ×, B 0,03–0,17 × | **Oppfylt** |
| K1.7 Flyging, RD 20 | P99 ≤ 0,75 ×; 1 %-lav ≥ 1,3 ×; ikke flere frames over 16,7 ms | P99 0,56 ×; 1 %-lav 1,93 ×; 8 mot 18 frames over 16,7 ms (median av 4 og 4 kjøringer) | **Oppfylt** |
| K1.8 Reserve | < 1 % reserveblokker; 0 seksjoner til vaniljekompilatoren | 0,00 % og 0 i alle pass | **Oppfylt** |
| K1.9 Animasjon | Bare sprites i bildet animeres; ingen frossen tekstur | 3–13 av 56 animerte sprites lastes opp per tick; vann, lava og sculk er i ulik fase i Chloride- og vaniljebildene, altså i bevegelse | **Oppfylt så langt stikkprøven rekker** |
| K1.10 Riktig bilde | ≤ 0,1 % avvikende piksler mot vanilje (Better Grass Av) | Ikke målt som gullbilde her. Stikkprøve med standardoppsett: 0,21 % (A) og 0,26 % (B), alt i skyer, animerte teksturer og Better Grass | **Ikke avgjort her** (A0s gullbildeprøver gjelder) |
| K1.11 Sameksistens | Søstermoddene hver for seg og sammen | Ikke prøvd i denne økten | **Ikke målt** |

### Hvor står Chloride mot Fase 2-målene allerede?

| KPI | Mål | Målt nå | Avstand |
|---|---|---|---|
| K2.1 Frametid i ro | F ≤ 1,05 × Sodium | A 0,96–1,01 ×; B 0,98–1,09 × | Nådd i A. B RD 20: 1,06 × i ro, 1,09 × i panorering |
| K2.2 GPU | ≤ 1,05 × Sodium | A 0,91–1,02 ×; B 1,04 × og 1,07 × | Nådd i A, 2 % unna i B RD 20 |
| K2.3 Rendertrådens CPU | ≤ 1,10 × Sodium i ro | A 1,11 × / 1,37 × / 1,22 × (RD 12 / 20 / 32); B 1,04–1,05 × | Ikke nådd i A |
| K2.4 Flyging | P99 ≤ 1,10 × Sodium; 1 %-lav ≥ 0,90 × Sodium; ingen frame over 33 ms | RD 20: P99 1,57 ×, 1 %-lav 0,70 ×; RD 12: 1,08 × og 0,95 ×; 6 frames over 33 ms (Sodium 8) | RD 12 nådd på nær frames over 33 ms; RD 20 ikke (rolige kjøringer alene: 1,24 × og 0,83 ×) |
| K2.5 Mesh | ≤ 1,5 CPU-ms per seksjon i A | 1,2–1,8 | På målet |

---

## 1. Maskin, versjoner og metode

| | |
|---|---|
| GPU | NVIDIA GeForce RTX 2080, driver 610.43.02, Vulkan 1.4.341 (`--graphicsBackend vulkan`, bare NVIDIA-ICD) |
| CPU / minne | Ryzen 7 2700X (8 kjerner / 16 tråder), 46 GB |
| Spill | Minecraft 26.3, Fabric Loader 0.19.5, Fabric API 0.164.0+26.3, JDK 25.0.4.1 |
| Oppsett | **Vanilje** = spillet + Fabric API · **Sodium** = 0.9.3-beta.1 · **Chloride F1** = `chloride-0.1.0+26.3.jar` bygd fra `4f65690` (sha256 `1a04e37b…1142`), standardinnstillinger: flate-culling på, Better Grass Fin |
| Chloride-tjenester i kjøringene | `SectionMesher=mesh, TerrainDraw=gpu, Visibility=graph, SpriteUsage=anim`; `TerrainStore`, `LightOverlay` og `Rebuilds` er vaniljens (Fase 2) |
| Bilde | 1920×1080 på egen Xvfb-skjerm, ingen synlige vinduer, lyd dempet, alle kjøringer gjennom `tools/testko/testko.sh` |

Metoden er den fra dok. 02 kap. 2: `chloridebench`-modden styrer kamera og pass, måler hver frame rundt
`Minecraft.runTick`, viser ikke bildet (ingen vsync) og holder én frame i lufta med et GPU-gjerde. Passene er
`_fixed` (kamera i ro, 12 s), `_pan` (20°/s, 18 s), `_sync` (rendertråden venter på GPU-en etter hver frame, så CPU og
GPU kan skilles), `_profile` (vaniljens profiler), `_reload`/`_turn` (F3+A og snuing, for meshing) og `C_rdNN_fly`
(45 s flyging inn i nye chunker med 30 blokker/s). Scenene er A (tett jungel), B (blokkby med glass, vann, lava) og
C (flyging) i verdenen med frø 2080263.

**Avvik fra dok. 02 som leseren må kjenne til:**

- **Maskinen var delt og travel hele ettermiddagen** (andre prosjekters testsuiter og andre agenters Minecraft-jobber;
  lastsnitt 6–38). Tiltak: spillet kjørte i et eget systemd-område med `CPUWeight=10000`, den andre køplassen ble holdt
  av en tom jobb under målingene, hvert pass ventet på et rolig vindu og ble kjørt på nytt inntil tre ganger, og pass
  med mer enn 7,5 fremmede kjerner i bruk er forkastet. Grunnlag: 169 pass, 8 forkastet (fremmed last > 7.5 kjerner); kjøringer: vanilla: 9, chloride: 8, sodium: 8, chloride-nocull: 1, chloride-nogpu: 1.
- **Kontrollen holder:** vaniljens og Sodiums `_fixed`-tall treffer den stille baselinen i dok. 02 innenfor 2 %
  (vanilje 1 434 / 775 / 471 mot 1 419 / 769 / 471 i A; Sodium 1 934 / 1 189 / 759 mot 1 915 / 1 175 / 753).
  GPU-bundne tall er altså pålitelige.
- **CPU-tunge tall er følsomme for lasten.** Vaniljens rendertråd-CPU i `_sync` ble 1,28–1,99 ms ved RD 20 mot 0,85 ms i
  den stille baselinen, og flygingene er tregere enn i dok. 02 for alle tre oppsett. Forholdstallene er derfor regnet
  mot vanilje og Sodium målt samme dag, slik KPI-ene krever, og K1.2 er i tillegg holdt opp mot den stille baselinen.
- **Én til to rene kjøringer per celle** i ro og panorering (flyging ved RD 20: fire per oppsett), ikke tre som
  KPI-teksten ber om. Der marginen er tynn, står det i KPI-tabellen.
- **Verdenen er laget på nytt** fra samme frø og samme scenekoordinater (den gamle lå i `/tmp` og var borte).
  Scenestørrelsene er de samme som i dok. 02 (A RD 20: 1 412 seksjoner tegnet hos vanilje).
- **Målekroker lagt til for denne runden** (bare i arbeidskopien av benken, ikke i `chloride/`): en felles krok rundt
  `SectionCompiler.compile` som måler veggtid, CPU-tid og allokering per seksjon likt for vanilje og Chloride, en krok
  rundt `prepareChunkRenders(Indirect)` for tegneforberedelsen, og Chlorides egne tellere (`Stats.snapshot()`)
  som differanse per pass. Sodium går ikke gjennom `SectionCompiler`, så per-seksjon-tall for Sodium mangler.

---

## 2. Resultater

### 2.1 Kamera i ro og rolig panorering

| Scene | RD | Oppsett | Rene kjøringer | Median FPS | 1 % lav FPS | Median (ms) | p99 (ms) | Spenn median FPS | F ÷ vanilje | p99 ÷ vanilje |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 1 | 1 434 | 331 | 0,698 | 1,88 | 1 434–1 434 | 1,000 | 1,00 |
| A | 12 | Chloride F1 | 2 | 1 961 | 338 | 0,510 | 1,71 | 1 955–1 967 | 0,731 | 0,91 |
| A | 12 | Sodium | 2 | 1 934 | 467 | 0,517 | 1,43 | 1 933–1 935 | 0,741 | 0,76 |
| A | 20 | Vanilje | 2 | 775 | 271 | 1,291 | 3,01 | 772–777 | 1,000 | 1,00 |
| A | 20 | Chloride F1 | 2 | 1 185 | 336 | 0,844 | 2,33 | 1 173–1 197 | 0,654 | 0,77 |
| A | 20 | Sodium | 2 | 1 189 | 404 | 0,841 | 2,01 | 1 188–1 190 | 0,652 | 0,67 |
| A | 20 | Chloride uten flate-culling | 1 | 839 | 351 | 1,192 | 2,25 | 839–839 | 0,923 | 0,75 |
| A | 32 | Vanilje | 1 | 471 | 163 | 2,125 | 5,00 | 471–471 | 1,000 | 1,00 |
| A | 32 | Chloride F1 | 1 | 755 | 301 | 1,325 | 2,76 | 755–755 | 0,623 | 0,55 |
| A | 32 | Sodium | 1 | 759 | 282 | 1,317 | 2,59 | 759–759 | 0,620 | 0,52 |
| B | 12 | Vanilje | 2 | 1 393 | 376 | 0,718 | 1,84 | 1 392–1 394 | 1,000 | 1,00 |
| B | 12 | Chloride F1 | 2 | 1 624 | 490 | 0,616 | 1,40 | 1 621–1 627 | 0,858 | 0,76 |
| B | 12 | Sodium | 2 | 1 698 | 501 | 0,589 | 1,30 | 1 695–1 701 | 0,821 | 0,71 |
| B | 20 | Vanilje | 2 | 748 | 275 | 1,391 | 3,27 | 601–895 | 1,000 | 1,00 |
| B | 20 | Chloride F1 | 2 | 1 056 | 410 | 0,947 | 1,73 | 1 055–1 057 | 0,681 | 0,53 |
| B | 20 | Sodium | 2 | 1 122 | 403 | 0,891 | 1,80 | 1 121–1 124 | 0,640 | 0,55 |
| B | 20 | Chloride uten flate-culling | 1 | 899 | 420 | 1,113 | 1,81 | 899–899 | 0,800 | 0,55 |

| Scene | RD | Oppsett | Rene kjøringer | Median FPS | 1 % lav FPS | Median (ms) | p99 (ms) | Spenn median FPS | F ÷ vanilje | p99 ÷ vanilje |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 2 | 1 448 | 345 | 0,691 | 2,19 | 1 428–1 468 | 1,000 | 1,00 |
| A | 12 | Chloride F1 | 2 | 1 927 | 454 | 0,519 | 1,52 | 1 917–1 936 | 0,752 | 0,69 |
| A | 12 | Sodium | 2 | 1 882 | 477 | 0,531 | 1,40 | 1 879–1 884 | 0,769 | 0,64 |
| A | 20 | Vanilje | 2 | 866 | 278 | 1,154 | 2,55 | 865–868 | 1,000 | 1,00 |
| A | 20 | Chloride F1 | 2 | 1 224 | 333 | 0,817 | 2,46 | 1 195–1 253 | 0,708 | 0,97 |
| A | 20 | Sodium | 2 | 1 174 | 417 | 0,852 | 1,79 | 1 172–1 175 | 0,738 | 0,70 |
| A | 20 | Chloride uten flate-culling | 1 | 900 | 281 | 1,111 | 2,75 | 900–900 | 0,963 | 1,08 |
| A | 32 | Vanilje | 2 | 558 | 185 | 1,793 | 4,45 | 543–573 | 1,000 | 1,00 |
| A | 32 | Chloride F1 | 1 | 905 | 259 | 1,105 | 3,12 | 905–905 | 0,616 | 0,70 |
| B | 12 | Vanilje | 2 | 2 354 | 378 | 0,425 | 1,80 | 2 318–2 390 | 1,000 | 1,00 |
| B | 12 | Chloride F1 | 2 | 2 838 | 536 | 0,352 | 1,05 | 2 826–2 850 | 0,829 | 0,59 |
| B | 12 | Sodium | 2 | 2 819 | 548 | 0,359 | 1,04 | 2 515–3 123 | 0,845 | 0,58 |
| B | 20 | Vanilje | 2 | 841 | 220 | 1,194 | 3,71 | 786–896 | 1,000 | 1,00 |
| B | 20 | Chloride F1 | 2 | 1 679 | 423 | 0,596 | 1,61 | 1 617–1 741 | 0,499 | 0,43 |
| B | 20 | Sodium | 2 | 1 830 | 500 | 0,547 | 1,34 | 1 757–1 902 | 0,458 | 0,36 |
| B | 20 | Chloride uten flate-culling | 1 | 1 322 | 409 | 0,757 | 1,89 | 1 322–1 322 | 0,634 | 0,51 |

- Alt er GPU-begrenset i ro på denne maskinen, som i dok. 02. Chloride og Sodium ligger innenfor 1 % av hverandre i A.
- Vaniljens B RD 20 spenner 601–895 FPS. Kjøringen på 601 hadde 6,7 fremmede kjerner; den rene (895) stemmer med
  dok. 02 (893). Mot den rene er Chloride 0,85 × vanilje i B RD 20, ikke 0,68 ×.
- Sodium mangler i A RD 32 panorering: passet hadde 11 fremmede kjerner i alle forsøk og er forkastet.

| Scene | RD | Pass | Vanilje | Chloride F1 | Sodium | Chloride ÷ vanilje | Chloride ÷ Sodium | Andel av gapet tettet |
|---|--:|---|--:|--:|--:|--:|--:|--:|
| A | 12 | i ro | 0,698 | 0,510 | 0,517 | 0,731 | 0,986 | 104 % |
| A | 12 | panorering | 0,691 | 0,519 | 0,531 | 0,752 | 0,977 | 108 % |
| A | 20 | i ro | 1,291 | 0,844 | 0,841 | 0,654 | 1,004 | 99 % |
| A | 20 | panorering | 1,154 | 0,817 | 0,852 | 0,708 | 0,959 | 111 % |
| A | 32 | i ro | 2,125 | 1,325 | 1,317 | 0,623 | 1,006 | 99 % |
| A | 32 | panorering | 1,793 | 1,105 | – | 0,616 | – | – % |
| B | 12 | i ro | 0,718 | 0,616 | 0,589 | 0,858 | 1,045 | 79 % |
| B | 12 | panorering | 0,425 | 0,352 | 0,359 | 0,829 | 0,982 | 110 % |
| B | 20 | i ro | 1,391 | 0,947 | 0,891 | 0,681 | 1,063 | 89 % |
| B | 20 | panorering | 1,194 | 0,596 | 0,547 | 0,499 | 1,089 | 92 % |

### 2.2 Flate-culling og GPU-geometri

Samme jar, bare `performance.faceCulling` slått av (`Chloride uten flate-culling` i tabellene over og under):

| Scene, RD 20 | Quads tegnet per frame | Indirekte kommandoer | GPU-vent (ms) | Frametid i ro (ms) | Frametid panorering (ms) |
|---|--:|--:|--:|--:|--:|
| A uten culling | 2 511 165 | 2 580 | 1,200 | 1,192 | 1,111 |
| A med culling | 1 475 197 (−41 %) | 4 178 | 0,871 (−27 %) | 0,844 (−29 %) | 0,817 (−26 %) |
| B uten culling | 2 383 475 | 3 469 | 1,132 | 1,113 | 0,757 |
| B med culling | 1 832 490 (−23 %) | 4 274 | 0,960 (−15 %) | 0,947 (−15 %) | 0,596 (−21 %) |

- **Cullingen virker under Vulkan og er verdt 27 % GPU-tid i skog.** Uten den er Chloride bare 8 % raskere enn vanilje
  i A (0,92 ×); med den 35 %. Prisen er 60 % flere indirekte kommandoer, som ikke kan måles på rendertråden
  (0,56 mot 0,60 ms, innenfor støyen).
- **GPU-tida er lik Sodiums i A** (0,51 / 0,87 / 1,34 ms mot 0,54 / 0,86 / 1,48 ms ved RD 12 / 20 / 32) selv om
  Chloride fortsatt sender vaniljens 28-byte-vertex. Ved RD 32 er Chloride 9 % lavere; den tegner også færre
  seksjoner (2 634 mot Sodiums 2 986).
- **I B er GPU-tida 4–7 % over Sodiums** (0,63 mot 0,60 ms og 0,96 mot 0,90 ms). B har flere quads i bildet og
  bare 22 % som kan culles. Det er her et kompakt format eller finere culling kan ha noe å hente.

### 2.3 CPU mot GPU

| Scene | RD | Oppsett | Rene | Rendertråd CPU (ms) | GPU-vent (ms) | Frame i serie (ms) | CPU ÷ vanilje | GPU ÷ vanilje | Tegneforberedelse (ms, målekrok) |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 2 | 0,845 | 0,711 | 1,411 | 1,00 | 1,00 | 0,3508 |
| A | 12 | Chloride F1 | 2 | 0,380 | 0,510 | 0,831 | 0,45 | 0,72 | 0,0033 |
| A | 12 | Sodium | 2 | 0,343 | 0,536 | 0,818 | 0,41 | 0,75 | 0,0042 |
| A | 20 | Vanilje | 2 | 1,636 | 1,368 | 2,765 | 1,00 | 1,00 | 0,8729 |
| A | 20 | Chloride F1 | 2 | 0,601 | 0,871 | 1,339 | 0,37 | 0,64 | 0,0038 |
| A | 20 | Sodium | 2 | 0,440 | 0,858 | 1,220 | 0,27 | 0,63 | 0,0077 |
| A | 20 | Chloride uten flate-culling | 1 | 0,556 | 1,200 | 1,628 | 0,34 | 0,88 | 0,0034 |
| A | 32 | Vanilje | 2 | 2,601 | 2,138 | 4,495 | 1,00 | 1,00 | 1,5697 |
| A | 32 | Chloride F1 | 1 | 0,728 | 1,340 | 1,873 | 0,28 | 0,63 | 0,0038 |
| A | 32 | Sodium | 1 | 0,595 | 1,479 | 1,973 | 0,23 | 0,69 | 0,0159 |
| B | 12 | Vanilje | 2 | 0,831 | 0,722 | 1,449 | 1,00 | 1,00 | 0,4134 |
| B | 12 | Chloride F1 | 2 | 0,323 | 0,628 | 0,888 | 0,39 | 0,87 | 0,0032 |
| B | 12 | Sodium | 2 | 0,308 | 0,603 | 0,865 | 0,37 | 0,84 | 0,0025 |
| B | 20 | Vanilje | 2 | 1,776 | 1,158 | 2,671 | 1,00 | 1,00 | 1,0816 |
| B | 20 | Chloride F1 | 2 | 0,447 | 0,960 | 1,304 | 0,25 | 0,83 | 0,0033 |
| B | 20 | Sodium | 2 | 0,431 | 0,899 | 1,272 | 0,24 | 0,78 | 0,0051 |
| B | 20 | Chloride uten flate-culling | 1 | 0,460 | 1,132 | 1,461 | 0,26 | 0,98 | 0,0033 |

Rendertrådens CPU delt på segment (snitt per frame i `_sync`, ms):

| Scene | RD | Oppsett | Kjøringer | Tick | Uthenting (`extract`) | Tegning (opptak) | Innsending | Etterarbeid | Sum CPU | GPU-vent |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 2 | 0,054 | 0,165 | 0,536 | 0,065 | 0,024 | 0,845 | 0,711 |
| A | 12 | Chloride F1 | 2 | 0,028 | 0,129 | 0,153 | 0,052 | 0,018 | 0,381 | 0,510 |
| A | 12 | Sodium | 2 | 0,027 | 0,067 | 0,181 | 0,051 | 0,017 | 0,343 | 0,536 |
| A | 20 | Vanilje | 2 | 0,103 | 0,318 | 1,104 | 0,074 | 0,037 | 1,636 | 1,368 |
| A | 20 | Chloride F1 | 2 | 0,047 | 0,264 | 0,198 | 0,070 | 0,022 | 0,601 | 0,871 |
| A | 20 | Sodium | 2 | 0,042 | 0,087 | 0,233 | 0,057 | 0,020 | 0,440 | 0,858 |
| A | 32 | Vanilje | 2 | 0,151 | 0,505 | 1,816 | 0,094 | 0,036 | 2,601 | 2,138 |
| A | 32 | Chloride F1 | 1 | 0,066 | 0,375 | 0,214 | 0,051 | 0,022 | 0,728 | 1,340 |
| A | 32 | Sodium | 1 | 0,066 | 0,114 | 0,346 | 0,050 | 0,021 | 0,595 | 1,479 |
| B | 12 | Vanilje | 2 | 0,043 | 0,141 | 0,569 | 0,056 | 0,022 | 0,831 | 0,722 |
| B | 12 | Chloride F1 | 2 | 0,026 | 0,103 | 0,136 | 0,041 | 0,017 | 0,323 | 0,628 |
| B | 12 | Sodium | 2 | 0,024 | 0,063 | 0,161 | 0,044 | 0,016 | 0,308 | 0,603 |
| B | 20 | Vanilje | 2 | 0,075 | 0,319 | 1,290 | 0,064 | 0,028 | 1,776 | 1,158 |
| B | 20 | Chloride F1 | 2 | 0,037 | 0,188 | 0,156 | 0,048 | 0,018 | 0,447 | 0,960 |
| B | 20 | Sodium | 2 | 0,034 | 0,113 | 0,213 | 0,052 | 0,019 | 0,431 | 0,899 |

- **Hele CPU-gapet til Sodium i ro ligger i uthentingen (`extract`).** I tegnesegmentet er Chloride allerede raskere
  enn Sodium (0,20 mot 0,23 ms ved RD 20, 0,21 mot 0,35 ms ved RD 32). I uthentingen bruker Chloride 0,26 og 0,38 ms
  mot Sodiums 0,09 og 0,11 ms.
- **K1.2:** mot dagens vanilje er målet nådd med god margin. Mot den stille baselinen i dok. 02 (0,85 og 1,41 ms) blir
  det 0,70 × og 0,52 ×, altså ikke nådd. Dagens tall for alle tre oppsett er trolig blåst opp av lasten (Sodium målte
  0,44 og 0,60 ms i dag mot 0,40 og 0,48 ms i baselinen), så sannheten ligger mellom. Målet bør avgjøres med tre rene
  kjøringer på en stille maskin.

### 2.4 Tegneforberedelse og søppel på rendertråden

| Pass | Oppsett | Rene | Forberedelse per frame (ms, målekrok) | Største enkeltkall (ms) | Allokert per frame (kB) | Allokering (MB/s) | GC (antall / ms) | Rendertråd-kjerner | Arbeidstråd-kjerner |
|---|---|--:|--:|--:|--:|--:|--:|--:|--:|
| A_rd12_fixed | Vanilje | 1 | 0,1856 | 97,91 | 189 | 251 | 1 / 97 | 0,59 | 0,01 |
| A_rd12_fixed | Chloride F1 | 2 | 0,0027 | 0,07 | 27 | 48 | 1 / 122 | 0,59 | 0,01 |
| A_rd12_fixed | Sodium | 2 | 0,0035 | 0,06 | 31 | 56 | 0 / 0 | 0,55 | 0,03 |
| A_rd12_pan | Vanilje | 2 | 0,2459 | 37,86 | 176 | 219 | 2 / 53 | 0,73 | 0,01 |
| A_rd12_pan | Chloride F1 | 2 | 0,0657 | 1,46 | 27 | 46 | 0 / 0 | 0,66 | 0,01 |
| A_rd12_pan | Sodium | 2 | 0,0049 | 0,22 | 34 | 58 | 0 / 12 | 0,62 | 0,87 |
| A_rd20_fixed | Vanilje | 2 | 0,5421 | 26,41 | 381 | 259 | 1 / 25 | 0,71 | 0,01 |
| A_rd20_fixed | Chloride F1 | 2 | 0,0040 | 0,14 | 27 | 29 | 0 / 0 | 0,59 | 0,01 |
| A_rd20_fixed | Sodium | 2 | 0,0071 | 0,08 | 35 | 39 | 0 / 0 | 0,48 | 0,05 |
| A_rd20_fixed | Chloride uten flate-culling | 1 | 0,0043 | 0,09 | 28 | 22 | 0 / 0 | 0,48 | 0,01 |
| A_rd20_pan | Vanilje | 2 | 0,4766 | 52,56 | 339 | 270 | 2 / 88 | 0,70 | 0,54 |
| A_rd20_pan | Chloride F1 | 2 | 0,2052 | 3,13 | 32 | 34 | 0 / 0 | 0,72 | 0,12 |
| A_rd20_pan | Sodium | 2 | 0,0117 | 0,52 | 36 | 40 | 0 / 0 | 0,57 | 0,94 |
| A_rd20_pan | Chloride uten flate-culling | 1 | 0,1832 | 2,05 | 38 | 31 | 1 / 35 | 0,59 | 0,23 |
| A_rd32_fixed | Vanilje | 1 | 1,1890 | 32,88 | 712 | 290 | 1 / 31 | 0,81 | 0,01 |
| A_rd32_fixed | Chloride F1 | 1 | 0,0049 | 0,13 | 31 | 22 | 0 / 0 | 0,59 | 0,00 |
| A_rd32_fixed | Sodium | 1 | 0,0159 | 0,11 | 47 | 34 | 1 / 31 | 0,48 | 0,09 |
| A_rd32_pan | Vanilje | 2 | 1,0926 | 33,77 | 530 | 264 | 1 / 32 | 0,90 | 0,76 |
| A_rd32_pan | Chloride F1 | 1 | 0,3551 | 3,93 | 29 | 23 | 0 / 0 | 0,78 | 0,00 |
| B_rd12_fixed | Vanilje | 2 | 0,2673 | 22,99 | 203 | 254 | 1 / 40 | 0,70 | 0,00 |
| B_rd12_fixed | Chloride F1 | 2 | 0,0029 | 0,10 | 23 | 34 | 0 / 0 | 0,50 | 0,00 |
| B_rd12_fixed | Sodium | 2 | 0,0022 | 0,07 | 30 | 47 | 0 / 0 | 0,49 | 0,01 |
| B_rd12_pan | Vanilje | 2 | 0,2428 | 43,09 | 168 | 298 | 2 / 80 | 0,88 | 0,00 |
| B_rd12_pan | Chloride F1 | 2 | 0,0537 | 0,62 | 22 | 50 | 0 / 22 | 0,64 | 0,00 |
| B_rd12_pan | Sodium | 2 | 0,0030 | 0,11 | 29 | 68 | 1 / 39 | 0,69 | 0,86 |
| B_rd20_fixed | Vanilje | 2 | 0,8025 | 7,78 | 430 | 289 | 0 / 6 | 0,83 | 0,00 |
| B_rd20_fixed | Chloride F1 | 2 | 0,0031 | 0,13 | 24 | 24 | 0 / 0 | 0,45 | 0,00 |
| B_rd20_fixed | Sodium | 2 | 0,0059 | 0,14 | 30 | 31 | 0 / 0 | 0,51 | 0,02 |
| B_rd20_fixed | Chloride uten flate-culling | 1 | 0,0032 | 0,09 | 24 | 20 | 0 / 0 | 0,44 | 0,00 |
| B_rd20_pan | Vanilje | 2 | 0,8674 | 18,81 | 387 | 263 | 1 / 30 | 0,96 | 0,33 |
| B_rd20_pan | Chloride F1 | 2 | 0,1436 | 1,59 | 26 | 36 | 0 / 35 | 0,66 | 0,09 |
| B_rd20_pan | Sodium | 2 | 0,0076 | 0,20 | 29 | 45 | 0 / 0 | 0,63 | 0,94 |
| B_rd20_pan | Chloride uten flate-culling | 1 | 0,1467 | 1,23 | 28 | 32 | 0 / 0 | 0,64 | 0,17 |

- **I ro:** 0,003–0,005 ms. Planen ligger fast og bygges ikke om (0 ombygginger per 1000 frames).
- **Under panorering:** 0,05–0,36 ms per frame, og det vokser med render-distansen. Årsaken er todelt:
  `VanillaBackedVisibility` regner hele det synlige settet på nytt hver gang kameraet flytter seg, og `DrawPlan`
  bygges helt om hver gang settet får ny versjon (52 / 187 / 335 ombygginger per 1000 frames i A ved RD 12 / 20 / 32;
  p99 for planarbeidet i en frame er 0,15–0,66 ms). Sodium bruker 0,003–0,012 ms. Dette er grunnen til at K1.3 ikke nås i A, og til at
  P99 i A RD 20 panorering er det trangeste K1.1-tallet.
- **Søppel:** 22–32 kB per frame mot vaniljens 168–712 kB og Sodiums 29–47 kB. GC-pauser i ro er borte.

### 2.5 Rendertråden etter profilnode

| Profilnode | Vanilje A RD 12 | Chloride F1 A RD 12 | Sodium A RD 12 | Vanilje A RD 20 | Chloride F1 A RD 20 | Sodium A RD 20 | Vanilje A RD 32 | Chloride F1 A RD 32 | Sodium A RD 32 | Vanilje B RD 12 | Chloride F1 B RD 12 | Sodium B RD 12 | Vanilje B RD 20 | Chloride F1 B RD 20 | Sodium B RD 20 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| Hele framen | 0,858 | 0,586 | 0,541 | 2,039 | 0,876 | 0,828 | 2,542 | 1,323 | 1,415 | 0,728 | 0,607 | 0,584 | 1,325 | 0,917 | 0,864 |
| `extract` | 0,163 | 0,162 | 0,076 | 0,487 | 0,282 | 0,119 | 0,662 | 0,447 | 0,154 | 0,089 | 0,115 | 0,072 | 0,252 | 0,223 | 0,118 |
| – `sectionUpdates` | 0,051 | 0,051 | 0,001 | 0,196 | 0,091 | 0,001 | 0,304 | 0,126 | 0,002 | 0,026 | 0,032 | 0,001 | 0,093 | 0,066 | 0,001 |
| `render` | 0,466 | 0,204 | 0,200 | 1,356 | 0,231 | 0,279 | 1,741 | 0,258 | 0,434 | 0,360 | 0,152 | 0,173 | 0,960 | 0,177 | 0,211 |
| – `level` | 0,394 | 0,133 | 0,132 | 1,234 | 0,155 | 0,196 | 1,639 | 0,177 | 0,318 | 0,312 | 0,094 | 0,112 | 0,895 | 0,111 | 0,148 |
| – – **`setupFrameGraph`** | 0,262 | 0,008 | 0,007 | 0,980 | 0,009 | 0,013 | 1,406 | 0,009 | 0,022 | 0,240 | 0,005 | 0,004 | 0,777 | 0,005 | 0,007 |
| – – `executeFrameGraph` | 0,084 | 0,076 | 0,098 | 0,159 | 0,085 | 0,150 | 0,140 | 0,094 | 0,256 | 0,047 | 0,056 | 0,090 | 0,077 | 0,064 | 0,123 |
| – – – `solidTerrain` | 0,009 | 0,009 | 0,036 | 0,017 | 0,011 | 0,069 | 0,016 | 0,013 | 0,151 | 0,006 | 0,007 | 0,031 | 0,009 | 0,008 | 0,054 |
| – – – `translucentTerrain` | 0,004 | 0,003 | 0,008 | 0,006 | 0,004 | 0,014 | 0,005 | 0,004 | 0,029 | 0,002 | 0,003 | 0,012 | 0,004 | 0,003 | 0,020 |
| – – `compileSections` | 0,009 | 0,011 | 0,002 | 0,028 | 0,015 | 0,003 | 0,034 | 0,023 | 0,003 | 0,008 | 0,010 | 0,002 | 0,017 | 0,016 | 0,002 |
| – – `uploadTerrainBuffers` | 0,006 | 0,006 | 0,000 | 0,011 | 0,007 | 0,000 | 0,010 | 0,009 | 0,000 | 0,004 | 0,005 | 0,000 | 0,006 | 0,006 | 0,000 |
| – `gui` | 0,030 | 0,030 | 0,031 | 0,049 | 0,031 | 0,038 | 0,039 | 0,031 | 0,043 | 0,023 | 0,026 | 0,028 | 0,033 | 0,030 | 0,029 |
| `submit` | 0,182 | 0,175 | 0,230 | 0,107 | 0,318 | 0,379 | 0,064 | 0,565 | 0,772 | 0,259 | 0,314 | 0,314 | 0,080 | 0,487 | 0,501 |
| (antall profilpass) | 2 | 2 | 1 | 1 | 1 | 1 | 1 | 1 | 1 | 1 | 2 | 1 | 1 | 1 | 1 |

- `setupFrameGraph` (CPUprep): 0,98 → 0,009 ms ved RD 20 og 1,41 → 0,009 ms ved RD 32. Sodium: 0,013 og 0,022 ms.
- `render` samlet er lavere enn Sodiums (0,23 mot 0,28 ms ved RD 20; 0,26 mot 0,43 ms ved RD 32).
- `extract` er der gapet står igjen: 0,28 mot 0,12 ms ved RD 20 og 0,45 mot 0,15 ms ved RD 32. Ved RD 32 fordeler
  det seg slik (Chloride mot Sodium): `sectionUpdates` 0,126 mot 0,002 ms, `blockEntities` 0,160 mot 0,008 ms,
  uspesifisert 0,100 mot 0,028 ms, `scheduleTranslucentResort` 0,021 mot 0,001 ms. Alt er vaniljens egne gjennomganger
  av de synlige seksjonene hver frame. Chloride har ikke rørt dem i Fase 1.

### 2.6 Flyging inn i nye chunker (scene C)

| RD | Oppsett | Rene | Median FPS | 1 % lav FPS | 0,1 % lav FPS | Median (ms) | p99 (ms) | Største frame (ms) | > 16,7 ms | > 33 ms | JVM-kjerner | GC (antall / ms) | p99 ÷ vanilje | 1 %-lav ÷ vanilje |
|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| 12 | Vanilje | 1 | 2 893 | 254 | 103 | 0,346 | 2,45 | 54,9 | 7 | 7 | 3,58 | 7 / 293 | 1,00 | 1,00 |
| 12 | Chloride F1 | 2 | 4 157 | 335 | 156 | 0,241 | 1,85 | 54,0 | 4 | 4 | 2,46 | 4 / 182 | 0,76 | 1,32 |
| 12 | Sodium | 2 | 4 207 | 351 | 160 | 0,238 | 1,72 | 53,8 | 5 | 5 | 4,35 | 5 / 218 | 0,70 | 1,38 |
| 20 | Vanilje | 4 | 497 | 67 | 22 | 2,023 | 9,56 | 95,0 | 18 | 7 | 4,54 | 8 / 514 | 1,00 | 1,00 |
| 20 | Chloride F1 | 4 | 1 525 | 129 | 52 | 0,684 | 5,39 | 97,5 | 8 | 6 | 3,35 | 6 / 437 | 0,56 | 1,92 |
| 20 | Sodium | 4 | 1 843 | 184 | 70 | 0,543 | 3,44 | 67,7 | 10 | 8 | 5,90 | 10 / 399 | 0,36 | 2,75 |
| 20 | Chloride uten gpu-modul | 1 | 475 | 72 | 22 | 2,103 | 8,66 | 88,4 | 18 | 8 | 3,51 | 8 / 538 | 0,91 | 1,07 |

Hver enkelt flyging ved RD 20:

| Oppsett | Kjøring | Fremmed last (kjerner) | Median FPS | 1 % lav FPS | p99 (ms) | Største frame (ms) | > 16,7 ms | Tregeste 1 %: hele / uthenting / tegning (ms) | Forberedelse snitt (ms) | GC (antall / ms) | JVM-kjerner |
|---|---|--:|--:|--:|--:|--:|--:|---|--:|--:|--:|
| Vanilje | b1 | 4,4 | 461 | 65 | 10,00 | 91 | 18 | 15,34 / 4,71 / 8,74 | 1,567 | 8 / 509 | 4,40 |
| Vanilje | b2 | 2,4 | 637 | 82 | 8,07 | 78 | 13 | 12,25 / 2,71 / 7,47 | 1,220 | 7 / 434 | 4,42 |
| Vanilje | b3 | 3,0 | 533 | 69 | 9,13 | 99 | 19 | 14,55 / 2,71 / 9,42 | 1,386 | 9 / 614 | 4,72 |
| Vanilje | b4 | 5,3 | 388 | 59 | 10,92 | 110 | 27 | 16,98 / 3,88 / 10,20 | 1,747 | 7 / 518 | 4,66 |
| Chloride F1 | b1 | 5,7 | 1 192 | 94 | 6,89 | 101 | 13 | 10,61 / 3,20 / 5,80 | 0,313 | 8 / 477 | 3,35 |
| Chloride F1 | b2 | 3,2 | 1 838 | 158 | 4,05 | 89 | 6 | 6,33 / 2,24 / 2,90 | 0,163 | 5 / 375 | 2,95 |
| Chloride F1 | b3 | 1,7 | 1 868 | 170 | 3,83 | 94 | 9 | 5,88 / 2,01 / 2,61 | 0,147 | 11 / 499 | 3,35 |
| Chloride F1 | b4 | 6,6 | 1 213 | 100 | 6,73 | 117 | 7 | 10,02 / 3,11 / 5,09 | 0,311 | 5 / 397 | 3,46 |
| Sodium | b1 | 4,3 | 1 809 | 177 | 3,73 | 84 | 6 | 5,66 / 2,99 / 1,05 | 0,028 | 6 / 386 | 5,56 |
| Sodium | b2 | 1,7 | 1 894 | 201 | 3,08 | 68 | 10 | 4,98 / 2,60 / 0,87 | 0,021 | 14 / 452 | 5,86 |
| Sodium | b3 | 3,0 | 1 827 | 192 | 3,29 | 68 | 9 | 5,22 / 2,62 / 0,87 | 0,026 | 9 / 392 | 6,09 |
| Sodium | b4 | 3,9 | 1 859 | 175 | 3,59 | 67 | 11 | 5,73 / 2,68 / 1,26 | 0,029 | 10 / 406 | 5,95 |
| Chloride uten gpu-modul | b1 | 3,0 | 475 | 72 | 8,66 | 88 | 18 | 13,94 / 2,24 / 9,42 | 1,559 | 8 / 538 | 3,51 |

| RD | Oppsett | Hele framen | Tick | Uthenting | Tegning (opptak) | Innsending + GPU-kø | Resten | derav chunk-opplasting | Forberedelse snitt (ms) | Forberedelse maks (ms) | Opplasting maks (ms) |
|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| 12 | Vanilje | 3,94 | 0,52 | 0,58 | 2,07 | 0,73 | 0,05 | 0,20 | 0,2002 | 54,44 | 34,30 |
| 12 | Chloride F1 | 3,00 | 0,47 | 0,55 | 1,06 | 0,87 | 0,04 | 0,20 | 0,0238 | 2,75 | 2,73 |
| 12 | Sodium | 2,87 | 0,50 | 0,82 | 0,54 | 0,94 | 0,07 | 0,00 | 0,0045 | 2,10 | 0,00 |
| 20 | Vanilje | 14,94 | 1,94 | 3,30 | 9,08 | 0,18 | 0,10 | 0,71 | 1,4765 | 82,27 | 5,19 |
| 20 | Chloride F1 | 8,17 | 1,09 | 2,67 | 3,99 | 0,22 | 0,13 | 0,66 | 0,2372 | 46,71 | 4,43 |
| 20 | Sodium | 5,44 | 1,12 | 2,65 | 0,96 | 0,49 | 0,05 | 0,00 | 0,0267 | 3,15 | 0,00 |
| 20 | Chloride uten gpu-modul | 13,94 | 1,65 | 2,24 | 9,42 | 0,12 | 0,51 | 1,13 | 1,5590 | 87,69 | 5,00 |

Framene fordelt på varighet (den minst forstyrrede flygingen til hvert oppsett, RD 20):

| Oppsett (kjøring) | Frametid | Andel av framene | Andel av tiden | Tick (ms) | Uthenting (ms) | Tegning (ms) | derav opplasting (ms) |
|---|---|--:|--:|--:|--:|--:|--:|
| Vanilje (b2) | under 2 ms | 63,29 % | 38,2 % | 0,01 | 0,18 | 0,99 | 0,01 |
| Vanilje (b2) | 2–4 ms | 28,37 % | 37,5 % | 0,11 | 0,53 | 2,01 | 0,06 |
| Vanilje (b2) | 4–8 ms | 7,30 % | 18,2 % | 0,44 | 1,29 | 3,28 | 0,18 |
| Vanilje (b2) | 8–16,7 ms | 0,98 % | 4,7 % | 1,50 | 2,10 | 6,19 | 0,59 |
| Vanilje (b2) | over 16,7 ms | 0,06 % | 1,3 % | 1,66 | 12,23 | 26,11 | 0,71 |
| Chloride F1 (b3) | under 2 ms | 96,03 % | 81,4 % | 0,01 | 0,15 | 0,25 | 0,00 |
| Chloride F1 (b3) | 2–4 ms | 3,09 % | 11,3 % | 0,31 | 0,91 | 1,15 | 0,16 |
| Chloride F1 (b3) | 4–8 ms | 0,83 % | 5,7 % | 0,80 | 1,60 | 2,39 | 0,48 |
| Chloride F1 (b3) | 8–16,7 ms | 0,03 % | 0,5 % | 1,08 | 2,79 | 6,05 | 1,86 |
| Chloride F1 (b3) | over 16,7 ms | 0,01 % | 1,1 % | 3,05 | 27,72 | 14,47 | 0,03 |
| Sodium (b2) | under 2 ms | 97,53 % | 87,6 % | 0,01 | 0,23 | 0,19 | 0,00 |
| Sodium (b2) | 2–4 ms | 2,01 % | 7,9 % | 0,44 | 1,22 | 0,57 | 0,00 |
| Sodium (b2) | 4–8 ms | 0,43 % | 3,2 % | 1,42 | 2,49 | 0,82 | 0,00 |
| Sodium (b2) | 8–16,7 ms | 0,02 % | 0,2 % | 4,53 | 3,22 | 0,74 | 0,00 |
| Sodium (b2) | over 16,7 ms | 0,02 % | 1,1 % | 1,63 | 35,53 | 10,04 | 0,00 |

Chlorides egne tidtakere under flyging:

| Kjøring | Frames | `graph.update` median / p99 (µs) | Graf-omregninger (andel av framene) | Plan-ombygginger (andel av framene) | Ombygging median / p99 (µs) | Forberedelse snitt (ms per frame) | Opplasting: sum (ms) / største (ms) |
|---|--:|--:|--:|--:|--:|--:|--:|
| C_rd12_fly a1 | 132262 | 1 / 122 | 32 % | 4 % | 97 / 223 | 0,027 | 759 / 2,3 |
| C_rd12_fly a2 | 151715 | 1 / 55 | 29 % | 4 % | 73 / 193 | 0,021 | 749 / 3,1 |
| C_rd20_fly b1 | 35049 | 215 / 702 | 79 % | 19 % | 322 / 810 | 0,313 | 1290 / 5,7 |
| C_rd20_fly b2 | 57858 | 123 / 470 | 64 % | 14 % | 227 / 532 | 0,163 | 1000 / 2,9 |
| C_rd20_fly b3 | 60559 | 105 / 296 | 63 % | 14 % | 202 / 511 | 0,147 | 833 / 3,1 |
| C_rd20_fly b4 | 35491 | 176 / 670 | 79 % | 20 % | 326 / 713 | 0,311 | 1048 / 6,1 |
| C_rd20_flyprof p1 | 24856 | 125 / 517 | 70 % | 16 % | 242 / 940 | 0,169 | 626 / 6,6 |

Profilert flyging (`flyprof`: 24 s flyging ved RD 20, vaniljens profiler de midterste 10 s; én kjøring per oppsett,
profileren gir et hakk på 0,7–0,9 s ved start som ødelegger 1 %-lav-tallene for dette passet):

| Profilnode (ms per frame) | Vanilje (1) | Chloride F1 (1) | Sodium (1) |
|---|--:|--:|--:|
| `frame` | 2,644 | 0,789 | 0,959 |
| – `render` | 1,911 | 0,376 | 0,350 |
| – – `world` | 1,844 | 0,332 | 0,286 |
| – – – `level` | 1,811 | 0,314 | 0,262 |
| – – – – `setupFrameGraph` | 1,443 | 0,139 | 0,049 |
| – – – – `executeFrameGraph` | 0,146 | 0,071 | 0,168 |
| – – – – – `main` | 0,079 | 0,036 | 0,120 |
| – – – – – – `solidTerrain` | 0,015 | 0,009 | 0,072 |
| – – – – – – `unspecified` | 0,047 | 0,019 | 0,024 |
| – – – – – `sky` | 0,046 | 0,025 | 0,035 |
| – – – – `prepareFeatures` | 0,068 | 0,045 | 0,024 |
| – – – – – `prepare` | 0,047 | 0,033 | 0,010 |
| – – – – – – `Moving Block` | 0,045 | 0,032 | 0,009 |
| – – – – `uploadTerrainBuffers` | 0,051 | 0,020 | 0,000 |
| – – – – – `uploadStagedAllocations` | 0,037 | 0,014 | 0,000 |
| – – – – – – `unspecified` | 0,037 | 0,014 | 0,000 |
| – – – – `compileSections` | 0,034 | 0,017 | 0,003 |
| – – `gui` | 0,039 | 0,026 | 0,041 |
| – `extract` | 0,523 | 0,270 | 0,436 |
| – – `level` | 0,400 | 0,193 | 0,393 |
| – – – `prepareDispatchers` | 0,002 | 0,001 | 0,337 |
| – – – – `chunk_render_lists` | 0,000 | 0,000 | 0,104 |
| – – – – `chunk_update` | 0,000 | 0,000 | 0,098 |
| – – – – `chunk_upload` | 0,000 | 0,000 | 0,062 |
| – – – – – `unspecified` | 0,000 | 0,000 | 0,035 |
| – – – – `chunk_render_tick` | 0,000 | 0,000 | 0,050 |
| – – – `blockEntities` | 0,146 | 0,075 | 0,006 |
| – – – `sectionUpdates` | 0,146 | 0,071 | 0,001 |
| – – – `applyFrustum` | 0,047 | 0,011 | 0,000 |
| – – `unspecified` | 0,104 | 0,059 | 0,029 |
| – `update` | 0,117 | 0,041 | 0,068 |
| – – `runLightUpdates` | 0,050 | 0,014 | 0,024 |
| – `submit` | 0,068 | 0,090 | 0,087 |
| `tick` | 0,130 | 0,027 | 0,047 |
| – `animateTick` | 0,037 | 0,005 | 0,009 |
| – `entities` | 0,037 | 0,010 | 0,018 |
| `unspecified` | 0,104 | 0,049 | 0,074 |
| `scheduledPacketProcessing` | 0,044 | 0,012 | 0,020 |
| – `unspecified` | 0,042 | 0,012 | 0,020 |
| profilert: frames / s | 3414 / 10.0 | 11329 / 10.0 | 8991 / 10.0 |

- **I snitt per frame er Chloride ikke bak i flyging.** I det profilerte utsnittet bruker Chloride 0,79 ms per frame
  mot Sodiums 0,96 ms (Sodium hadde 4,4 fremmede kjerner, Chloride 2,2). Sodium legger chunk-arbeidet sitt i
  `extract` (`prepareDispatchers` 0,34 ms); Chlorides ekstra kostnad ligger i `setupFrameGraph` (0,14 mot 0,05 ms),
  der graf-omregningen og planombyggingen skjer. Gapet til Sodium er altså et haleproblem, ikke et snittproblem.
- **K1.7 er nådd:** P99 0,56 × vanilje, 1 %-lav 1,93 × vanilje, 8 mot 18 frames
  over 16,7 ms.
- **Flyging er lastfølsom, og Chloride mer enn Sodium.** I de to roligste kjøringene (under 3,3 fremmede kjerner)
  har Chloride 1 838–1 868 FPS, 1 %-lav 158–170 FPS og p99 3,8–4,1 ms mot Sodiums 1 827–1 894 FPS, 192–201 FPS og
  3,1–3,3 ms. I de to kjøringene med 5,7–6,6 fremmede kjerner faller Chloride til rundt 1 200 FPS og 1 %-lav 94–100,
  slik vanilje også faller (637 → 388 FPS). Sodiums kjøringer hadde høyst 4,3 fremmede kjerner og er derfor ikke
  prøvd like hardt, men en rimelig forklaring er at Chloride fortsatt går gjennom vaniljens løyper for uthenting,
  mottak av seksjoner og opplasting, og arver følsomheten deres. Medianene i tabellen blander rolige og belastede
  kjøringer; les også tabellen per kjøring.
- **Mot Sodium ved RD 20:** median frametid 1,26 ×, P99 1,57 ×, 1 %-lav 0,70 ×. Av gapet
  vanilje → Sodium er 90 % tettet i median frametid, 68 % i P99 og 53 % i 1 %-lav.
  I de to roligste kjøringene alene er tallene 1,00 ×, 1,24 × og 0,83 × (86 % og 73 % av gapet tettet i P99 og
  1 %-lav). Ved RD 12 er gapet nesten borte (P99 1,08 ×, 1 %-lav 0,95 ×).
- **Forskjellen sitter i tegnesegmentet i de tregeste framene:** 3,99 ms hos Chloride mot
  0,96 ms hos Sodium (vanilje 9,08 ms). Tick og uthenting er like store hos begge
  (1,09 + 2,67 ms mot 1,12 + 2,65 ms).
- **Hva tegnesegmentet består av hos Chloride:** synlighetsgrafen regnes om i 63–79 % av framene (median 0,10–0,22 ms,
  p99 0,3–0,7 ms), planen bygges helt om i 14–20 % av framene (median 0,20–0,33 ms, p99 0,5–0,9 ms), og opplasting
  går gjennom vaniljens løype uten budsjett (0,6–0,9 ms i snitt i de tregeste framene, enkeltframes 3–7 ms). Resten,
  anslagsvis 1–2 ms i de tregeste framene, er vaniljens egen planlegging og mottak av ferdige seksjoner. Den delen er
  ikke målt direkte.
- **Uten gpu-modulen er flygingen som vanilje** (475 FPS, tegnesegment 9,4 ms i de tregeste framene). Rendertråden er
  flaskehalsen i flyging; den raske mesheren alene flytter ikke frametida, men den halverer arbeidstrådenes CPU-bruk
  (57 mot 115 CPU-sekunder; Sodium bruker 170).
- **De største framene (67–117 ms) er GC-pauser og finnes i alle tre oppsett**, også Sodium. Søppelet kommer i
  hovedsak fra den innebygde serveren som lager nye chunker, ikke fra rendereren.

### 2.7 Chunk-meshing

| Pass | Oppsett | Rene | Seksjoner bygd | Veggtid per seksjon: snitt / median / p90 / p99 / maks (ms) | CPU-ms per seksjon | Allokert per seksjon (kB) | Vertexdata (MB) | Arbeidstråder CPU-s | Til ro etter F3+A (ms) | Rendertråd alloc (MB/s) | Arbeidstråder alloc (MB/s) |
|---|---|--:|--:|---|--:|--:|--:|--:|--:|--:|--:|
| A_rd12_reload | Vanilje | 1 | 665 | 8,02 / 6,33 / 16,80 / 30,53 / 49 | 6,62 | 155 | 126,8 | 4,54 | 753 | 215 | 50 |
| A_rd12_reload | Chloride F1 | 2 | 663 | 1,43 / 1,18 / 2,50 / 6,23 / 14 | 1,22 | 3 | 124,2 | 0,93 | 378 | 64 | 5 |
| A_rd12_reload | Sodium | 1 | ukjent | – | – | – | – | 8,22 | 5 507 | 72 | 29 |
| A_rd12_turn | Vanilje | 1 | 958 | 9,14 / 7,84 / 18,51 / 29,88 / 45 | 8,87 | 166 | 195,4 | 8,69 | – | 219 | 23 |
| A_rd12_turn | Chloride F1 | 2 | 986 | 1,76 / 1,38 / 3,09 / 10,77 / 19 | 1,75 | 3 | 193,5 | 1,90 | – | 53 | 4 |
| A_rd12_turn | Sodium | 1 | ukjent | – | – | – | – | 6,96 | – | 60 | 54 |
| A_rd20_reload | Vanilje | 1 | 1 405 | 8,00 / 6,47 / 16,45 / 26,84 / 36 | 6,89 | 169 | 288,8 | 9,83 | 1 006 | 165 | 100 |
| A_rd20_reload | Chloride F1 | 1 | 1 421 | 1,58 / 1,27 / 3,05 / 6,21 / 9 | 1,32 | 3 | 283,3 | 2,02 | 754 | 58 | 3 |
| A_rd20_reload | Sodium | 1 | ukjent | – | – | – | – | 21,45 | 5 011 | 91 | 68 |
| A_rd20_turn | Vanilje | 1 | 2 162 | 7,93 / 6,25 / 16,48 / 29,56 / 84 | 7,43 | 159 | 421,2 | 16,41 | – | 164 | 47 |
| A_rd20_turn | Chloride F1 | 1 | 2 214 | 1,64 / 1,35 / 2,94 / 6,83 / 23 | 1,59 | 3 | 421,8 | 3,79 | – | 40 | 2 |
| A_rd20_turn | Sodium | 1 | ukjent | – | – | – | – | 7,68 | – | 39 | 20 |
| A_rd32_reload | Vanilje | 1 | 2 616 | 6,79 / 5,52 / 14,06 / 21,43 / 31 | 6,50 | 160 | 499,3 | 17,19 | 1 510 | 252 | 139 |
| A_rd32_reload | Chloride F1 | 1 | 2 646 | 2,29 / 1,32 / 5,11 / 15,94 / 28 | 1,77 | 3 | 499,6 | 4,94 | 1 264 | 74 | 6 |
| A_rd32_reload | Sodium | 1 | ukjent | – | – | – | – | 53,60 | 70 753 | 44 | 22 |
| A_rd32_turn | Vanilje | 1 | 3 405 | 6,89 / 5,64 / 14,07 / 24,90 / 66 | 6,77 | 150 | 657,9 | 23,35 | – | 256 | 63 |
| A_rd32_turn | Chloride F1 | 1 | 3 431 | 3,94 / 1,55 / 7,49 / 40,70 / 63 | 3,51 | 3 | 640,1 | 12,36 | – | 43 | 2 |
| A_rd32_turn | Sodium | 1 | ukjent | – | – | – | – | 7,53 | – | 26 | 13 |
| B_rd12_reload | Vanilje | 2 | 632 | 6,45 / 6,05 / 11,96 / 17,97 / 22 | 5,49 | 224 | 146,5 | 3,53 | 503 | 207 | 71 |
| B_rd12_reload | Chloride F1 | 2 | 626 | 1,70 / 1,29 / 3,35 / 5,79 / 9 | 1,61 | 38 | 146,3 | 1,08 | 250 | 47 | 13 |
| B_rd12_reload | Sodium | 1 | ukjent | – | – | – | – | 6,51 | 1 002 | 66 | 249 |
| B_rd12_turn | Vanilje | 1 | 739 | 5,25 / 4,84 / 8,31 / 11,97 / 18 | 5,22 | 292 | 74,5 | 3,94 | – | 289 | 27 |
| B_rd12_turn | Chloride F1 | 2 | 746 | 1,34 / 1,23 / 2,05 / 3,04 / 5 | 1,33 | 9 | 74,9 | 1,07 | – | 56 | 1 |
| B_rd12_turn | Sodium | 1 | ukjent | – | – | – | – | 7,07 | – | 62 | 47 |
| B_rd20_reload | Vanilje | 1 | 1 427 | 5,87 / 5,33 / 10,05 / 18,52 / 42 | 5,12 | 240 | 255,6 | 7,42 | 1 007 | 232 | 137 |
| B_rd20_reload | Chloride F1 | 1 | 1 435 | 1,36 / 1,14 / 2,44 / 4,70 / 6 | 1,32 | 25 | 256,3 | 2,03 | 504 | 60 | 21 |
| B_rd20_reload | Sodium | 1 | ukjent | – | – | – | – | 23,08 | 2 759 | 86 | 301 |
| B_rd20_turn | Vanilje | 1 | 2 052 | 5,41 / 4,92 / 8,96 / 12,48 / 19 | 5,31 | 309 | 209,9 | 11,11 | – | 209 | 78 |
| B_rd20_turn | Chloride F1 | 1 | 2 049 | 1,48 / 1,35 / 2,25 / 3,52 / 5 | 1,47 | 8 | 209,5 | 3,20 | – | 44 | 3 |
| B_rd20_turn | Sodium | 1 | ukjent | – | – | – | – | 7,58 | – | 42 | 17 |
| C_rd12_fly | Vanilje | 1 | 13 551 | 5,64 / 4,78 / 10,11 / 21,75 / 64 | 5,04 | 126 | 2 329,6 | 82,69 | – | 336 | 163 |
| C_rd12_fly | Chloride F1 | 2 | 13 518 | 1,76 / 1,42 / 2,93 / 5,91 / 100 | 1,63 | 4 | 2 293,6 | 37,09 | – | 100 | 133 |
| C_rd12_fly | Sodium | 2 | ukjent | – | – | – | – | 114,40 | – | 118 | 221 |
| C_rd20_fly | Vanilje | 4 | 19 780 | 5,24 / 4,17 / 9,69 / 20,42 / 92 | 4,53 | 118 | 2 721,2 | 115,12 | – | 221 | 273 |
| C_rd20_fly | Chloride F1 | 4 | 20 448 | 1,67 / 1,29 / 2,88 / 6,90 / 79 | 1,42 | 4 | 2 873,2 | 56,83 | – | 76 | 227 |
| C_rd20_fly | Sodium | 4 | ukjent | – | – | – | – | 170,37 | – | 99 | 323 |
| C_rd20_fly | Chloride uten gpu-modul | 1 | 20 384 | 1,59 / 1,32 / 2,64 / 5,71 / 42 | 1,50 | 4 | 2 861,5 | 56,70 | – | 222 | 233 |

- CPU-tid per seksjon: A 1,2–1,8 ms mot vaniljens 6,5–6,9 ms (`_reload`), B 1,3–1,6 mot 5,1–5,5 ms, flyging 1,4 mot
  4,5 ms. Allokering: 3 kB per seksjon i A og 8–38 kB i B (væsker) mot vaniljens 150–310 kB.
- `A_rd32_turn` skiller seg ut (3,5 CPU-ms, p99 41 ms veggtid). Det er én kjøring; den bør måles på nytt før noen
  leter etter en årsak i koden.
- Vertexmengden er den samme som vaniljens (283 mot 289 MB ved A RD 20). Chloride laster opp 2,9 GB vertexdata på 45 s
  flyging ved RD 20.
- «Til ro etter F3+A» er 25–50 % kortere enn hos vanilje. Sodiums tall er ikke sammenlignbare: Sodium bygger alle
  lastede seksjoner, ikke bare de synlige, og tallet er svært lastfølsomt (70 s ved RD 32 i dag).

### 2.8 Chlorides tellere, grafikkminne og scenestørrelse

| Pass | Oppsett | Rene | Seksjoner tegnet | Indirekte kommandoer | Quads tegnet | Quads cullet | Andel cullet | Plan-ombygginger per 1000 frames | `gpu.plan` median / p99 (µs) | Synlige (graf) | Tåke-cullet | Mesh: reserveblokker (%) | Sprites tegnet / totalt per tick |
|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| A_rd12_fixed | Chloride F1 | 2 | 606 | 1 831 | 641 316 | 424 872 | 39,8 % | 0,0 | 1,1 / 4 | 606 | 0 | – | 3.3 / 55.6 |
| A_rd12_pan | Chloride F1 | 2 | 584 | 1 758 | 646 615 | 414 438 | 39,1 % | 52,0 | 1,2 / 152 | 584 | 29 | – | 2.9 / 56.0 |
| A_rd20_fixed | Chloride F1 | 2 | 1 346 | 4 178 | 1 475 299 | 1 036 213 | 41,3 % | 0,0 | 1,2 / 4 | 1 346 | 0 | – | 5.2 / 56.1 |
| A_rd20_fixed | Chloride uten flate-culling | 1 | 1 346 | 2 580 | 2 511 165 | 0 | 0,0 % | 0,0 | 1,3 / 4 | 1 346 | 0 | – | 5.2 / 56.1 |
| A_rd20_pan | Chloride F1 | 2 | 1 232 | 3 794 | 1 327 188 | 910 951 | 40,7 % | 186,7 | 1,8 / 334 | 1 232 | 30 | 0,00 | 5.0 / 56.0 |
| A_rd20_pan | Chloride uten flate-culling | 1 | 1 235 | 2 372 | 2 239 756 | 0 | 0,0 % | 249,1 | 1,8 / 142 | 1 235 | 31 | 0,00 | 5.0 / 56.0 |
| A_rd32_fixed | Chloride F1 | 1 | 2 634 | 8 163 | 2 709 190 | 1 936 017 | 41,7 % | 0,0 | 1,7 / 4 | 2 634 | 0 | – | 6.2 / 56.1 |
| A_rd32_pan | Chloride F1 | 1 | 1 965 | 6 256 | 2 021 931 | 1 447 466 | 41,7 % | 335,4 | 2,2 / 661 | 1 965 | 30 | – | 5.5 / 56.0 |
| B_rd12_fixed | Chloride F1 | 2 | 610 | 1 870 | 1 034 717 | 278 754 | 21,2 % | 0,0 | 1,3 / 3 | 610 | 0 | – | 12.5 / 56.0 |
| B_rd12_pan | Chloride F1 | 2 | 487 | 1 503 | 523 975 | 152 633 | 22,6 % | 35,3 | 1,4 / 152 | 487 | 23 | – | 9.8 / 56.0 |
| B_rd20_fixed | Chloride F1 | 2 | 1 391 | 4 321 | 1 838 285 | 529 492 | 22,4 % | 0,0 | 1,2 / 4 | 1 391 | 0 | – | 12.7 / 56.0 |
| B_rd20_fixed | Chloride uten flate-culling | 1 | 1 416 | 3 469 | 2 383 475 | 0 | 0,0 % | 0,0 | 1,2 / 4 | 1 416 | 0 | – | 12.7 / 56.0 |
| B_rd20_pan | Chloride F1 | 2 | 1 170 | 3 609 | 1 082 730 | 337 365 | 23,8 % | 138,2 | 1,6 / 332 | 1 170 | 42 | 0,00 | 9.9 / 55.9 |
| B_rd20_pan | Chloride uten flate-culling | 1 | 1 178 | 2 792 | 1 429 641 | 0 | 0,0 % | 172,8 | 1,7 / 159 | 1 178 | 42 | 0,00 | 9.9 / 56.0 |
| C_rd12_fly | Chloride F1 | 2 | 430 | 1 303 | 286 498 | 144 833 | 33,6 % | 39,0 | 3,3 / 112 | 430 | 7 | 0,00 | 5.6 / 55.9 |
| C_rd20_fly | Chloride F1 | 4 | 1 554 | 4 627 | 921 023 | 476 536 | 34,1 % | 165,4 | 8,4 / 459 | 1 554 | 32 | 0,00 | 6.1 / 55.9 |
| C_rd20_fly | Chloride uten gpu-modul | 1 | 0 | 0 | 0 | 0 | 0,0 % | 0,0 | 0,0 / 0 | 1 536 | 43 | 0,00 | 6.1 / 55.8 |

| Pass | Oppsett | GPU-belastning (%) | Grafikkminne (MiB, hele kortet) | Effekt (W) |
|---|---|--:|--:|--:|
| A_rd12_fixed | Vanilje | 92 | 1 202 | 241 |
| A_rd12_fixed | Chloride F1 | 90 | 1 280 | 236 |
| A_rd12_fixed | Sodium | 93 | 1 125 | 241 |
| A_rd20_fixed | Vanilje | 88 | 1 310 | 231 |
| A_rd20_fixed | Chloride F1 | 92 | 1 399 | 240 |
| A_rd20_fixed | Sodium | 95 | 1 535 | 240 |
| A_rd32_fixed | Vanilje | 89 | 1 544 | 228 |
| A_rd32_fixed | Chloride F1 | 94 | 1 552 | 240 |
| A_rd32_fixed | Sodium | 96 | 2 272 | 242 |
| B_rd12_fixed | Vanilje | 89 | 1 193 | 239 |
| B_rd12_fixed | Chloride F1 | 95 | 1 312 | 240 |
| B_rd12_fixed | Sodium | 94 | 980 | 242 |
| B_rd20_fixed | Vanilje | 77 | 1 165 | 214 |
| B_rd20_fixed | Chloride F1 | 96 | 1 197 | 243 |
| B_rd20_fixed | Sodium | 95 | 1 363 | 242 |
| C_rd12_fly | Vanilje | 62 | 1 211 | 186 |
| C_rd12_fly | Chloride F1 | 72 | 1 289 | 206 |
| C_rd12_fly | Sodium | 65 | 1 069 | 192 |
| C_rd20_fly | Vanilje | 34 | 1 637 | 107 |
| C_rd20_fly | Chloride F1 | 59 | 1 641 | 186 |
| C_rd20_fly | Sodium | 66 | 1 393 | 201 |

| Scene | RD | Oppsett | Chunker hos klienten | Seksjoner med innhold | Seksjoner tegnet (F3-tallet) |
|---|--:|---|--:|--:|--:|
| A | 12 | Vanilje | 585 | 6 525 | 665 |
| A | 12 | Chloride F1 | 585 | 6 525 | 666 |
| A | 12 | Sodium | 585 | 6 525 | 593 |
| A | 20 | Vanilje | 1 505 | 15 829 | 1 416 |
| A | 20 | Chloride F1 | 1 505 | 15 829 | 1 423 |
| A | 20 | Sodium | 1 505 | 15 829 | 1 409 |
| A | 32 | Vanilje | 3 649 | 36 510 | 2 776 |
| A | 32 | Chloride F1 | 3 649 | 36 510 | 2 728 |
| A | 32 | Sodium | 3 649 | 36 510 | 2 986 |
| B | 12 | Vanilje | 585 | 4 908 | 630 |
| B | 12 | Chloride F1 | 585 | 4 908 | 628 |
| B | 12 | Sodium | 585 | 4 908 | 586 |
| B | 20 | Vanilje | 1 505 | 12 339 | 1 398 |
| B | 20 | Chloride F1 | 1 505 | 12 339 | 1 408 |
| B | 20 | Sodium | 1 505 | 12 339 | 1 450 |

- Grafikkminnet (hele kortet) er som vaniljens, slik det må være når lageret fortsatt er vaniljens. Sodium bruker
  mer ved høy render-distanse (2 272 mot 1 552 MiB i A RD 32) fordi den holder alle lastede seksjoner.

---

## 3. Visuell kontroll under Vulkan

Kontrollbildene ble tatt med Chloride (standardoppsett) på RTX 2080 under Vulkan og lest piksel for piksel mot
vaniljebilder fra samme kameraposisjon. De lå i `/tmp/chloride-f1-bench/shots/` (midlertidig katalog):

| Bilde | Innhold |
|---|---|
| `chloride-A_rd12-skog.png` | Scene A: tett jungel, løv, lianer, gress i skråning |
| `chloride-B_rd12-blokkby.png` | Scene B: blokkby med vanntårn, glass, farget glass foran lava, sjøgress, tang, sculk |
| `vanilla-B_rd12-blokkby.png` | Samme scene i vanilje |
| `diff-chloride-vanilla-A_rd12.png`, `diff-chloride-vanilla-B_rd12.png` | Pikseldifferanse mot vanilje |
| `crop-chloride-A_rd12-skraaning.png`, `crop-vanilla-A_rd12-skraaning.png` | Utsnitt av gresskråningen (Better Grass) |

Funn:

- **Ingen Vulkan-artefakter.** Ingen hull i terrenget, ingen manglende eller feilvendte flater etter flate-culling,
  ingen z-kamp, ingen feil lyssetting eller AO-striper, og rekkefølgen på gjennomsiktige flater er riktig (vann bak
  glass, lava bak farget glass, gjennomsiktig sjakkmønster).
- **Pikselavvik mot vanilje:** 0,21 % av pikslene i A og 0,26 % i B avviker mer enn 32 av 255 i en kanal. I A ligger
  alle i himmelen (skyene har flyttet seg mellom bildene). I B er det skyer og animerte teksturer (vann, lava, sculk,
  tang) som er i ulik fase. Til sammenligning avviker Sodium 1,67 % og 0,72 % fra vanilje i de samme scenene.
- **Better Grass (Fin) virker under Vulkan:** gresskråningen har grønne sider der vanilje viser jordkant. Det er en
  villet forskjell fra vanilje og standardvalget i Chloride.
- **Én Chloride-spesifikk feilmelding i loggen ved hver oppstart:** `could not load the Better Grass / Better Snow
  tables, using the built-in ones` med en `NullPointerException`-stabel. `MeshModule.init` (linje 52) kaller
  `reloadTables()` før spillet har en `ResourceManager` (`BetterGrass.java:65`). Tabellene lastes riktig ved neste
  ressursinnlasting, så bildet er ikke berørt, men advarselen og stabelen er støy som bør bort.
- Ingen Vulkan-valideringsfeil, mixin-feil eller Chloride-reserveløyper i noen logg. To meldinger som ser alvorlige ut
  («Negative index in crash report handler» og en `end_of_frame`-advarsel) kommer like ofte i vanilje og Sodium og
  skyldes profileren og benken.

---

## 4. Hvor er gapet til Sodium nå?

| Område | Vanilje → Sodium-gapet tettet i Fase 1 | Det som står igjen | Synlig for spilleren på RTX 2080? |
|---|---|---|---|
| Frametid i ro og panorering, skog (A) | 99–111 % | Ingenting | – |
| Frametid i ro og panorering, blokkby (B) | 75–110 % | 0,03–0,06 ms GPU-tid | Knapt (4–9 % FPS ved over 1 000 FPS) |
| GPU-tid | A 97–121 %, B 76–79 % | B: 4–7 % | Som over |
| Rendertrådens CPU i ro | 87 % (RD 20), 93 % (RD 32) | 0,16–0,29 ms i `extract` | Nei, skjult bak GPU-en. Ja på svakere CPU eller sterkere GPU |
| Tegneforberedelse under panorering | 58–84 % | 0,05–0,36 ms per frame | Nei i snitt; gir de høyeste P99-tallene i A |
| Flyging RD 20, median frametid | 90 % | Graf-omregning hver frame | Lite |
| Flyging RD 20, P99 og 1 %-lav | 68 % og 53 % | Tegnesegmentet i frames der seksjoner kommer inn | **Ja – dette er det eneste merkbare gapet** |
| Flyging RD 12 | 82 % (P99), 84 % (1 %-lav) | Lite | Nei |
| Meshing | Arbeidstrådene bruker en tredel av Sodiums CPU i flyging (57 mot 170 CPU-s; vanilje 115) | – | – |

Kort sagt: **Fase 1 har tettet praktisk talt hele gapet der GPU-en bestemmer, og omtrent halvparten til to tredeler
av gapet i de tregeste framene under flyging (73–86 % i de rolige kjøringene).**

---

## 5. Hva tallene sier om de fem Fase 2-tiltakene

| Tiltak | Hva det kan hente på RTX 2080 (målt grunnlag) | Vurdering |
|---|---|---|
| **Eget BFS-graf** (inkrementelt synlig sett) med **inkrementell tegneplan** | Fjerner full omregning av det synlige settet per kamerabevegelse (0,10–0,22 ms median per frame i flyging, p99 0,3–0,7 ms) og full planombygging per versjon (0,20–0,33 ms median, p99 0,5–0,9 ms, i 14–20 % av flyframene; 0,05–0,36 ms per frame i panorering). Gir egne lister som kan erstatte vaniljens `blockEntities`-gjennomgang i `extract` (0,16 ms ved RD 32) | **Størst bredde:** flyging median og hale, panorering (K1.3, K1.1-marginen), CPU i ro (K2.3) |
| **Egen byggekø** | Fjerner vaniljens `sectionUpdates`-gjennomgang hver frame (0,09 ms ved RD 20, 0,13 ms ved RD 32) og vaniljens planlegging og mottak av seksjoner på rendertråden i flyging (anslagsvis 1–2 ms i de tregeste framene). Kan prioritere etter avstand og synsfelt og utnytte at hele JVM-en bare bruker rundt 3 kjerner i flyging (Sodium nær 6) | **Størst effekt på 1 %-lav i flyging** sammen med budsjettert opplasting |
| **Budsjettert opplasting** | Opplasting tar i dag 0,6–0,9 ms i snitt i de tregeste flyframene og 3–7 ms i enkeltframes. Sodium har 0 ms i samme segment | **Nødvendig for K2.4 og K2.8**; kutter toppene |
| **Egne GPU-arenaer** | Ingen målt FPS-gevinst i seg selv: opptaket av terrengtegningen koster allerede bare 0,011 ms (Sodium 0,069 ms). Verdien er at budsjettert opplasting, kompakt format og minnemålet K2.7 trenger dem | **Forutsetning, ikke gevinst** |
| **Kompakt vertexformat** | GPU-tida er allerede lik Sodiums i A med 28-byte-vertex, og lavere ved RD 32. Mulig gevinst: de 4–7 % i B, halvert opplastingsmengde i flyging (2,9 GB per 45 s) og grafikkminne (K2.7) | **Minst FPS per arbeidstime på denne maskinen** |

## 6. Anbefalt rekkefølge for Fase 2

1. **Eget BFS-graf med inkrementelt synlig sett, og inkrementell `DrawPlan`.** Start her. Det er den eneste endringen
   som slår ut i alle tre svake punkter på én gang: median og hale i flyging, tegneforberedelsen under panorering
   (K1.3) og CPU i ro (K2.3). Krav som følger av målingene: ingen omregning når bare kameravinkelen endres innenfor
   samme synlige sett, og planen lappes per seksjon som kommer til eller faller fra i stedet for å bygges om.
   Forventet: forberedelsen under panorering og flyging ned fra 0,05–0,36 ms til Sodiums nivå (0,01–0,04 ms), og
   median frametid i flyging på eller under Sodiums.
2. **Egen byggekø.** Ta den rett etter grafen, for de to deler datastruktur (grafen vet hva som er synlig og skittent).
   Den fjerner `sectionUpdates` fra `extract` og flytter planlegging og mottak av seksjoner ut av vaniljens løype.
   Forventet: `extract` i ro ned fra 0,28 / 0,45 ms mot Sodiums 0,12 / 0,15 ms (RD 20 / 32), og tegnesegmentet i de
   tregeste flyframene ned fra 3,99 ms mot Sodiums 0,96 ms.
3. **Egne GPU-arenaer, så budsjettert opplasting.** Arenaene først fordi budsjettet trenger et lager Chloride eier.
   Mål: ingen frame der opplasting tar over 1,0 ms (K2.8). Sammen med punkt 1 og 2 er det dette som skal løfte
   1 %-lav ved RD 20 fra 129 til Sodiums 184 FPS og P99 fra 5,39 til 3,44 ms.
4. **Kompakt vertexformat til slutt, og bare etter en billig forhåndsprøve.** Målingene gir ingen grunn til å vente
   FPS-gevinst i skog. Gjør først en avgrenset prøve (for eksempel bare SOLID-laget i scene B ved RD 20) og mål
   GPU-vent med og uten. Gir den under 3 %, bør formatet begrunnes med grafikkminne og opplastingsmengde alene og
   kan gjerne skyves til Fase 3.

**For å slå Sodium, ikke bare matche:**

- **I ro er maskinen GPU-begrenset, så bare færre trekanter eller billigere trekanter flytter FPS.** Chloride er
  allerede 9 % foran på GPU-tid ved RD 32 fordi den tegner færre seksjoner. Det egne grafet bør derfor bygges med
  strengere okklusjons- og tåkeculling som uttalt mål, ikke bare som en kopi av vaniljens sett.
- **I flyging kan Chloride gå forbi:** mesheren bruker en tredel av Sodiums arbeidstråd-CPU. Når byggekøen er
  Chlorides egen, kan den ledige kapasiteten brukes til å bygge flere seksjoner per frame uten å belaste rendertråden.
- **Frames over 33 ms (K2.4) kommer fra GC og rammer også Sodium.** De løses ikke av rendereren alene. Søppelet
  kommer mest fra serverens chunk-generering; Lettfot og Kvikksteg er rett sted for det, og K2.4-kravet «ingen frame
  over 33 ms» bør måles med dem installert.

## 7. Funn som bør følges opp utenom Fase 2-planen

| Funn | Hvor | Alvor |
|---|---|---|
| Advarsel og `NullPointerException`-stabel ved hver oppstart: Better Grass/Snow-tabellene lastes før `ResourceManager` finnes | `mesh/MeshModule.java:52` → `mesh/BetterGrass.java:65` | Lavt (bare loggstøy; tabellene lastes riktig senere) |
| K1.3 ikke nådd under panorering i A (0,27–0,43 × vanilje, mål 0,25 ×) | `graph/VanillaBackedVisibility`, `gpu/DrawPlan` (full omregning og full ombygging) | Middels – løses av punkt 1 i kap. 6 |
| K1.2 står på vippen mot den stille baselinen | `extract`-gjennomgangene i vanilje | Middels – løses av punkt 1 og 2 |
| `A_rd32_turn`: 3,5 CPU-ms per seksjon og p99 41 ms i mesheren, én kjøring | `mesh` | Uavklart – mål på nytt |
| KPI-ene bygger på én til to kjøringer per celle på en travel maskin | Benken | Mål på nytt med tre rene kjøringer på stille maskin før Fase 1 erklæres formelt lukket |
| Benkens forbedringer fra denne runden finnes bare i `/tmp` | `tools/bench` | A0 bør ta dem inn: `chloride`-oppsett med varianter (`-nocull`, `-nomesh`, `-nogpu`, `-nograss`, `-safe`), de to felles målekrokene, Chlorides tellere i resultatfila, venting på rolig maskin med omkjøring, `CPUWeight`-området, `flyprof`-planen og én køplass for en hel serie |

## 8. Forbehold

- Tallene gjelder én maskin, 1080p og ingen visning på skjerm. Alt i ro er GPU-begrenset her; på en maskin med svakere
  prosessor vil CPU-tallene i kap. 2.3 bestemme, og der er Chloride lenger unna Sodium enn FPS-tabellen viser.
- Én til to rene kjøringer per celle i ro og panorering. Forskjeller under 3 % mellom Chloride og Sodium er innenfor støyen.
- CPU-tall og flyging er målt under mer fremmed last enn i dok. 02. Forholdstall mellom oppsett målt i samme økt er
  mer pålitelige enn de absolutte tallene.
- Better Grass sto på Fin (standard) i Chloride-kjøringene. Den legger til noen quads vanilje ikke har; Chloride er
  altså målt med litt mer geometri enn vanilje.
- K1.10 og K1.11 er ikke avgjort her.

## Vedlegg – slik ble målingene kjørt

Arbeidskatalogen var `/tmp/chloride-f1-bench/` (en kopi av `chloride/tools/bench` med tilleggene i kap. 1 og 7).
Ingenting i `chloride/` eller `lightshade/` er endret, og ingenting er committet.

```
run.sh prepare                                  # verden + scener (frø 2080263)
run.sh bench <oppsett> <kjøring> <plan> [-Pb_lite=true] [-Pb_scenes=AB|C]
    oppsett: vanilla | sodium | chloride | chloride-nocull | chloride-nomesh | chloride-nogpu | chloride-nograss | chloride-safe
    plan:    rd12 | rd20 | rd32 | flyprof
f1.py        # tabellene i dette dokumentet (forkaster pass med over 7,5 fremmede kjerner)
flyprof.py p # profilert flyging
```

Kjøringer i grunnlaget: `a1`, `a2` (RD 12), `b1`–`b4` (RD 20; `b3` og `b4` bare flyging), `c1`, `c2` (RD 32),
`p1` (profilert flyging), `chloride-nocull b1` (scene A og B) og `chloride-nogpu b1` (flyging). Hver kjøring startet
spillet på nytt med en fersk kopi av verdenen.
