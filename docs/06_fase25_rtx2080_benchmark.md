# 06 – Fase 2.5B: målrettet RTX 2080 Vulkan-benchmark av Chloride Fase 2.5

**Chloride Fase 2.5 (`main` `405304a`) mot Sodium 0.9.3-beta.1 og vanilje Minecraft 26.3 – og mot Fase 1- og
Fase 2-jarene målt på nytt i samme økt.**

Målt 7. desember 2026 kl. 07.24–08.28 på referansemaskinen fra
[02_baseline_og_arkitektur.md](02_baseline_og_arkitektur.md) (RTX 2080, Vulkan, 1920×1080, hodeløst, uten lyd, gjennom
testkøen). Forrige runde er [05_fase2_rtx2080_benchmark.md](05_fase2_rtx2080_benchmark.md); KPI-ene (K2.x) er definert
i dok. 02 kap. 14. Dette er en **målrettet** runde: nøkkelcellene, de fem Fase 2.5-målene, K2.1–K2.9 og spørsmålet om
Chloride nå kan erstatte Sodium i pakkene. Det som ikke er målt på nytt (CPU/GPU-delingen i dybden, mesherens
fordeling, AI-stakken med G1) står i dok. 05 og er ikke gjentatt her.

## Kortversjon

Hver celle: **median FPS / 1 %-lav FPS / median frametid (ms) / p99 (ms)**, alt målt i denne økten. Forhold under 1
betyr at Fase 2.5 er raskere.

| Scene | RD | Pass | Vanilje | Chloride F1 | Chloride F2 | **Chloride F2.5** | Sodium 0.9.3-beta.1 | F2.5 ÷ Sodium (frametid) | F2.5 ÷ Sodium (p99) | F2.5 ÷ F2 (frametid) |
|---|--:|---|---|---|---|---|---|--:|--:|--:|
| A | 20 | i ro | 801 / 339 / 1,248 / 2,25 | 1 227 / 428 / 0,815 / 1,90 | 1 236 / 471 / 0,809 / 1,64 | **1 300 / 469 / 0,770 / 1,73** | 1 208 / 419 / 0,828 / 1,74 | 0,93 | 0,99 | 0,95 |
| A | 20 | panorering | 886 / 342 / 1,129 / 2,21 | 1 272 / 378 / 0,786 / 1,95 | 1 216 / 444 / 0,823 / 1,63 | **1 325 / 421 / 0,755 / 1,76** | 1 183 / 453 / 0,845 / 1,60 | 0,89 | 1,10 | 0,92 |
| A | 32 | i ro | – | – | 840 / 355 / 1,190 / 1,93 | **897 / 438 / 1,115 / 1,91** | 767 / 421 / 1,304 / 1,98 | 0,86 | 0,96 | 0,94 |
| A | 32 | panorering | – | – | 911 / 418 / 1,097 / 1,99 | **891 / 390 / 1,123 / 2,11** | 701 / 342 / 1,427 / 2,39 | 0,79 | 0,88 | 1,02 |
| B | 20 | i ro | 900 / 401 / 1,111 / 1,82 | 1 065 / 529 / 0,939 / 1,41 | 1 062 / 560 / 0,942 / 1,26 | **1 081 / 530 / 0,925 / 1,39** | 1 132 / 506 / 0,884 / 1,41 | 1,05 | 0,99 | 0,98 |
| B | 20 | panorering | 1 375 / 376 / 0,728 / 1,77 | 1 796 / 478 / 0,557 / 1,36 | 1 707 / 573 / 0,586 / 1,23 | **1 896 / 519 / 0,528 / 1,27** | 1 928 / 514 / 0,519 / 1,11 | 1,02 | 1,14 | 0,90 |
| C | 12 | flyging | – | – | – | **4 829 / 456 / 0,207 / 1,01** | 4 592 / 452 / 0,218 / 1,10 | 0,95 | 0,91 | – |
| C | 20 | flyging | 899 / 117 / 1,113 / 5,36 | 1 879 / 207 / 0,532 / 3,09 | 1 679 / 181 / 0,596 / 3,04 | **1 973 / 226 / 0,507 / 2,38** | 1 988 / 262 / 0,503 / 2,51 | 1,01 | 0,95 | 0,85 |

A ved RD 12 (2 003 FPS i ro, 1 971 under panorering) har ikke Sodium fra denne økten å stå mot; dok. 05 målte Sodium
til 1 938 og 1 898 der.

**De fem Fase 2.5-målene:**

| # | Mål | Målt | Status |
|--:|---|---|---|
| 1 | 11 %-fallet i median-FPS fra Fase 2 er borte; slå Fase 1, nærme seg/slå Sodium | Flyging RD 20: **1 973 FPS** mot Fase 2s 1 679 (+18 %), Fase 1s 1 879 (+5 %) og Sodiums 1 988 (−0,8 %), alt i samme økt. Panorering RD 20: +9 % (A) og +11 % (B) mot Fase 2, +4 % og +6 % mot Fase 1. Panorering A RD 32: 891 mot Fase 2s 911 (−2 %, én kjøring hver) | **Nådd** i flyging og ved RD 20. Ikke vist ved RD 32 panorering (likt med Fase 2) |
| 2 | `DrawPlan.prepare` i flyging ≤ 5 µs | Median **1,2–1,5 µs** ved RD 20 og 0,9 µs ved RD 12 (Fase 2 i samme økt: 32,9 µs; Fase 1: 4,1 µs). P99 34–39 µs (Fase 2: 148 µs) | **Nådd** |
| 3 | Opplasting (K2.8): ingen frames over 1,0 ms | Standard, RD 20: **1–23 frames over 1 ms** per flyging og 0–10 over 2 ms, største 1,1–3,4 ms. Smooth FPS: **6 over 1 ms**, 1 over 2 ms, største 2,04 ms. RD 12: 0. Fase 2 i samme økt: 42 over 1 ms | **Ikke nådd** ved RD 20 (bedre enn Fase 2, men ikke «ingen») |
| 4 | F3+A under Fase 1 (RD 20 < 505 ms, RD 32 < 784 ms); `sectionUpdates` ved RD 32 ~0,001–0,005 ms; 0 luftseksjoner | F3+A til ro: **3 253 ms ved RD 20 og 4 764 ms ved RD 32** (Fase 2 i samme økt: 756 og 1 518 ms). `sectionUpdates` ved RD 32: **0,006 ms** (Fase 2: 0,009 nå, 0,027 i dok. 05). Luftseksjoner bygd: 0–1 (Fase 2: 60–94) | **F3+A: ikke nådd – 3–4 ganger tregere enn Fase 2.** `sectionUpdates` og luftseksjoner: nådd |
| 5 | Bilde og logg: 0 hull, 0 artefakter, ≤ 0,001 % avvik i A uten Better Grass, 0 NPE/WARN/ERROR | Logg: 0 av alt i alle Chloride F2.5-kjøringene. Bilde: **én bit av en fjern trekrone mangler i A ved RD 20 etter at synsvidden er økt fra 12 til 20** (229 piksler, 0,011 %), i 3 av 3 bildekjøringer, også 25 s etter at alt står stille. Resten av avviket er fallende løv (partikler) | **Logg: nådd. Bilde: ikke nådd** (ett varig hull etter bytte av synsvidde) |

- **Median-FPS er hentet inn, og mer til.** I flyging ved RD 20 gir de tre flygingene 1 969, 1 973 og 1 988 FPS mot
  Sodiums 1 991 og 1 985. Fase 2-jaren målt i samme økt gir 1 679 og Fase 1-jaren 1 879. Årsaken er den tallene i
  dok. 05 pekte på: Fase 2.5 tegner 1 463 seksjoner per frame i flyging mot Fase 2s 1 739 og Fase 1s 1 557, og
  `DrawPlan.prepare` er nede på 1,2–1,5 µs.
- **I skogscenen (A) er Chloride nå foran Sodium:** 8 % flere FPS i ro og 12 % under panorering ved RD 20, 17 % og
  27 % ved RD 32 (median frametid 0,93 / 0,89 / 0,86 / 0,79 × Sodium).
- **I blokkbyen (B) er gapet under panorering tettet (1,02 × mot 1,13 × i dok. 05), men Chloride ligger fortsatt 5 %
  bak i ro** (1 081 mot 1 132 FPS; 1,046 × – akkurat innenfor K2.1-grensen på 1,05). Det er GPU-tid, som før.
- **Halen i flyging er bedre enn Sodiums i p99, men ikke i 1 %-lav med G1:** p99 2,38 mot 2,51 ms (0,95 ×), 1 %-lav
  226 mot 262 FPS (0,86 ×; målet er 0,90). **Med ZGC er K2.4 innenfor på alle tre punkter:** p99 0,93 ×, 1 %-lav
  0,94 ×, 0 frames over 33 ms, største frame 16,5 ms (Sodium 16,6 ms). Med hele AI-stakken og ZGC: 1 986 FPS, 1 %-lav
  249, p99 2,42 ms, største frame 15,3 ms. ZGC-tallene er én flyging per oppsett.
- **Chloride bruker rundt halve prosessoren til Sodium i bevegelse:** 2,8–3,1 JVM-kjerner i flyging ved RD 20 mot
  5,8, og 0,7–0,9 mot 1,6–1,8 under panorering.
- **Prisen for det nøyaktige kuttet er rendertråd-tid under panorering:** grafen regnes om i hver frame mens kameraet
  snur (60 µs i median ved RD 20, 97 µs ved RD 32), og forberedelsen er oppe i 0,073 ms per frame i A ved RD 20 mot
  Fase 2s 0,004 og Sodiums 0,009 (Fase 1: 0,145). På denne GPU-begrensede maskinen lønner byttet seg; på en
  CPU-begrenset maskin er det en kostnad Fase 2 ikke hadde.
- **To tilbakeganger i Fase 2.5 må rettes før Chloride settes inn i pakkene:** hullet etter bytte av synsvidde
  (kap. 3) og F3+A, som tar 3–4 ganger så lang tid som i Fase 2 (kap. 2.5). Årsaken er ikke funnet i denne runden for
  noen av dem.
- **Konklusjon (kap. 5):** ytelsen er der – Chloride F2.5 er på høyde med eller foran Sodium i 7 av 8 nøkkelceller på
  denne maskinen. Men F2.5 er **ikke klar til å erstatte Sodium i Eventyrverk, Steinverk og Allverk/Skyverk slik den
  står**, på grunn av de to tilbakegangene. Eget `TerrainStore` og kompakt format er ikke lenger en forutsetning for
  byttet, men er fortsatt neste steg for K2.2, K2.7, K2.8 og B-scenen.

---

## 1. Maskin, versjoner og metode

| | |
|---|---|
| GPU | NVIDIA GeForce RTX 2080, driver 610.43.02, Vulkan (`--graphicsBackend vulkan`, bare NVIDIA-ICD) |
| CPU / minne | Ryzen 7 2700X (8 kjerner / 16 tråder), 46 GB |
| Spill | Minecraft 26.3, Fabric Loader 0.19.5, Fabric API 0.164.0+26.3, JDK 25.0.4.1, `-Xms6G -Xmx6G`, G1 (standard); ZGC der det står |
| Oppsett | **Vanilje** = spillet + Fabric API · **Sodium** = 0.9.3-beta.1 · **Chloride F2.5** = `build/libs/chloride-0.1.0+26.3.jar` fra `405304a` (sha256 `320d5992…39eb`), standardinnstillinger: flate-culling på, Better Grass Fin, Smooth FPS av · **Chloride F2 (samme økt)** = jaren fra dok. 05 (`a5a4547`, sha256 `8d9f17e0…67b5`) · **Chloride F1 (samme økt)** = jaren fra dok. 04 (`4f65690`, sha256 `1a04e37b…1142`) |
| AI-stakken | Lettfot 2.0.0 (`claude-optimalisering`), Kvikksteg 2.0.0, Skarpblikk 1.1.0, Lyssnar 1.0.0 – jarene fra `eventyrverk-modpack/steinverk/dist/`, alle fire sammen |
| Bilde | 1920×1080 på egen Xvfb-skjerm, ingen synlige vinduer, lyd dempet, alle kjøringer gjennom `tools/testko/testko.sh` med `< /dev/null` |

Metoden er den fra dok. 02 kap. 2 og dok. 05 kap. 1, med samme benk (`tools/bench`, kopiert til
`/tmp/chloride-f25-bench/`): `chloridebench`-modden styrer kamera og pass, måler hver frame rundt `Minecraft.runTick`,
viser ikke bildet og holder én frame i lufta med et GPU-gjerde. Passene er `_fixed` (kamera i ro, 12 s), `_pan`
(20°/s, 18 s), `_sync`, `_profile` (vaniljens profiler), `_reload` (F3+A) og `C_rdNN_fly` (45 s flyging inn i nye
chunker med 30 blokker/s). Scenene er A (tett jungel), B (blokkby med glass, vann, lava) og C (flyging) i verdenen med
frø 2080263; verdenen er laget på nytt for denne økten med scene A låst til koordinatene fra dok. 04 og 05.

**Det leseren må kjenne til om denne runden:**

- **Stille maskin.** 89 pass, 0 forkastet (fremmed last > 4,0 kjerner); fremmed last median 0,10 kjerner, maks 0,57. Den andre køplassen ble holdt av en tom jobb under seriene (den sto ledig under den siste flygingen og hullkontrollen, men ingen andre jobber kjørte i køen da), og spillet kjørte
  med `CPUWeight=10000`. Ingen pass måtte kjøres om.
- **Maskinen var stillere enn i dok. 05** (fremmed last 0,1 kjerner mot 1,3 den gangen). Det flytter særlig
  flygetallene: vaniljens flyging ved RD 20 gir 899 FPS nå mot 693 i dok. 05, mens Sodiums tall i ro treffer dok. 05
  innenfor 1 % (1 208 mot 1 199 FPS i A ved RD 20). **Derfor er Fase 1- og Fase 2-jarene målt på nytt i denne økten**
  (de samme jarene som i dok. 04 og 05, kontrollert med sha256), og alle forholdstall her er regnet innenfor økten.
  Tallene fra dok. 05 står ved siden av som referanse, ikke som sammenligningsgrunnlag.
- **Antall kjøringer** (hver kjøring starter spillet på nytt med en fersk kopi av verdenen): Chloride F2.5 (`a1`, `b1`, `b2`, `b3`, `c1`), Sodium (`a1`, `b1`, `b2`, `c1`), Vanilje (`b1`), Chloride F1 (`b3`), Chloride F2 (`b3`, `c1`), samt kontrollkjøringene `chloride-smooth b3`, `chloride-zgc b3`, `chloride-stack-zgc b3` og `sodium-zgc b3`, pluss `shots` (`vanilla s1`, `chloride s1`, `chloride-nograss s1`).
- **Opplastingstida** måles som i dok. 05 rundt kallet på `uploadTerrainBuffersToGpu` i `LevelRenderer.render`,
  utenfor Chlorides egne kroker, likt for alle oppsett. Chlorides egen teller (`gpu.upload.over1ms`) står ved siden av.
- **«Til ro etter F3+A»** er tiden fra `allChanged()` til siste 250 ms-vindu der bakgrunnstrådene brukte minst 0,2
  kjerner (samme mål som i dok. 04 og 05, 250 ms oppløsning). I tillegg er det her regnet ut fra frame-filene når
  50 / 90 / 99 % av opplastingen etter F3+A var ferdig.
- **Sodium går ikke gjennom `SectionCompiler`**, så per-seksjon-tall for Sodium mangler, som før.

---

## 2. Resultater

### 2.1 Kamera i ro og rolig panorering

| Scene | RD | Pass | Vanilje (dok. 05) | Vanilje (nå) | F1 (dok. 05) | F1 (nå) | F2 (dok. 05) | F2 (nå) | **F2.5 (nå)** | Sodium (dok. 05) | Sodium (nå) | Rene F2.5 / Sodium | F2.5 ÷ Sodium nå (frametid) | F2.5 ÷ Sodium nå (p99) | 1 %-lav F2.5 ÷ Sodium | F2 ÷ Sodium i dok. 05 (frametid / p99) | F2.5 ÷ F2 nå (frametid) | F2.5 ÷ F1 nå (frametid) |
|---|--:|---|---|---|---|---|---|---|---|---|---|--:|--:|--:|--:|---|--:|--:|
| A | 12 | i ro | 1 395 / 365 / 0,717 / 1,67 | – | 1 924 / 390 / 0,520 / 1,44 | – | 1 945 / 375 / 0,514 / 1,56 | – | **2 003 / 390 / 0,499 / 1,52** | 1 938 / 483 / 0,516 / 1,38 | – | 1 / 0 | – | – | – | 1,00 / 1,13 | – | – |
| A | 12 | panorering | 1 461 / 464 / 0,685 / 1,51 | – | 1 921 / 508 / 0,520 / 1,29 | – | 1 883 / 511 / 0,531 / 1,43 | – | **1 971 / 538 / 0,507 / 1,35** | 1 898 / 528 / 0,527 / 1,17 | – | 1 / 0 | – | – | – | 1,01 / 1,22 | – | – |
| A | 20 | i ro | 786 / 318 / 1,272 / 2,39 | 801 / 339 / 1,248 / 2,25 | 1 228 / 388 / 0,815 / 2,02 | 1 227 / 428 / 0,815 / 1,90 | 1 219 / 425 / 0,820 / 1,82 | 1 236 / 471 / 0,809 / 1,64 | **1 300 / 469 / 0,770 / 1,73** | 1 199 / 385 / 0,834 / 1,82 | 1 208 / 419 / 0,828 / 1,74 | 2 / 2 | 0,93 | 0,99 | 1,12 | 0,98 / 1,00 | 0,95 | 0,94 |
| A | 20 | panorering | 874 / 308 / 1,144 / 2,42 | 886 / 342 / 1,129 / 2,21 | 1 264 / 429 / 0,791 / 1,82 | 1 272 / 378 / 0,786 / 1,95 | 1 217 / 412 / 0,822 / 1,81 | 1 216 / 444 / 0,823 / 1,63 | **1 325 / 421 / 0,755 / 1,76** | 1 184 / 400 / 0,844 / 1,77 | 1 183 / 453 / 0,845 / 1,60 | 2 / 2 | 0,89 | 1,10 | 0,93 | 0,97 / 1,02 | 0,92 | 0,96 |
| A | 32 | i ro | 495 / 222 / 2,021 / 3,44 | – | 804 / 327 / 1,244 / 2,48 | – | 777 / 277 / 1,286 / 2,40 | 840 / 355 / 1,190 / 1,93 | **897 / 438 / 1,115 / 1,91** | 760 / 374 / 1,317 / 1,92 | 767 / 421 / 1,304 / 1,98 | 1 / 1 | 0,86 | 0,96 | 1,04 | 0,98 / 1,25 | 0,94 | – |
| A | 32 | panorering | 617 / 226 / 1,621 / 2,96 | – | 943 / 349 / 1,061 / 2,27 | – | 874 / 406 / 1,144 / 1,96 | 911 / 418 / 1,097 / 1,99 | **891 / 390 / 1,123 / 2,11** | 687 / 339 / 1,456 / 2,34 | 701 / 342 / 1,427 / 2,39 | 1 / 1 | 0,79 | 0,88 | 1,14 | 0,79 / 0,84 | 1,02 | – |
| B | 20 | i ro | 897 / 298 / 1,115 / 2,61 | 900 / 401 / 1,111 / 1,82 | 1 061 / 430 / 0,942 / 1,82 | 1 065 / 529 / 0,939 / 1,41 | 1 060 / 474 / 0,944 / 1,65 | 1 062 / 560 / 0,942 / 1,26 | **1 081 / 530 / 0,925 / 1,39** | 1 128 / 449 / 0,886 / 1,73 | 1 132 / 506 / 0,884 / 1,41 | 2 / 2 | 1,05 | 0,99 | 1,05 | 1,07 / 0,95 | 0,98 | 0,98 |
| B | 20 | panorering | 1 277 / 346 / 0,783 / 2,10 | 1 375 / 376 / 0,728 / 1,77 | 1 761 / 485 / 0,568 / 1,47 | 1 796 / 478 / 0,557 / 1,36 | 1 688 / 490 / 0,592 / 1,54 | 1 707 / 573 / 0,586 / 1,23 | **1 896 / 519 / 0,528 / 1,27** | 1 911 / 509 / 0,523 / 1,29 | 1 928 / 514 / 0,519 / 1,11 | 2 / 2 | 1,02 | 1,14 | 1,01 | 1,13 / 1,19 | 0,90 | 0,95 |
| C | 12 | flyging | 3 200 / 288 / 0,312 / 2,04 | – | 4 439 / 389 / 0,225 / 1,47 | – | 4 049 / 393 / 0,247 / 1,46 | – | **4 829 / 456 / 0,207 / 1,01** | 4 385 / 445 / 0,228 / 1,16 | 4 592 / 452 / 0,218 / 1,10 | 1 / 1 | 0,95 | 0,91 | 1,01 | 1,08 / 1,26 | – | – |
| C | 20 | flyging | 693 / 90 / 1,443 / 7,30 | 899 / 117 / 1,113 / 5,36 | 1 860 / 171 / 0,538 / 3,74 | 1 879 / 207 / 0,532 / 3,09 | 1 664 / 172 / 0,601 / 3,34 | 1 679 / 181 / 0,596 / 3,04 | **1 973 / 226 / 0,507 / 2,38** | 1 938 / 209 / 0,516 / 2,98 | 1 988 / 262 / 0,503 / 2,51 | 3 / 2 | 1,01 | 0,95 | 0,86 | 1,16 / 1,12 | 0,85 | 0,95 |

Hver kjøring for seg (median FPS / 1 %-lav FPS / p99 ms / fremmed last i kjerner):

- A_rd12_fixed chloride: a1 2003 / 390 / 1.52 / 0.1
- A_rd12_pan chloride: a1 1971 / 538 / 1.35 / 0.1
- A_rd20_fixed chloride: b1 1320 / 460 / 1.78 / 0.1; b2 1279 / 479 / 1.69 / 0.1
- A_rd20_fixed chloride-f1: b3 1227 / 428 / 1.90 / 0.1
- A_rd20_fixed chloride-f2: b3 1236 / 471 / 1.64 / 0.1
- A_rd20_fixed sodium: b1 1208 / 430 / 1.73 / 0.1; b2 1209 / 409 / 1.76 / 0.0
- A_rd20_fixed vanilla: b1 801 / 339 / 2.25 / 0.1
- A_rd20_pan chloride: b1 1282 / 428 / 1.74 / 0.1; b2 1368 / 414 / 1.78 / 0.1
- A_rd20_pan chloride-f1: b3 1272 / 378 / 1.95 / 0.2
- A_rd20_pan chloride-f2: b3 1216 / 444 / 1.63 / 0.2
- A_rd20_pan sodium: b1 1185 / 475 / 1.54 / 0.1; b2 1181 / 431 / 1.66 / 0.2
- A_rd20_pan vanilla: b1 886 / 342 / 2.21 / 0.1
- A_rd32_fixed chloride: c1 897 / 438 / 1.91 / 0.1
- A_rd32_fixed chloride-f2: c1 840 / 355 / 1.93 / 0.1
- A_rd32_fixed sodium: c1 767 / 421 / 1.98 / 0.1
- A_rd32_pan chloride: c1 891 / 390 / 2.11 / 0.1
- A_rd32_pan chloride-f2: c1 911 / 418 / 1.99 / 0.2
- A_rd32_pan sodium: c1 701 / 342 / 2.39 / 0.1
- B_rd20_fixed chloride: b1 1090 / 524 / 1.43 / 0.1; b2 1072 / 537 / 1.35 / 0.0
- B_rd20_fixed chloride-f1: b3 1065 / 529 / 1.41 / 0.1
- B_rd20_fixed chloride-f2: b3 1062 / 560 / 1.26 / 0.2
- B_rd20_fixed sodium: b1 1132 / 512 / 1.44 / 0.1; b2 1132 / 500 / 1.37 / 0.6
- B_rd20_fixed vanilla: b1 900 / 401 / 1.82 / 0.1
- B_rd20_pan chloride: b1 1888 / 501 / 1.23 / 0.0; b2 1903 / 538 / 1.30 / 0.1
- B_rd20_pan chloride-f1: b3 1796 / 478 / 1.36 / 0.1
- B_rd20_pan chloride-f2: b3 1707 / 573 / 1.23 / 0.1
- B_rd20_pan sodium: b1 1926 / 510 / 1.15 / 0.1; b2 1929 / 519 / 1.07 / 0.1
- B_rd20_pan vanilla: b1 1375 / 376 / 1.77 / 0.2
- C_rd12_fly chloride: a1 4829 / 456 / 1.01 / 0.1
- C_rd12_fly sodium: a1 4592 / 452 / 1.10 / 0.3
- C_rd20_fly chloride: b1 1969 / 221 / 2.44 / 0.1; b2 1973 / 226 / 2.38 / 0.1; b3 1988 / 230 / 2.38 / 0.1
- C_rd20_fly chloride-f1: b3 1879 / 207 / 3.09 / 0.1
- C_rd20_fly chloride-f2: b3 1679 / 181 / 3.04 / 0.2
- C_rd20_fly chloride-smooth: b3 1988 / 226 / 2.43 / 0.1
- C_rd20_fly chloride-stack-zgc: b3 1986 / 249 / 2.42 / 0.4
- C_rd20_fly chloride-zgc: b3 1986 / 250 / 2.46 / 0.1
- C_rd20_fly sodium: b1 1991 / 255 / 2.58 / 0.4; b2 1985 / 269 / 2.45 / 0.1
- C_rd20_fly sodium-zgc: b3 1999 / 266 / 2.65 / 0.2
- C_rd20_fly vanilla: b1 899 / 117 / 5.36 / 0.1

- **A (skog):** Fase 2.5 er 8 % foran Sodium i ro ved RD 20 (1 300 mot 1 208 FPS) og 17 % ved RD 32 (897 mot 767),
  og 12 % og 27 % foran under panorering (1 325 mot 1 183; 891 mot 701). Mot Fase 2 i samme økt er den 5–7 % raskere
  i ro (den tegner 4–7 % færre seksjoner også når kameraet står, kap. 2.3) og 9 % raskere under panorering ved RD 20.
- **Panorering ved RD 32 er ikke bedre enn Fase 2:** 891 mot 911 FPS (én kjøring hver; innenfor støyen på 3 %). Der
  koster omregningen av grafen 97 µs per frame, og gevinsten av færre seksjoner spises opp. Fase 1-jaren er ikke målt
  ved RD 32 i denne økten.
- **B (blokkby):** i ro er Fase 2.5 5 % bak Sodium (1 081 mot 1 132 FPS, begge kjøringene like: 1 090 og 1 072 mot
  1 132 og 1 132), 2 % foran Fase 2. Under panorering er den 2 % bak Sodium (1 896 mot 1 928) og 11 % foran Fase 2
  (1 707). P99 under panorering er høyere enn Sodiums i begge scener ved RD 20 (1,10 × i A, 1,14 × i B).
- **Kjøringene er like innbyrdes:** Sodium 1 208 og 1 209 FPS i A i ro; Chloride 1 320 og 1 279. Størst spredning har
  Chloride i panorering i A (1 282 og 1 368).
- **Fase 1 og Fase 2 treffer dok. 05 i ro og panorering** (Fase 2: 1 236 nå mot 1 219 i A i ro, 1 216 mot 1 217 under
  panorering), så maskinen er sammenlignbar med forrige økt i disse passene. I flyging er den det ikke (kap. 2.2).

### 2.2 Flyging inn i nye chunker (scene C), ZGC, AI-stakken og Smooth FPS

| RD | Oppsett | Rene | Median FPS | 1 %-lav | p99 ms | Største frame | > 33 ms | p99 ÷ Sodium | 1 %-lav ÷ Sodium | median frametid ÷ Sodium |
|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| 12 | Chloride F2.5 | 1 | 4 829 | 456 | 1,01 | 50,9 | 5 | 0,91 | 1,01 | 0,95 |
| 12 | Sodium | 1 | 4 592 | 452 | 1,10 | 83,1 | 4 | 1,00 | 1,00 | 1,00 |
| 20 | Chloride F2.5 | 3 | 1 973 | 226 | 2,38 | 80,2 | 6 | 0,95 | 0,86 | 1,01 |
| 20 | Chloride F1 (samme økt) | 1 | 1 879 | 207 | 3,09 | 77,6 | 5 | 1,23 | 0,79 | 1,06 |
| 20 | Chloride F2 (samme økt) | 1 | 1 679 | 181 | 3,04 | 82,8 | 5 | 1,21 | 0,69 | 1,18 |
| 20 | Chloride F2.5 med Smooth FPS | 1 | 1 988 | 226 | 2,43 | 76,7 | 6 | 0,97 | 0,86 | 1,00 |
| 20 | Chloride F2.5 + AI-stakk, ZGC | 1 | 1 986 | 249 | 2,42 | 15,3 | 0 | 0,91 | 0,94 | 1,01 |
| 20 | Chloride F2.5, ZGC | 1 | 1 986 | 250 | 2,46 | 16,5 | 0 | 0,93 | 0,94 | 1,01 |
| 20 | Sodium | 2 | 1 988 | 262 | 2,51 | 60,0 | 6 | 1,00 | 1,00 | 1,00 |
| 20 | Sodium, ZGC | 1 | 1 999 | 266 | 2,65 | 16,6 | 0 | 1,00 | 1,00 | 1,00 |
| 20 | Vanilje | 1 | 899 | 117 | 5,36 | 72,9 | 9 | 2,13 | 0,45 | 2,21 |

Hver flyging:

| RD | Oppsett | Kjøring | Fremmed | Median FPS | 1 %-lav | 0,1 %-lav | Median ms | p99 ms | Største frame | > 16,7 | > 33 | Seksjoner tegnet/frame | `gpu.plan` median / p99 (µs) | `graph.update` median / p99 (µs) | Forberedelse snitt (ms) | Opplasting maks (ms) | Frames opplasting > 0,75 / > 1 / > 2 ms | Chlorides egen teller > 1 ms | GC antall / ms | JVM-kjerner | JVM alloc MB/s |
|--:|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|---|---|--:|--:|---|--:|---|--:|--:|
| 12 | Chloride F2.5 | a1 | 0,1 | 4 829 | 456 | 185 | 0,207 | 1,01 | 50,9 | 6 | 5 | 378 | 0.9 / 12 | 0.6 / 24 | 0,0072 | 0,77 | 8 / 0 / 0 | 0 | 7 / 227 | 2,50 | 303 |
| 12 | Sodium | a1 | 0,3 | 4 592 | 452 | 191 | 0,218 | 1,10 | 83,1 | 6 | 4 | – | – | – | 0,0030 | 0,03 | 0 / 0 / 0 | – | 7 / 243 | 4,64 | 410 |
| 20 | Chloride F2.5 | b1 | 0,1 | 1 969 | 221 | 74 | 0,508 | 2,44 | 80,2 | 6 | 6 | 1463 | 1.5 / 38 | 32.1 / 118 | 0,0460 | 3,35 | 229 / 23 / 10 | 23 | 6 / 411 | 2,75 | 400 |
| 20 | Chloride F2.5 | b2 | 0,1 | 1 973 | 226 | 73 | 0,507 | 2,38 | 79,2 | 6 | 6 | 1462 | 1.4 / 39 | 28.4 / 96 | 0,0403 | 2,60 | 217 / 15 / 3 | 15 | 6 / 416 | 2,77 | 409 |
| 20 | Chloride F2.5 | b3 | 0,1 | 1 988 | 230 | 76 | 0,503 | 2,38 | 85,4 | 8 | 6 | 1463 | 1.3 / 36 | 26.6 / 87 | 0,0399 | 1,14 | 24 / 1 / 0 | 1 | 8 / 431 | 3,10 | 399 |
| 20 | Chloride F1 (samme økt) | b3 | 0,1 | 1 879 | 207 | 86 | 0,532 | 3,09 | 77,6 | 5 | 5 | 1557 | 4.1 / 300 | 98.1 / 239 | 0,1216 | 2,38 | 202 / 86 / 6 | – | 5 / 329 | 2,90 | 381 |
| 20 | Chloride F2 (samme økt) | b3 | 0,2 | 1 679 | 181 | 67 | 0,596 | 3,04 | 82,8 | 6 | 5 | 1739 | 32.9 / 148 | 0.7 / 155 | 0,0578 | 52,17 | 252 / 42 / 1 | – | 5 / 339 | 2,74 | 387 |
| 20 | Chloride F2.5 med Smooth FPS | b3 | 0,1 | 1 988 | 226 | 77 | 0,503 | 2,43 | 76,7 | 8 | 6 | 1463 | 1.3 / 34 | 26.1 / 95 | 0,0410 | 2,04 | 12 / 6 / 1 | 6 | 8 / 422 | 3,08 | 402 |
| 20 | Chloride F2.5 + AI-stakk, ZGC | b3 | 0,4 | 1 986 | 249 | 118 | 0,503 | 2,42 | 15,3 | 0 | 0 | 1464 | 1.2 / 38 | 24.2 / 87 | 0,0405 | 3,22 | 39 / 17 / 6 | 16 | 20 / 2531 | 3,10 | 327 |
| 20 | Chloride F2.5, ZGC | b3 | 0,1 | 1 986 | 250 | 123 | 0,504 | 2,46 | 16,5 | 0 | 0 | 1463 | 1.2 / 35 | 25.0 / 79 | 0,0403 | 3,03 | 29 / 4 / 1 | 4 | 28 / 4354 | 3,13 | 460 |
| 20 | Sodium | b1 | 0,4 | 1 991 | 255 | 99 | 0,502 | 2,58 | 55,8 | 6 | 6 | – | – | – | 0,0160 | 0,04 | 0 / 0 / 0 | – | 6 / 301 | 5,85 | 498 |
| 20 | Sodium | b2 | 0,1 | 1 985 | 269 | 103 | 0,504 | 2,45 | 64,2 | 6 | 6 | – | – | – | 0,0142 | 0,03 | 0 / 0 / 0 | – | 6 / 294 | 5,75 | 507 |
| 20 | Sodium, ZGC | b3 | 0,2 | 1 999 | 266 | 149 | 0,500 | 2,65 | 16,6 | 0 | 0 | – | – | – | 0,0170 | 0,02 | 0 / 0 / 0 | – | 32 / 4660 | 5,96 | 599 |
| 20 | Vanilje | b1 | 0,1 | 899 | 117 | 40 | 1,113 | 5,36 | 72,9 | 9 | 9 | – | – | – | 0,8600 | 3,23 | 58 / 14 / 3 | – | 9 / 513 | 4,62 | 691 |

- **RD 20, G1 (standard):** Fase 2.5 gir 1 973 FPS / 1 %-lav 226 / p99 2,38 ms (tre flyginger: 1 969, 1 973, 1 988)
  mot Sodiums 1 988 / 262 / 2,51 (to flyginger). Median frametid 1,01 ×, p99 0,95 ×, 1 %-lav 0,86 ×. 0,1 %-lav er
  73–76 FPS mot Sodiums 99–103. Fase 2 i samme økt: 1 679 / 181 / 3,04. Fase 1: 1 879 / 207 / 3,09.
- **RD 12:** 4 829 / 456 / 1,01 mot Sodiums 4 592 / 452 / 1,10 – foran på median og p99, likt på 1 %-lav. Én flyging
  hver.
- **Frames over 33 ms er GC-pauser og like mange hos begge:** 6 per flyging hos Chloride og Sodium med G1 (vanilje 9),
  største frame 79–85 ms mot Sodiums 56–64 ms.
- **Med ZGC er de borte hos begge:** 0 frames over 16,7 ms. Chloride F2.5: 1 986 / 250 / 2,46, største frame 16,5 ms.
  Med AI-stakken: 1 986 / 249 / 2,42, største 15,3 ms. Sodium: 1 999 / 266 / 2,65, største 16,6 ms. P99 0,93 × og
  0,91 ×, 1 %-lav 0,94 × – K2.4 er innenfor med ZGC. AI-stakken endrer ikke bildetallene, men kutter JVM-ens
  allokering fra 460 til 327 MB/s. Én flyging per ZGC-oppsett; den planlagte andre runden ble ikke kjørt (vedlegget).
- **Smooth FPS** endrer ikke FPS-tallene (1 988 / 226 / 2,43); virkningen er på opplastingen (kap. 2.4).
- **Prosessorbruk:** 2,75–3,10 JVM-kjerner mot Sodiums 5,75–5,85 ved RD 20, og 2,50 mot 4,64 ved RD 12. Allokering
  399–409 MB/s mot 498–507 (0,80 ×; K2.5-målet er 0,5 ×).
- **Vaniljens flyging gir 899 FPS nå mot 693 i dok. 05**, mens Fase 2-jaren gir 1 679 mot 1 664 og Sodium 1 988 mot
  1 938. Den stillere maskinen hjelper altså vanilje mest; forholdene mot vanilje fra dok. 05 kan ikke gjenbrukes.

### 2.3 Hva rendereren tegner og hva forberedelsen koster (mål 1 og 2)

| Pass | Oppsett | Rene | Seksjoner tegnet | Quads tegnet | Tåke-cullet | Synsfelt-cullet | `gpu.plan` median (µs) | `graph.update` median (µs) | Graf regnet om (andel av framene) | Forberedelse snitt (ms) |
|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| A_rd12_fixed | Chloride F2.5 | 1 | 568 | 588 046 | 58 | 55 | 1,6 | 1,1 | 0 % | 0,0034 |
| A_rd12_pan | Chloride F2.5 | 1 | 547 | 596 471 | 30 | 1 115 | 1,7 | 28,8 | 100 % | 0,0293 |
| A_rd20_fixed | Chloride F2.5 | 2 | 1 234 | 1 314 175 | 70 | 62 | 1,6 | 1,2 | 0 % | 0,0036 |
| A_rd20_fixed | Chloride F1 (samme økt) | 1 | 1 328 | 1 422 499 | 0 | 0 | 1,2 | 0,9 | 0 % | 0,0028 |
| A_rd20_fixed | Chloride F2 (samme økt) | 1 | 1 328 | 1 434 198 | 0 | 0 | 1,6 | 1,0 | 0 % | 0,0034 |
| A_rd20_pan | Chloride F2.5 | 2 | 1 164 | 1 242 226 | 31 | 2 121 | 1,9 | 60,5 | 100 % | 0,0730 |
| A_rd20_pan | Chloride F1 (samme økt) | 1 | 1 222 | 1 305 251 | 29 | 9 | 1,3 | 115,4 | 100 % | 0,1450 |
| A_rd20_pan | Chloride F2 (samme økt) | 1 | 1 346 | 1 445 082 | 0 | 7 | 1,8 | 0,9 | 0 % | 0,0041 |
| A_rd32_fixed | Chloride F2.5 | 1 | 2 209 | 2 208 633 | 53 | 74 | 1,6 | 1,2 | 0 % | 0,0038 |
| A_rd32_fixed | Chloride F2 (samme økt) | 1 | 2 307 | 2 426 837 | 0 | 0 | 1,6 | 1,1 | 0 % | 0,0037 |
| A_rd32_pan | Chloride F2.5 | 1 | 2 088 | 2 159 728 | 23 | 4 171 | 8,0 | 96,8 | 100 % | 0,1226 |
| A_rd32_pan | Chloride F2 (samme økt) | 1 | 2 216 | 2 280 252 | 0 | 17 | 1,8 | 1,0 | 0 % | 0,0060 |
| B_rd20_fixed | Chloride F2.5 | 2 | 1 317 | 1 788 428 | 19 | 63 | 1,8 | 1,2 | 0 % | 0,0037 |
| B_rd20_fixed | Chloride F1 (samme økt) | 1 | 1 374 | 1 831 450 | 0 | 0 | 1,2 | 1,0 | 0 % | 0,0028 |
| B_rd20_fixed | Chloride F2 (samme økt) | 1 | 1 385 | 1 836 059 | 0 | 0 | 1,6 | 1,1 | 0 % | 0,0031 |
| B_rd20_pan | Chloride F2.5 | 2 | 1 094 | 1 005 589 | 42 | 1 999 | 1,9 | 58,3 | 100 % | 0,0605 |
| B_rd20_pan | Chloride F1 (samme økt) | 1 | 1 160 | 1 077 575 | 42 | 9 | 1,2 | 113,1 | 100 % | 0,1206 |
| B_rd20_pan | Chloride F2 (samme økt) | 1 | 1 303 | 1 207 058 | 0 | 5 | 1,8 | 1,0 | 0 % | 0,0042 |
| C_rd12_fly | Chloride F2.5 | 1 | 378 | 249 609 | 15 | 1 153 | 0,9 | 0,6 | 25 % | 0,0072 |
| C_rd20_fly | Chloride F2.5 | 3 | 1 463 | 864 661 | 28 | 2 803 | 1,4 | 28,4 | 56 % | 0,0403 |
| C_rd20_fly | Chloride F1 (samme økt) | 1 | 1 557 | 921 826 | 28 | 11 | 4,1 | 98,1 | 61 % | 0,1216 |
| C_rd20_fly | Chloride F2 (samme økt) | 1 | 1 739 | 1 014 923 | 2 | 130 | 32,9 | 0,7 | 5 % | 0,0578 |
| C_rd20_fly | Chloride F2.5 med Smooth FPS | 1 | 1 463 | 863 965 | 28 | 2 806 | 1,3 | 26,1 | 56 % | 0,0410 |
| C_rd20_fly | Chloride F2.5 + AI-stakk, ZGC | 1 | 1 464 | 862 407 | 28 | 2 827 | 1,2 | 24,2 | 56 % | 0,0405 |
| C_rd20_fly | Chloride F2.5, ZGC | 1 | 1 463 | 863 562 | 28 | 2 809 | 1,2 | 25,0 | 56 % | 0,0403 |

- **Færre seksjoner tegnet i bevegelse – det var hele poenget med F2.5-A.** I flyging ved RD 20 tegner Fase 2.5
  1 463 seksjoner per frame mot Fase 2s 1 739 (−16 %) og Fase 1s 1 557 (−6 %); quads 0,86 mot 1,01 og 0,92 millioner.
  Under panorering i A ved RD 20: 1 164 mot 1 346 (Fase 2) og 1 222 (Fase 1). Også i ro er settet strammere enn før:
  1 234 mot 1 328 i A ved RD 20 og 2 209 mot 2 307 ved RD 32, fordi tåkegrensen og synsfeltet nå kuttes nøyaktig
  (rundt 70 tåke-cullet og 62 synsfelt-cullet per frame i ro; Fase 1 og 2 hadde 0 i ro).
- **`DrawPlan.prepare` (mål 2):** median 1,2–1,5 µs i flyging ved RD 20 mot 32,9 µs for Fase 2 og 4,1 µs for Fase 1 i
  samme økt. Kostnaden per frame som dok. 05 fant, er borte. Ett sted skiller seg ut: 8,0 µs under panorering ved
  RD 32.
- **Grafen regnes om igjen.** Fase 2 holdt settet i ro og regnet grafen om i 0–5 % av framene. Fase 2.5 regner den om
  i 100 % av framene under panorering og 56 % i flyging: 58–61 µs i median under panorering ved RD 20, 97 µs ved
  RD 32 og 24–32 µs i flyging (Fase 1 med vaniljens graf: 98–115 µs). Forberedelsen målt med benkens krok er derfor
  0,061–0,073 ms per frame under panorering ved RD 20 og 0,123 ms ved RD 32, mot Fase 2s 0,004–0,006, Sodiums
  0,006–0,027 og Fase 1s 0,121–0,145. I flyging er den lavere enn Fase 2s (0,040–0,046 mot 0,058 ms).
- **K1.3 holder fortsatt** (forberedelse under panorering ≤ 0,25 × vanilje: 0,18 × i A og 0,14 × i B), og rendertråden
  bruker ikke flere kjerner enn Sodiums under panorering (0,46–0,51 mot 0,52–0,56). Men den tidlige Fase 2-gevinsten
  «0 omregninger mens kameraet snur» er byttet bort mot GPU-tid. På denne maskinen er det riktig bytte.

### 2.4 Opplastingsbudsjettet (mål 3, K2.8)

Frames der kallet på `uploadTerrainBuffersToGpu` tok over 0,75 / 1,0 / 2,0 ms i 45 s flyging (fra tabellen «Hver
flyging» i kap. 2.2):

| Oppsett | Flyging | > 0,75 ms | > 1,0 ms | > 2,0 ms | Største (ms) |
|---|---|--:|--:|--:|--:|
| Chloride F2.5, RD 20 | b1 (etter A- og B-passene) | 229 | 23 | 10 | 3,35 |
| Chloride F2.5, RD 20 | b2 (etter A- og B-passene) | 217 | 15 | 3 | 2,60 |
| Chloride F2.5, RD 20 | b3 (bare flyging) | 24 | 1 | 0 | 1,14 |
| Chloride F2.5 med Smooth FPS, RD 20 | b3 (bare flyging) | 12 | 6 | 1 | 2,04 |
| Chloride F2.5, ZGC, RD 20 | b3 (bare flyging) | 29 | 4 | 1 | 3,03 |
| Chloride F2.5 + AI-stakk, ZGC, RD 20 | b3 (bare flyging) | 39 | 17 | 6 | 3,22 |
| Chloride F2.5, RD 12 | a1 | 8 | 0 | 0 | 0,77 |
| Chloride F2 (samme økt), RD 20 | b3 (etter A- og B-passene) | 252 | 42 | 1 | 52,17 |
| Chloride F1 (samme økt), RD 20 | b3 (etter A- og B-passene) | 202 | 86 | 6 | 2,38 |
| Vanilje, RD 20 | b1 | 58 | 14 | 3 | 3,23 |
| Sodium, RD 20 | b1, b2 | 0 | 0 | 0 | 0,04 |

- **K2.8 («ingen frame over 1,0 ms med Smooth FPS») er ikke nådd:** 6 frames over 1,0 ms og én over 2 ms med Smooth
  FPS (én flyging). I standardoppsettet er det 1–23 over 1,0 ms. Det er færre enn Fase 2 (42 i samme økt, 22–101 i
  dok. 05), men resultatet «0 frames over 1,0 ms» fra klienttesten på llvmpipe holder ikke på ekte GPU ved RD 20.
- **Over 2 ms er det ikke blitt bedre:** 0–10 frames per flyging mot Fase 2s 1 (1–3 i dok. 05), største 1,1–3,4 ms
  mot 2,2–2,6 ms i dok. 05. Budsjettet på 0,75 ms stopper ikke de enkeltopplastingene som er store nok til å sprenge
  det alene.
- **Spredningen mellom flygingene er stor** (1 til 23 over 1,0 ms). De to høyeste er flygingene som kom etter A- og
  B-passene i samme spilløkt, de laveste er kjøringene med bare flyging. Om det er årsaken er ikke prøvd; Smooth FPS
  er derfor sammenlignet med `b3` (begge bare flyging): 6 mot 1 over 1,0 ms – ingen målbar gevinst av Smooth FPS i
  denne ene flygingen.
- **Ved RD 12 er målet nådd:** 0 frames over 1,0 ms, største 0,77 ms.
- **Fase 2s største opplasting på 52 ms** er én enkelt frame (trolig en ny bufferhaug) og finnes ikke hos Fase 2.5 i
  noen av de sju flygingene.

### 2.5 F3+A, luftseksjoner og `sectionUpdates` (mål 4)

| Pass | Oppsett | Kjøring | Seksjoner bygd | derav tomme | CPU-ms per seksjon | Arbeidstråder CPU-s | Til ro (ms, 250 ms-vinduer) | 50 % / 90 % / 99 % av opplastingen ferdig etter (ms) | Siste opplasting (ms) | `airSkipped` | Fremmed |
|---|---|---|--:|--:|--:|--:|--:|---|--:|--:|--:|
| A_rd12_reload | Chloride F2.5 | a1 | 691 | 1 | 1,80 | 1,41 | 2 254 | 749 / 2 111 / 3 486 | 2 978 | 59 | 0,1 |
| A_rd20_reload | Chloride F2.5 | b1 | 1 411 | 1 | 1,70 | 2,59 | 3 253 | 1 254 / 2 255 / 3 801 | 3 997 | 59 | 0,1 |
| A_rd20_reload | Chloride F2 (samme økt) | b3 | 1 505 | 60 | 1,20 | 1,96 | 756 | 177 / 359 / 1 652 | 429 | – | 0,2 |
| A_rd32_reload | Chloride F2.5 | c1 | 2 308 | 1 | 1,60 | 4,00 | 4 764 | 963 / 1 708 / 4 647 | 5 902 | 59 | 0,2 |
| A_rd32_reload | Chloride F2 (samme økt) | c1 | 2 746 | 60 | 1,58 | 4,67 | 1 518 | 410 / 880 / 1 142 | 1 149 | – | 0,3 |
| B_rd20_reload | Chloride F2.5 | b1 | 1 411 | 0 | 1,74 | 2,61 | 2 252 | 794 / 1 769 / 2 927 | 3 428 | 94 | 0,2 |
| B_rd20_reload | Chloride F2 (samme økt) | b3 | 1 516 | 94 | 1,09 | 1,79 | 503 | 156 / 256 / 1 461 | 278 | – | 0,1 |

Rendertråden etter profilnode i scene A (ms per frame, vaniljens profiler):

| Profilnode | Chloride F2.5 RD 12 | Chloride F2 RD 20 | Chloride F2.5 RD 20 | Chloride F2 RD 32 | Chloride F2.5 RD 32 |
|---|--:|--:|--:|--:|--:|
| Hele framen | 0,478 | 0,784 | 0,752 | 1,229 | 1,089 |
| `extract` | 0,055 | 0,120 | 0,106 | 0,191 | 0,179 |
| – `sectionUpdates` | 0,003 | 0,007 | 0,005 | 0,009 | 0,006 |
| – `blockEntities` | 0,001 | 0,004 | 0,004 | 0,005 | 0,005 |
| – `applyFrustum` | – | – | – | – | – |
| `render` | 0,135 | 0,188 | 0,188 | 0,249 | 0,243 |
| – `level` | 0,084 | 0,122 | 0,123 | 0,165 | 0,162 |
| – – **`setupFrameGraph`** | 0,005 | 0,007 | 0,008 | 0,009 | 0,009 |
| – – `executeFrameGraph` | 0,050 | 0,068 | 0,068 | 0,086 | 0,087 |
| – – – `solidTerrain` | 0,006 | 0,008 | 0,007 | 0,011 | 0,010 |
| – – – `translucentTerrain` | 0,003 | 0,003 | 0,003 | 0,004 | 0,003 |
| – – `compileSections` | 0,007 | 0,013 | 0,011 | 0,024 | 0,019 |
| – – `uploadTerrainBuffers` | 0,005 | 0,006 | 0,006 | 0,008 | 0,008 |
| – `gui` | 0,023 | 0,027 | 0,026 | 0,034 | 0,032 |
| `submit` | 0,260 | 0,440 | 0,424 | 0,744 | 0,621 |
| (antall profilpass) | 1 | 1 | 1 | 1 | 1 |

- **F3+A er blitt tregere, ikke raskere.** «Til ro» tar 3 253 ms i A ved RD 20 og 4 764 ms ved RD 32, mot 756 og
  1 518 ms for Fase 2-jaren i samme økt (dok. 05: 756 og 1 527) og 505 og 784 ms for Fase 1 i dok. 05. I B ved RD 20:
  2 252 mot 503 ms. Målet (under Fase 1) er altså bommet med en faktor 6, og Fase 2.5 er 3,1–4,5 ganger tregere enn
  Fase 2. Én kjøring per celle, men fire celler viser det samme.
- **Det er ikke målestøy i «til ro»-vinduet:** opplastingen forteller det samme. Halvparten av opplastingen etter
  F3+A er ferdig etter 1 254 ms (Fase 2: 177 ms) og 90 % etter 2 255 ms (Fase 2: 359 ms) i A ved RD 20.
- **Byggerne står mest stille.** Fase 2.5 bygger 1 411 seksjoner med 2,6 CPU-sekunder fordelt over 3,3 s – under én
  kjerne i snitt. Fase 2 bygger 1 505 seksjoner med 2,0 CPU-sekunder på 0,76 s. Det er altså matingen av byggerne som
  er treg, ikke meshingen. **Årsaken er ikke funnet.** Opplastingsbudsjettet ser ikke ut til å være forklaringen ved
  RD 20 (`gpu.upload.deferred` = 25 i A og 8 i B i hele passet); ved RD 32 er 3 272 opplastinger utsatt. Stedet å
  lete er `mesh/BuildQueue` (bulk-modusen etter `onAllChanged`) sammen med grafen, som nå bestemmer hva som er synlig
  og dermed hva som mates.
- **CPU-tid per seksjon ved F3+A er høyere enn i Fase 2 ved RD 20:** 1,70 mot 1,20 ms i A og 1,74 mot 1,09 ms i B
  (ved RD 32: 1,60 mot 1,58). De 60–94 luftseksjonene Fase 2 bygde forklarer høyst 0,05 ms av forskjellen. I flyging
  er tallet 1,5 ms. K2.5 (≤ 1,5 ms) holder altså ikke ved F3+A i denne runden.
- **Framene under F3+A er til gjengjeld jevnere ved RD 20:** p99 2,6 ms og 1 %-lav 260 FPS i A mot Fase 2s 5,7 ms og
  125 FPS. Ved RD 32 er p99 6,1 ms og største frame 18 ms.
- **Luftseksjoner:** 0–1 tomme seksjoner bygd per F3+A mot 60–94 hos Fase 2 (`mesh.queue.airSkipped` = 59–94). Nådd.
- **`sectionUpdates`:** 0,003 / 0,005 / 0,006 ms ved RD 12 / 20 / 32. Fase 2 i samme økt: 0,007 og 0,009 ms ved RD 20
  og 32 (dok. 05: 0,027 ms ved RD 32). Tallet vokser ikke lenger med synsvidden. Det ligger rett over øvre ende av
  målet (0,005 ms) ved RD 32; Sodium hadde 0,001 ms i dok. 05.

---

## 3. Visuell kontroll og logg under Vulkan (mål 5)

**Kontrollbilder mot vanilje (andel piksler der en fargekanal avviker mer enn 32 av 255; i parentes: mer enn 8)**

| Scene | RD | Utsnitt | Chloride F2.5, Better Grass av | Chloride F2.5 (standard, Better Grass Fin) |
|---|--:|---|--:|--:|
| A | 12 | kameraet i scenen | 0,001 % (0,049 %) | 0,536 % (1,883 %) |
| A | 12 | snudd 135°, ned 28° | 0,006 % (0,008 %) | 0,084 % (0,307 %) |
| A | 20 | kameraet i scenen | 0,011 % (0,017 %) | 0,573 % (1,854 %) |
| A | 20 | snudd 135°, ned 28° | 0,009 % (0,010 %) | 0,082 % (0,308 %) |
| B | 12 | kameraet i scenen | 0,425 % (7,223 %) | 0,186 % (3,811 %) |
| B | 12 | snudd 135°, ned 28° | 0,512 % (10,935 %) | 0,148 % (5,242 %) |
| B | 20 | kameraet i scenen | 0,178 % (2,287 %) | 0,315 % (4,481 %) |
| B | 20 | snudd 135°, ned 28° | 0,068 % (2,855 %) | 0,118 % (6,431 %) |
| | | **Størst** | **0,512 %** | **0,573 %** |

**Loggkontroll (alle spillogger fra økten)**

| Oppsett | Kjøringer | Unntak utenom Realms/pålogging | `NullPointerException` | Better Grass / Better Snow-advarsler | WARN/ERROR fra Chloride | Mixin-feil | Vulkan-valideringsfeil | Andre WARN/ERROR-linjer utenom de felles |
|---|--:|--:|--:|--:|--:|--:|--:|--:|
| Vanilje | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Sodium | 4 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Chloride F1 (dok. 04-jaren) | 1 | 1 | 1 | 1 | 1 | 0 | 0 | 0 |
| Chloride F2.5 | 6 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Chloride F2.5, kontrollvarianter (Better Grass av, bryterne, Smooth FPS, ZGC) | 5 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Chloride F2.5 + AI-stakk med ZGC og med G1-pausemål | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Sodium + AI-stakk og Sodium med ZGC | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |

**Bildet er riktig med ett unntak, og loggen er ren.** (Raden «Chloride F1» er Fase 1-jaren fra dok. 04 med sin kjente oppstarts-NPE; den er ikke en del av Fase 2.5.)

- **Loggen:** 0 unntak, 0 `NullPointerException`, 0 Better Grass-/Better Snow-advarsler, 0 WARN/ERROR fra Chloride, 0
  mixin-feil og 0 Vulkan-valideringsfeil i alle spilloggene fra økten (tabellen over). Oppstarten melder de samme
  tjenestene som i dok. 05 (`SectionMesher=mesh, TerrainDraw=gpu, Visibility=graph, Rebuilds=mesh`).
- **Scene A uten Better Grass er piksel-lik vanilje, bortsett fra partikler og ett sted:** avviket er 0,001–0,011 % av
  pikslene (28–229 av 2 073 600). Det er over grensen på 0,001 % fra oppdraget i tre av fire bilder, så hvert avvik er
  slått opp:
  - *Fallende løv (partikler), ikke rendereren:* i de to snudde bildene (RD 12 og RD 20) og i RD 12-bildet er avviket
    små mørkegrønne blad som daler foran himmelen. De står på ulike steder fra kjøring til kjøring – også i vaniljens
    eget bilde – og finnes ikke i Chlorides andre kjøring av samme utsnitt. Ingen av dem er terreng.
  - *Ett sted mangler terreng:* i **A ved RD 20 (kameraet i scenen)** mangler en bit av en fjern trekrone ved
    horisonten, 229 piksler (0,011 %), i **begge** Chlorides bildekjøringer (med og uten Better Grass). Den er der i
    vaniljens bildekjøring, og den er der hos Chloride, Sodium og vanilje i målekjøringene som åpner verdenen rett på
    RD 20 (utsnittene ble sammenstilt og sett på under økten). Bildekjøringen går RD 12 (A og B) → RD 20 (A); hullet
    kommer altså når synsvidden økes fra 12 til 20 i samme økt. En tredje bildekjøring (`chloride-nograss s3`) ventet 25 s i stedet for 4 s før bildet ble tatt: biten mangler fortsatt. Hullet er altså varig, ikke en seksjon som bygges sent. Årsaken er ikke funnet.
- **Scene B** har 0,07–0,51 % avvik uten Better Grass. Det er på nivå med det to vaniljeoppstarter avviker fra
  hverandre i B (0,11–0,30 % i dok. 05: vann, lava og andre animerte teksturer i ulik fase), så grensen kan ikke prøves
  i B, som før. Ingen hull eller artefakter er å se i B-bildene.
- **Better Grass (Fin)** gir de ventede feltene i A (0,08–0,57 %: gresskanter trukket ned på sidene) og ellers
  ingenting nytt.
- **Mål 5 er altså nesten, men ikke helt nådd:** 0 feil i loggen og 0 artefakter, men «0 hull» holder ikke etter et
  bytte av synsvidde. I Fase 2 var de samme fire A-bildene innenfor 0,001 % (dok. 05 kap. 3.1), så dette er nytt i
  Fase 2.5.

---

## 4. KPI-status for Fase 2 etter Fase 2.5

Forholdstallene er mot Sodium i samme økt. «Dok. 05» er status for Fase 2.

| KPI | Mål | Målt (Fase 2.5) | Status | Dok. 05 |
|---|---|---|---|---|
| K2.1 Frametid i ro | F ≤ 1,05 × Sodium i alle A/B-pass ved RD 12/20/32 | A RD 20 og 32: 0,79–0,93 ×. B RD 20: 1,05 × i ro (1,046), 1,02 × under panorering. A RD 12 og B RD 12 er ikke målt mot Sodium i denne økten | **Oppfylt i de seks målte passene**, B i ro på grensen | Delvis |
| K2.2 GPU | GPU ≤ 1,05 × Sodium; høyst 64 byte vertexdata per quad | GPU-vent (`_sync`): A 0,94 × (RD 20) og 0,84 × (RD 32), B 1,03 ×. Vertexdata: 112 byte per quad (`block28`), uendret | **Delvis.** GPU-tida er innenfor. Kompakt format er ikke bygd | Delvis |
| K2.3 Rendertrådens CPU | ≤ 1,10 × Sodium i ro; under panorering ikke flere JVM-kjerner enn Sodium | I ro (`_sync`): 0,81 × (A RD 20), 0,69 × (A RD 32), 0,78 × (B RD 20). Panorering: 0,73–0,89 JVM-kjerner mot Sodiums 1,62–1,77 | **Oppfylt** | Oppfylt |
| K2.4 Flyging | P99 ≤ 1,10 × Sodium og 1 %-lav ≥ 0,90 × Sodium ved RD 12 og 20; ingen frame over 33 ms | RD 12: P99 0,91 ×, 1 %-lav 1,01 ×. RD 20 med G1: P99 0,95 ×, **1 %-lav 0,86 ×**, 6 frames over 33 ms (Sodium 6). RD 20 med ZGC: P99 0,93 ×, 1 %-lav 0,94 ×, 0 frames over 33 ms (med AI-stakken: 0,91 × og 0,94 ×) | **Delvis.** P99 nådd ved begge synsvidder. 1 %-lav nådd ved RD 12, 4 prosentpoeng unna ved RD 20 med G1. Alt nådd med ZGC (én flyging) | Ikke nådd |
| K2.5 Mesh | ≤ 1,5 CPU-ms per seksjon i A; samlet allokering under flyging ≤ 0,5 × Sodium | F3+A: 1,60–1,80 ms (Fase 2 i samme økt: 1,20 ved RD 20, 1,58 ved RD 32). Flyging: 1,5 ms. Allokering i flyging 0,80 × Sodium | **Ikke nådd** i denne runden (CPU-tid ved F3+A opp ved RD 20; allokeringsmålet uendret) | Delvis |
| K2.6 Full ombygging (F3+A) | Det synlige ferdig ≤ 1,0 × vaniljens tid | 3 253 ms ved RD 20 og 4 764 ms ved RD 32 i A. Vanilje er ikke målt i denne økten; dok. 05 hadde 1 003 og 1 511 ms. Fase 2 i samme økt: 756 og 1 518 ms | **Ikke nådd – tilbakegang** (rundt 3 × vaniljens tid fra dok. 05) | Oppfylt ved RD 12 og 20 |
| K2.7 Minne | `gpu.vram.bytes` ≤ 0,60 × vaniljens terreng ved RD 20 | `TerrainStore` er fortsatt vaniljens (`fallback`); telleren finnes ikke | **Ikke bygd** | Ikke bygd |
| K2.8 Opplasting | Med Smooth FPS: ingen frame der opplasting tar over 1,0 ms | Med Smooth FPS: 6 frames over 1,0 ms, 1 over 2 ms, største 2,04 ms. Standard: 1–23 over 1,0 ms ved RD 20, 0 ved RD 12 | **Ikke nådd** ved RD 20 (nådd ved RD 12) | Ikke nådd |
| K2.9 Riktig bilde | Som K1.10 (≤ 0,1 % avvikende piksler mot vanilje), også med Better Grass | A uten Better Grass: 0,001–0,011 %, innenfor K1.10s grense – men avviket i A ved RD 20 er et hull (en bit av en fjern trekrone) etter bytte av synsvidde. Ingen artefakter | **Tallgrensen holder, men ett varig hull er en feil** som må rettes | Oppfylt for det som er bygd |

**Flyttet siden dok. 05:** K2.1 (delvis → oppfylt i de målte passene), K2.4 (ikke nådd → delvis, nådd med ZGC).
**Gått tilbake:** K2.6 og K2.5 (F3+A), og K2.9 har fått ett hull. **Uendret:** K2.2, K2.3, K2.7, K2.8.

---

## 5. Konklusjon: kan Chloride F2.5 erstatte Sodium nå?

**Ytelsesmessig ja. Slik jaren står: nei, ikke ennå.**

1. **Ytelsen er på Sodium-nivå eller bedre på denne maskinen.** I skog har F2.5 8–27 % flere FPS enn Sodium, i flyging er
   medianen lik (1,01 × ved RD 20, 0,95 × ved RD 12) med bedre p99, og den bruker rundt halve prosessoren i bevegelse.
   Fallet på 11 % fra Fase 2 er borte og Fase 1 er passert. Det som står igjen mot Sodium er blokkbyen i ro (5 %) og
   1 %-lav i flyging ved RD 20 med G1 (0,86 ×).
2. **To feil som kom med Fase 2.5 må rettes først.** (a) Etter at synsvidden er økt i en økt mangler det terreng
   (ett sted i ett utsnitt i denne testen, varig). Spillere bytter synsvidde, og et hull i terrenget er en synlig feil
   Sodium ikke har. (b) F3+A tar 3,3–4,8 s mot Fase 2s 0,8–1,5 s. Samme vei brukes etter ressurspakke-bytte og ved ny
   verden (`BuildQueue` starter bulk-modus også der), så det kan merkes ved innlasting; det er ikke målt her. Ingen av
   årsakene er funnet i denne runden, så «liten fiks» er ikke vist for noen av dem.
3. **Anbefalt rekkefølge:** rett de to feilene og kjør bildekontrollen (`shots`: RD 12 → RD 20) og F3+A-passene på
   nytt. Er de grønne, kan F2.5 prøves i **Eventyrverk** først, med ZGC, og deretter Steinverk og Allverk/Skyverk.
   Sameksistens med AI-stakken er i denne runden bare prøvd i flyging med ZGC (ren logg, like tall); resten er fra
   dok. 05. Shadere (Lightshade) er ikke prøvd i denne runden.
4. **Eget `TerrainStore` og kompakt format er ikke lenger en forutsetning for å bytte ut Sodium**, men er fortsatt
   neste steg etter rettingene: K2.2 (64 byte per quad), K2.7 (grafikkminne), K2.8 (opplastinger over 1 ms ved RD 20
   går ikke bort med budsjett alene så lenge formatet er 112 byte per quad), B-scenen (GPU-tid) og 1 %-lav i flyging.

---

## 6. Funn som bør følges opp

| Funn | Hvor | Alvor |
|---|---|---|
| En bit av en fjern trekrone (229 piksler) mangler i A ved RD 20 etter at synsvidden er økt fra 12 til 20 i samme økt; til stede ved direkte start på RD 20. 3 av 3 bildekjøringer, også etter 25 s. Fase 2 hadde ikke dette | Ukjent. Kandidater: grafens sett eller det nøyaktige synsfelt-/tåkekuttet (`graph`) og luftseksjons-hoppet (`mesh/BuildQueue`) når visningsområdet byttes ut | **Høyt – synlig feil, nytt i Fase 2.5.** Bør få en klienttest som øker synsvidden og sammenligner med vanilje |
| F3+A tar 3 253 ms (RD 20) og 4 764 ms (RD 32) til ro mot 756 og 1 518 ms i Fase 2; byggerne bruker under én kjerne i snitt | `mesh/BuildQueue` (bulk-modus, mating) og samspillet med grafen; `gpu/UploadBudget` ved RD 32 (3 272 utsatte opplastinger) | **Middels–høyt – tilbakegang mot Fase 1 og 2**, kap. 2.5 |
| CPU-tid per seksjon ved F3+A er 1,70–1,74 ms mot Fase 2s 1,09–1,20 ms ved RD 20 | `mesh` – trolig følge av funnet over (byggere som vekkes for én og én seksjon), ikke prøvd | Middels – én kjøring per celle |
| 1–23 frames med opplasting over 1,0 ms per flyging ved RD 20 (6 med Smooth FPS), 0–10 over 2 ms | `gpu/UploadBudget`: enkeltopplastinger som alene er større enn budsjettet | Middels – K2.8 |
| Grafen regnes om i 100 % av framene under panorering (60–97 µs); forberedelsen er 0,06–0,12 ms per frame mot Fase 2s 0,004–0,006 | `graph` (nøyaktig kutt i bevegelse) | Lavt på denne maskinen (FPS opp); bør måles på en CPU-begrenset maskin |
| Panorering i A ved RD 32 er ikke raskere enn Fase 2 (891 mot 911 FPS); `gpu.plan` 8 µs der | `graph` / `gpu/DrawPlan` ved store sett | Lavt – én kjøring hver |
| 1 %-lav i flyging ved RD 20 er 0,86 × Sodium med G1 (0,94 × med ZGC) | Vaniljens seksjonslager og opplasting (dok. 05 kap. 2.7) | Middels – K2.4 |

---

## 7. Forbehold

- Tallene gjelder én maskin, 1080p og ingen visning på skjerm. Alt i ro er GPU-begrenset her.
- **Rådataene finnes ikke lenger.** Arbeidskatalogen ble tømt mens økten pågikk (se vedlegget). Tabellene i dette
  dokumentet ble bygd fra resultatfilene før det skjedde og er det som står igjen; de kan ikke regnes ut på nytt.
  Teksten er skrevet etterpå, fra tabellene og fra det som ble skrevet ut underveis.
- Runden er målrettet: to til tre kjøringer i nøkkelcellene ved RD 20, én ved RD 12 og RD 32, én til to flyginger per
  kontrolloppsett (ZGC, AI-stakk, Smooth FPS). Kjøringene var svært like innbyrdes på den stille maskinen (se tabellen
  per kjøring), men forskjeller under 3 % mellom to oppsett er fortsatt innenfor støyen.
- Tallene fra dok. 05 kan ikke sammenlignes direkte med tallene her (maskinen var stillere nå; vaniljens flyging er
  30 % raskere enn i dok. 05). Sammenlign innenfor økten: kolonnene «(nå)».
- Flygingen er målt med G1 og fast 6 GB haug der ikke annet står. Frames over 33 ms og største frame sier mer om
  søppeltømmeren enn om rendereren (dok. 05 kap. 2.7).
- Better Grass sto på Fin (standard) i Chloride-kjøringene; Chloride er altså målt med litt mer geometri enn vanilje
  og Sodium.
- Sodium bygger alle lastede seksjoner, ikke bare de synlige. «Til ro etter F3+A» er derfor ikke like for like mot
  Sodium, og er ikke målt for Sodium i denne runden.
- K2.7 (grafikkminne i eget lager) og kravet om 64 byte per quad i K2.2 kan ikke måles før Chloride har eget
  terrenglager; `TerrainStore` er fortsatt vaniljens i `405304a`.
- AI-stakken er i denne runden bare målt i flyging med ZGC (én til to flyginger). Sameksistens i ro og panorering og
  bildet med stakken er fra dok. 05 (Fase 2) og er ikke prøvd på nytt.

## Vedlegg – slik ble målingene kjørt

Arbeidskatalogen var `/tmp/chloride-f25-bench/` (en kopi av `chloride/tools/bench`). Ingenting i `chloride/src/` er
endret, og ingenting er committet. **Arbeidskatalogen ble tømt rundt kl. 08.23–08.27, mens den siste serien gikk** – ikke av benkens egne skript.
Resultatfilene, frame-filene, loggene, kontrollbildene, verdenen og arbeidskopien av benken er borte; bare de fire
bildene fra `chloride-nograss s3` (RD 20) ligger igjen. Tabellene over ble bygd kl. 08.25 fra resultatfilene slik de
sto da. Den planlagte andre runden med ZGC- og Smooth FPS-flyginger ble derfor ikke kjørt, og kontrollbildet av
hullet kan ikke legges ved.

```
run3.sh prepare -Pb_sceneA=3184,100,4368        # verden + scener (frø 2080263), scene A låst til dok. 04
run3.sh bench <oppsett> <kjøring> <plan> [-Pb_lite=true] [-Pb_scenes=AB|C]
    oppsett: vanilla | sodium | chloride (F2.5) | chloride-f2 | chloride-f1 | chloride-smooth | chloride-nograss
    endelser: -stack (Lettfot + Kvikksteg + Skarpblikk + Lyssnar)  -zgc (-XX:+UseZGC)
    plan:    rd12 | rd20 | rd32 | shots
go.sh "<oppsett:kjøring:plan[:lite][:scener]> …" <navn>     # serien gjennom testkøen, den andre køplassen holdt
f2.py > out/tables.md ; f25.py > out/t25.md                 # tabellene (f25.py er ny i arbeidskopien: fasetabellen,
                                                            # flygingene og F3+A-tidslinja)
shottable.py > out/shots.md ; logcheck.py > out/logs.md     # kontrollbildene mot vanilje og loggkontrollen
doc/build06.py                                              # setter sammen dette dokumentet
```

Tillegg i arbeidskopien av benken (ikke i `chloride/`): oppsettet `chloride-f2` (Fase 2-jaren fra dok. 05) i
`run3.sh`, `f25.py` og `doc/build06.py`. Kjøringer i grunnlaget: `chloride` (`a1`, `b1`, `b2`, `b3`, `c1`, `s1`), `chloride-nograss` (`s1`), `chloride-f1` (`b3`), `chloride-f2` (`b3`, `c1`), `chloride-smooth` (`b3`), `chloride-zgc` (`b3`), `chloride-stack-zgc` (`b3`), `sodium` (`a1`, `b1`, `b2`, `c1`), `sodium-zgc` (`b3`), `vanilla` (`b1`, `s1`), og hullkontrollen `chloride-nograss` (`s3`, 25 s ventetid før bildet).

---

## 8. Verifisering av F2.6 (28e005d)

Målt 7. desember 2026 kl. 13.48–14.14. Samme maskin, metode og benk som over (`tools/bench`, kopiert til
`/tmp/chloride-f26-verify/`), verdenen laget på nytt med frø 2080263 og scene A låst til `3184,100,4368` (scenene ble
identiske med F2.5-øktens). Jar: `build/libs/chloride-0.1.0+26.3.jar` fra `28e005d` (sha256 `961c5cd0…c9097`),
standardinnstillinger. Kjøringer: `shots` (`vanilla s1`, `chloride s1`, `chloride-nograss s1`), `chloride b1` (RD 20:
A, B og flyging C) og `chloride c1` (RD 32: A). Én kjøring per celle.

**Maskinen var ikke stille:** andre agenters Gradle-jobber gikk utenom testkøen; fremmed last median 2,5 kjerner (F2.5:
0,1), maks 4,0; ett pass forkastet (flyging, 4,8 kjerner). GPU-en gikk på full klokke (median 1 905–1 935 MHz,
94–96 % utnyttelse, høyst 74 °C), så passene i ro er fortsatt GPU-begrenset. Seksjonstallene under er tellere, ikke
tider, og påvirkes ikke av lasten.

### 8.1 Bilde: RD 12 → RD 20 (mål 5)

| Scene | RD | Utsnitt | F2.5 Better Grass av | **F2.6 Better Grass av** | F2.5 Better Grass Fin | **F2.6 Better Grass Fin** |
|---|--:|---|--:|--:|--:|--:|
| A | 12 | kameraet i scenen | 0,001 % | **0,020 %** | 0,536 % | **0,335 %** |
| A | 12 | snudd 135°, ned 28° | 0,006 % | **0,001 %** | 0,084 % | **0,093 %** |
| A | 20 | kameraet i scenen | 0,011 % (hull) | **0,051 %** | 0,573 % | **0,354 %** |
| A | 20 | snudd 135°, ned 28° | 0,009 % | **0,011 %** | 0,082 % | **0,103 %** |
| B | 12 / 20 | begge | 0,068–0,512 % | **0,068–0,314 %** | 0,118–0,315 % | **0,000–0,161 %** |

(Andel piksler der en fargekanal avviker mer enn 32 av 255 fra vaniljens bilde i samme økt.)

- **Hullet er borte.** Piksler som er himmel hos Chloride, men terreng hos vanilje: **0** i alle fire A-bildene, med og
  uten Better Grass (F2.5: 229 i A RD 20). Den fjerne trekronen ved horisonten er på plass.
- **Resten av avviket er fallende løv, ikke terreng.** A RD 20 uten Better Grass (0,051 %, 1 048 piksler) er 42
  adskilte flekker på høyst 176 piksler. De fem største er slått opp og sammenlignet side om side med vaniljens bilde:
  alle er løvpartikler som bare finnes i det ene bildet. Utenom partiklene er terrenget pikselt likt. Grensen på
  0,001 % kan altså ikke prøves på hele bildet i denne scenen (partiklene alene gir 0,001–0,051 %), men terrenget holder
  den.
- **B:** samme støynivå som før (animerte teksturer), ingen hull eller artefakter å se.

### 8.2 F3+A (mål 4)

| Pass | | Seksjoner bygd | CPU-ms per seksjon | Til ro (ms) | 50 / 90 / 99 % opplastet (ms) | p99 / største frame (ms) |
|---|---|--:|--:|--:|---|---|
| A RD 20 | F2 (dok. 06) | 1 505 | 1,20 | 756 | 177 / 359 / 1 652 | 5,7 / – |
| A RD 20 | F2.5 | 1 411 | 1,70 | 3 253 | 1 254 / 2 255 / 3 801 | 2,6 / – |
| A RD 20 | **F2.6** | **2 483** | **1,04** | **763** | **251 / 514 / 1 321** | **9,4 / 14,0** |
| B RD 20 | F2 / F2.5 | 1 516 / 1 411 | 1,09 / 1,74 | 503 / 2 252 | 156 / 256 / 1 461 · 794 / 1 769 / 2 927 | – |
| B RD 20 | **F2.6** | **1 603** | **1,24** | **501** | **160 / 301 / 1 510** | **3,9 / 7,4** |
| A RD 32 | F2 / F2.5 | 2 746 / 2 308 | 1,58 / 1,60 | 1 518 / 4 764 | 410 / 880 / 1 142 · 963 / 1 708 / 4 647 | – · 6,1 / 18 |
| A RD 32 | **F2.6** | **5 695** | **1,17** | **4 208** | **1 830 / 3 206 / 3 697** | **49,7 / 327** |

- **RD 20: rettet.** 763 ms i A (Fase 2: 756 – likt innenfor 250 ms-oppløsningen) og 501 ms i B (Fase 2: 503).
  Halvparten av opplastingen er ferdig etter 251 ms (F2.5: 1 254). Byggerne mates nå: CPU-tid per seksjon er nede på
  1,04 ms (K2.5 ≤ 1,5 nådd ved F3+A).
- **RD 32: ikke rettet.** 4 208 ms til ro mot målet 1 518. Matingen er ikke lenger problemet – F2.6 bygger **5 695
  seksjoner mot 2 308 (F2.5) og 2 746 (F2)**, altså 2,1–2,5 ganger så mye. Framene under F3+A ved RD 32 er også blitt
  hakkete: 1 %-lav 11 FPS, p99 49,7 ms og én frame på 327 ms (F2.5: p99 6,1, største 18 ms).

### 8.3 Ytelse: ny tilbakegang

| Pass | F2.5 (FPS / 1 %-lav / p99 ms) | **F2.6** | Endring i median FPS | Seksjoner tegnet per frame F2.5 → **F2.6** | Quads per frame F2.5 → **F2.6** |
|---|---|---|--:|---|---|
| A RD 20 i ro | 1 300 / 469 / 1,73 | **1 088 / 413 / 1,63** | **−16 %** | 1 234 → **2 334** (+89 %) | 1,31 M → **1,71 M** |
| A RD 20 panorering | 1 325 / 421 / 1,76 | **1 138 / 409 / 1,92** | **−14 %** | 1 164 → **1 938** | 1,24 M → **1,57 M** |
| A RD 32 i ro | 897 / 438 / 1,91 | **612 / 373 / 2,21** | **−32 %** | 2 209 → **5 580** (+153 %) | 2,21 M → **3,57 M** |
| A RD 32 panorering | 891 / 390 / 2,11 | **629 / 287 / 2,85** | **−29 %** | 2 088 → **4 410** | 2,16 M → **3,28 M** |
| B RD 20 i ro | 1 081 / 530 / 1,39 | **1 044 / 477 / 1,48** | −3 % | 1 317 → **1 513** | 1,79 M → **1,85 M** |
| B RD 20 panorering | 1 896 / 519 / 1,27 | **1 686 / 523 / 1,32** | −11 % | 1 094 → **1 391** | 1,01 M → **1,12 M** |
| C RD 20 flyging | 1 973 / 226 / 2,38 | **1 753 / 183 / 3,02** | **−11 %** | 1 463 → **1 902** (+30 %) | 0,86 M → – |

- **F2.6 tegner langt flere seksjoner enn både F2.5 og Fase 2** (Fase 2: 1 328 i A RD 20, 2 307 i A RD 32 – det vaniljens
  liste gir), mens bildet er det samme som vaniljens. Ekstraseksjonene er altså skjult bak terreng. Med GPU-en på full
  klokke og 94–96 % utnyttelse går hele økningen i quads rett i frametid: A RD 32 i ro er nå **langsommere enn Sodium**
  (612 mot 767 FPS i F2.5-økten) og enn Fase 2 (840).
- **Lasten forklarer det ikke:** A RD 20 i ro ble målt med 0,6 kjerner fremmed last og gir 1 088 FPS (F2.5: 1 279–1 320
  i to kjøringer). Flygingen (4,0 kjerner fremmed last) er mer usikker, men seksjonstallet (1 902 mot 1 463) peker samme
  vei.
- **`gpu.plan`** i flyging: median **1,9 µs** (F2.5: 1,2–1,5), p99 69 µs (F2.5: 34–39) – fortsatt innenfor mål 2
  (≤ 5 µs). `graph.update` 42 µs (F2.5: 27–32). **Opplasting over 1 ms:** 92 frames i flyging (F2.5: 1–23), 1 over 2 ms,
  største 4,1 ms – følger av at mer bygges.
- **Trolig årsak (lest i koden, ikke prøvd med A/B):** `SectionGraph` legger hver seksjon søket går inn i uten mesh i
  `unbuilt`, og `BuildQueue` bygger dem alle (`scanUnbuilt`). Egen-grafen ser gjennom en seksjon som ikke er bygd ennå
  (den kjenner ikke tettheten), så den når også seksjoner som er skjult når naboene først er bygd – vaniljens søk ser
  ikke gjennom ubygde seksjoner og ber aldri om dem. I F2.5 ble disse aldri bygd og dermed aldri tegnet (og ett av dem
  var hullet); nå bygges og tegnes de alle. Neste steg: én A/B-kjøring med `-Dchloride.mesh.unbuiltInView=false`
  (bryteren finnes i `28e005d`) for å bekrefte, og deretter begrense listen til seksjoner som søket når gjennom bygde,
  åpne naboer (eller til det vaniljens liste mangler etter et bytte av synsvidde).

### 8.4 Logg

| Oppsett | Kjøringer | Unntak | NPE | Better Grass/Snow-advarsler | WARN/ERROR fra Chloride | Mixin-feil | Vulkan-feil | Andre WARN/ERROR |
|---|--:|--:|--:|--:|--:|--:|--:|--:|
| Vanilje | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Chloride F2.6 (`s1`, `b1`, `c1`) | 3 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Chloride F2.6, Better Grass av (`s1`) | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |

Oppstarten melder `TerrainDraw=gpu, SectionMesher=mesh, Rebuilds=mesh, Visibility=graph`. Det eneste utenom de felles
linjene er vaniljens «Something's taking too long» (serveren, 116 ms, én gang i `c1` under F3+A ved RD 32).

### 8.5 Status etter F2.6

| Punkt | F2.5 | F2.6 | Status |
|---|---|---|---|
| Hull etter RD 12 → 20 (K2.9) | 229 piksler mangler, varig | 0 hullpiksler; resten er løvpartikler | **Rettet** |
| F3+A RD 20 (≤ 756 ms) | 3 253 ms | 763 ms (B: 501) | **Rettet** (på Fase 2-nivå) |
| F3+A RD 32 (≤ 1 518 ms) | 4 764 ms | 4 208 ms, største frame 327 ms | **Ikke rettet** – bygger 2,5 × så mange seksjoner |
| Ytelse i ro / panorering / flyging | 1 300 / 1 325 / 1 973 FPS (A RD 20, C RD 20) | 1 088 / 1 138 / 1 753 FPS; A RD 32: 612 | **Ny tilbakegang:** −11 til −32 %, A RD 32 bak Sodium |
| Logg | ren | ren | **Nådd** |

**Konklusjon:** F2.6 retter hullet og F3+A ved RD 20, men `unbuiltInView` bygger og tegner seksjoner som er skjult
(+89 % seksjoner i A RD 20, +153 % i A RD 32). Det koster 11–32 % FPS og gjør F3+A ved RD 32 tregere enn målet.
**F2.6 er ikke klar til å erstatte Sodium.** Begrens listen over ubygde seksjoner, kjør de samme tre kjøringene på
nytt, og sjekk at seksjonstallet i ro er tilbake på F2.5-nivå (1 234 i A RD 20, 2 209 i A RD 32) og at hullet fortsatt
er borte.

## 9. Verifisering av F2.7

Målt 7. desember 2026 kl. 15.21–18.21 på samme maskin og med samme benk (`tools/bench`, kopiert til
`/tmp/chloride-f27-verify/`). Verdenen ble laget på nytt med frø 2080263 og scene A låst til `3184,100,4368`.
**F2.5, F2.6 og F2.7 ble målt i den samme verdenen i den samme økten**, med jarer bygd fra `405304a` (F2.5) og
`28e005d` (F2.6). Tallene i 9.3 og 9.4 kan derfor sammenlignes direkte. Tallene fra kapittel 2 og 8 kommer fra
andre verdener og andre økter. Vaniljes verdensgenerering er ikke blokk-identisk fra kjøring til kjøring, og
seksjonstallet i A RD 32 er 2 209 i kapittel 2, men 2 461 for den samme F2.5-koden i denne verdenen.

Den endelige F2.7-jaren har sha256 `da276461…07831`. Med den ble disse kjøringene gjort: `shots` (`chloride s2`,
`chloride-nograss s2`), `chloride b3` (RD 20: A, B og flyging C) og `chloride c3` (RD 32: A). Kjøringene `chloride s1`,
`b1` og `c1` brukte en mellomversjon uten den tidlige utløseren (9.1). Denne versjonen er lik den endelige i flyging,
i panorering og i ro etter at verdenen er bygd, men ikke i F3+A. GPU-en gikk på full klokke i alle passene:
median 1 890–1 920 MHz, 94–97 % utnyttelse og høyst 77 °C. Passene i ro er dermed GPU-begrenset.

Andre agenter belastet maskinen hardt. Fremmed last lå på median 0,3–3,3 kjerner per kjøring, og mellom kjøringene
på opptil 9 kjerner. Benken gjentok passene som hadde mer enn 4 kjerner fremmed last. Seksjonstallene er tellere og
påvirkes ikke av lasten. FPS-forskjeller under ca. 3 % er innenfor støyen.

### 9.1 Fiksen

F2.6s `unbuiltInView` er fjernet helt: `Visibility.unbuiltInView/unbuiltVersion`, listen over ubygde seksjoner i
`SectionGraph` og `scanUnbuilt` i `BuildQueue`. Egen-grafen er løsere enn vaniljes søk, fordi den ikke har vaniljes
60-blokksregel for siktlinje. Den legger derfor ikke lenger noe i byggekøen. Det som bygges, er igjen bare det
vaniljes strenge liste viser. F2.6s rettelse av bulkmodus i `BuildQueue` er beholdt: listen leses ved hver endring,
og bulkmodusen varer så lenge byggerne har arbeid.

Rotårsaken til hullet ligger i vaniljes `SectionOcclusionGraph`. Mellom kamerabevegelsene oppdaterer vanilje søket
bare trinnvis. En fjern nabo, mer enn 60 blokker unna, blir bare tatt med når hver seksjon på siktlinjen mot kameraet
allerede har en søkenode. Når nye chunker kommer i en bølge mens kameraet står i ro (økt synsvidde eller F3+A),
mangler disse nodene ofte ennå. Da forkaster vanilje naboen for godt, til kameraet flytter seg til en ny 8-blokkscelle.

Ny `BfsVisibility.refreshVanillaSearch` løser dette (vei A). Når ingen seksjon har fått sin første mesh på 250 ms,
kaller den `levelRenderer.sectionOcclusionGraph().invalidate()`. Det samme skjer når kameraet har stått i ro i
250 ms, byggekøen er tom (`hasRenderedAllSections`) og det har gått 50 ms uten ny førstemesh. Da kjører vaniljes eget,
strenge fullsøk på bakgrunnstråden. Det gjør det samme som en kameraflytting på 8 blokker gjør: det finner seksjonene
som ble forkastet, men ikke noe vanilje ellers ikke ville vist. Lister søket nye seksjoner, starter deres første
mesher neste runde. I ro stopper det etter den siste.

Brytere for A/B: `-Dchloride.graph.vanillaRefresh=false` og `-Dchloride.graph.vanillaRefreshQuietMs=<ms>`. Telleren
er `graph.vanillaRefreshes`.

Underveis ble to andre varianter målt og forkastet:

- **Bare 250 ms stillevindu:** F3+A tok ett vindu ekstra, 1 002 ms i A RD 20 og 751 ms i B.
- **Oppfrisking hver 300 ms mens førstemeshene strømmer inn:** gav 181 fullsøk i flygingen og p99 3,2–4,0 ms, og
  F3+A ble ikke raskere.

### 9.2 Hullet (K2.9)

**Klienttesten er beviset.** `GraphClientGameTest.renderDistanceRise` (RD 8 → 16 på stedet, flytting på 700 blokker og
tilbake, 8 retninger hver) hadde **0 synsstråler som endte i en ubygd seksjon i alle 24 stillingene, uten nye forsøk**,
i alle tre kjøringene av hele klientsuiten. Med `-Pchloride.graph.vanillaRefresh=false` og ellers lik kode
**feiler den samme testen**. Ved RD 8 → 16 på stedet, retning 45°, treffer 3 stråler seksjon (−11, 7, 0) 11 chunker
unna. Den seksjonen er ikke listet av vanilje, men egen-grafen når den, og den er fortsatt ubygd etter
40 ticks venting.

Testen har også fått to nye sjekker:

- Det tegnede settet er aldri større enn vaniljes liste + 10 % (F2.6: +11 til +42 %). Eksempel: RD 8 → 16 på stedet,
  retning 0°: 712 tegnet mot 809 listet (F2.6: 904 mot 814).
- Vaniljes søk startes faktisk på nytt.

**Bildene: 0 hullpiksler** (himmel hos Chloride, terreng hos vanilje) i alle åtte A-bildene fra `chloride s1`/`s2` og
`chloride-nograss s1`/`s2`. Uten Better Grass er A RD 20 så å si pikselidentisk med vanilje: 0 og 29 piksler avviker
mer enn 32 (0,000 og 0,001 %). I B er avviket vannflatens animasjon over hele havet (0,08–0,43 %, sjekket mot
differansebildet), ingen terrenghull. Hullet kom ikke frem i benken i denne økten, verken med `chloride-norefresh s1`
eller med F2.5-jaren (`chloride-f25 s1`): begge gav 0 hullpiksler i A. Det avhenger av timing og verden. Bildene
viser derfor at F2.7 ikke lager nye avvik, men de beviser ikke fiksen. Det gjør klienttestens A/B.

### 9.3 F3+A (samme verden)

| Pass | F2.5 | F2.6 | **F2.7** | F2.7 uten oppfrisking | Mål |
|---|--:|--:|--:|--:|--:|
| A RD 20 til ro / bygd | 3 757 ms / 1 420 | 754 ms / 2 500 | **760 ms / 1 482** | 505 ms / 1 469 | ≤ 800 ms |
| B RD 20 til ro / bygd | 1 754 ms / 1 403 | 501 ms / 1 605 | **752 ms / 1 459** | 501 ms / 1 428 | – |
| A RD 32 til ro / bygd | 4 557 ms / 2 186 | 4 711 ms / 5 718 | **2 098 ms / 2 849** (`c1`: 1 757) | 1 843 ms / 2 506 (6 kjerner last) | ≤ 1 600 ms |

«Til ro» måles med 250 ms oppløsning.

- **RD 20: nådd.** A er nede på F2.6-nivå (760 ms) og bygger 1 482 seksjoner, ikke 2 500. B bruker ett
  250 ms-steg mer enn F2.6: når bølgen er bygd, kan fullsøket fortsatt finne en håndfull seksjoner, og de bygges
  etterpå.
- **RD 32: mye bedre, men ikke nådd.** 1 757–2 098 ms mot 4 557 (F2.5) og 4 711 (F2.6), med 2 849 seksjoner bygd mot
  5 718 i F2.6. Målet på 1 600 ms nås ikke. Det samme gjelder F2.7 uten oppfrisking (1 843 ms), så resten ligger i
  bulkbyggingen, ikke i oppfriskingen. Største frame under F3+A ved RD 32 er 62 ms (F2.6: 380 ms).

### 9.4 Ytelse (samme verden)

Median FPS / 1 %-lav FPS / p99 ms, og seksjoner tegnet per frame.

| Pass | F2.5 | F2.6 | **F2.7** | Seksjoner F2.5 → F2.6 → **F2.7** |
|---|---|---|---|---|
| A RD 20 i ro | 1 267 / 394 / 1,94 | 1 069 / 400 / 2,06 | **1 233 / 424 / 1,82** (`b1`: 1 250) | 1 282 → 2 351 → **1 330** |
| A RD 20 panorering | 1 253 / 369 / 1,98 | 1 144 / 423 / 1,92 | **1 220 / 404 / 1,92** | 1 227 → 1 913 → **1 266** |
| A RD 32 i ro | 820 / 347 / 2,23 | 598 / 313 / 2,66 | **772 / 323 / 2,49** (`c1`: 776 / 352 / 2,19) | 2 461 → 5 599 → **2 652** |
| A RD 32 panorering | 887 / 307 / 2,67 | 619 / 275 / 3,10 | **765 / 325 / 2,52** | 2 140 → 4 371 → **2 602** |
| B RD 20 i ro | 1 065 / 507 / 1,45 | 1 045 / 484 / 1,54 | **1 059 / 481 / 1,45** | 1 346 → 1 513 → **1 362** |
| B RD 20 panorering | 1 850 / 452 / 1,33 | 1 574 / 492 / 1,49 | **1 701 / 472 / 1,39** (4,7 kjerner last; `b1`: 1 832 / 484 / 1,27) | 1 103 → 1 389 → **1 169** |
| C RD 20 flyging | 1 972 / 193 / 2,77 | 1 746 / 183 / 2,98 | **1 905 / 179 / 3,04** (3,1 kjerner last; `b1`: **1 968 / 224 / 2,50**) | 1 461 → 1 890 → **1 469** |

- **Hulelekkasjen er borte.** Seksjonstallene er tilbake på F2.5-nivå:
  - A RD 20: +4 % over F2.5 (F2.6: +83 %).
  - A RD 32: +8 % (F2.6: +128 %).
  - B: +1 %.
  - Flyging: +0,5 %.
- **FPS:**
  - A RD 20 og B ligger innenfor 3 % av F2.5.
  - Flygingen er på F2.5-nivå: `b1` gir 1 968 FPS og p99 2,50 ms med 0,2 kjerner last.
  - A RD 32 ligger 6 % under F2.5 (772–776 mot 820 FPS), fordi det tegnes 8 % flere seksjoner.
- **Hvor de ekstra seksjonene i A RD 32 kommer fra** (A/B i samme verden):
  - Uten oppfrisking tegner F2.7 2 561 seksjoner. Det er +100 over F2.5, og de kommer fra F2.6s lesing av listen i
    bulkmodus.
  - Oppfriskingen legger til 91 seksjoner (+3,6 %).
  - Alle står på vaniljes egen liste. Vanilje teller selv 2 827 synlige seksjoner i det samme bildet, så Chloride
    tegner fortsatt færre seksjoner enn vanilje.
- **Kapittel 8s mål** (~2 200 seksjoner og 850–900 FPS i A RD 32) ble satt ut fra tallene fra F2.5-økten. Den samme
  F2.5-koden gir 2 461 seksjoner og 820 FPS i denne verdenen. Målt mot samme verden er A RD 32 −6 %, ikke på
  F2.5-nivå.

### 9.5 Logg og tester

- **Logg:** 17 Chloride-kjøringer gav 0 `NullPointerException`, 0 WARN/ERROR fra Chloride, 0 mixin-feil og 0
  Vulkan-feil. Det eneste utenom vaniljes vanlige linjer er:
  - vaniljes serverprofiler, «Negative index in crash report handler», bare i benkens `_profile`-pass, og i alle
    versjoner;
  - «Something's taking too long» under F3+A ved RD 32: F2.5 1 gang, F2.6 11 ganger og F2.7 1–5 ganger.
- **`bygg`:** grønn, med `checkModuleBorders` 180 filer og 0 brudd.
- **`safe`:** grønn.
- **`klient`, endelig kjøring:** **grønn i alle 8 klasser**:

  | Klasse | client | core | ui | graph | mesh | gpu | anim/detail | compat |
  |---|---|---|---|---|---|---|---|---|
  | Sjekker | 28 | 66 | 70 | 860 | 146 | 475 | 85 | 41 |

  Det er 1 771 sjekker. Kjøringen gikk ved last 4,6–5,3, og PATCH-LONG «order only» var 0,139 ms.
- **PATCH-LONG under last:** de fire kjøringene før dette gikk ved last 10–14, mens benken og andre agenter brukte
  maskinen.
  - Alle fire hadde client, core, ui, graph og mesh grønne, og alle fire stoppet i `GpuClientGameTest` på
    mikromålingen PATCH-LONG «order only ≤ 0,15 ms». Verdiene var 0,20, 0,152, 0,19 og 0,152 ms.
  - Målingen er en syntetisk best-av-5 i DrawPlan på render-tråden og bruker ingen grafkode.
  - Kontrollkjøringer ved last cirka 4–5:
    - F2.6 (`28e005d`), hele `klient`: grønn, 0,138 ms.
    - GPU-, anim/detail- og compat-suitene alene med F2.7-koden: grønne, 0,095 ms.
    - F2.7, hele `klient` (over): grønn, 0,139 ms.

  Feilene skyldes altså lasten, ikke F2.7. Grensen på 0,15 ms har bare cirka 8 % margin når hele suiten kjøres, og
  bør vurderes for seg.

### 9.6 Status etter F2.7

| Punkt | F2.5 | F2.6 | F2.7 | Status |
|---|---|---|---|---|
| Hull etter økt synsvidde (K2.9) | finnes (kap. 3) | borte | borte. Klienttestens A/B viser at oppfriskingen fjerner hullet | **Nådd** |
| Seksjoner i ro, A RD 20 / RD 32 | 1 282 / 2 461 | 2 351 / 5 599 | 1 330 / 2 652 | **Hulelekkasjen er borte**, +4 / +8 % over F2.5 |
| F3+A RD 20 (≤ 800 ms) | 3 757 ms | 754 ms | 760 ms | **Nådd** |
| F3+A RD 32 (≤ 1 600 ms) | 4 557 ms | 4 711 ms | 1 757–2 098 ms | **Ikke nådd**, men 2,2–2,7 × raskere enn F2.5 og F2.6 |
| Flyging C RD 20 | 1 972 FPS / p99 2,77 | 1 746 / 2,98 | 1 968 / 2,50 (ro) – 1 905 / 3,04 (last) | **F2.5-nivå** |
| A RD 32 i ro | 820 FPS | 598 FPS | 772–776 FPS | **−6 % mot F2.5**, +29 % mot F2.6 |
| Logg | ren | ren | ren | **Nådd** |
| `bygg` / `klient` (8 klasser) / `safe` | | | grønn / grønn, 1 771 sjekker / grønn | **Nådd**, men PATCH-LONG feiler ved last 10–14 (9.5) |

**Konklusjon:** F2.7 retter hullet ved roten, i vaniljes eget søk, og bygger bare det vaniljes strenge liste viser.
Hulelekkasjen fra F2.6 er borte, og RD 20 er tilbake på F2.5-nivå med F3+A på 760 ms. RD 32 står igjen: der tegnes
8 % flere seksjoner enn i F2.5 (−6 % FPS), og F3+A tar 1,8–2,1 s mot målet 1,6 s. Begge deler kommer for det meste
fra bulklesingen av vaniljes liste, ikke fra oppfriskingen.
