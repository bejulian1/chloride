# 05 – Fase 2B: ekte RTX 2080 Vulkan-benchmark av Chloride Fase 2

**Chloride Fase 2 (F2-A–F2-D, `main` `a5a4547`) mot Chloride Fase 1, vanilje Minecraft 26.3 og Sodium 0.9.3-beta.1 –
samme økt, samme scener, og med hele den egenbygde ytelsesstakken (Lettfot, Kvikksteg, Skarpblikk, Lyssnar) i
flyging.**

Målt 6. desember 2026 på referansemaskinen fra [02_baseline_og_arkitektur.md](02_baseline_og_arkitektur.md) (RTX 2080,
Vulkan, 1920×1080, hodeløst, uten lyd, gjennom testkøen). KPI-ene det vises til (K1.x, K2.x, K3.x) er definert i
kapittel 14 der. Forrige runde er [04_fase1_rtx2080_benchmark.md](04_fase1_rtx2080_benchmark.md). Dette dokumentet
svarer på fire spørsmål: hva har Fase 2 flyttet siden Fase 1, holder Fase 2 målene sine mot Sodium, er bildet og
loggen rene under Vulkan, og er Chloride klar for Fase 3 og kompakt vertexformat.

Maskinen var stille til rundt kl. 22.35 og travlere etterpå (andre agenters jobber). Alle pass i grunnlaget har høyst
4,0 fremmede kjerner i bruk (median 1,1; ni av ti under 2,2); pass over grensen ble kjørt om, og ett er forkastet.
Fase 1-jaren fra dok. 04 er målt på nytt i samme økt, så **Fase 1 → Fase 2 er sammenlignet under like forhold**, ikke
mot de mer belastede tallene i dok. 04. Kontrollkjøringene (bryterne, Smooth FPS, ZGC) ble målt til slutt, kl.
02.05–02.36, på stille maskin; et første forsøk falt ut fordi `/tmp` gikk full av andre jobber, og den andre runden
ved RD 12 og 32 ble droppet av samme grunn.

## Kortversjon

Hver celle: **median FPS / 1 %-lav FPS / median frametid (ms) / p99 (ms)**. Frametid ÷ under 1 betyr at Fase 2 er
raskere.

| Scene | RD | Pass | Vanilje | Chloride Fase 1 (samme økt) | Chloride Fase 2 | Sodium 0.9.3-beta.1 | F2 ÷ vanilje (frametid) | F2 ÷ F1 (frametid) | F2 ÷ Sodium (frametid) | F2 ÷ Sodium (p99) | Andel av Sodium-gapet tettet |
|---|--:|---|---|---|---|---|--:|--:|--:|--:|--:|
| A | 12 | i ro | 1 395 / 365 / 0,717 / 1,67 | 1 924 / 390 / 0,520 / 1,44 | **1 945 / 375 / 0,514 / 1,56** | 1 938 / 483 / 0,516 / 1,38 | 0,72 | 0,99 | 1,00 | 1,13 | 101 % |
| A | 12 | panorering | 1 461 / 464 / 0,685 / 1,51 | 1 921 / 508 / 0,520 / 1,29 | **1 883 / 511 / 0,531 / 1,43** | 1 898 / 528 / 0,527 / 1,17 | 0,78 | 1,02 | 1,01 | 1,22 | 97 % |
| A | 20 | i ro | 786 / 318 / 1,272 / 2,39 | 1 228 / 388 / 0,815 / 2,02 | **1 219 / 425 / 0,820 / 1,82** | 1 199 / 385 / 0,834 / 1,82 | 0,64 | 1,01 | 0,98 | 1,00 | 103 % |
| A | 20 | panorering | 874 / 308 / 1,144 / 2,42 | 1 264 / 429 / 0,791 / 1,82 | **1 217 / 412 / 0,822 / 1,81** | 1 184 / 400 / 0,844 / 1,77 | 0,72 | 1,04 | 0,97 | 1,02 | 108 % |
| A | 32 | i ro | 495 / 222 / 2,021 / 3,44 | 804 / 327 / 1,244 / 2,48 | **777 / 277 / 1,286 / 2,40** | 760 / 374 / 1,317 / 1,92 | 0,64 | 1,03 | 0,98 | 1,25 | 104 % |
| A | 32 | panorering | 617 / 226 / 1,621 / 2,96 | 943 / 349 / 1,061 / 2,27 | **874 / 406 / 1,144 / 1,96** | 687 / 339 / 1,456 / 2,34 | 0,71 | 1,08 | 0,79 | 0,84 | 288 % |
| B | 12 | i ro | 1 389 / 419 / 0,720 / 1,61 | 1 620 / 485 / 0,618 / 1,59 | **1 616 / 501 / 0,619 / 1,58** | 1 700 / 483 / 0,588 / 1,56 | 0,86 | 1,00 | 1,05 | 1,02 | 77 % |
| B | 12 | panorering | 2 637 / 469 / 0,379 / 1,28 | 2 911 / 581 / 0,344 / 1,05 | **2 842 / 550 / 0,352 / 1,15** | 3 081 / 580 / 0,325 / 0,99 | 0,93 | 1,02 | 1,08 | 1,16 | 50 % |
| B | 20 | i ro | 897 / 298 / 1,115 / 2,61 | 1 061 / 430 / 0,942 / 1,82 | **1 060 / 474 / 0,944 / 1,65** | 1 128 / 449 / 0,886 / 1,73 | 0,85 | 1,00 | 1,06 | 0,95 | 75 % |
| B | 20 | panorering | 1 277 / 346 / 0,783 / 2,10 | 1 761 / 485 / 0,568 / 1,47 | **1 688 / 490 / 0,592 / 1,54** | 1 911 / 509 / 0,523 / 1,29 | 0,76 | 1,04 | 1,13 | 1,19 | 73 % |
| C | 12 | flyging | 3 200 / 288 / 0,312 / 2,04 | 4 439 / 389 / 0,225 / 1,47 | **4 049 / 393 / 0,247 / 1,46** | 4 385 / 445 / 0,228 / 1,16 | 0,79 | 1,10 | 1,08 | 1,26 | 78 % |
| C | 20 | flyging | 693 / 90 / 1,443 / 7,30 | 1 860 / 171 / 0,538 / 3,74 | **1 664 / 172 / 0,601 / 3,34** | 1 938 / 209 / 0,516 / 2,98 | 0,42 | 1,12 | 1,16 | 1,12 | 91 % |

- **I ro er Fase 2 lik Fase 1 og lik Sodium i skogscenen (A):** 1 945 / 1 219 / 777 FPS ved RD 12 / 20 / 32 mot
  Sodiums 1 938 / 1 199 / 760 og vaniljens 1 395 / 786 / 495. Alt i ro er GPU-begrenset på denne maskinen, og Fase 2
  har ikke endret geometrien, så FPS i ro skulle ikke flytte seg – og gjør det ikke (Fase 2 ÷ Fase 1: 0,99–1,03 ×).
- **I blokkbyen (B) ligger Chloride fortsatt 5–6 % bak Sodium i ro** og 8–13 % under panorering. Det er GPU-tid, ikke
  CPU (rendertråden bruker mindre enn Sodiums også her). Her har Fase 2 ikke flyttet noe, og K2.1 er ikke nådd i B.
- **Rendertrådens CPU-bruk er det store framskrittet.** I ro bruker rendertråden 0,36 ms per frame i A ved RD 20 mot
  Fase 1s 0,52 ms, Sodiums 0,45 ms og vaniljens 1,17 ms. Ved RD 32: 0,35 mot 0,60 / 0,52 / 2,12 ms. **Chloride bruker
  nå 14–32 % mindre rendertråd-CPU enn Sodium i ro.** Uthentingen (`extract`), som var hele CPU-gapet i dok. 04, er
  nede fra 0,217 til 0,060 ms (Sodium 0,090 ms).
- **Tegneforberedelsen under panorering er borte:** 0,0051 ms per frame i A ved RD 20 mot Fase 1s 0,1516 ms, Sodiums
  0,0109 ms og vaniljens 0,4252 ms. Grafen regnes ikke om og planen bygges ikke om når kameraet bare snur seg (0 fulle
  ombygginger per 1000 frames mot 43–323 i Fase 1). **K1.3, som sto åpen etter Fase 1, er nådd.**
- **Flyging er blitt jevnere, men ikke raskere, og Sodium er fortsatt foran.** Ved RD 20 (median av 5 flyginger per
  oppsett): Fase 2 1 664 FPS, 1 %-lav 172 FPS, p99 3,34 ms. Fase 1 i samme økt: 1 860 / 171 / 3,74. Sodium: 1 938 /
  209 / 2,98. Vanilje: 693 / 90 / 7,30. P99 er 11 % bedre enn Fase 1, men **median-FPS er 11 % lavere enn Fase 1**
  (kap. 2.6: vernesonen rundt synsfeltet gir 11–12 % flere seksjoner å tegne og står for halve tapet – uten den måler
  flygingen 1 760 FPS – og `DrawPlan.prepare` for resten), og mot Sodium står p99 på 1,12 × og 1 %-lav på 0,82 ×.
  **K2.4 er ikke nådd.**
- **Lange opplastinger er blitt sjeldne, men ikke på grunn av opplastingsbudsjettet:** frames der chunk-opplastingen
  tar over 2 ms faller fra 11–29 per flyging (Fase 1) til 1–3, og den største fra 3,6–4,1 til 2,2–2,6 ms – men tallene
  er de samme med budsjettet slått av. Budsjettet biter først med Smooth FPS (12–25 frames over 1 ms, største 1,5 ms),
  og **K2.8 («ingen») er ikke nådd** der heller. Tegnesegmentet i de tregeste 1 % av framene er fortsatt 2,47 ms mot
  Sodiums 0,78 ms (Fase 1 2,83 ms). Det er her gapet til Sodium i flyging sitter.
- **Frames over 33 ms finnes i alle oppsett og er GC-pauser** (5 hos Fase 2, 7 hos Sodium, 8 hos vanilje per 45 s
  flyging ved RD 20). **Hele AI-ytelsesstakken fjerner dem ikke** (4 frames over 33 ms, største frame 118 ms), selv om
  den kutter JVM-ens allokering i flyging med 32 %. Pausene er lengre hos Chloride og vanilje enn hos Sodium fordi den
  levende haugen vokser 2–3 ganger så mye under flyging med vaniljens seksjonslager (kap. 2.7). **Med ZGC er de
  borte:** 0 frames over 33 ms og største frame 19–20 ms hos Chloride (24 ms hos Sodium), men forholdet til Sodium i
  p99 og 1 %-lav er det samme.
- **Mesheren holder:** 1,1–1,3 CPU-ms per seksjon ved F3+A mot vaniljens 5,2–6,9. Avviket `A_rd32_turn` fra dok. 04 er
  borte (2,1 CPU-ms, p99 19 ms; det var last, ikke kode).
- **Bildet er riktig og loggen er ren.** Uten Better Grass er Chloride piksel-lik vanilje i skogen (høyst 0,001 %
  avvikende piksler), ingen hull eller artefakter i kontrollbildene, bildet med hele AI-stakken er likt bildet uten,
  Better Grass (Fin) virker, og oppstarts-NPE-en fra Fase 1 er borte: 0 unntak, 0 Better Grass-advarsler og 0
  Chloride-advarsler i loggene (kap. 3).
- **Anbefaling:** Fase 2 kan ikke lukkes formelt ennå (K2.4 og K2.8 er ikke nådd, deler av K2.1, K2.2 og K2.5 står
  åpne, og K2.7 er ikke bygd). Kompakt vertexformat bør nå gjøres, men **sammen med eget terrenglager** og begrunnet
  med opplastingsmengde, B-scenen og grafikkminne – ikke med FPS i skog (kap. 5).

### Fase 1 → Fase 2 → Sodium

«dok. 04» er tallene fra forrige runde (travel maskin); «nå» er målt i denne økten med samme jar.

| Scene | RD | Pass | Vanilje (dok. 04) | Vanilje (nå) | Chloride F1 (dok. 04) | Chloride F1 (nå) | Chloride F2 | Sodium (dok. 04) | Sodium (nå) | F2 ÷ F1 nå (frametid) | F2 ÷ Sodium (frametid) | F2 ÷ Sodium (p99) | F1 ÷ Sodium i dok. 04 (frametid / p99) |
|---|--:|---|---|---|---|---|---|---|---|--:|--:|--:|---|
| A | 12 | i ro | 1 434 / 331 / 0,698 / 1,88 | 1 395 / 365 / 0,717 / 1,67 | 1 961 / 338 / 0,510 / 1,71 | 1 924 / 390 / 0,520 / 1,44 | **1 945 / 375 / 0,514 / 1,56** | 1 934 / 467 / 0,517 / 1,43 | 1 938 / 483 / 0,516 / 1,38 | 0,99 | 1,00 | 1,13 | 0,99 / 1,20 |
| A | 12 | panorering | 1 448 / 345 / 0,691 / 2,19 | 1 461 / 464 / 0,685 / 1,51 | 1 927 / 454 / 0,519 / 1,52 | 1 921 / 508 / 0,520 / 1,29 | **1 883 / 511 / 0,531 / 1,43** | 1 882 / 477 / 0,531 / 1,40 | 1 898 / 528 / 0,527 / 1,17 | 1,02 | 1,01 | 1,22 | 0,98 / 1,09 |
| A | 20 | i ro | 775 / 271 / 1,291 / 3,01 | 786 / 318 / 1,272 / 2,39 | 1 185 / 336 / 0,844 / 2,33 | 1 228 / 388 / 0,815 / 2,02 | **1 219 / 425 / 0,820 / 1,82** | 1 189 / 404 / 0,841 / 2,01 | 1 199 / 385 / 0,834 / 1,82 | 1,01 | 0,98 | 1,00 | 1,00 / 1,16 |
| A | 20 | panorering | 866 / 278 / 1,154 / 2,55 | 874 / 308 / 1,144 / 2,42 | 1 224 / 333 / 0,817 / 2,46 | 1 264 / 429 / 0,791 / 1,82 | **1 217 / 412 / 0,822 / 1,81** | 1 174 / 417 / 0,852 / 1,79 | 1 184 / 400 / 0,844 / 1,77 | 1,04 | 0,97 | 1,02 | 0,96 / 1,37 |
| A | 32 | i ro | 471 / 163 / 2,125 / 5,00 | 495 / 222 / 2,021 / 3,44 | 755 / 301 / 1,325 / 2,76 | 804 / 327 / 1,244 / 2,48 | **777 / 277 / 1,286 / 2,40** | 759 / 282 / 1,317 / 2,59 | 760 / 374 / 1,317 / 1,92 | 1,03 | 0,98 | 1,25 | 1,01 / 1,07 |
| A | 32 | panorering | 558 / 185 / 1,793 / 4,45 | 617 / 226 / 1,621 / 2,96 | 905 / 259 / 1,105 / 3,12 | 943 / 349 / 1,061 / 2,27 | **874 / 406 / 1,144 / 1,96** | – | 687 / 339 / 1,456 / 2,34 | 1,08 | 0,79 | 0,84 | – / – |
| B | 12 | i ro | 1 393 / 376 / 0,718 / 1,84 | 1 389 / 419 / 0,720 / 1,61 | 1 624 / 490 / 0,616 / 1,40 | 1 620 / 485 / 0,618 / 1,59 | **1 616 / 501 / 0,619 / 1,58** | 1 698 / 501 / 0,589 / 1,30 | 1 700 / 483 / 0,588 / 1,56 | 1,00 | 1,05 | 1,02 | 1,05 / 1,08 |
| B | 12 | panorering | 2 354 / 378 / 0,425 / 1,80 | 2 637 / 469 / 0,379 / 1,28 | 2 838 / 536 / 0,352 / 1,05 | 2 911 / 581 / 0,344 / 1,05 | **2 842 / 550 / 0,352 / 1,15** | 2 819 / 548 / 0,359 / 1,04 | 3 081 / 580 / 0,325 / 0,99 | 1,02 | 1,08 | 1,16 | 0,98 / 1,01 |
| B | 20 | i ro | 748 / 275 / 1,391 / 3,27 | 897 / 298 / 1,115 / 2,61 | 1 056 / 410 / 0,947 / 1,73 | 1 061 / 430 / 0,942 / 1,82 | **1 060 / 474 / 0,944 / 1,65** | 1 122 / 403 / 0,891 / 1,80 | 1 128 / 449 / 0,886 / 1,73 | 1,00 | 1,06 | 0,95 | 1,06 / 0,96 |
| B | 20 | panorering | 841 / 220 / 1,194 / 3,71 | 1 277 / 346 / 0,783 / 2,10 | 1 679 / 423 / 0,596 / 1,61 | 1 761 / 485 / 0,568 / 1,47 | **1 688 / 490 / 0,592 / 1,54** | 1 830 / 500 / 0,547 / 1,34 | 1 911 / 509 / 0,523 / 1,29 | 1,04 | 1,13 | 1,19 | 1,09 / 1,20 |
| C | 12 | flyging | 2 893 / 254 / 0,346 / 2,45 | 3 200 / 288 / 0,312 / 2,04 | 4 157 / 335 / 0,241 / 1,85 | 4 439 / 389 / 0,225 / 1,47 | **4 049 / 393 / 0,247 / 1,46** | 4 207 / 351 / 0,238 / 1,72 | 4 385 / 445 / 0,228 / 1,16 | 1,10 | 1,08 | 1,26 | 1,01 / 1,07 |
| C | 20 | flyging | 497 / 67 / 2,023 / 9,56 | 693 / 90 / 1,443 / 7,30 | 1 525 / 129 / 0,684 / 5,39 | 1 860 / 171 / 0,538 / 3,74 | **1 664 / 172 / 0,601 / 3,34** | 1 843 / 184 / 0,543 / 3,44 | 1 938 / 209 / 0,516 / 2,98 | 1,12 | 1,16 | 1,12 | 1,26 / 1,57 |

### KPI-status for Fase 2

| KPI | Mål | Målt | Status |
|---|---|---|---|
| K2.1 Frametid i ro | F ≤ 1,05 × Sodium i alle A/B-pass ved RD 12/20/32 | A: 0,79–1,01 ×. B i ro: 1,05–1,06 ×; B panorering: 1,08–1,13 × | **Delvis.** Nådd i alle seks A-pass. Ikke i B (GPU-tid; uendret fra Fase 1) |
| K2.2 GPU | GPU ≤ 1,05 × Sodium; høyst 64 byte vertexdata per quad | GPU: A 0,85–0,97 ×, B 1,02–1,05 ×. Vertexdata: 112 byte per quad (vaniljens format, `block28`) | **Delvis.** GPU-tida er innenfor (B ved RD 20 på grensen). Kompakt format er ikke bygd |
| K2.3 Rendertrådens CPU | ≤ 1,10 × Sodium i ro; under panorering ikke flere JVM-kjerner enn Sodium | I ro 0,68–0,86 × (Fase 1: 0,97–1,15 ×). Panorering: 0,48–0,62 JVM-kjerner mot Sodiums 1,52–1,66 | **Oppfylt** med god margin |
| K2.4 Flyging | P99 ≤ 1,10 × Sodium og 1 %-lav ≥ 0,90 × Sodium ved RD 12 og 20; ingen frame over 33 ms | RD 20: P99 1,12 ×, 1 %-lav 0,82 ×. RD 12: 1,26 × og 0,88 ×. Frames over 33 ms per flyging ved RD 20: 5 (Sodium 7, vanilje 8), med AI-stakken 4 | **Ikke nådd.** P99 er 2 prosentpoeng unna ved RD 20 og 16 ved RD 12; 1 %-lav er 8 prosentpoeng unna ved RD 20 og 2 ved RD 12. Frames over 33 ms er GC-pauser i alle oppsett; med ZGC er det 0 hos både Chloride og Sodium (største frame 19 og 24 ms), men forholdet til Sodium er det samme (P99 1,13 ×, 1 %-lav 0,81 ×; kap. 2.7) |
| K2.5 Mesh | ≤ 1,5 CPU-ms per seksjon i A; samlet allokering under flyging ≤ 0,5 × Sodium | F3+A: 1,18–1,32 ms; snuing: 1,67–2,07 ms. Allokering i flyging 0,78 × Sodium (med AI-stakken hos begge: 0,73 ×) | **Delvis.** CPU-tid nådd ved F3+A, ikke under snuing; allokeringsmålet ikke nådd |
| K2.6 Full ombygging (F3+A) | Det synlige ferdig ≤ 1,0 × vaniljens tid; alt lastet ≤ 1,2 × Sodiums tid | 0,50–0,75 × vanilje ved RD 12 og 20; 1,01 × ved RD 32. Chloride bygger ikke alt lastet | **Oppfylt ved RD 12 og 20, på grensen ved RD 32** – og tregere enn Fase 1 (kap. 2.9) |
| K2.7 Minne | `gpu.vram.bytes` ≤ 0,60 × vaniljens terreng ved RD 20 | `TerrainStore` er vaniljens; telleren finnes ikke | **Ikke bygd** |
| K2.8 Opplasting | Med Smooth FPS: ingen frame der opplasting tar over 1,0 ms | Med Smooth FPS (to flyginger): 12 og 25 frames med opplasting over 1 ms, 0 og 2 over 2 ms; største 1,48 ms i den stille kjøringen. Uten Smooth FPS: 22–101 over 1 ms, 1–3 over 2 ms, største 2,2–2,6 ms (Fase 1: 119–180, 11–29 og 3,6–4,1 ms) | **Ikke nådd.** Smooth FPS reduserer antallet, men «ingen» holder ikke med 112 byte per quad (kap. 2.8) |
| K2.9 Riktig bilde | Som K1.10, også med kompakt format, OIT og Better Grass Rask/Fin | Uten Better Grass: 0,000–0,001 % avvikende piksler i A. Better Grass Fin gir de ventede feltene og ellers ingenting. Kompakt format og OIT finnes ikke ennå | **Oppfylt for det som er bygd** (kap. 3) |

### KPI-status for Fase 1, målt på nytt

| KPI | Mål | Målt i dok. 04 (Fase 1) | Målt nå (Fase 2) | Status |
|---|---|---|---|---|
| K1.1 Ingen tilbakegang | F og P99 ≤ 1,02 × vanilje i alle pass | F 0,34–0,86 ×; P99 0,43–0,97 × | F 0,64–0,93 ×; P99 0,63–0,98 × (i ro og panorering); flyging F 0,42–0,79 ×, P99 0,46–0,72 × | **Oppfylt** mot vanilje. (Mot Fase 1 er median frametid i flyging 10–12 % høyere, kap. 2.6) |
| K1.2 Rendertrådens CPU i ro | ≤ 0,60 × vanilje ved RD 20, ≤ 0,50 × ved RD 32 (A) | 0,37 × og 0,28 × mot dagens vanilje; 0,70 × og 0,52 × mot stille baseline – ikke avgjort | 0,31 × og 0,17 ×; mot stille baseline 0,43 × og 0,25 × | **Oppfylt** (avgjort) |
| K1.3 Tegneforberedelse | ≤ 0,03 ms i ro ved RD 20; ≤ 0,25 × vanilje under panorering; søppel ≤ 0,40 × | I ro 0,009 ms; panorering 0,27–0,43 × i A – **ikke nådd** | I ro 0,008 ms; panorering 0,008–0,020 ×; søppel 0,06–0,15 × | **Oppfylt** (var delvis) |
| K1.4 GPU med flate-culling | ≥ 30 % quads cullet i A; GPU ≤ 0,88 ×; F ≤ 0,90 × ved RD 20 og 32 | 41–42 %; GPU 0,64 × og 0,63 ×; F 0,65 × og 0,62 × | 40–42 %; GPU 0,65 × og 0,62 ×; F 0,64 × og 0,64 × | **Oppfylt** |
| K1.5 Mesh-tid | ≤ 0,50 × vaniljens CPU-ms per seksjon (A og B) | 0,18–0,29 ×; avvik `A_rd32_turn` 0,52 × | 0,17–0,26 ×; `A_rd32_turn` 0,26 × | **Oppfylt**, avviket er borte |
| K1.6 Allokering i mesheren | ≤ 0,25 × vaniljens byte per seksjon | A 0,02 ×, B 0,03–0,17 × | 0,01–0,14 × | **Oppfylt** |
| K1.7 Flyging, RD 20 | P99 ≤ 0,75 ×; 1 %-lav ≥ 1,3 ×; ikke flere frames over 16,7 ms | P99 0,56 ×; 1 %-lav 1,93 × | P99 0,46 ×; 1 %-lav 1,91 ×; 6 mot 10 frames over 16,7 ms | **Oppfylt** |
| K1.8 Reserve | < 1 % reserveblokker; 0 seksjoner til vaniljekompilatoren | 0,00 % og 0 | 0,00 % og 0 i alle pass | **Oppfylt** |
| K1.9 Animasjon | Bare sprites i bildet animeres; ingen frossen tekstur | 3–13 av 56 per tick | 3–13 av 56 per tick; vann, lava og sculk er i ulik fase mellom bildene, altså i bevegelse | **Oppfylt så langt stikkprøven rekker** |
| K1.10 Riktig bilde | ≤ 0,1 % avvikende piksler mot vanilje (Better Grass Av) | Ikke avgjort | A: 0,000–0,001 % i alle fire bildene. B: 0,000–0,139 %. To vaniljeoppstarter avviker selv 0,112–0,302 % fra hverandre i B (animerte teksturer i ulik fase) og 0,000–0,001 % i A | **Oppfylt i A.** I B ligger Chloride under vaniljens eget støygulv; grensen 0,1 % kan ikke prøves i B slik scenen er (kap. 3) |
| K1.11 Sameksistens | Søstermoddene hver for seg og sammen, uten feil i loggen | Ikke målt | Alle fire sammen: oppstart, scene A og B i ro og panorering og tre flyginger uten feil i loggen. Bildet med stakken er likt standardoppsettets (høyst 0,001 % avvik i A). Hver for seg er ikke prøvd | **Oppfylt for alle sammen**; enkeltvis ikke målt |

### Hvor står Chloride mot Fase 3-målene?

| KPI | Mål | Målt nå | Avstand |
|---|---|---|---|
| K3.1 Frametid i ro | F ≤ 0,95 × Sodium ved RD 20 og 32 (A og B), ≤ 1,00 × ved RD 12 | A: 1,00 × / 0,98 × / 0,98 × (RD 12 / 20 / 32); B: 1,05 × / 1,06 × | A: 3 prosentpoeng unna ved RD 20 og 32. B: 10 prosentpoeng unna. Maskinen er GPU-begrenset i ro, så bare færre eller billigere trekanter flytter dette |
| K3.2 Flyging | P99 ≤ 0,90 × Sodium, 1 %-lav ≥ 1,10 × Sodium, største frame ≤ 25 ms | P99 1,12 ×, 1 %-lav 0,82 ×, største frame 89 ms (Sodium 68 ms); med ZGC 19 ms (Sodium 24 ms) | Langt unna. Krever at mottak og opplasting av seksjoner flyttes ut av vaniljens løype, og at pakkene leveres med en søppeltømmer uten lange pauser (kap. 2.7) |
| K3.6 Utholdenhet | 30 min flyging ved RD 20 uten krasj, minnevekst eller frame over 50 ms | Ikke målt (flygingene her er 45 s) | – |

---

## 1. Maskin, versjoner og metode

| | |
|---|---|
| GPU | NVIDIA GeForce RTX 2080, driver 610.43.02, Vulkan (`--graphicsBackend vulkan`, bare NVIDIA-ICD) |
| CPU / minne | Ryzen 7 2700X (8 kjerner / 16 tråder), 46 GB |
| Spill | Minecraft 26.3, Fabric Loader 0.19.5, Fabric API 0.164.0+26.3, JDK 25.0.4.1, `-Xms6G -Xmx6G`, G1 (standard) |
| Oppsett | **Vanilje** = spillet + Fabric API · **Sodium** = 0.9.3-beta.1 · **Chloride F2** = `build/libs/chloride-0.1.0+26.3.jar` fra `a5a4547` (sha256 `8d9f17e0…67b5`), standardinnstillinger: flate-culling på, Better Grass Fin, Smooth FPS av · **Chloride F1** = jaren fra dok. 04 (`4f65690`, sha256 `1a04e37b…1142`), målt på nytt i samme økt |
| AI-stakken | Lettfot 2.0.0 (`claude-optimalisering`), Kvikksteg 2.0.0, Skarpblikk 1.1.0, Lyssnar 1.0.0 – de bygde jarene fra `eventyrverk-modpack/steinverk/dist/`, alle fire sammen (`Chloride F2 + AI-stakk`) |
| Chloride-tjenester i F2-kjøringene | `SectionMesher=mesh, TerrainDraw=gpu, Visibility=graph, SpriteUsage=anim, Rebuilds=mesh`; `TerrainStore` og `LightOverlay` er fortsatt vaniljens (`fallback`). Loggen: «draw plan on vanilla's buffers (block28)» |
| Bilde | 1920×1080 på egen Xvfb-skjerm, ingen synlige vinduer, lyd dempet, alle kjøringer gjennom `tools/testko/testko.sh` med `< /dev/null` |

Metoden er den fra dok. 02 kap. 2 og dok. 04: `chloridebench`-modden styrer kamera og pass, måler hver frame rundt
`Minecraft.runTick`, viser ikke bildet (ingen vsync) og holder én frame i lufta med et GPU-gjerde. Passene er `_fixed`
(kamera i ro, 12 s), `_pan` (20°/s, 18 s), `_sync` (rendertråden venter på GPU-en etter hver frame, så CPU og GPU kan
skilles), `_profile` (vaniljens profiler), `_reload`/`_turn` (F3+A og snuing, for meshing) og `C_rdNN_fly` (45 s
flyging inn i nye chunker med 30 blokker/s). Scenene er A (tett jungel), B (blokkby med glass, vann, lava) og C
(flyging) i verdenen med frø 2080263. Verdenen er laget på nytt, og scenekoordinatene er låst til de samme som i dok.
04 (A RD 20: 15 839 seksjoner med innhold mot 15 829 den gangen).

**Det leseren må kjenne til om denne runden:**

- **Delt maskin, stille mesteparten av økten.** Spillet kjørte i et eget systemd-område med `CPUWeight=10000`, den
  andre køplassen ble holdt av en tom jobb, hver kjøring ventet på tre rolige femsekundersvinduer (under 1,5 fremmede
  kjerner) og hvert pass på et rolig vindu i spillet; pass med over 4,0 fremmede kjerner ble kjørt om inntil tre
  ganger og ellers forkastet. Grunnlag: 245 pass, 1 forkastet (fremmed last > 4.0 kjerner); kjøringer: vanilla: 7,
  chloride-f1: 7, chloride: 8, sodium: 8, chloride-stack: 3, sodium-stack: 2, chloride-zgc: 1, chloride-stack-zgc: 1,
  sodium-zgc: 1, chloride-stack-g1p: 1, chloride-smooth: 2, chloride-nobudget: 2, chloride-noincr: 1,
  chloride-noguard: 2. Fremmed last står per kjøring i tabellene. Fram til kl. 22.35 lå alle pass under 3 fremmede
  kjerner; etter det ble sju pass kjørt om.
- **Kontrollen holder:** Sodiums `_fixed`-tall i A treffer dok. 04 innenfor 1 % (1 938 / 1 199 / 760 nå mot 1 934 /
  1 189 / 759) og vaniljens innenfor 5 %. Dok. 04s CPU- og flygetall var derimot blåst opp av last: vaniljens flyging
  ved RD 20 gir 693 FPS nå mot 497 da, og Fase 1-jaren 1 860 mot 1 525. Derfor er Fase 1 målt på nytt, og alle
  forholdstall her er regnet innenfor denne økten.
- **Antall kjøringer:** nøkkelcellene ved RD 20 har tre rene kjøringer per oppsett i ro og panorering (A og B) og fire
  til fem flyginger (Fase 1: to kjøringer i ro og panorering, fire flyginger). RD 12 og RD 32 har én kjøring per
  oppsett; en andre runde var planlagt, men ble droppet da `/tmp` gikk full av andre jobber midt i økten. Chloride +
  AI-stakk: tre flyginger og én kjøring i ro og panorering. Sodium + AI-stakk: to flyginger. Kontrollene (kap. 2.7 og
  2.8) har én til to flyginger hver og ble kjørt til slutt, kl. 02.05–02.36, på en stillere maskin (0,1–1,2 fremmede
  kjerner) enn standardkjøringene (0,4–2,7). Der marginen er tynn, står det i teksten.
- **Flygingen måles med G1 og fast 6 GB haug**, som i dok. 02 og 04. Det gir unge samlinger på rundt 3,3 GB med pauser
  på typisk 55–80 ms, enkelte opp til 130 ms (kap. 2.7). Kontrollkjøringer med ZGC og med G1 med pausemål står i kap.
  2.7.
- **Målekroker lagt til for denne runden** (bare i arbeidskopien av benken i `/tmp/chloride-f2-bench/`, ikke i
  `chloride/`): opplastingstida måles nå rundt kallet på `uploadTerrainBuffersToGpu` i `LevelRenderer.render`, utenfor
  Chlorides egne kroker, så budsjettet måles likt for alle oppsett; alle `chloride.*`-brytere og JVM-argumenter
  skrives i resultatfila; GC-logg per kjøring (`-Xlog:gc`) gir pausene direkte; en `shots`-plan tar kontrollbilder med
  frosset tid og uten skyer; og scene A er låst til koordinatene fra dok. 04.
- **Sodium går ikke gjennom `SectionCompiler`**, så per-seksjon-tall for Sodium mangler, som før.

---

## 2. Resultater

### 2.1 Kamera i ro og rolig panorering

| Scene | RD | Oppsett | Rene kjøringer | Fremmed last (kjerner) | Median FPS | 1 % lav FPS | Median (ms) | p99 (ms) | Spenn median FPS | F ÷ vanilje | F ÷ Sodium | p99 ÷ vanilje | p99 ÷ Sodium |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 1 | 0,6 | 1 395 | 365 | 0,717 | 1,67 | 1 395–1 395 | 1,000 | 1,389 | 1,00 | 1,21 |
| A | 12 | Chloride F1 (samme økt) | 1 | 0,7 | 1 924 | 390 | 0,520 | 1,44 | 1 924–1 924 | 0,726 | 1,008 | 0,86 | 1,04 |
| A | 12 | Chloride F2 | 1 | 1,2 | 1 945 | 375 | 0,514 | 1,56 | 1 945–1 945 | 0,718 | 0,997 | 0,93 | 1,13 |
| A | 12 | Sodium | 1 | 1,4 | 1 938 | 483 | 0,516 | 1,38 | 1 938–1 938 | 0,720 | 1,000 | 0,83 | 1,00 |
| A | 20 | Vanilje | 3 | 1,1 | 786 | 318 | 1,272 | 2,39 | 783–792 | 1,000 | 1,524 | 1,00 | 1,31 |
| A | 20 | Chloride F1 (samme økt) | 3 | 1,5 | 1 228 | 388 | 0,815 | 2,02 | 1 205–1 246 | 0,641 | 0,976 | 0,84 | 1,11 |
| A | 20 | Chloride F2 | 3 | 1,3 | 1 219 | 425 | 0,820 | 1,82 | 1 212–1 226 | 0,645 | 0,983 | 0,76 | 1,00 |
| A | 20 | Sodium | 3 | 0,5 | 1 199 | 385 | 0,834 | 1,82 | 1 196–1 208 | 0,656 | 1,000 | 0,76 | 1,00 |
| A | 20 | Chloride F2 + AI-stakk | 1 | 2,9 | 1 220 | 372 | 0,820 | 1,93 | 1 220–1 220 | 0,645 | 0,983 | 0,81 | 1,06 |
| A | 20 | Sodium + AI-stakk | 1 | 2,1 | 1 214 | 432 | 0,823 | 1,76 | 1 214–1 214 | 0,648 | 0,987 | 0,74 | 0,97 |
| A | 20 | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,5 | 1 243 | 456 | 0,804 | 1,74 | 1 243–1 243 | 0,633 | 0,964 | 0,73 | 0,96 |
| A | 32 | Vanilje | 1 | 0,5 | 495 | 222 | 2,021 | 3,44 | 495–495 | 1,000 | 1,535 | 1,00 | 1,79 |
| A | 32 | Chloride F1 (samme økt) | 1 | 0,4 | 804 | 327 | 1,244 | 2,48 | 804–804 | 0,616 | 0,945 | 0,72 | 1,29 |
| A | 32 | Chloride F2 | 1 | 1,7 | 777 | 277 | 1,286 | 2,40 | 777–777 | 0,636 | 0,977 | 0,70 | 1,25 |
| A | 32 | Sodium | 1 | 0,1 | 760 | 374 | 1,317 | 1,92 | 760–760 | 0,651 | 1,000 | 0,56 | 1,00 |
| B | 12 | Vanilje | 1 | 0,6 | 1 389 | 419 | 0,720 | 1,61 | 1 389–1 389 | 1,000 | 1,224 | 1,00 | 1,04 |
| B | 12 | Chloride F1 (samme økt) | 1 | 0,6 | 1 620 | 485 | 0,618 | 1,59 | 1 620–1 620 | 0,858 | 1,049 | 0,98 | 1,02 |
| B | 12 | Chloride F2 | 1 | 0,3 | 1 616 | 501 | 0,619 | 1,58 | 1 616–1 616 | 0,859 | 1,051 | 0,98 | 1,02 |
| B | 12 | Sodium | 1 | 0,6 | 1 700 | 483 | 0,588 | 1,56 | 1 700–1 700 | 0,817 | 1,000 | 0,97 | 1,00 |
| B | 20 | Vanilje | 3 | 2,0 | 897 | 298 | 1,115 | 2,61 | 891–901 | 1,000 | 1,258 | 1,00 | 1,51 |
| B | 20 | Chloride F1 (samme økt) | 3 | 2,0 | 1 061 | 430 | 0,942 | 1,82 | 1 056–1 069 | 0,845 | 1,063 | 0,70 | 1,05 |
| B | 20 | Chloride F2 | 3 | 1,3 | 1 060 | 474 | 0,944 | 1,65 | 1 058–1 065 | 0,847 | 1,065 | 0,63 | 0,95 |
| B | 20 | Sodium | 3 | 1,2 | 1 128 | 449 | 0,886 | 1,73 | 1 126–1 134 | 0,795 | 1,000 | 0,66 | 1,00 |
| B | 20 | Chloride F2 + AI-stakk | 1 | 2,2 | 1 064 | 440 | 0,940 | 1,77 | 1 064–1 064 | 0,843 | 1,060 | 0,68 | 1,02 |
| B | 20 | Sodium + AI-stakk | 1 | 3,7 | 1 128 | 433 | 0,886 | 1,78 | 1 128–1 128 | 0,795 | 1,000 | 0,68 | 1,03 |
| B | 20 | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,1 | 1 076 | 374 | 0,929 | 1,72 | 1 076–1 076 | 0,833 | 1,048 | 0,66 | 0,99 |

| Scene | RD | Oppsett | Rene kjøringer | Fremmed last (kjerner) | Median FPS | 1 % lav FPS | Median (ms) | p99 (ms) | Spenn median FPS | F ÷ vanilje | F ÷ Sodium | p99 ÷ vanilje | p99 ÷ Sodium |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 1 | 0,7 | 1 461 | 464 | 0,685 | 1,51 | 1 461–1 461 | 1,000 | 1,300 | 1,00 | 1,29 |
| A | 12 | Chloride F1 (samme økt) | 1 | 0,7 | 1 921 | 508 | 0,520 | 1,29 | 1 921–1 921 | 0,760 | 0,988 | 0,85 | 1,10 |
| A | 12 | Chloride F2 | 1 | 1,3 | 1 883 | 511 | 0,531 | 1,43 | 1 883–1 883 | 0,775 | 1,008 | 0,95 | 1,22 |
| A | 12 | Sodium | 1 | 0,6 | 1 898 | 528 | 0,527 | 1,17 | 1 898–1 898 | 0,769 | 1,000 | 0,77 | 1,00 |
| A | 20 | Vanilje | 3 | 1,2 | 874 | 308 | 1,144 | 2,42 | 868–878 | 1,000 | 1,355 | 1,00 | 1,36 |
| A | 20 | Chloride F1 (samme økt) | 3 | 1,3 | 1 264 | 429 | 0,791 | 1,82 | 1 260–1 294 | 0,691 | 0,937 | 0,75 | 1,03 |
| A | 20 | Chloride F2 | 3 | 1,4 | 1 217 | 412 | 0,822 | 1,81 | 1 214–1 240 | 0,718 | 0,973 | 0,75 | 1,02 |
| A | 20 | Sodium | 3 | 1,4 | 1 184 | 400 | 0,844 | 1,77 | 1 178–1 200 | 0,738 | 1,000 | 0,73 | 1,00 |
| A | 20 | Chloride F2 + AI-stakk | 1 | 2,7 | 1 245 | 399 | 0,803 | 1,92 | 1 245–1 245 | 0,702 | 0,951 | 0,79 | 1,08 |
| A | 20 | Sodium + AI-stakk | 1 | 3,2 | 1 190 | 402 | 0,841 | 1,81 | 1 190–1 190 | 0,735 | 0,996 | 0,75 | 1,02 |
| A | 20 | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,3 | 1 298 | 362 | 0,770 | 1,86 | 1 298–1 298 | 0,673 | 0,912 | 0,77 | 1,05 |
| A | 32 | Vanilje | 1 | 0,5 | 617 | 226 | 1,621 | 2,96 | 617–617 | 1,000 | 1,114 | 1,00 | 1,27 |
| A | 32 | Chloride F1 (samme økt) | 1 | 0,6 | 943 | 349 | 1,061 | 2,27 | 943–943 | 0,654 | 0,729 | 0,76 | 0,97 |
| A | 32 | Chloride F2 | 1 | 0,7 | 874 | 406 | 1,144 | 1,96 | 874–874 | 0,706 | 0,786 | 0,66 | 0,84 |
| A | 32 | Sodium | 1 | 1,5 | 687 | 339 | 1,456 | 2,34 | 687–687 | 0,898 | 1,000 | 0,79 | 1,00 |
| B | 12 | Vanilje | 1 | 0,7 | 2 637 | 469 | 0,379 | 1,28 | 2 637–2 637 | 1,000 | 1,168 | 1,00 | 1,29 |
| B | 12 | Chloride F1 (samme økt) | 1 | 0,7 | 2 911 | 581 | 0,344 | 1,05 | 2 911–2 911 | 0,906 | 1,058 | 0,83 | 1,06 |
| B | 12 | Chloride F2 | 1 | 0,6 | 2 842 | 550 | 0,352 | 1,15 | 2 842–2 842 | 0,928 | 1,084 | 0,90 | 1,16 |
| B | 12 | Sodium | 1 | 0,6 | 3 081 | 580 | 0,325 | 0,99 | 3 081–3 081 | 0,856 | 1,000 | 0,78 | 1,00 |
| B | 20 | Vanilje | 3 | 1,2 | 1 277 | 346 | 0,783 | 2,10 | 911–1 398 | 1,000 | 1,497 | 1,00 | 1,63 |
| B | 20 | Chloride F1 (samme økt) | 3 | 1,4 | 1 761 | 485 | 0,568 | 1,47 | 1 721–1 764 | 0,725 | 1,086 | 0,70 | 1,13 |
| B | 20 | Chloride F2 | 3 | 0,5 | 1 688 | 490 | 0,592 | 1,54 | 1 656–1 707 | 0,757 | 1,132 | 0,73 | 1,19 |
| B | 20 | Sodium | 3 | 1,2 | 1 911 | 509 | 0,523 | 1,29 | 1 859–1 927 | 0,668 | 1,000 | 0,61 | 1,00 |
| B | 20 | Sodium + AI-stakk | 1 | 2,3 | 1 915 | 450 | 0,522 | 1,39 | 1 915–1 915 | 0,667 | 0,998 | 0,66 | 1,07 |
| B | 20 | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,1 | 1 791 | 434 | 0,558 | 1,71 | 1 791–1 791 | 0,713 | 1,067 | 0,81 | 1,32 |

Hver enkelt kjøring i nøkkelcellene ved RD 20:

| Pass | Oppsett | b1 | b2 | b3 | b5 |
|---|---|---|---|---|---|
| A_rd20_fixed | Vanilje | 783 / 318 / 2,36 / 1,1 | 786 / 319 / 2,39 / 0,8 | – | 792 / 311 / 2,44 / 1,9 |
| A_rd20_fixed | Chloride F1 (samme økt) | 1 228 / 415 / 1,77 / 1,0 | 1 205 / 345 / 2,24 / 2,9 | – | 1 246 / 388 / 2,02 / 1,5 |
| A_rd20_fixed | Chloride F2 | 1 226 / 433 / 1,83 / 1,3 | 1 219 / 407 / 1,82 / 0,8 | – | 1 212 / 425 / 1,68 / 1,4 |
| A_rd20_fixed | Sodium | 1 196 / 368 / 1,89 / 1,2 | 1 199 / 386 / 1,79 / 0,5 | – | 1 208 / 385 / 1,82 / 0,3 |
| A_rd20_fixed | Chloride F2 + AI-stakk | 1 220 / 372 / 1,93 / 2,9 | – | – | – |
| A_rd20_fixed | Sodium + AI-stakk | 1 214 / 432 / 1,76 / 2,1 | – | – | – |
| A_rd20_fixed | Chloride F2 uten vernesone rundt synsfeltet | – | – | 1 243 / 456 / 1,74 / 0,5 | – |
| A_rd20_pan | Vanilje | 868 / 308 / 2,44 / 1,1 | 874 / 320 / 2,42 / 1,2 | – | 878 / 306 / 2,42 / 1,3 |
| A_rd20_pan | Chloride F1 (samme økt) | 1 264 / 435 / 1,67 / 1,2 | 1 260 / 429 / 1,82 / 1,3 | – | 1 294 / 373 / 2,10 / 3,2 |
| A_rd20_pan | Chloride F2 | 1 214 / 425 / 1,81 / 1,2 | 1 217 / 412 / 1,79 / 1,4 | – | 1 240 / 386 / 1,85 / 1,9 |
| A_rd20_pan | Sodium | 1 178 / 400 / 2,02 / 1,3 | 1 184 / 397 / 1,77 / 1,7 | – | 1 200 / 431 / 1,70 / 1,4 |
| A_rd20_pan | Chloride F2 + AI-stakk | 1 245 / 399 / 1,92 / 2,7 | – | – | – |
| A_rd20_pan | Sodium + AI-stakk | 1 190 / 402 / 1,81 / 3,2 | – | – | – |
| A_rd20_pan | Chloride F2 uten vernesone rundt synsfeltet | – | – | 1 298 / 362 / 1,86 / 0,3 | – |
| B_rd20_fixed | Vanilje | 897 / 359 / 2,24 / 1,2 | 891 / 297 / 2,89 / 2,4 | – | 901 / 298 / 2,61 / 2,0 |
| B_rd20_fixed | Chloride F1 (samme økt) | 1 061 / 430 / 1,82 / 1,3 | 1 056 / 390 / 1,95 / 2,7 | – | 1 069 / 432 / 1,79 / 2,0 |
| B_rd20_fixed | Chloride F2 | 1 065 / 474 / 1,65 / 1,3 | 1 060 / 405 / 1,82 / 2,2 | – | 1 058 / 486 / 1,61 / 0,2 |
| B_rd20_fixed | Sodium | 1 126 / 447 / 1,76 / 1,2 | 1 128 / 462 / 1,69 / 1,0 | – | 1 134 / 449 / 1,73 / 2,2 |
| B_rd20_fixed | Chloride F2 + AI-stakk | 1 064 / 440 / 1,77 / 2,2 | – | – | – |
| B_rd20_fixed | Sodium + AI-stakk | 1 128 / 433 / 1,78 / 3,7 | – | – | – |
| B_rd20_fixed | Chloride F2 uten vernesone rundt synsfeltet | – | – | 1 076 / 374 / 1,72 / 0,1 | – |
| B_rd20_pan | Vanilje | 1 277 / 346 / 2,10 / 1,2 | 1 398 / 365 / 1,90 / 0,5 | – | 911 / 255 / 2,97 / 2,9 |
| B_rd20_pan | Chloride F1 (samme økt) | 1 721 / 499 / 1,39 / 1,1 | 1 764 / 485 / 1,47 / 1,4 | – | 1 761 / 375 / 1,66 / 1,7 |
| B_rd20_pan | Chloride F2 | 1 656 / 504 / 1,51 / 1,2 | 1 707 / 490 / 1,54 / 0,5 | – | 1 688 / 488 / 1,57 / 0,3 |
| B_rd20_pan | Sodium | 1 859 / 509 / 1,29 / 1,2 | 1 911 / 528 / 1,25 / 1,1 | – | 1 927 / 505 / 1,30 / 1,4 |
| B_rd20_pan | Chloride F2 + AI-stakk | 1 675 / 421 / 1,67 / 5,6 (forkastet) | – | – | – |
| B_rd20_pan | Sodium + AI-stakk | 1 915 / 450 / 1,39 / 2,3 | – | – | – |
| B_rd20_pan | Chloride F2 uten vernesone rundt synsfeltet | – | – | 1 791 / 434 / 1,71 / 0,1 | – |

| Scene | RD | Pass | Vanilje | Chloride F1 (samme økt) | Chloride F2 | Sodium | F2 ÷ vanilje | F2 ÷ F1 | F2 ÷ Sodium | Andel av gapet tettet |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | i ro | 0,717 | 0,520 | 0,514 | 0,516 | 0,718 | 0,989 | 0,997 | 101 % |
| A | 12 | panorering | 0,685 | 0,520 | 0,531 | 0,527 | 0,775 | 1,020 | 1,008 | 97 % |
| A | 20 | i ro | 1,272 | 0,815 | 0,820 | 0,834 | 0,645 | 1,007 | 0,983 | 103 % |
| A | 20 | panorering | 1,144 | 0,791 | 0,822 | 0,844 | 0,718 | 1,039 | 0,973 | 108 % |
| A | 32 | i ro | 2,021 | 1,244 | 1,286 | 1,317 | 0,636 | 1,034 | 0,977 | 104 % |
| A | 32 | panorering | 1,621 | 1,061 | 1,144 | 1,456 | 0,706 | 1,079 | 0,786 | 288 % |
| B | 12 | i ro | 0,720 | 0,618 | 0,619 | 0,588 | 0,859 | 1,002 | 1,051 | 77 % |
| B | 12 | panorering | 0,379 | 0,344 | 0,352 | 0,325 | 0,928 | 1,024 | 1,084 | 50 % |
| B | 20 | i ro | 1,115 | 0,942 | 0,944 | 0,886 | 0,847 | 1,002 | 1,065 | 75 % |
| B | 20 | panorering | 0,783 | 0,568 | 0,592 | 0,523 | 0,757 | 1,043 | 1,132 | 73 % |

- **I ro er alt GPU-begrenset, og Fase 2 er lik Fase 1** (0,99–1,03 × Fase 1s frametid). Mot Sodium: 0,98–1,00 × i A
  og 1,05–1,06 × i B. Mot vanilje: 0,64–0,72 × i A og 0,85–0,86 × i B.
- **Under panorering er Fase 2 2–8 % tregere enn Fase 1** i frametid, selv om rendertråden gjør mindre (kap. 2.3).
  Årsaken er at Fase 2 tegner flere seksjoner mens kameraet snur: 1 344 mot 1 210 i A ved RD 20 (+11 %), 2 229 mot
  1 991 ved RD 32 og 1 297 mot 1 169 i B. Den nye grafen holder et sett med en vernesone rundt synsfeltet, så settet
  ikke må regnes om for hver grad kameraet snur. På en GPU-begrenset maskin koster de ekstra seksjonene mer enn den
  sparte CPU-tida gir. Kapittel 2.6 og 2.8 måler dette direkte.
- **Mot Sodium under panorering:** 0,97–1,01 × i A ved RD 12 og 20, 0,79 × ved RD 32 (Sodium faller selv fra 760 til
  687 FPS når kameraet snur ved RD 32), og 1,08–1,13 × i B. **B under panorering er det svakeste K2.1-tallet.**
- **1 %-lav og p99 i ro og panorering er på nivå med Sodium og Fase 1.** Enkeltceller spriker 10–25 % begge veier fra
  kjøring til kjøring (tabellen per kjøring); ingen av oppsettene er systematisk dårligere.

### 2.2 CPU mot GPU

| Scene | RD | Oppsett | Rene | Fremmed last | Rendertråd CPU (ms) | GPU-vent (ms) | Frame i serie (ms) | CPU ÷ vanilje | CPU ÷ Sodium | GPU ÷ vanilje | GPU ÷ Sodium | Tegneforberedelse (ms, målekrok) |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 1 | 0,6 | 0,638 | 0,722 | 1,242 | 1,00 | 2,03 | 1,00 | 1,35 | 0,2794 |
| A | 12 | Chloride F1 (samme økt) | 1 | 0,6 | 0,326 | 0,518 | 0,787 | 0,51 | 1,04 | 0,72 | 0,97 | 0,0030 |
| A | 12 | Chloride F2 | 1 | 0,7 | 0,271 | 0,509 | 0,751 | 0,43 | 0,86 | 0,71 | 0,96 | 0,0031 |
| A | 12 | Sodium | 1 | 0,6 | 0,314 | 0,533 | 0,801 | 0,49 | 1,00 | 0,74 | 1,00 | 0,0031 |
| A | 20 | Vanilje | 3 | 1,2 | 1,167 | 1,278 | 2,277 | 1,00 | 2,57 | 1,00 | 1,49 | 0,6263 |
| A | 20 | Chloride F1 (samme økt) | 3 | 1,4 | 0,521 | 0,839 | 1,242 | 0,45 | 1,15 | 0,66 | 0,98 | 0,0035 |
| A | 20 | Chloride F2 | 3 | 1,7 | 0,362 | 0,833 | 1,118 | 0,31 | 0,80 | 0,65 | 0,97 | 0,0040 |
| A | 20 | Sodium | 3 | 2,5 | 0,453 | 0,858 | 1,201 | 0,39 | 1,00 | 0,67 | 1,00 | 0,0081 |
| A | 20 | Chloride F2 + AI-stakk | 1 | 2,5 | 0,315 | 0,820 | 1,089 | 0,27 | 0,70 | 0,64 | 0,96 | 0,0040 |
| A | 20 | Sodium + AI-stakk | 1 | 2,1 | 0,406 | 0,841 | 1,194 | 0,35 | 0,90 | 0,66 | 0,98 | 0,0069 |
| A | 20 | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,2 | 0,301 | 0,822 | 1,078 | 0,26 | 0,66 | 0,64 | 0,96 | 0,0037 |
| A | 32 | Vanilje | 1 | 0,4 | 2,119 | 2,006 | 3,992 | 1,00 | 4,05 | 1,00 | 1,37 | 1,3055 |
| A | 32 | Chloride F1 (samme økt) | 1 | 0,4 | 0,604 | 1,278 | 1,727 | 0,28 | 1,15 | 0,64 | 0,87 | 0,0031 |
| A | 32 | Chloride F2 | 1 | 0,5 | 0,354 | 1,244 | 1,512 | 0,17 | 0,68 | 0,62 | 0,85 | 0,0040 |
| A | 32 | Sodium | 1 | 0,2 | 0,524 | 1,465 | 1,897 | 0,25 | 1,00 | 0,73 | 1,00 | 0,0126 |
| B | 12 | Vanilje | 1 | 0,7 | 0,687 | 0,733 | 1,289 | 1,00 | 2,27 | 1,00 | 1,20 | 0,3410 |
| B | 12 | Chloride F1 (samme økt) | 1 | 0,7 | 0,295 | 0,622 | 0,865 | 0,43 | 0,97 | 0,85 | 1,02 | 0,0026 |
| B | 12 | Chloride F2 | 1 | 0,2 | 0,238 | 0,620 | 0,836 | 0,35 | 0,79 | 0,85 | 1,02 | 0,0030 |
| B | 12 | Sodium | 1 | 0,6 | 0,302 | 0,609 | 0,869 | 0,44 | 1,00 | 0,83 | 1,00 | 0,0022 |
| B | 20 | Vanilje | 3 | 0,4 | 1,175 | 1,119 | 2,241 | 1,00 | 3,22 | 1,00 | 1,24 | 0,7518 |
| B | 20 | Chloride F1 (samme økt) | 3 | 0,7 | 0,405 | 0,950 | 1,263 | 0,34 | 1,11 | 0,85 | 1,06 | 0,0031 |
| B | 20 | Chloride F2 | 3 | 0,9 | 0,296 | 0,944 | 1,187 | 0,25 | 0,81 | 0,84 | 1,05 | 0,0035 |
| B | 20 | Sodium | 3 | 0,5 | 0,365 | 0,899 | 1,241 | 0,31 | 1,00 | 0,80 | 1,00 | 0,0037 |
| B | 20 | Chloride F2 + AI-stakk | 1 | 2,8 | 0,399 | 0,932 | 1,253 | 0,34 | 1,09 | 0,83 | 1,04 | 0,0049 |
| B | 20 | Sodium + AI-stakk | 1 | 2,0 | 0,381 | 0,898 | 1,228 | 0,32 | 1,04 | 0,80 | 1,00 | 0,0042 |
| B | 20 | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,1 | 0,261 | 0,941 | 1,171 | 0,22 | 0,72 | 0,84 | 1,05 | 0,0032 |

| Scene | RD | Oppsett | Kjøringer | Tick | Uthenting (`extract`) | Tegning (opptak) | Innsending | Etterarbeid | Sum CPU | GPU-vent |
|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|
| A | 12 | Vanilje | 1 | 0,043 | 0,106 | 0,430 | 0,041 | 0,018 | 0,638 | 0,722 |
| A | 12 | Chloride F1 (samme økt) | 1 | 0,027 | 0,094 | 0,144 | 0,046 | 0,016 | 0,326 | 0,518 |
| A | 12 | Chloride F2 | 1 | 0,022 | 0,041 | 0,130 | 0,066 | 0,013 | 0,271 | 0,509 |
| A | 12 | Sodium | 1 | 0,026 | 0,056 | 0,176 | 0,040 | 0,016 | 0,314 | 0,533 |
| A | 20 | Vanilje | 3 | 0,076 | 0,210 | 0,790 | 0,061 | 0,025 | 1,167 | 1,278 |
| A | 20 | Chloride F1 (samme økt) | 3 | 0,041 | 0,217 | 0,180 | 0,064 | 0,019 | 0,521 | 0,839 |
| A | 20 | Chloride F2 | 3 | 0,043 | 0,060 | 0,177 | 0,061 | 0,019 | 0,362 | 0,833 |
| A | 20 | Sodium | 3 | 0,042 | 0,090 | 0,249 | 0,051 | 0,022 | 0,453 | 0,858 |
| A | 20 | Chloride F2 + AI-stakk | 1 | 0,035 | 0,052 | 0,169 | 0,041 | 0,018 | 0,315 | 0,820 |
| A | 20 | Sodium + AI-stakk | 1 | 0,038 | 0,085 | 0,223 | 0,043 | 0,018 | 0,406 | 0,841 |
| A | 20 | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,035 | 0,051 | 0,161 | 0,038 | 0,016 | 0,301 | 0,822 |
| A | 32 | Vanilje | 1 | 0,127 | 0,363 | 1,514 | 0,082 | 0,034 | 2,119 | 2,006 |
| A | 32 | Chloride F1 (samme økt) | 1 | 0,059 | 0,293 | 0,188 | 0,043 | 0,020 | 0,604 | 1,278 |
| A | 32 | Chloride F2 | 1 | 0,053 | 0,053 | 0,187 | 0,041 | 0,019 | 0,354 | 1,244 |
| A | 32 | Sodium | 1 | 0,057 | 0,088 | 0,321 | 0,042 | 0,017 | 0,524 | 1,465 |
| B | 12 | Vanilje | 1 | 0,046 | 0,104 | 0,477 | 0,043 | 0,018 | 0,687 | 0,733 |
| B | 12 | Chloride F1 (samme økt) | 1 | 0,029 | 0,081 | 0,122 | 0,048 | 0,015 | 0,295 | 0,622 |
| B | 12 | Chloride F2 | 1 | 0,026 | 0,041 | 0,118 | 0,040 | 0,014 | 0,238 | 0,620 |
| B | 12 | Sodium | 1 | 0,028 | 0,064 | 0,154 | 0,041 | 0,015 | 0,302 | 0,609 |
| B | 20 | Vanilje | 3 | 0,066 | 0,162 | 0,881 | 0,048 | 0,018 | 1,175 | 1,119 |
| B | 20 | Chloride F1 (samme økt) | 3 | 0,043 | 0,159 | 0,144 | 0,041 | 0,017 | 0,405 | 0,950 |
| B | 20 | Chloride F2 | 3 | 0,042 | 0,052 | 0,153 | 0,045 | 0,016 | 0,296 | 0,944 |
| B | 20 | Sodium | 3 | 0,034 | 0,107 | 0,174 | 0,041 | 0,014 | 0,365 | 0,899 |
| B | 20 | Chloride F2 + AI-stakk | 1 | 0,043 | 0,074 | 0,193 | 0,069 | 0,020 | 0,399 | 0,932 |
| B | 20 | Sodium + AI-stakk | 1 | 0,037 | 0,084 | 0,190 | 0,054 | 0,016 | 0,381 | 0,898 |
| B | 20 | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,034 | 0,048 | 0,131 | 0,035 | 0,014 | 0,261 | 0,941 |

- **Rendertråden bruker nå mindre CPU enn Sodium i alle fem cellene:** 0,68–0,86 × Sodium (Fase 1 i samme økt:
  0,97–1,15 ×). **K2.3 er nådd med god margin.** Mot Fase 1 er kuttet 17 % / 31 % / 41 % i A ved RD 12 / 20 / 32.
- **Hele kuttet ligger i uthentingen (`extract`):** 0,217 → 0,060 ms ved RD 20 og 0,293 → 0,053 ms ved RD 32. Sodium
  bruker 0,090 og 0,088 ms. Uthentingen vokser ikke lenger med render-distansen; det gjorde den i Fase 1, og det gjør
  den hos Sodium. Det er den egne grafen (ingen gjennomgang av blokkentiteter per synlig seksjon) og den egne
  byggekøen (ingen gjennomgang av alle synlige seksjoner for å finne de skitne).
- **Tegnesegmentet er uendret og lavere enn Sodiums** (0,177 mot 0,249 ms ved RD 20, 0,187 mot 0,321 ms ved RD 32).
- **K1.2** (rendertrådens CPU i ro ≤ 0,60 × vanilje ved RD 20 og ≤ 0,50 × ved RD 32): 0,31 × og 0,17 ×. Mot den stille
  baselinen i dok. 02 (0,85 og 1,41 ms), som dok. 04 ikke klarte å avgjøre målet mot: 0,43 × og 0,25 ×. **Oppfylt
  uansett målestokk.**
- **GPU-tida er uendret fra Fase 1**, som ventet når geometrien er den samme: 0,85–0,97 × Sodium i A og 1,02–1,05 × i
  B. B ved RD 20 ligger på grensen til K2.2 (≤ 1,05 ×).
- **Hva betyr det for spilleren?** På denne maskinen ingenting i ro: GPU-en bestemmer, og FPS er lik. CPU og GPU lagt
  etter hverandre (`Frame i serie`) gir 0,36 + 0,83 ms hos Fase 2 mot 0,45 + 0,86 ms hos Sodium ved RD 20. Med svakere
  prosessor, sterkere skjermkort eller en tung server i bakgrunnen er det CPU-tallet som blir FPS, og der er Chloride
  nå foran.

### 2.3 Tegneforberedelse og søppel på rendertråden

| Pass | Oppsett | Rene | Forberedelse per frame (ms, målekrok) | Største enkeltkall (ms) | Allokert per frame (kB) | Allokering (MB/s) | GC (antall / ms) | Rendertråd-kjerner | Arbeidstråd-kjerner | JVM-kjerner |
|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| A_rd12_fixed | Vanilje | 1 | 0,1722 | 0,99 | 197 | 254 | 1 / 82 | 0,57 | 0,01 | 0,89 |
| A_rd12_fixed | Chloride F1 (samme økt) | 1 | 0,0025 | 0,40 | 28 | 49 | 1 / 122 | 0,54 | 0,01 | 0,88 |
| A_rd12_fixed | Chloride F2 | 1 | 0,0030 | 0,03 | 27 | 48 | 1 / 119 | 0,51 | 0,01 | 0,85 |
| A_rd12_fixed | Sodium | 1 | 0,0031 | 0,05 | 33 | 59 | 0 / 0 | 0,55 | 0,04 | 0,80 |
| A_rd12_pan | Vanilje | 1 | 0,1702 | 35,84 | 178 | 242 | 1 / 36 | 0,58 | 0,00 | 0,73 |
| A_rd12_pan | Chloride F1 (samme økt) | 1 | 0,0622 | 1,46 | 29 | 51 | 0 / 0 | 0,58 | 0,11 | 1,03 |
| A_rd12_pan | Chloride F2 | 1 | 0,0034 | 0,34 | 27 | 47 | 0 / 0 | 0,50 | 0,00 | 0,62 |
| A_rd12_pan | Sodium | 1 | 0,0038 | 0,54 | 36 | 64 | 1 / 22 | 0,57 | 0,82 | 1,52 |
| A_rd20_fixed | Vanilje | 3 | 0,4410 | 28,54 | 384 | 284 | 1 / 28 | 0,62 | 0,01 | 0,86 |
| A_rd20_fixed | Chloride F1 (samme økt) | 3 | 0,0032 | 0,10 | 31 | 35 | 0 / 0 | 0,52 | 0,01 | 0,75 |
| A_rd20_fixed | Chloride F2 | 3 | 0,0036 | 0,05 | 29 | 34 | 0 / 0 | 0,41 | 0,01 | 0,58 |
| A_rd20_fixed | Sodium | 3 | 0,0058 | 0,06 | 38 | 43 | 0 / 0 | 0,48 | 0,06 | 0,72 |
| A_rd20_fixed | Chloride F2 + AI-stakk | 1 | 0,0040 | 0,05 | 29 | 33 | 0 / 0 | 0,45 | 0,01 | 0,66 |
| A_rd20_fixed | Sodium + AI-stakk | 1 | 0,0063 | 0,03 | 32 | 37 | 1 / 17 | 0,46 | 0,06 | 0,71 |
| A_rd20_fixed | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,0034 | 0,04 | 25 | 30 | 0 / 0 | 0,37 | 0,01 | 0,56 |
| A_rd20_pan | Vanilje | 3 | 0,4252 | 48,31 | 335 | 276 | 1 / 47 | 0,65 | 0,01 | 0,83 |
| A_rd20_pan | Chloride F1 (samme økt) | 3 | 0,1516 | 1,12 | 30 | 36 | 0 / 0 | 0,58 | 0,01 | 0,72 |
| A_rd20_pan | Chloride F2 | 3 | 0,0051 | 0,69 | 30 | 34 | 0 / 0 | 0,42 | 0,01 | 0,55 |
| A_rd20_pan | Sodium | 3 | 0,0109 | 0,67 | 36 | 41 | 1 / 27 | 0,56 | 0,93 | 1,66 |
| A_rd20_pan | Chloride F2 + AI-stakk | 1 | 0,0318 | 1,57 | 33 | 38 | 0 / 0 | 0,49 | 0,23 | 1,05 |
| A_rd20_pan | Sodium + AI-stakk | 1 | 0,0115 | 0,25 | 34 | 38 | 1 / 17 | 0,60 | 0,92 | 1,68 |
| A_rd20_pan | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,1056 | 1,23 | 33 | 41 | 0 / 0 | 0,53 | 0,22 | 1,05 |
| A_rd32_fixed | Vanilje | 1 | 0,8555 | 21,66 | 691 | 321 | 1 / 20 | 0,67 | 0,01 | 1,00 |
| A_rd32_fixed | Chloride F1 (samme økt) | 1 | 0,0032 | 0,03 | 40 | 30 | 0 / 0 | 0,43 | 0,01 | 0,63 |
| A_rd32_fixed | Chloride F2 | 1 | 0,0046 | 0,10 | 42 | 30 | 1 / 52 | 0,33 | 0,01 | 0,59 |
| A_rd32_fixed | Sodium | 1 | 0,0098 | 0,08 | 45 | 33 | 1 / 28 | 0,36 | 0,09 | 0,64 |
| A_rd32_pan | Vanilje | 1 | 0,7712 | 107,29 | 534 | 305 | 2 / 109 | 0,72 | 0,01 | 0,96 |
| A_rd32_pan | Chloride F1 (samme økt) | 1 | 0,2754 | 2,87 | 39 | 34 | 0 / 0 | 0,59 | 0,01 | 0,75 |
| A_rd32_pan | Chloride F2 | 1 | 0,0064 | 1,00 | 38 | 31 | 0 / 0 | 0,32 | 0,01 | 0,48 |
| A_rd32_pan | Sodium | 1 | 0,0304 | 0,69 | 39 | 26 | 0 / 0 | 0,53 | 0,95 | 1,61 |
| B_rd12_fixed | Vanilje | 1 | 0,2064 | 36,48 | 203 | 262 | 1 / 36 | 0,57 | 0,00 | 0,73 |
| B_rd12_fixed | Chloride F1 (samme økt) | 1 | 0,0026 | 0,03 | 24 | 36 | 0 / 0 | 0,47 | 0,00 | 0,57 |
| B_rd12_fixed | Chloride F2 | 1 | 0,0032 | 0,06 | 24 | 36 | 0 / 0 | 0,43 | 0,00 | 0,59 |
| B_rd12_fixed | Sodium | 1 | 0,0022 | 0,07 | 32 | 51 | 0 / 0 | 0,52 | 0,01 | 0,65 |
| B_rd12_pan | Vanilje | 1 | 0,1562 | 41,51 | 169 | 343 | 1 / 40 | 0,70 | 0,00 | 0,82 |
| B_rd12_pan | Chloride F1 (samme økt) | 1 | 0,0438 | 0,78 | 24 | 56 | 0 / 0 | 0,59 | 0,06 | 0,89 |
| B_rd12_pan | Chloride F2 | 1 | 0,0029 | 0,27 | 23 | 51 | 0 / 0 | 0,53 | 0,00 | 0,61 |
| B_rd12_pan | Sodium | 1 | 0,0023 | 0,35 | 31 | 76 | 1 / 36 | 0,63 | 0,85 | 1,62 |
| B_rd20_fixed | Vanilje | 3 | 0,5644 | 8,40 | 435 | 352 | 1 / 8 | 0,74 | 0,00 | 0,85 |
| B_rd20_fixed | Chloride F1 (samme økt) | 3 | 0,0029 | 0,06 | 26 | 26 | 0 / 0 | 0,46 | 0,00 | 0,57 |
| B_rd20_fixed | Chloride F2 | 3 | 0,0034 | 0,04 | 25 | 25 | 0 / 0 | 0,34 | 0,00 | 0,44 |
| B_rd20_fixed | Sodium | 3 | 0,0044 | 0,04 | 31 | 33 | 0 / 0 | 0,45 | 0,02 | 0,60 |
| B_rd20_fixed | Chloride F2 + AI-stakk | 1 | 0,0039 | 0,04 | 25 | 26 | 0 / 0 | 0,40 | 0,00 | 0,51 |
| B_rd20_fixed | Sodium + AI-stakk | 1 | 0,0047 | 0,03 | 31 | 34 | 0 / 0 | 0,48 | 0,00 | 0,58 |
| B_rd20_fixed | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,0035 | 0,02 | 26 | 26 | 1 / 65 | 0,38 | 0,00 | 0,54 |
| B_rd20_pan | Vanilje | 3 | 0,5273 | 34,26 | 383 | 409 | 2 / 74 | 0,91 | 0,00 | 1,07 |
| B_rd20_pan | Chloride F1 (samme økt) | 3 | 0,1246 | 1,08 | 25 | 36 | 0 / 0 | 0,60 | 0,00 | 0,72 |
| B_rd20_pan | Chloride F2 | 3 | 0,0045 | 0,66 | 26 | 36 | 0 / 0 | 0,45 | 0,00 | 0,55 |
| B_rd20_pan | Sodium | 3 | 0,0065 | 0,16 | 31 | 49 | 0 / 0 | 0,59 | 0,92 | 1,63 |
| B_rd20_pan | Sodium + AI-stakk | 1 | 0,0064 | 0,14 | 31 | 48 | 1 / 49 | 0,59 | 0,92 | 1,62 |
| B_rd20_pan | Chloride F2 uten vernesone rundt synsfeltet | 1 | 0,0873 | 0,38 | 29 | 42 | 0 / 0 | 0,54 | 0,15 | 0,89 |

- **I ro:** 0,0030–0,0046 ms. Planen ligger fast. Det er rundt 0,001 ms mer enn Fase 1 (0,0025–0,0032 ms); Sodium
  ligger på 0,0022–0,0098 ms.
- **Under panorering:** 0,0029–0,0064 ms per frame mot Fase 1s 0,0438–0,2754 ms og Sodiums 0,0023–0,0304 ms. Den
  vokser ikke lenger med render-distansen. Chlorides egne tidtakere viser hvorfor: `graph.update` har median 1 µs og
  p99 3–4 µs (Fase 1: 108–193 µs median), grafen regnes om i 0 % av framene (Fase 1: 100 %), og planen bygges aldri
  helt om – den lappes 2–4 ganger per 1000 frames (Fase 1: 43–323 fulle ombygginger per 1000 frames).
- **K1.3** (≤ 0,03 ms i ro ved RD 20; ≤ 0,25 × vanilje under panorering; søppel ≤ 0,40 ×): i ro 0,008 ms
  (`setupFrameGraph`), under panorering 0,008–0,020 × vanilje, søppel 0,06–0,15 ×. **Oppfylt.** I dok. 04 sto
  panorering i A på 0,27–0,43 ×.
- **Største enkeltkall under panorering** er 0,27–1,00 ms (Fase 1 0,78–2,87 ms, vanilje 34–107 ms med GC-pause).
- **Søppel:** 23–42 kB per frame mot Sodiums 31–45 kB og vaniljens 169–691 kB.
- **Hele JVM-en bruker 0,48–0,62 kjerner under panorering** mot Sodiums 1,52–1,66 (Sodiums arbeidstråder går for fullt
  på rundt én kjerne mens kameraet snur). Andre halvdel av K2.3 – ikke flere JVM-kjerner enn Sodium under panorering –
  er oppfylt med en faktor tre.

### 2.4 Rendertråden etter profilnode (`extract`, `setupFrameGraph`)

| Profilnode | Vanilje RD 12 | Chloride F2 RD 12 | Sodium RD 12 | Vanilje RD 20 | Chloride F2 RD 20 | Sodium RD 20 | Chloride F1 RD 20 | Vanilje RD 32 | Chloride F2 RD 32 | Sodium RD 32 | Chloride F1 RD 32 |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| Hele framen | 0,717 | 0,518 | 0,515 | 1,384 | 0,807 | 0,855 | 0,838 | 2,071 | 1,216 | 1,270 | 1,261 |
| `extract` | 0,096 | 0,068 | 0,060 | 0,290 | 0,131 | 0,108 | 0,225 | 0,467 | 0,250 | 0,137 | 0,411 |
| – `sectionUpdates` | 0,030 | 0,005 | 0,001 | 0,105 | 0,007 | 0,001 | 0,075 | 0,207 | 0,027 | 0,001 | 0,143 |
| – `blockEntities` | 0,013 | 0,001 | 0,001 | 0,054 | 0,004 | 0,003 | 0,054 | 0,095 | 0,005 | 0,004 | 0,112 |
| – `applyFrustum` | – | – | – | – | – | – | – | – | – | – | – |
| `render` | 0,320 | 0,162 | 0,171 | 0,818 | 0,199 | 0,262 | 0,193 | 1,328 | 0,267 | 0,359 | 0,232 |
| – `level` | 0,268 | 0,104 | 0,114 | 0,743 | 0,130 | 0,186 | 0,129 | 1,246 | 0,180 | 0,271 | 0,155 |
| – – **`setupFrameGraph`** | 0,179 | 0,006 | 0,005 | 0,596 | 0,008 | 0,011 | 0,007 | 1,075 | 0,010 | 0,016 | 0,008 |
| – – `executeFrameGraph` | 0,057 | 0,060 | 0,084 | 0,092 | 0,072 | 0,139 | 0,073 | 0,104 | 0,093 | 0,215 | 0,083 |
| – – – `solidTerrain` | 0,006 | 0,006 | 0,029 | 0,011 | 0,009 | 0,063 | 0,009 | 0,012 | 0,011 | 0,124 | 0,011 |
| – – – `translucentTerrain` | 0,003 | 0,003 | 0,007 | 0,004 | 0,003 | 0,013 | 0,004 | 0,004 | 0,004 | 0,022 | 0,003 |
| – – `compileSections` | 0,006 | 0,007 | 0,002 | 0,013 | 0,013 | 0,003 | 0,013 | 0,020 | 0,025 | 0,003 | 0,020 |
| – – `uploadTerrainBuffers` | 0,004 | 0,005 | 0,000 | 0,007 | 0,007 | 0,000 | 0,006 | 0,007 | 0,009 | 0,000 | 0,008 |
| – `gui` | 0,021 | 0,023 | 0,025 | 0,031 | 0,028 | 0,034 | 0,027 | 0,034 | 0,035 | 0,039 | 0,030 |
| `submit` | 0,272 | 0,259 | 0,256 | 0,224 | 0,436 | 0,441 | 0,382 | 0,221 | 0,648 | 0,730 | 0,569 |
| (antall profilpass) | 1 | 1 | 1 | 2 | 2 | 2 | 2 | 1 | 1 | 1 | 1 |

| Profilnode | Vanilje RD 12 | Chloride F2 RD 12 | Sodium RD 12 | Vanilje RD 20 | Chloride F2 RD 20 | Sodium RD 20 | Chloride F1 RD 20 |
|---|--:|--:|--:|--:|--:|--:|--:|
| Hele framen | 0,726 | 0,596 | 0,574 | 1,227 | 0,908 | 0,878 | 0,926 |
| `extract` | 0,076 | 0,050 | 0,063 | 0,215 | 0,116 | 0,128 | 0,211 |
| – `sectionUpdates` | 0,022 | 0,004 | 0,001 | 0,069 | 0,006 | 0,001 | 0,059 |
| – `blockEntities` | 0,011 | 0,002 | 0,002 | 0,050 | 0,009 | 0,005 | 0,056 |
| – `applyFrustum` | – | – | – | – | – | – | – |
| `render` | 0,311 | 0,118 | 0,158 | 0,811 | 0,185 | 0,220 | 0,172 |
| – `level` | 0,267 | 0,072 | 0,102 | 0,755 | 0,115 | 0,155 | 0,109 |
| – – **`setupFrameGraph`** | 0,202 | 0,004 | 0,004 | 0,652 | 0,006 | 0,006 | 0,005 |
| – – `executeFrameGraph` | 0,043 | 0,043 | 0,081 | 0,063 | 0,066 | 0,129 | 0,062 |
| – – – `solidTerrain` | 0,005 | 0,005 | 0,027 | 0,008 | 0,008 | 0,055 | 0,008 |
| – – – `translucentTerrain` | 0,002 | 0,002 | 0,011 | 0,003 | 0,003 | 0,020 | 0,003 |
| – – `compileSections` | 0,007 | 0,007 | 0,002 | 0,018 | 0,016 | 0,002 | 0,017 |
| – – `uploadTerrainBuffers` | 0,004 | 0,004 | 0,000 | 0,005 | 0,007 | 0,000 | 0,006 |
| – `gui` | 0,020 | 0,021 | 0,026 | 0,027 | 0,032 | 0,031 | 0,029 |
| `submit` | 0,321 | 0,408 | 0,330 | 0,173 | 0,576 | 0,504 | 0,514 |
| (antall profilpass) | 1 | 1 | 1 | 2 | 2 | 2 | 2 |

- **`setupFrameGraph` (CPUprep)** er som i Fase 1 og under Sodiums ved RD 20 og 32: 0,008 og 0,010 ms mot Sodiums
  0,011 og 0,016 ms (vanilje 0,596 og 1,075 ms).
- **De to gjennomgangene dok. 04 pekte ut i `extract` er borte:** `sectionUpdates` 0,075 → 0,007 ms ved RD 20 og 0,143
  → 0,027 ms ved RD 32 (egen byggekø); `blockEntities` 0,054 → 0,004 ms og 0,112 → 0,005 ms (egen graf).
- **`extract` samlet ser høyere ut her enn i kap. 2.2** (0,131 ms mot Sodiums 0,108 ms ved RD 20). Det er ikke
  CPU-arbeid: i profilpasset er framen GPU-begrenset, og en del av ventinga på GPU-en havner som «uspesifisert» tid i
  `extract` (0,084 ms hos Fase 2, 0,055 hos Fase 1 og 0,018 hos Sodium i A ved RD 20, kjøring `b1`).
  Verdensuthentingen selv (`extract/level`) er 0,040 ms hos Fase 2 mot 0,162 hos Fase 1 og 0,065 hos Sodium. Når
  GPU-en ikke står i veien (`_sync`, kap. 2.2), tar hele uthentingen 0,060 ms.
- **`sectionUpdates` ved RD 32 er 0,027 ms** – lavt, men fire ganger RD 20-tallet og langt over Sodiums 0,001 ms.
  Byggekøen går fortsatt gjennom noe som vokser med antall seksjoner; det er verdt en titt, men ikke et problem på
  denne maskinen.
- `render` samlet: 0,199 mot Sodiums 0,262 ms ved RD 20 og 0,267 mot 0,359 ms ved RD 32.

### 2.5 Flyging inn i nye chunker (scene C)

| RD | Oppsett | Rene | Fremmed last | Median FPS | 1 % lav FPS | 0,1 % lav FPS | Median (ms) | p99 (ms) | Største frame (ms) | > 16,7 ms | > 33 ms | JVM-kjerner | GC (antall / ms) | p99 ÷ vanilje | 1 %-lav ÷ vanilje | p99 ÷ Sodium | 1 %-lav ÷ Sodium |
|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| 12 | Vanilje | 1 | 0,8 | 3 200 | 288 | 111 | 0,312 | 2,04 | 49,8 | 8 | 8 | 3,57 | 8 / 318 | 1,00 | 1,00 | 1,76 | 0,65 |
| 12 | Chloride F1 (samme økt) | 1 | 0,7 | 4 439 | 389 | 170 | 0,225 | 1,47 | 48,4 | 6 | 4 | 2,52 | 6 / 187 | 0,72 | 1,35 | 1,27 | 0,87 |
| 12 | Chloride F2 | 1 | 0,8 | 4 049 | 393 | 173 | 0,247 | 1,46 | 57,5 | 4 | 4 | 2,34 | 4 / 176 | 0,72 | 1,36 | 1,26 | 0,88 |
| 12 | Sodium | 1 | 0,8 | 4 385 | 445 | 192 | 0,228 | 1,16 | 56,2 | 6 | 6 | 4,36 | 6 / 257 | 0,57 | 1,54 | 1,00 | 1,00 |
| 20 | Vanilje | 5 | 1,3 | 693 | 90 | 30 | 1,443 | 7,30 | 84,9 | 10 | 8 | 4,61 | 8 / 489 | 1,00 | 1,00 | 2,45 | 0,43 |
| 20 | Chloride F1 (samme økt) | 4 | 1,2 | 1 860 | 171 | 68 | 0,538 | 3,74 | 91,7 | 6 | 6 | 3,16 | 6 / 404 | 0,51 | 1,91 | 1,25 | 0,82 |
| 20 | Chloride F2 | 5 | 1,3 | 1 664 | 172 | 64 | 0,601 | 3,34 | 89,2 | 6 | 5 | 2,85 | 5 / 374 | 0,46 | 1,91 | 1,12 | 0,82 |
| 20 | Sodium | 5 | 1,3 | 1 938 | 209 | 78 | 0,516 | 2,98 | 67,6 | 7 | 7 | 5,76 | 7 / 389 | 0,41 | 2,33 | 1,00 | 1,00 |
| 20 | Chloride F2 + AI-stakk | 3 | 1,3 | 1 670 | 172 | 63 | 0,599 | 3,08 | 118,3 | 7 | 4 | 3,08 | 6 / 357 | 0,42 | 1,92 | 1,03 | 0,82 |
| 20 | Sodium + AI-stakk | 2 | 1,6 | 1 987 | 260 | 104 | 0,503 | 2,52 | 62,1 | 6 | 4 | 5,07 | 6 / 258 | 0,35 | 2,90 | 0,85 | 1,25 |
| 20 | Chloride F2, ZGC | 1 | 0,1 | 1 696 | 200 | 111 | 0,590 | 3,10 | 18,7 | 1 | 0 | 3,24 | 25 / 3 861 | 0,42 | 2,23 | 1,04 | 0,96 |
| 20 | Chloride F2 + AI-stakk, ZGC | 1 | 0,2 | 1 694 | 212 | 107 | 0,590 | 2,85 | 19,6 | 2 | 0 | 3,12 | 18 / 3 747 | 0,39 | 2,37 | 0,96 | 1,02 |
| 20 | Sodium, ZGC | 1 | 0,2 | 2 009 | 248 | 134 | 0,498 | 2,75 | 24,2 | 1 | 0 | 6,13 | 33 / 4 441 | 0,38 | 2,77 | 0,92 | 1,19 |
| 20 | Chloride F2 + AI-stakk, G1 pausemål 20 ms | 1 | 0,2 | 1 696 | 187 | 71 | 0,590 | 2,88 | 123,0 | 13 | 1 | 3,25 | 28 / 447 | 0,39 | 2,08 | 0,97 | 0,89 |
| 20 | Chloride F2 med Smooth FPS | 2 | 0,7 | 1 693 | 183 | 66 | 0,591 | 2,91 | 81,3 | 7 | 6 | 3,17 | 8 / 408 | 0,40 | 2,05 | 0,98 | 0,88 |
| 20 | Chloride F2 uten opplastingsbudsjett | 2 | 0,2 | 1 692 | 180 | 64 | 0,591 | 2,95 | 81,9 | 7 | 6 | 3,16 | 8 / 413 | 0,40 | 2,00 | 0,99 | 0,86 |
| 20 | Chloride F2 uten inkrementell plan | 1 | 1,0 | 1 683 | 162 | 66 | 0,594 | 3,84 | 81,6 | 6 | 5 | 3,14 | 7 / 373 | 0,53 | 1,80 | 1,29 | 0,77 |
| 20 | Chloride F2 uten vernesone rundt synsfeltet | 2 | 0,5 | 1 759 | 182 | 68 | 0,568 | 3,01 | 85,7 | 6 | 6 | 3,06 | 7 / 434 | 0,41 | 2,03 | 1,01 | 0,87 |

Hver enkelt flyging:

| RD | Oppsett | Kjøring | Fremmed last (kjerner) | Median FPS | 1 % lav FPS | 0,1 % lav FPS | p99 (ms) | Største frame (ms) | > 16,7 ms | > 33 ms | Tregeste 1 %: hele / uthenting / tegning (ms) | Forberedelse snitt (ms) | Opplasting maks (ms) | Frames med opplasting > 1 ms / > 2 ms | GC (antall / ms) | GC-pauser: største / over 16,7 / over 33 ms | JVM-kjerner |
|--:|---|---|--:|--:|--:|--:|--:|--:|--:|--:|---|--:|--:|---|--:|---|--:|
| 12 | Vanilje | a1 | 0,8 | 3 200 | 288 | 111 | 2,04 | 50 | 8 | 8 | 3,47 / 0,45 / 1,75 | 0,176 | 3,05 | 24 / 2 | 8 / 318 | 49 / 8 / 8 | 3,57 |
| 12 | Chloride F1 (samme økt) | a1 | 0,7 | 4 439 | 389 | 170 | 1,47 | 48 | 6 | 4 | 2,57 / 0,43 / 0,93 | 0,017 | 3,36 | 63 / 7 | 6 / 187 | 47 / 5 / 4 | 2,52 |
| 12 | Chloride F2 | a1 | 0,8 | 4 049 | 393 | 173 | 1,46 | 58 | 4 | 4 | 2,54 / 0,50 / 0,88 | 0,018 | 1,53 | 22 / 0 | 4 / 176 | 57 / 4 / 4 | 2,34 |
| 12 | Sodium | a1 | 0,8 | 4 385 | 445 | 192 | 1,16 | 56 | 6 | 6 | 2,25 / 0,56 / 0,35 | 0,003 | 0,04 | 0 / 0 | 6 / 257 | 55 / 6 / 6 | 4,36 |
| 20 | Vanilje | b1 | 1,2 | 700 | 93 | 34 | 7,30 | 73 | 8 | 7 | 10,72 / 2,20 / 6,63 | 1,113 | 3,85 | 34 / 7 | 8 / 436 | 69 / 7 / 7 | 4,61 |
| 20 | Vanilje | b2 | 2,1 | 607 | 90 | 32 | 7,46 | 90 | 9 | 7 | 11,15 / 3,09 / 6,62 | 1,239 | 3,69 | 35 / 4 | 7 / 431 | 82 / 7 / 7 | 4,49 |
| 20 | Vanilje | b3 | 1,3 | 700 | 86 | 29 | 7,24 | 85 | 13 | 8 | 11,57 / 2,76 / 7,00 | 1,127 | 4,23 | 55 / 10 | 8 / 512 | 81 / 8 / 8 | 4,77 |
| 20 | Vanilje | b4 | 1,1 | 693 | 92 | 30 | 6,94 | 78 | 10 | 8 | 10,88 / 2,60 / 6,26 | 1,108 | 5,02 | 29 / 7 | 8 / 489 | 74 / 8 / 8 | 4,75 |
| 20 | Vanilje | b5 | 2,7 | 619 | 87 | 29 | 7,49 | 95 | 11 | 8 | 11,48 / 2,28 / 7,65 | 1,204 | 3,89 | 36 / 6 | 8 / 518 | 88 / 8 / 8 | 4,47 |
| 20 | Chloride F1 (samme økt) | b1 | 1,4 | 1 837 | 169 | 71 | 3,81 | 88 | 5 | 5 | 5,93 / 1,96 / 2,90 | 0,157 | 3,63 | 180 / 29 | 5 / 365 | 83 / 5 / 5 | 3,02 |
| 20 | Chloride F1 (samme økt) | b2 | 1,5 | 1 848 | 160 | 64 | 3,97 | 108 | 6 | 5 | 6,24 / 1,95 / 3,11 | 0,163 | 4,14 | 153 / 25 | 5 / 392 | 98 / 5 / 5 | 2,95 |
| 20 | Chloride F1 (samme økt) | b3 | 0,9 | 1 873 | 184 | 70 | 3,47 | 95 | 7 | 6 | 5,43 / 1,65 / 2,75 | 0,139 | 3,65 | 119 / 11 | 8 / 417 | 92 / 7 / 6 | 3,29 |
| 20 | Chloride F1 (samme økt) | b4 | 0,9 | 1 873 | 174 | 66 | 3,66 | 82 | 8 | 7 | 5,75 / 1,88 / 2,60 | 0,138 | 40,77 | 132 / 22 | 8 / 440 | 81 / 7 / 6 | 3,31 |
| 20 | Chloride F2 | b1 | 1,3 | 1 659 | 172 | 65 | 3,34 | 89 | 6 | 5 | 5,83 / 2,05 / 2,50 | 0,066 | 2,47 | 87 / 3 | 5 / 374 | 87 / 5 / 5 | 2,80 |
| 20 | Chloride F2 | b2 | 0,4 | 1 678 | 189 | 67 | 2,83 | 81 | 5 | 5 | 5,28 / 1,46 / 2,47 | 0,059 | 2,58 | 66 / 1 | 5 / 353 | 79 / 5 / 5 | 2,85 |
| 20 | Chloride F2 | b3 | 1,4 | 1 662 | 169 | 64 | 3,46 | 85 | 8 | 5 | 5,92 / 1,95 / 2,43 | 0,071 | 2,22 | 42 / 2 | 7 / 392 | 81 / 6 / 5 | 3,28 |
| 20 | Chloride F2 | b4 | 0,5 | 1 679 | 181 | 64 | 3,00 | 94 | 7 | 6 | 5,53 / 1,47 / 2,41 | 0,063 | 2,23 | 22 / 2 | 8 / 417 | 93 / 7 / 5 | 3,17 |
| 20 | Chloride F2 | b5 | 2,2 | 1 664 | 164 | 64 | 3,40 | 92 | 6 | 5 | 6,09 / 1,86 / 2,88 | 0,069 | 51,62 | 101 / 3 | 5 / 369 | 87 / 5 / 5 | 2,82 |
| 20 | Sodium | b1 | 1,3 | 1 893 | 211 | 78 | 2,98 | 68 | 7 | 7 | 4,74 / 2,34 / 0,66 | 0,019 | 0,04 | 0 / 0 | 7 / 389 | 64 / 7 / 7 | 5,76 |
| 20 | Sodium | b2 | 1,8 | 1 914 | 209 | 78 | 3,01 | 71 | 7 | 7 | 4,79 / 2,41 / 0,78 | 0,022 | 0,05 | 0 / 0 | 7 / 401 | 67 / 7 / 7 | 5,71 |
| 20 | Sodium | b3 | 1,3 | 1 938 | 206 | 78 | 2,98 | 64 | 8 | 6 | 4,86 / 2,32 / 0,86 | 0,023 | 0,05 | 0 / 0 | 8 / 337 | 62 / 7 / 6 | 6,00 |
| 20 | Sodium | b4 | 1,0 | 2 001 | 203 | 73 | 2,95 | 74 | 9 | 8 | 4,93 / 2,24 / 0,90 | 0,021 | 0,05 | 0 / 0 | 9 / 410 | 73 / 8 / 7 | 6,22 |
| 20 | Sodium | b5 | 0,9 | 1 991 | 241 | 94 | 2,67 | 65 | 6 | 6 | 4,14 / 2,01 / 0,68 | 0,015 | 0,05 | 0 / 0 | 6 / 315 | 63 / 6 / 6 | 5,60 |
| 20 | Chloride F2 + AI-stakk | b1 | 4,0 | 1 653 | 170 | 63 | 3,30 | 110 | 4 | 4 | 5,89 / 1,83 / 2,64 | 0,081 | 2,94 | 53 / 2 | 4 / 357 | 108 / 4 / 4 | 2,77 |
| 20 | Chloride F2 + AI-stakk | b3 | 1,3 | 1 670 | 172 | 58 | 3,08 | 138 | 8 | 6 | 5,81 / 1,68 / 2,73 | 0,066 | 55,38 | 43 / 2 | 7 / 434 | 131 / 6 / 5 | 3,16 |
| 20 | Chloride F2 + AI-stakk | b4 | 0,5 | 1 690 | 186 | 69 | 2,92 | 118 | 7 | 4 | 5,37 / 1,53 / 2,40 | 0,060 | 2,29 | 28 / 1 | 6 / 341 | 116 / 5 / 4 | 3,08 |
| 20 | Sodium + AI-stakk | b1 | 3,0 | 1 962 | 258 | 102 | 2,54 | 69 | 5 | 5 | 3,87 / 1,64 / 0,80 | 0,018 | 0,07 | 0 / 0 | 5 / 278 | 66 / 5 / 5 | 4,21 |
| 20 | Sodium + AI-stakk | b3 | 0,2 | 2 013 | 262 | 106 | 2,50 | 55 | 6 | 4 | 3,82 / 1,44 / 0,63 | 0,017 | 0,02 | 0 / 0 | 7 / 239 | 54 / 6 / 4 | 5,93 |
| 20 | Chloride F2, ZGC | b3 | 0,1 | 1 696 | 200 | 111 | 3,10 | 19 | 1 | 0 | 5,01 / 1,67 / 2,05 | 0,063 | 1,93 | 27 / 0 | 25 / 3861 | – | 3,24 |
| 20 | Chloride F2 + AI-stakk, ZGC | b3 | 0,2 | 1 694 | 212 | 107 | 2,85 | 20 | 2 | 0 | 4,71 / 1,34 / 2,10 | 0,059 | 3,38 | 33 / 3 | 18 / 3747 | – | 3,12 |
| 20 | Sodium, ZGC | b3 | 0,2 | 2 009 | 248 | 134 | 2,75 | 24 | 1 | 0 | 4,03 / 1,94 / 0,59 | 0,018 | 0,02 | 0 / 0 | 33 / 4441 | – | 6,13 |
| 20 | Chloride F2 + AI-stakk, G1 pausemål 20 ms | b3 | 0,2 | 1 696 | 187 | 71 | 2,88 | 123 | 13 | 1 | 5,36 / 1,51 / 2,48 | 0,061 | 1,88 | 30 / 0 | 28 / 447 | 68 / 9 / 2 | 3,25 |
| 20 | Chloride F2 med Smooth FPS | b3 | 0,1 | 1 690 | 194 | 70 | 2,75 | 81 | 6 | 5 | 5,15 / 1,63 / 1,93 | 0,061 | 1,48 | 12 / 0 | 7 / 373 | 79 / 6 / 5 | 3,13 |
| 20 | Chloride F2 med Smooth FPS | b4 | 1,2 | 1 695 | 173 | 62 | 3,07 | 81 | 8 | 6 | 5,79 / 1,76 / 2,25 | 0,067 | 76,40 | 25 / 2 | 8 / 443 | 77 / 7 / 6 | 3,20 |
| 20 | Chloride F2 uten opplastingsbudsjett | b4 | 0,2 | 1 688 | 185 | 66 | 2,83 | 83 | 6 | 5 | 5,40 / 1,71 / 2,17 | 0,060 | 2,43 | 36 / 2 | 7 / 377 | 81 / 6 / 5 | 3,13 |
| 20 | Chloride F2 uten opplastingsbudsjett | b5 | 0,2 | 1 697 | 174 | 61 | 3,08 | 81 | 8 | 6 | 5,76 / 1,69 / 2,45 | 0,061 | 2,42 | 37 / 3 | 8 / 449 | 80 / 7 / 6 | 3,20 |
| 20 | Chloride F2 uten inkrementell plan | b3 | 1,0 | 1 683 | 162 | 66 | 3,84 | 82 | 6 | 5 | 6,19 / 1,58 / 3,05 | 0,100 | 3,12 | 71 / 8 | 7 / 373 | 80 / 6 / 5 | 3,14 |
| 20 | Chloride F2 uten vernesone rundt synsfeltet | b3 | 0,1 | 1 759 | 182 | 70 | 2,92 | 85 | 6 | 6 | 5,49 / 1,91 / 2,42 | 0,105 | 79,59 | 40 / 2 | 6 / 418 | 79 / 6 / 6 | 2,81 |
| 20 | Chloride F2 uten vernesone rundt synsfeltet | b4 | 0,9 | 1 760 | 183 | 67 | 3,10 | 87 | 7 | 6 | 5,48 / 1,69 / 2,52 | 0,110 | 1,98 | 30 / 0 | 8 / 450 | 82 / 7 / 6 | 3,31 |

| RD | Oppsett | Hele framen | Tick | Uthenting | Tegning (opptak) | Innsending + GPU-kø | Resten | derav chunk-opplasting | Forberedelse snitt (ms) | Forberedelse maks (ms) | Opplasting maks (ms) |
|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| 12 | Vanilje | 3,47 | 0,49 | 0,45 | 1,75 | 0,74 | 0,04 | 0,16 | 0,1756 | 49,22 | 3,05 |
| 12 | Chloride F1 (samme økt) | 2,57 | 0,40 | 0,43 | 0,93 | 0,78 | 0,03 | 0,19 | 0,0175 | 3,74 | 3,36 |
| 12 | Chloride F2 | 2,54 | 0,35 | 0,50 | 0,88 | 0,78 | 0,03 | 0,21 | 0,0183 | 2,62 | 1,53 |
| 12 | Sodium | 2,25 | 0,44 | 0,56 | 0,35 | 0,87 | 0,02 | 0,00 | 0,0032 | 0,51 | 0,04 |
| 20 | Vanilje | 11,15 | 1,56 | 2,60 | 6,63 | 0,18 | 0,06 | 0,44 | 1,1271 | 76,27 | 3,89 |
| 20 | Chloride F1 (samme økt) | 5,84 | 0,80 | 1,92 | 2,83 | 0,24 | 0,05 | 0,59 | 0,1481 | 82,37 | 3,89 |
| 20 | Chloride F2 | 5,83 | 0,93 | 1,86 | 2,47 | 0,36 | 0,06 | 0,39 | 0,0663 | 9,17 | 2,47 |
| 20 | Sodium | 4,79 | 1,04 | 2,32 | 0,78 | 0,55 | 0,07 | 0,00 | 0,0209 | 2,64 | 0,05 |
| 20 | Chloride F2 + AI-stakk | 5,81 | 0,93 | 1,68 | 2,64 | 0,43 | 0,06 | 0,43 | 0,0655 | 8,66 | 2,94 |
| 20 | Sodium + AI-stakk | 3,84 | 0,74 | 1,54 | 0,72 | 0,78 | 0,07 | 0,00 | 0,0177 | 26,68 | 0,05 |
| 20 | Chloride F2, ZGC | 5,01 | 1,02 | 1,67 | 2,05 | 0,21 | 0,06 | 0,35 | 0,0635 | 9,11 | 1,93 |
| 20 | Chloride F2 + AI-stakk, ZGC | 4,71 | 0,90 | 1,34 | 2,10 | 0,31 | 0,06 | 0,36 | 0,0593 | 9,17 | 3,38 |
| 20 | Sodium, ZGC | 4,03 | 1,01 | 1,94 | 0,59 | 0,45 | 0,05 | 0,00 | 0,0178 | 2,12 | 0,02 |
| 20 | Chloride F2 + AI-stakk, G1 pausemål 20 ms | 5,36 | 1,01 | 1,51 | 2,48 | 0,31 | 0,06 | 0,33 | 0,0609 | 121,83 | 1,88 |
| 20 | Chloride F2 med Smooth FPS | 5,47 | 1,03 | 1,70 | 2,09 | 0,59 | 0,06 | 0,31 | 0,0642 | 8,66 | 38,94 |
| 20 | Chloride F2 uten opplastingsbudsjett | 5,58 | 0,97 | 1,70 | 2,31 | 0,54 | 0,06 | 0,32 | 0,0601 | 42,45 | 2,42 |
| 20 | Chloride F2 uten inkrementell plan | 6,19 | 0,89 | 1,58 | 3,05 | 0,60 | 0,07 | 0,51 | 0,1003 | 3,70 | 3,12 |
| 20 | Chloride F2 uten vernesone rundt synsfeltet | 5,48 | 0,93 | 1,80 | 2,47 | 0,22 | 0,06 | 0,47 | 0,1075 | 45,84 | 40,79 |

| Oppsett | Kjøringer | Frames i utvalget | Tegning: snitt | median | p90 | p99 | største | Andel der tegning > 2 ms | Andel der tegning > 4 ms | Opplasting i utvalget: snitt / største |
|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|---|
| Vanilje | 5 | 1152 | 6,83 | 5,00 | 9,20 | 66,29 | 93,0 | 98 % | 63 % | 0,47 / 5,02 |
| Chloride F1 (samme økt) | 4 | 2437 | 2,84 | 2,37 | 4,47 | 8,75 | 100,2 | 59 % | 14 % | 0,58 / 40,77 |
| Chloride F2 | 5 | 3003 | 2,53 | 1,82 | 5,92 | 9,38 | 89,1 | 44 % | 16 % | 0,43 / 51,62 |
| Sodium | 5 | 3321 | 0,78 | 0,56 | 1,02 | 3,04 | 73,5 | 5 % | 0 % | 0,00 / 0,02 |
| Chloride F2 + AI-stakk | 3 | 1816 | 2,59 | 1,69 | 6,10 | 9,86 | 99,4 | 39 % | 17 % | 0,42 / 55,38 |
| Sodium + AI-stakk | 2 | 1441 | 0,72 | 0,48 | 0,89 | 3,05 | 53,0 | 6 % | 0 % | 0,00 / 0,00 |
| Chloride F2, ZGC | 1 | 626 | 2,05 | 1,49 | 5,52 | 7,83 | 12,6 | 31 % | 14 % | 0,35 / 1,93 |
| Chloride F2 + AI-stakk, ZGC | 1 | 635 | 2,10 | 1,51 | 5,54 | 8,01 | 12,4 | 35 % | 15 % | 0,36 / 3,38 |
| Sodium, ZGC | 1 | 720 | 0,59 | 0,50 | 0,80 | 2,67 | 3,7 | 4 % | 0 % | 0,00 / 0,00 |
| Chloride F2 + AI-stakk, G1 pausemål 20 ms | 1 | 627 | 2,48 | 1,42 | 5,60 | 15,76 | 122,7 | 36 % | 17 % | 0,33 / 1,88 |
| Chloride F2 med Smooth FPS | 2 | 1240 | 2,09 | 1,25 | 5,44 | 8,57 | 77,5 | 25 % | 15 % | 0,31 / 76,40 |
| Chloride F2 uten opplastingsbudsjett | 2 | 1248 | 2,31 | 1,39 | 6,03 | 9,17 | 74,1 | 30 % | 15 % | 0,32 / 2,43 |
| Chloride F2 uten inkrementell plan | 1 | 581 | 3,05 | 2,73 | 5,90 | 8,18 | 81,4 | 68 % | 22 % | 0,51 / 3,12 |
| Chloride F2 uten vernesone rundt synsfeltet | 2 | 1285 | 2,47 | 1,66 | 5,05 | 9,26 | 85,8 | 37 % | 14 % | 0,47 / 79,59 |

Framene fordelt på varighet (den minst forstyrrede flygingen til hvert oppsett, RD 20):

| Oppsett (kjøring) | Frametid | Andel av framene | Andel av tiden | Tick (ms) | Uthenting (ms) | Tegning (ms) | derav opplasting (ms) |
|---|---|--:|--:|--:|--:|--:|--:|
| Vanilje (b4) | under 2 ms | 68,84 % | 45,1 % | 0,01 | 0,18 | 0,96 | 0,01 |
| Vanilje (b4) | 2–4 ms | 25,69 % | 37,3 % | 0,11 | 0,55 | 1,94 | 0,05 |
| Vanilje (b4) | 4–8 ms | 4,85 % | 13,3 % | 0,63 | 1,23 | 3,11 | 0,19 |
| Vanilje (b4) | 8–16,7 ms | 0,58 % | 3,0 % | 1,97 | 2,16 | 5,47 | 0,46 |
| Vanilje (b4) | over 16,7 ms | 0,04 % | 1,3 % | 5,28 | 16,52 | 34,70 | 0,60 |
| Chloride F1 (samme økt) (b3) | under 2 ms | 96,85 % | 84,6 % | 0,01 | 0,14 | 0,24 | 0,00 |
| Chloride F1 (samme økt) (b3) | 2–4 ms | 2,46 % | 9,5 % | 0,25 | 0,89 | 1,21 | 0,20 |
| Chloride F1 (samme økt) (b3) | 4–8 ms | 0,64 % | 4,5 % | 0,83 | 1,54 | 2,46 | 0,49 |
| Chloride F1 (samme økt) (b3) | 8–16,7 ms | 0,03 % | 0,5 % | 2,03 | 2,50 | 4,78 | 1,24 |
| Chloride F1 (samme økt) (b3) | over 16,7 ms | 0,01 % | 1,0 % | 7,69 | 15,50 | 39,21 | 0,05 |
| Chloride F2 (b2) | under 2 ms | 97,64 % | 88,3 % | 0,02 | 0,06 | 0,21 | 0,01 |
| Chloride F2 (b2) | 2–4 ms | 1,88 % | 6,8 % | 0,25 | 0,81 | 1,06 | 0,29 |
| Chloride F2 (b2) | 4–8 ms | 0,36 % | 2,7 % | 1,29 | 1,70 | 2,17 | 0,41 |
| Chloride F2 (b2) | 8–16,7 ms | 0,11 % | 1,4 % | 1,32 | 1,39 | 6,85 | 0,22 |
| Chloride F2 (b2) | over 16,7 ms | 0,01 % | 0,8 % | 0,01 | 16,06 | 28,17 | 0,02 |
| Sodium (b5) | under 2 ms | 98,12 % | 90,2 % | 0,01 | 0,20 | 0,17 | 0,00 |
| Sodium (b5) | 2–4 ms | 1,59 % | 6,8 % | 0,44 | 1,18 | 0,52 | 0,00 |
| Sodium (b5) | 4–8 ms | 0,27 % | 2,1 % | 1,59 | 2,33 | 0,72 | 0,00 |
| Sodium (b5) | 8–16,7 ms | 0,01 % | 0,2 % | 3,84 | 4,46 | 1,06 | 0,00 |
| Sodium (b5) | over 16,7 ms | 0,01 % | 0,7 % | 9,67 | 34,88 | 9,68 | 0,00 |
| Chloride F2 + AI-stakk (b4) | under 2 ms | 97,78 % | 88,4 % | 0,02 | 0,06 | 0,21 | 0,01 |
| Chloride F2 + AI-stakk (b4) | 2–4 ms | 1,71 % | 6,4 % | 0,28 | 0,75 | 1,11 | 0,29 |
| Chloride F2 + AI-stakk (b4) | 4–8 ms | 0,41 % | 3,2 % | 1,46 | 1,56 | 2,23 | 0,37 |
| Chloride F2 + AI-stakk (b4) | 8–16,7 ms | 0,09 % | 1,2 % | 1,37 | 1,71 | 6,18 | 0,08 |
| Chloride F2 + AI-stakk (b4) | over 16,7 ms | 0,01 % | 0,8 % | 1,55 | 18,35 | 22,13 | 0,02 |
| Sodium + AI-stakk (b3) | under 2 ms | 98,39 % | 91,5 % | 0,01 | 0,19 | 0,17 | 0,00 |
| Sodium + AI-stakk (b3) | 2–4 ms | 1,38 % | 5,9 % | 0,54 | 0,98 | 0,50 | 0,00 |
| Sodium + AI-stakk (b3) | 4–8 ms | 0,21 % | 1,8 % | 1,87 | 2,17 | 0,64 | 0,00 |
| Sodium + AI-stakk (b3) | 8–16,7 ms | 0,01 % | 0,2 % | 5,46 | 4,78 | 0,70 | 0,00 |
| Sodium + AI-stakk (b3) | over 16,7 ms | 0,01 % | 0,5 % | 0,01 | 13,72 | 15,40 | 0,00 |
| Chloride F2, ZGC (b3) | under 2 ms | 97,43 % | 87,7 % | 0,02 | 0,06 | 0,21 | 0,01 |
| Chloride F2, ZGC (b3) | 2–4 ms | 1,94 % | 7,2 % | 0,28 | 0,81 | 1,06 | 0,25 |
| Chloride F2, ZGC (b3) | 4–8 ms | 0,56 % | 4,3 % | 1,31 | 1,86 | 2,09 | 0,35 |
| Chloride F2, ZGC (b3) | 8–16,7 ms | 0,06 % | 0,8 % | 1,67 | 2,14 | 5,53 | 0,14 |
| Chloride F2, ZGC (b3) | over 16,7 ms | 0,00 % | 0,0 % | 0,01 | 10,55 | 7,90 | 0,07 |
| Chloride F2 + AI-stakk, ZGC (b3) | under 2 ms | 97,74 % | 89,1 % | 0,02 | 0,06 | 0,20 | 0,01 |
| Chloride F2 + AI-stakk, ZGC (b3) | 2–4 ms | 1,79 % | 6,7 % | 0,28 | 0,74 | 1,13 | 0,29 |
| Chloride F2 + AI-stakk, ZGC (b3) | 4–8 ms | 0,40 % | 3,2 % | 1,44 | 1,62 | 2,29 | 0,33 |
| Chloride F2 + AI-stakk, ZGC (b3) | 8–16,7 ms | 0,07 % | 1,0 % | 1,59 | 1,71 | 5,96 | 0,23 |
| Chloride F2 + AI-stakk, ZGC (b3) | over 16,7 ms | 0,00 % | 0,1 % | 4,90 | 7,25 | 6,09 | 0,07 |
| Sodium, ZGC (b3) | under 2 ms | 98,04 % | 89,9 % | 0,01 | 0,19 | 0,17 | 0,00 |
| Sodium, ZGC (b3) | 2–4 ms | 1,61 % | 7,0 % | 0,48 | 1,18 | 0,51 | 0,00 |
| Sodium, ZGC (b3) | 4–8 ms | 0,33 % | 2,7 % | 1,64 | 2,49 | 0,65 | 0,00 |
| Sodium, ZGC (b3) | 8–16,7 ms | 0,02 % | 0,4 % | 4,55 | 4,67 | 0,82 | 0,00 |
| Sodium, ZGC (b3) | over 16,7 ms | 0,00 % | 0,1 % | 2,05 | 21,40 | 0,58 | 0,00 |
| Chloride F2 + AI-stakk, G1 pausemål 20 ms (b3) | under 2 ms | 97,65 % | 88,0 % | 0,02 | 0,07 | 0,21 | 0,01 |
| Chloride F2 + AI-stakk, G1 pausemål 20 ms (b3) | 2–4 ms | 1,81 % | 6,7 % | 0,34 | 0,73 | 1,08 | 0,27 |
| Chloride F2 + AI-stakk, G1 pausemål 20 ms (b3) | 4–8 ms | 0,44 % | 3,3 % | 1,26 | 1,67 | 2,29 | 0,32 |
| Chloride F2 + AI-stakk, G1 pausemål 20 ms (b3) | 8–16,7 ms | 0,08 % | 1,2 % | 2,16 | 2,60 | 5,43 | 0,10 |
| Chloride F2 + AI-stakk, G1 pausemål 20 ms (b3) | over 16,7 ms | 0,02 % | 0,7 % | 1,44 | 3,24 | 20,17 | 0,11 |
| Chloride F2 med Smooth FPS (b3) | under 2 ms | 97,77 % | 88,8 % | 0,02 | 0,06 | 0,21 | 0,01 |
| Chloride F2 med Smooth FPS (b3) | 2–4 ms | 1,75 % | 6,3 % | 0,25 | 0,79 | 1,03 | 0,23 |
| Chloride F2 med Smooth FPS (b3) | 4–8 ms | 0,39 % | 3,0 % | 1,48 | 1,76 | 2,00 | 0,19 |
| Chloride F2 med Smooth FPS (b3) | 8–16,7 ms | 0,08 % | 1,0 % | 1,03 | 1,68 | 6,21 | 0,10 |
| Chloride F2 med Smooth FPS (b3) | over 16,7 ms | 0,01 % | 0,9 % | 0,23 | 26,45 | 8,51 | 0,17 |
| Chloride F2 uten opplastingsbudsjett (b4) | under 2 ms | 97,83 % | 88,6 % | 0,02 | 0,06 | 0,20 | 0,01 |
| Chloride F2 uten opplastingsbudsjett (b4) | 2–4 ms | 1,65 % | 6,1 % | 0,26 | 0,81 | 1,03 | 0,22 |
| Chloride F2 uten opplastingsbudsjett (b4) | 4–8 ms | 0,41 % | 3,2 % | 1,39 | 1,77 | 2,08 | 0,35 |
| Chloride F2 uten opplastingsbudsjett (b4) | 8–16,7 ms | 0,10 % | 1,3 % | 1,59 | 1,71 | 6,14 | 0,20 |
| Chloride F2 uten opplastingsbudsjett (b4) | over 16,7 ms | 0,01 % | 0,9 % | 0,01 | 30,63 | 9,43 | 0,19 |
| Chloride F2 uten inkrementell plan (b3) | under 2 ms | 96,33 % | 82,7 % | 0,02 | 0,06 | 0,23 | 0,01 |
| Chloride F2 uten inkrementell plan (b3) | 2–4 ms | 2,76 % | 9,8 % | 0,19 | 0,67 | 1,49 | 0,28 |
| Chloride F2 uten inkrementell plan (b3) | 4–8 ms | 0,80 % | 5,5 % | 0,83 | 1,51 | 2,76 | 0,53 |
| Chloride F2 uten inkrementell plan (b3) | 8–16,7 ms | 0,10 % | 1,2 % | 2,15 | 1,87 | 5,16 | 0,35 |
| Chloride F2 uten inkrementell plan (b3) | over 16,7 ms | 0,01 % | 0,8 % | 0,01 | 8,16 | 13,82 | 0,00 |
| Chloride F2 uten vernesone rundt synsfeltet (b3) | under 2 ms | 97,73 % | 87,7 % | 0,01 | 0,06 | 0,24 | 0,01 |
| Chloride F2 uten vernesone rundt synsfeltet (b3) | 2–4 ms | 1,66 % | 6,3 % | 0,28 | 0,74 | 1,09 | 0,31 |
| Chloride F2 uten vernesone rundt synsfeltet (b3) | 4–8 ms | 0,55 % | 4,4 % | 1,11 | 1,98 | 2,30 | 0,47 |
| Chloride F2 uten vernesone rundt synsfeltet (b3) | 8–16,7 ms | 0,05 % | 0,6 % | 1,47 | 1,54 | 5,73 | 0,13 |
| Chloride F2 uten vernesone rundt synsfeltet (b3) | over 16,7 ms | 0,01 % | 1,0 % | 0,20 | 36,78 | 35,80 | 13,41 |

Chlorides egne tidtakere:

| Pass | Oppsett | Kjøring | Frames | `graph.update` median / p99 (µs) | Graf: omregninger / inkrementelle (andel av framene) | Nye versjoner av settet (andel) | `gpu.plan` median / p99 (µs) | Plan: fulle ombygginger / lappinger per 1000 frames | Lapping median / p99 (µs) | Ombygging median / p99 (µs) | Opplasting: `gpu.upload` median / p99 (µs) | `gpu.upload.maxMicros` (ms, hittil i kjøringen) | Utsatte seksjoner (`gpu.upload.deferred`) | `mesh.queue` median / p99 (µs) | Kø: planlagt / utsatt / synkront |
|---|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|---|
| A_rd20_pan | Chloride F1 (samme økt) | b1 | 21707 | 122.6 / 281 | 100 % / 0 % | 16 % | 1.4 / 281 | 155.0 / 0 | – | 172.8 / 544 | – | – | – | – | 0 / 0 / 0 |
| A_rd20_pan | Chloride F1 (samme økt) | b2 | 21692 | 111.1 / 223 | 100 % / 0 % | 16 % | 1.3 / 264 | 157.4 / 0 | – | 181.8 / 369 | – | – | – | – | 0 / 0 / 0 |
| A_rd20_pan | Chloride F1 (samme økt) | b5 | 21973 | 120.8 / 227 | 100 % / 0 % | 17 % | 1.6 / 370 | 174.6 / 0 | – | 179.8 / 664 | – | – | – | – | 0 / 0 / 0 |
| A_rd20_pan | Chloride F2 | b1 | 20985 | 1.0 / 4 | 0 % / 0 % | 0 % | 1.8 / 5 | 0.0 / 3 | 77.2 / 591 | 388.2 / 2003 | 2.0 / 7 | 165,07 | 0 | 0.8 / 92 | 0 / 0 / 0 |
| A_rd20_pan | Chloride F2 | b2 | 21101 | 1.1 / 3 | 0 % / 0 % | 0 % | 1.8 / 5 | 0.0 / 3 | 75.8 / 612 | 278.4 / 1576 | 2.3 / 7 | 13,31 | 0 | 0.4 / 56 | 0 / 0 / 0 |
| A_rd20_pan | Chloride F2 | b5 | 21357 | 0.8 / 3 | 5 % / 4 % | 5 % | 2.1 / 12 | 0.0 / 51 | 61.3 / 637 | 1630.4 / 3633 | 2.0 / 8 | 11,38 | 15 | 0.4 / 88 | 2122 / 0 / 0 |
| A_rd20_pan | Chloride F2 + AI-stakk | b1 | 21432 | 0.7 / 2 | 5 % / 4 % | 5 % | 1.9 / 14 | 0.0 / 50 | 63.4 / 694 | 326.8 / 1741 | 2.0 / 5 | 10,38 | 10 | 0.4 / 61 | 2120 / 0 / 0 |
| A_rd20_pan | Chloride F2 uten vernesone rundt synsfeltet | b3 | 22489 | 88.5 / 139 | 100 % / 4 % | 23 % | 2.2 / 20 | 0.0 / 229 | 20.3 / 86 | 209.9 / 2657 | 1.8 / 3 | 16,52 | 12 | 0.4 / 45 | 2141 / 0 / 0 |
| A_rd32_pan | Chloride F1 (samme økt) | c1 | 15870 | 192.5 / 498 | 100 % / 0 % | 32 % | 1.3 / 608 | 322.9 / 0 | – | 247.9 / 662 | – | – | – | – | 0 / 0 / 0 |
| A_rd32_pan | Chloride F2 | c1 | 15232 | 1.1 / 3 | 0 % / 0 % | 0 % | 1.8 / 6 | 0.0 / 4 | 142.4 / 722 | 420.5 / 1791 | 2.2 / 8 | 171,63 | 0 | 0.8 / 80 | 0 / 0 / 0 |
| B_rd20_pan | Chloride F1 (samme økt) | b1 | 26267 | 108.0 / 245 | 100 % / 0 % | 13 % | 1.5 / 314 | 126.5 / 0 | – | 157.7 / 382 | – | – | – | – | 0 / 0 / 0 |
| B_rd20_pan | Chloride F1 (samme økt) | b2 | 26672 | 110.5 / 217 | 100 % / 0 % | 12 % | 1.5 / 305 | 124.7 / 0 | – | 169.3 / 367 | – | – | – | – | 0 / 0 / 0 |
| B_rd20_pan | Chloride F1 (samme økt) | b5 | 26604 | 129.2 / 275 | 100 % / 0 % | 14 % | 1.3 / 258 | 136.6 / 0 | – | 151.9 / 493 | – | – | – | – | 0 / 0 / 0 |
| B_rd20_pan | Chloride F2 | b1 | 25327 | 1.0 / 3 | 0 % / 0 % | 0 % | 1.8 / 6 | 0.0 / 3 | 69.8 / 503 | 114.4 / 2003 | 1.4 / 5 | 165,07 | 0 | 0.6 / 35 | 0 / 0 / 0 |
| B_rd20_pan | Chloride F2 | b2 | 26053 | 0.5 / 2 | 0 % / 0 % | 0 % | 1.1 / 3 | 0.0 / 3 | 71.3 / 487 | 100.4 / 1576 | 0.8 / 2 | 13,31 | 0 | 0.3 / 25 | 0 / 0 / 0 |
| B_rd20_pan | Chloride F2 | b5 | 25677 | 0.9 / 2 | 4 % / 3 % | 4 % | 1.7 / 3 | 0.0 / 36 | 60.1 / 489 | 299.5 / 3633 | 1.9 / 4 | 11,38 | 5 | 0.4 / 50 | 2044 / 0 / 0 |
| B_rd20_pan | Chloride F2 uten vernesone rundt synsfeltet | b3 | 26953 | 87.4 / 130 | 100 % / 3 % | 18 % | 2.0 / 21 | 0.0 / 182 | 18.5 / 66 | 209.9 / 2657 | 1.9 / 4 | 16,52 | 6 | 0.4 / 41 | 2045 / 0 / 0 |
| C_rd12_fly | Chloride F1 (samme økt) | a1 | 159294 | 0.5 / 52 | 28 % / 0 % | 2 % | 2.6 / 72 | 35.6 / 0 | – | 64.7 / 176 | – | – | – | – | 0 / 0 / 0 |
| C_rd12_fly | Chloride F2 | a1 | 147805 | 0.6 / 46 | 2 % / 3 % | 2 % | 13.2 / 45 | 0.1 / 37 | 25.3 / 216 | 794.0 / 1850 | 0.8 / 93 | 6,23 | 254 | 0.2 / 68 | 16076 / 13694 / 0 |
| C_rd20_fly | Chloride F1 (samme økt) | b1 | 59035 | 113.8 / 333 | 65 % / 0 % | 11 % | 5.3 / 362 | 133.9 / 0 | – | 220.0 / 513 | – | – | – | – | 0 / 0 / 0 |
| C_rd20_fly | Chloride F1 (samme økt) | b2 | 58792 | 138.6 / 312 | 64 % / 0 % | 12 % | 7.1 / 325 | 137.3 / 0 | – | 222.8 / 540 | – | – | – | – | 0 / 0 / 0 |
| C_rd20_fly | Chloride F1 (samme økt) | b3 | 63237 | 99.3 / 288 | 62 % / 0 % | 11 % | 4.6 / 321 | 133.1 / 0 | – | 197.8 / 552 | – | – | – | – | 0 / 0 / 0 |
| C_rd20_fly | Chloride F1 (samme økt) | b4 | 62814 | 92.6 / 301 | 62 % / 0 % | 11 % | 4.3 / 311 | 132.4 / 0 | – | 192.4 / 474 | – | – | – | – | 0 / 0 / 0 |
| C_rd20_fly | Chloride F2 | b1 | 58949 | 0.6 / 174 | 5 % / 8 % | 5 % | 39.2 / 172 | 0.2 / 89 | 79.4 / 307 | 1515.1 / 4612 | 0.8 / 341 | 165,07 | 1463 | 0.4 / 319 | 23215 / 11499 / 0 |
| C_rd20_fly | Chloride F2 | b2 | 62062 | 0.7 / 143 | 5 % / 8 % | 5 % | 31.3 / 119 | 0.1 / 83 | 68.2 / 266 | 793.7 / 7743 | 0.8 / 262 | 13,31 | 1141 | 0.4 / 202 | 23339 / 20130 / 0 |
| C_rd20_fly | Chloride F2 | b3 | 59022 | 0.7 / 175 | 5 % / 8 % | 5 % | 35.5 / 185 | 0.2 / 90 | 79.3 / 329 | 1017.6 / 4822 | 1.3 / 218 | 9,84 | 1577 | 0.4 / 315 | 23257 / 10514 / 0 |
| C_rd20_fly | Chloride F2 | b4 | 61342 | 0.6 / 154 | 5 % / 7 % | 5 % | 33.5 / 139 | 0.1 / 83 | 70.6 / 297 | 981.8 / 7502 | 1.3 / 185 | 135,86 | 917 | 0.3 / 224 | 23376 / 18054 / 0 |
| C_rd20_fly | Chloride F2 | b5 | 59116 | 0.7 / 163 | 5 % / 7 % | 5 % | 35.2 / 146 | 0.2 / 84 | 83.6 / 303 | 810.0 / 7161 | 1.4 / 302 | 66,30 | 2370 | 0.4 / 242 | 23302 / 12894 / 0 |
| C_rd20_fly | Chloride F2 + AI-stakk | b1 | 58859 | 1.4 / 210 | 5 % / 7 % | 4 % | 79.4 / 219 | 0.2 / 82 | 103.6 / 311 | 1741.4 / 8618 | 3.3 / 562 | 10,38 | 725 | 0.9 / 396 | 23333 / 17054 / 0 |
| C_rd20_fly | Chloride F2 + AI-stakk | b3 | 60233 | 0.6 / 172 | 4 % / 7 % | 4 % | 33.7 / 164 | 0.1 / 78 | 83.5 / 310 | 957.3 / 4517 | 1.2 / 285 | 55,31 | 1875 | 0.4 / 323 | 23285 / 17026 / 0 |
| C_rd20_fly | Chloride F2 + AI-stakk | b4 | 62667 | 0.7 / 171 | 5 % / 7 % | 4 % | 33.6 / 133 | 0.1 / 83 | 66.5 / 282 | 966.2 / 6950 | 1.3 / 229 | 10,05 | 1085 | 0.5 / 270 | 23254 / 14199 / 0 |
| C_rd20_fly | Chloride F2, ZGC | b3 | 62655 | 0.6 / 164 | 5 % / 8 % | 5 % | 32.8 / 149 | 0.1 / 88 | 67.0 / 278 | 998.2 / 7280 | 1.3 / 209 | 8,27 | 760 | 0.3 / 285 | 23351 / 12817 / 0 |
| C_rd20_fly | Chloride F2 + AI-stakk, ZGC | b3 | 63555 | 0.6 / 163 | 5 % / 7 % | 4 % | 32.3 / 127 | 0.1 / 81 | 67.0 / 277 | 1831.0 / 7404 | 1.3 / 206 | 9,12 | 1180 | 0.3 / 236 | 23373 / 20904 / 0 |
| C_rd20_fly | Chloride F2 + AI-stakk, G1 pausemål 20 ms | b3 | 62776 | 0.7 / 165 | 5 % / 7 % | 5 % | 33.0 / 132 | 0.1 / 84 | 66.2 / 278 | 920.6 / 7698 | 1.6 / 223 | 12,49 | 1003 | 0.4 / 296 | 23350 / 19030 / 0 |
| C_rd20_fly | Chloride F2 med Smooth FPS | b3 | 62731 | 0.6 / 164 | 6 % / 8 % | 5 % | 32.4 / 128 | 0.1 / 94 | 62.6 / 255 | 1384.6 / 7849 | 1.2 / 201 | 154,63 | 18257 | 0.3 / 254 | 23363 / 17415 / 0 |
| C_rd20_fly | Chloride F2 med Smooth FPS | b4 | 61399 | 0.7 / 184 | 6 % / 8 % | 5 % | 34.9 / 173 | 0.1 / 95 | 70.6 / 277 | 1052.4 / 6026 | 1.4 / 283 | 170,56 | 22385 | 0.4 / 275 | 23312 / 10394 / 0 |
| C_rd20_fly | Chloride F2 uten opplastingsbudsjett | b4 | 62821 | 0.7 / 170 | 5 % / 8 % | 5 % | 32.1 / 139 | 0.1 / 84 | 64.0 / 274 | 1530.8 / 7835 | 0.6 / 182 | 6,96 | 0 | 0.4 / 248 | 23380 / 15713 / 0 |
| C_rd20_fly | Chloride F2 uten opplastingsbudsjett | b5 | 62083 | 0.6 / 165 | 5 % / 8 % | 5 % | 31.8 / 150 | 0.1 / 83 | 64.7 / 284 | 1555.5 / 8157 | 0.6 / 234 | 9,95 | 0 | 0.6 / 281 | 23328 / 11529 / 0 |
| C_rd20_fly | Chloride F2 uten inkrementell plan | b3 | 58120 | 0.8 / 165 | 5 % / 7 % | 4 % | 36.0 / 733 | 73.7 / 0 | 0.0 / 0 | 557.0 / 1359 | 1.5 / 250 | 9,90 | 2822 | 0.4 / 328 | 23367 / 12854 / 0 |
| C_rd20_fly | Chloride F2 uten vernesone rundt synsfeltet | b3 | 64547 | 60.6 / 176 | 63 % / 7 % | 12 % | 31.2 / 141 | 0.1 / 150 | 49.4 / 202 | 1728.1 / 5128 | 1.1 / 256 | 79,58 | 1017 | 0.3 / 260 | 23077 / 11082 / 0 |
| C_rd20_fly | Chloride F2 uten vernesone rundt synsfeltet | b4 | 64095 | 59.7 / 175 | 63 % / 7 % | 12 % | 30.0 / 137 | 0.1 / 150 | 49.1 / 201 | 1284.6 / 4967 | 1.1 / 169 | 8,38 | 815 | 0.4 / 257 | 23118 / 10834 / 0 |
| C_rd20_flyprof | Chloride F2 | p1 | 26953 | 0.6 / 137 | 6 % / 8 % | 5 % | 34.4 / 136 | 0.1 / 105 | 95.6 / 655 | 1555.4 / 8370 | 0.9 / 163 | 42,63 | 1508 | 0.4 / 223 | 14751 / 10878 / 0 |

Profilert flyging (`flyprof`: 24 s flyging ved RD 20, vaniljens profiler de midterste 10 s; én kjøring per oppsett):

| Profilnode (ms per frame) | Chloride F2 (1) | Sodium (1) |
|---|--:|--:|
| `frame` | 0,716 | 0,701 |
| – `render` | 0,316 | 0,251 |
| – – `world` | 0,273 | 0,200 |
| – – – `level` | 0,250 | 0,182 |
| – – – – `executeFrameGraph` | 0,068 | 0,123 |
| – – – – – `main` | 0,034 | 0,089 |
| – – – – – – `solidTerrain` | 0,008 | 0,054 |
| – – – – `setupFrameGraph` | 0,078 | 0,029 |
| – – – – `prepareFeatures` | 0,043 | 0,015 |
| – – `gui` | 0,026 | 0,030 |
| – `extract` | 0,159 | 0,302 |
| – – `level` | 0,061 | 0,273 |
| – – – `prepareDispatchers` | 0,001 | 0,227 |
| – – – – `chunk_render_lists` | 0,000 | 0,075 |
| – – – – `chunk_update` | 0,000 | 0,068 |
| – – – – `chunk_upload` | 0,000 | 0,037 |
| – – – – `chunk_render_tick` | 0,000 | 0,032 |
| – – `unspecified` | 0,088 | 0,021 |
| – `submit` | 0,187 | 0,090 |
| – `update` | 0,039 | 0,045 |
| `unspecified` | 0,048 | 0,050 |
| `tick` | 0,023 | 0,035 |
| profilert: frames / s | 12436 / 10.0 | 12396 / 10.0 |

Profileren koster selv så mye at begge oppsett lander på samme frametid (0,72 og 0,70 ms), så tabellen sier hvor tida
ligger, ikke hvor stor den er. Sodiums ligger i `extract` (0,23 ms i `prepareDispatchers`: tegnelister, oppdatering og
opplasting av chunker). Chlorides uthenting er en femdel av det (`extract/level` 0,061 mot 0,273 ms), men
`setupFrameGraph` er 0,078 ms i flyging mot 0,008 ms i ro – på nivå med forberedelsen målt i snitt per frame
(0,066 ms) – og `submit` og den uspesifiserte tida i `extract`, der ventinga på GPU-en havner, er til sammen 0,28 ms
mot Sodiums 0,11 ms. Det siste stemmer med at Fase 2 tegner flere seksjoner i bevegelse (kap. 2.6).

- **Mot vanilje (K1.7):** P99 0,46 × (mål ≤ 0,75 ×), 1 %-lav 1,91 × (mål ≥ 1,3 ×), 6 mot 10 frames over 16,7 ms.
  Oppfylt, som i Fase 1.
- **Mot Fase 1 i samme økt, RD 20:** P99 3,74 → 3,34 ms (−11 %), 1 %-lav 171 → 172 FPS (+0 %), 0,1 %-lav 68 → 64 FPS,
  median 1 860 → 1 664 FPS (−11 %). Halen er altså litt kortere, den vanlige framen er blitt tregere, og 1 %-lav står
  stille. Ved RD 12 er bildet det samme: P99 1,47 → 1,46 ms, median 4 439 → 4 049 FPS.
- **Mot Sodium (K2.4):** ved RD 20 er P99 1,12 × (mål ≤ 1,10 ×) og 1 %-lav 0,82 × (mål ≥ 0,90 ×); ved RD 12 1,26 × og
  0,88 ×. Median frametid er 1,16 × Sodiums ved RD 20. **Ikke nådd.** I dok. 04 sto Fase 1 på 1,57 × og 0,70 × ved RD
  20, men det var under last; i denne økten står samme Fase 1-jar på 1,25 × og 0,82 ×. Fase 2 har tettet 53 % av det
  som sto igjen i P99, og ingenting i 1 %-lav.
- **Gapet til Sodium sitter fortsatt i rendertrådens tegnesegment i de tregeste framene:** 2,47 ms hos Fase 2 mot
  0,78 ms hos Sodium (Fase 1 2,83 ms, vanilje 6,63 ms). Tick og uthenting er like store hos alle (0,93 + 1,86 ms mot
  Sodiums 1,04 + 2,32 ms). Hele forskjellen i de tregeste 1 % av framene (5,83 mot 4,79 ms) er dette ene segmentet.
- **Fordelingen viser hva Fase 2 flyttet og hva den ikke flyttet.** Medianen av tegnesegmentet i de tregeste framene
  er nede fra 2,37 til 1,82 ms. Men p90 er oppe fra 4,47 til 5,92 ms, og andelen der tegningen tar over 4 ms er ikke
  lavere enn før. Sodium: median 0,56 og p90 1,02 ms. Den vanlige trege framen er altså blitt billigere (graf og
  plan), mens de dyreste – der mange ferdige seksjoner tas imot og lastes opp i vaniljens løype – er like dyre.
- **Hva Chlorides egne tidtakere sier (flyging RD 20):**
  - *Grafen:* `graph.update` har median under 1 µs og p99 143–175 µs. Den regnes helt om i 5 % av framene og
    inkrementelt i 7–8 % (Fase 1: full omregning i 62–65 % av framene, median 93–139 µs).
  - *Planen:* 0,1–0,2 fulle ombygginger per 1000 frames og 83–90 lappinger (Fase 1: 132–137 fulle ombygginger). En
    lapping koster 68–84 µs i median og rundt 0,3 ms i p99. De få fulle ombyggingene som er igjen er dyre – 0,8–1,5 ms
    i median, 4,6–7,7 ms i p99, mot 0,2 og 0,5 ms i Fase 1 – men det er én per 5 000–10 000 frames.
  - *Men:* `gpu.plan` koster 31–39 µs i **median** per frame under flyging, mot 4–7 µs i Fase 1 (og 1,8 µs under
    panorering). Det er uavhengig av lappingen: tallet er det samme med `-Dchloride.gpu.plan.incremental=false`. Noe i
    `DrawPlan.prepare` gjøres i hver frame så lenge nye seksjoner kommer inn (kap. 2.6).
  - *Opplasting:* budsjettet utsetter 900–2 400 seksjoner per flyging til en senere frame. Frames der opplastingen tar
    over 1 ms: 22–101 per flyging mot 119–180 i Fase 1; over 2 ms: 1–3 mot 11–29. Største enkeltopplasting 2,2–2,6 ms
    mot 3,6–4,1 ms. I de tregeste framene tar opplastingen 0,39 ms i snitt mot Fase 1s 0,59 ms. Sodium: 0 ms i dette
    segmentet. Kontrollen i kap. 2.8 viser at dette fallet ikke skyldes budsjettet: tallene er de samme med budsjettet
    slått av.
  - *Byggekøen:* `mesh.queue` har median 0,3–0,4 µs og p99 0,2–0,3 ms; rundt 23 300 seksjoner planlagt per flyging og
    ingen bygd synkront på rendertråden.
- **Forberedelsen (`prepareChunkRenders`) i snitt per frame:** 0,066 ms mot Fase 1s 0,148 ms, Sodiums 0,021 ms og
  vaniljens 1,127 ms.
- **Hele JVM-en bruker 2,9 kjerner i flyging mot Sodiums 5,8.** Arbeidstrådene bruker 58 CPU-sekunder per flyging mot
  Sodiums 176. Chloride har altså fortsatt mye ledig kapasitet Sodium ikke har; den brukes ikke til noe ennå.

### 2.6 Hvorfor er median-FPS i flyging og panorering lavere enn i Fase 1?

Fase 2 er 12 % tregere enn Fase 1 i median frametid i flyging ved RD 20 (0,601 mot 0,538 ms), 10 % ved RD 12 og 2–8 %
under panorering. Det er konsistent i alle kjøringene (5 mot 4 flyginger; ingen av Fase 2s flyginger når Fase 1s
tregeste). I ro er de like. Målingene peker på to årsaker, begge i den nye koden, og kontrollkjøringen under bekrefter
dem:

| Mål (flyging RD 20, median av kjøringene) | Fase 1 (samme økt) | Fase 2 | Endring |
|---|--:|--:|--:|
| Median frametid (ms) | 0,538 | 0,601 | +12 % |
| Seksjoner tegnet per frame | 1 554 | 1 743 | +12 % |
| Quads tegnet per frame | 920 611 | 1 014 501 | +10 % |
| GPU-belastning (nvidia-smi) | 76 % | 82 % | +6 prosentpoeng |
| `gpu.plan` per frame, median (µs) | 4–7 | 31–39 | +0,03 ms i hver frame |
| Forberedelse i snitt per frame (ms) | 0,148 | 0,066 | −55 % |

1. **Fase 2 tegner 11–12 % flere seksjoner i bevegelse.** Fase 1 fulgte vaniljens synlige sett, som klippes mot det
   nøyaktige synsfeltet og tåkegrensen i hver frame. Fase 2s egen graf holder et sett med en vernesone rundt
   synsfeltet (`ViewCone`: 1,5° pluss 4° i snuretningen, og trukket 2–5 blokker bakover) så settet kan stå i ro mens
   kameraet beveger seg, og den tåke-culler nesten ingenting (0–2 seksjoner per frame mot 23–42 hos Fase 1). Det
   sparer rendertråden for omregning – og gir GPU-en mer å tegne. På denne maskinen er GPU-en den trange enden.
2. **`DrawPlan.prepare` koster 31–39 µs i hver frame under flyging** (median; Fase 1: 4–7 µs). Det er ikke lappingen
   (lapping skjer i 8–9 % av framene, og tallet er likt med inkrementell plan slått av). Det er altså noe som gjøres
   per frame så lenge seksjoner kommer inn – trolig oppdateringen av per-seksjon-data for innfading av nye seksjoner
   (`flush`) – og det tilsvarer rundt halvparten av de 63 µs Fase 2 har tapt i median – i den grad den vanlige
   flyframen er CPU-begrenset. Under panorering finnes ikke denne kostnaden (1,8 µs).

**Kontrollen bekrefter fordelingen.** To flyginger med vernesonen slått av (`-Dchloride.graphGuard=false`), og én
kjøring i ro og panorering:

| Mål | Fase 1 (samme økt) | Fase 2 | Fase 2 uten vernesone | Sodium |
|---|--:|--:|--:|--:|
| Flyging RD 20: median FPS | 1 860 | 1 664 | 1 759 (1 759 og 1 760) | 1 938 |
| Flyging RD 20: median frametid (ms) | 0,538 | 0,601 | 0,568 | 0,516 |
| Flyging RD 20: seksjoner tegnet per frame | 1 554 | 1 743 | 1 612 | – |
| Flyging RD 20: 1 %-lav FPS / p99 (ms) | 171 / 3,74 | 172 / 3,34 | 182 / 3,01 | 209 / 2,98 |
| Flyging RD 20: grafen regnet helt om (andel av framene) | 62–65 % | 5 % | 63 % | – |
| Flyging RD 20: `graph.update` median (µs) | 93–139 | under 1 | 60–61 | – |
| Panorering A RD 20: median FPS | 1 264 | 1 217 | 1 298 | 1 184 |
| Panorering A RD 20: seksjoner tegnet per frame | 1 210 | 1 344 | 1 221 | – |
| Panorering A RD 20: 1 %-lav FPS / p99 (ms) | 429 / 1,82 | 412 / 1,81 | 362 / 1,86 | 400 / 1,77 |
| Panorering B RD 20: median FPS | 1 761 | 1 688 | 1 791 | 1 911 |
| Panorering B RD 20: 1 %-lav FPS / p99 (ms) | 485 / 1,47 | 490 / 1,54 | 434 / 1,71 | 509 / 1,29 |

- **Vernesonen står for rundt halvparten av mediantapet i flyging.** Uten den tegner Fase 2 1 612 seksjoner per frame
  mot 1 743 med, og median frametid faller fra 0,601 til 0,568 ms. Det som står igjen opp til Fase 1 (0,538 ms) er
  0,03 ms – like mye som `DrawPlan.prepare` koster per frame (30–31 µs også uten vernesonen). De to årsakene forklarer
  altså hele tapet.
- **Under panorering er hele tapet vernesonen.** Uten den er Fase 2 **raskere enn Fase 1** i begge scener (1 298 mot
  1 264 FPS i A, 1 791 mot 1 761 i B) og 9 % foran Sodium i A, selv om grafen da regnes om i hver frame (88 µs i
  median, mot 108–129 µs for vaniljens graf i Fase 1).
- **Prisen for å slå den av er halen:** 1 %-lav og p99 under panorering er litt dårligere uten vernesonen i denne ene
  kjøringen (tabellen), og forberedelsen i flyging stiger fra 0,066 til 0,108 ms per frame. I flyging er 1 %-lav og
  p99 like med og uten. Vernesonen bør altså ikke bare slås av; tegnelista bør klippes (under).

**Hva det betyr:** Fase 2 byttet CPU-tid mot GPU-tid i bevegelse. På en CPU-begrenset maskin er byttet riktig
(forberedelsen under panorering falt fra 0,04–0,28 til 0,003–0,006 ms per frame). På RTX 2080 ved 1080p, der GPU-en
bestemmer, koster det 2–8 % FPS under panorering og halve tapet i flyging. Begge deler kan hentes inn uten å gi slipp
på gevinsten: klipp tegnelista mot det nøyaktige synsfeltet og tåkegrensen selv om grafens sett står i ro (én test mot
synsfeltet per seksjon i planen, ikke en ny graf), og finn hva `prepare` gjør per frame i flyging. Målt potensial:
1 760 FPS i flyging bare med færre seksjoner tegnet, og Fase 1s 1 860 med begge deler.

### 2.7 Hele AI-ytelsesstakken og GC-pausene (K2.4)

K2.4 krever «ingen frame over 33 ms» i flyging, og dok. 04 foreslo å måle det med Lettfot og Kvikksteg installert,
fordi søppelet i flyging mest kommer fra serverens chunk-generering. Her er hele stakken – Lettfot 2.0.0, Kvikksteg
2.0.0, Skarpblikk 1.1.0 og Lyssnar 1.0.0 – lagt til Chloride Fase 2, og til Sodium som kontroll.

| Flyging RD 20 (median av kjøringene) | Chloride F2 | Chloride F2 + AI-stakk | Sodium | Sodium + AI-stakk |
|---|--:|--:|--:|--:|
| Flyginger | 5 | 3 | 5 | 2 |
| Median FPS | 1 664 | 1 670 | 1 938 | 1 987 |
| 1 %-lav FPS | 172 | 172 | 209 | 260 |
| 0,1 %-lav FPS | 64 | 63 | 78 | 104 |
| p99 (ms) | 3,34 | 3,08 | 2,98 | 2,52 |
| Største frame (ms) | 89 | 118 | 68 | 62 |
| Frames over 16,7 ms | 6 | 7 | 7 | 6 |
| **Frames over 33 ms** | **5** | **4** | **7** | **4** |
| Tregeste 1 %: hele framen (ms) | 5,83 | 5,81 | 4,79 | 3,84 |
| – tick (ms) | 0,93 | 0,93 | 1,04 | 0,74 |
| – uthenting (ms) | 1,86 | 1,68 | 2,32 | 1,54 |
| – tegning (ms) | 2,47 | 2,64 | 0,78 | 0,72 |
| Hele JVM-ens allokering (MB/s) | 385 | 260 | 490 | 356 |
| JVM-kjerner | 2,9 | 3,1 | 5,8 | 5,1 |

| Oppsett | Flyginger | Unge samlinger per flyging | Levende haug etter GC: fra første til siste samling (MB, median) | Ung pause: snitt (ms) | Ung pause: største (ms) | Frigjort per samling (MB) |
|---|--:|--:|--:|--:|--:|--:|
| Vanilje | 5 | 7–8 | 873 | 61,6 | 87,8 | 3 341 |
| Chloride F1 (samme økt) | 4 | 5–6 | 686 | 70,7 | 98,5 | 3 175 |
| Chloride F2 | 5 | 5–6 | 671 | 73,0 | 92,9 | 3 312 |
| Sodium | 5 | 6–7 | 287 | 54,7 | 72,7 | 3 422 |
| Chloride F2 + AI-stakk | 3 | 4–5 | 618 | 81,4 | 131,5 | 2 698 |
| Sodium + AI-stakk | 2 | 5 | 211 | 49,1 | 66,2 | 3 334 |
| Chloride F2 + AI-stakk, G1 pausemål 20 ms | 1 | 22 | 149 | 18,3 | 67,7 | 504 |

- **AI-stakken fjerner ikke frames over 33 ms.** Med stakken har Chloride 4 frames over 33 ms per flyging (4, 6 og 4 i
  de tre flygingene) mot 5 uten, og den største framen blir **større**: 110–138 ms mot 81–94 ms. **K2.4-kravet er ikke
  oppfylt med stakken heller.**
- **Stakken gjør det den skal med søppelet:** JVM-ens allokering i flyging faller fra 385 til 260 MB/s (−32 %), og
  antall samlinger per flyging fra 5–8 til 4–7. Men hver ung samling tar lengre tid (81 mot 73 ms i snitt), så summen
  av pausene er omtrent den samme.
- **Framene over 33 ms er G1s unge samlinger, én til én.** I hver eneste flyging, i alle oppsett, er antall frames
  over 33 ms likt antall GC-pauser over 33 ms (høyst én i forskjell; tabellen per flyging i kap. 2.5). Med fast 6 GB
  haug og G1s standard pausemål (200 ms) tømmes rundt 3,3 GB ung generasjon hvert 6.–10. sekund.
- **Pausene er lengre hos Chloride enn hos Sodium, og det har en målbar grunn:** den levende haugen etter GC vokser
  med 670–690 MB i løpet av en flyging hos Chloride (Fase 1 og 2 likt) og 870 MB hos vanilje, men bare med 290 MB hos
  Sodium. En ung samling koster tid etter hvor mye som overlever, og pausene følger: 73 ms i snitt hos Chloride, 62
  hos vanilje (som har flere og mindre samlinger), 55 hos Sodium. Chloride arver dette fra vaniljens seksjonslager
  (`TerrainStore=fallback`): det som holdes på Java-haugen per lastet seksjon er vaniljens. Det er det sterkeste
  enkeltargumentet i denne runden for eget terrenglager – ikke FPS, men at **største frame** (K3.2: ≤ 25 ms) og «ingen
  frame over 33 ms» avhenger av det så lenge G1 brukes.
- **Stakken hjelper Sodium mer enn Chloride i flyging** (to Sodium-flyginger med stakken: 258 og 262 FPS i 1 %-lav,
  med 3,0 og 0,2 fremmede kjerner): 1 %-lav 209 → 260 FPS og p99 2,98 → 2,52 ms, mens Chloride står på 172 → 172 FPS
  og 3,34 → 3,08 ms. Forklaringen ligger i tabellen over: stakken kutter tick og uthenting i de tregeste framene hos
  begge (Kvikksteg og Lettfot avlaster serveren), men Chlorides tregeste frames er bundet av tegnesegmentet (2,64 ms),
  som stakken ikke rører. **Mot Sodium med samme stakk står Chloride på p99 1,22 × og 1 %-lav 0,66 ×.** De to
  Sodium-flygingene er like, så dette er ikke støy: jo mer serveren avlastes, jo tydeligere blir tegnesegmentet det
  som skiller.
- **I ro endrer stakken ingenting,** som ventet når GPU-en bestemmer: A ved RD 20 1 220 mot 1 219 FPS, B 1 064 mot
  1 060 FPS; rendertrådens CPU 0,32 mot 0,36 ms.
- **Under panorering oppfører Chloride seg likt med og uten stakken.** Kjøringen med stakken viser 2 120 seksjoner
  planlagt bygd på nytt under 18 s panorering i A, grafen regnet om i 5 % av framene og forberedelsen på 0,0318 ms per
  frame – men standardkjøringen av samme type (`b5`, uten profil- og meshpass) viser nøyaktig det samme uten stakken
  (2 122 seksjoner, 5 %), og kjøringen uten vernesone også (2 141). Det følger altså kjøringstypen, ikke stakken –
  trolig starter panoreringen i de korte kjøringene mens scenen fortsatt bygges ferdig. FPS er lik (1 245 med stakken
  mot 1 240 i `b5`).

**Hva med en annen søppeltømmer?** Én flyging hver med generasjons-ZGC (`-XX:+UseZGC`) og én med G1 og pausemål 20 ms
(`-XX:MaxGCPauseMillis=20`), alle på stille maskin (0,1–0,2 fremmede kjerner):

| Flyging RD 20 | Chloride F2, G1 (median av 5) | Chloride F2, ZGC | Chloride F2 + AI-stakk, ZGC | Chloride F2 + AI-stakk, G1 med pausemål 20 ms | Sodium, G1 (median av 5) | Sodium, ZGC |
|---|--:|--:|--:|--:|--:|--:|
| Median FPS | 1 664 | 1 696 | 1 694 | 1 696 | 1 938 | 2 009 |
| 1 %-lav FPS | 172 | 200 | 212 | 187 | 209 | 248 |
| 0,1 %-lav FPS | 64 | 111 | 107 | 71 | 78 | 134 |
| p99 (ms) | 3,34 | 3,10 | 2,85 | 2,88 | 2,98 | 2,75 |
| **Største frame (ms)** | 89 | **18,7** | **19,6** | 123 | 68 | **24,2** |
| Frames over 16,7 ms | 6 | 1 | 2 | 13 | 7 | 1 |
| **Frames over 33 ms** | 5 | **0** | **0** | 1 | 7 | **0** |
| JVM-kjerner | 2,9 | 3,2 | 3,1 | 3,2 | 5,8 | 6,1 |

- **Med ZGC er det ingen frame over 33 ms, og største frame er 19–20 ms hos Chloride og 24 ms hos Sodium.** Den delen
  av K2.4 er altså et spørsmål om JVM-innstilling, ikke om rendereren. 0,1 %-lav går fra 64 til 111 FPS, median-FPS og
  JVM-ens CPU-bruk er omtrent uendret, og ZGC koster ikke merkbart på denne maskinen med åtte kjerner og 6 GB haug.
- **Forholdet til Sodium flytter seg ikke med ZGC:** p99 1,13 × og 1 %-lav 0,81 × (med G1: 1,12 × og 0,82 ×). Når
  GC-pausene er borte, er det tegnesegmentet som står igjen (2,05 mot Sodiums 0,59 ms i de tregeste 1 % av framene).
  Det er én flyging per oppsett.
- **G1 med pausemål 20 ms er en halv løsning.** De unge samlingene blir rundt 14 ms og kommer annethvert sekund (22 i
  flygingen), og 13 frames går over 16,7 ms. Én gang feilet målet: to samlinger rett etter hverandre på 68 og 53 ms,
  13 s ut i flygingen, ga én frame på 123 ms. ZGC er det klare valget av de to.
- **Hva det betyr for KPI-ene:** «ingen frame over 33 ms» (K2.4) og «største frame ≤ 25 ms» (K3.2) bør måles med den
  søppeltømmeren pakkene faktisk leveres med. Leveres de med ZGC, er begge innen rekkevidde allerede nå (største frame
  19–20 ms); leveres de med G1, kan ikke rendereren oppfylle dem.

### 2.8 Fase 2-mekanismene én og én (kontrollkjøringer)

Fase 2 har en bryter for hver mekanisme, laget for nettopp slike målinger. Her er én til to flyginger ved RD 20 med
hver bryter. Kontrollene ble kjørt helt til slutt i økten (kl. 02.05–02.36), etter at et første forsøk falt ut fordi
brukerkvoten på `/tmp` var sprengt av andre jobber. Maskinen var da stillere (0,1–1,2 fremmede kjerner) enn under de
fleste standardkjøringene, så kontrollene skal leses mot de to stilleste standardflygingene (`b2` og `b4`, 0,4–0,5
fremmede kjerner), som står på egen linje. ZGC og G1 med pausemål står i kap. 2.7.

| Kontroll (flyging RD 20) | Kjøringer | Median FPS | 1 %-lav FPS | p99 (ms) | Tegning i de tregeste 1 % (ms) | Frames med opplasting > 1 ms / > 2 ms | Funn |
|---|--:|--:|--:|--:|--:|--:|---|
| Chloride F2 (standard), alle flygingene | 5 | 1 664 (1 659–1 679) | 172 (164–189) | 3,34 (2,83–3,46) | 2,47 (2,41–2,88) | 22–101 / 1–3 | – |
| Chloride F2 (standard), de to stilleste flygingene | 2 | 1 678 og 1 679 | 189 og 181 | 2,83 og 3,00 | 2,47 og 2,41 | 66 og 22 / 1 og 2 | Sammenligningsgrunnlaget for radene under |
| Uten opplastingsbudsjett (`-Dchloride.gpu.uploadBudget=false`) | 2 (+ 1 krasj) | 1 688 og 1 697 | 185 og 174 | 2,83 og 3,08 | 2,17 og 2,45 | 36 og 37 / 2 og 3 | **Ingen målbar forskjell fra standard.** 0 seksjoner utsatt (900–2 400 med budsjettet) |
| Smooth FPS på (`performance.smoothFps`) | 2 | 1 690 og 1 695 | 194 og 173 | 2,75 og 3,07 | 1,93 og 2,25 | 12 og 25 / 0 og 2 | 18 300–22 400 utsettelser per flyging; største opplasting 1,48 ms i den stille kjøringen. **K2.8 ikke nådd** |
| Uten vernesone (`-Dchloride.graphGuard=false`) | 2 | 1 759 og 1 760 | 182 og 183 | 2,92 og 3,10 | 2,42 og 2,52 | 40 og 30 / 2 og 0 | **+5 % median-FPS**; 1 612 seksjoner tegnet per frame mot 1 743; grafen regnes om i 63 % av framene (kap. 2.6) |
| Uten inkrementell plan (`-Dchloride.gpu.plan.incremental=false`) | 1 | 1 683 | 162 | 3,84 | 3,05 | 71 / 8 | Planen bygges helt om 74 ganger per 1000 frames (0,2 med); `gpu.plan` p99 733 µs (119–185 med). Målt tidligere i økten, 1,0 fremmede kjerner |

- **Den inkrementelle planen er den mekanismen som flytter halen.** Uten den er p99 3,84 ms og 1 %-lav 162 FPS –
  dårligere enn alle de fem standardflygingene (2,83–3,46 ms og 164–189 FPS) og der Fase 1 var (3,74 ms). Mot medianen
  av standardflygingene er det 13 % av P99. Median-FPS er upåvirket (1 683), som bekrefter at mediantapet mot Fase 1
  ikke kommer fra lappingen (kap. 2.6). Det er én kontrollkjøring.
- **Opplastingsbudsjettet gjør ingen målbar forskjell i standardoppsettet.** Med budsjettet slått av utsettes ingen
  seksjoner (mot 900–2 400 per flyging med), men antall frames med opplasting over 1 ms (36 og 37) og over 2 ms (2 og
  3), største opplasting (2,4 ms), p99 og 1 %-lav er som i standardflygingene. **Fallet i lange opplastinger fra Fase
  1 (119–180 frames over 1 ms, 11–29 over 2 ms) kommer altså ikke fra budsjettet.** Det må komme fra et annet sted i
  Fase 2 – den egne byggekøen, som doserer hvor mange seksjoner som sendes til bygging per frame, er den nærliggende
  kandidaten, men den ble ikke prøvd alene her (`-Dchloride.mesh.queue=false`).
- **Smooth FPS er der budsjettet biter.** Da teller `gpu.upload.deferred` 18 300–22 400 utsettelser per flyging
  (900–2 400 uten), frames med opplasting over 1 ms faller til 12 og 25, og tegnesegmentet i de tregeste 1 % av
  framene til 1,93 og 2,25 ms. I den stille kjøringen er p99 2,75 ms og 1 %-lav 194 FPS – det beste Chloride-tallet i
  runden med G1 – men den andre kjøringen (1,2 fremmede kjerner) er som standard, så gevinsten i p99 er ikke sikker.
  **K2.8 («ingen frame der opplastingen tar over 1,0 ms») er ikke nådd:** budsjettet slipper alltid gjennom minst to
  seksjoner per frame, og én stor seksjon i vaniljens format (112 byte per quad) tar alene opptil 1,5 ms. Hva Smooth
  FPS koster i hvor fort nye chunker kommer til syne, er ikke målt.
- **Krasjen med budsjettet av gjentok seg ikke.** Den første kjøringen (`b3`) krasjet 6 s etter at målingen startet,
  under innlastingen av verdenen ved RD 20, med `IllegalStateException: 5s timeout reached when waiting for VK
  semaphore` fra `VulkanCommandEncoder.submit` (`Minecraft.renderFrame`). To omkjøringer (`b4`, `b5`) gikk rent. Én av
  tre er for lite til å si om det er den avslåtte løypa eller driveren; ingen av de 24 andre kjøringene med Fase
  2-jaren har vist noe lignende.
- **Vernesonen er behandlet i kap. 2.6:** den koster 5 % median-FPS i flyging og 6–7 % under panorering på denne
  maskinen, og gir til gjengjeld en graf som nesten aldri regnes om.

### 2.9 Chunk-meshing

| Pass | Oppsett | Rene | Seksjoner bygd | Veggtid per seksjon: snitt / median / p90 / p99 / maks (ms) | CPU-ms per seksjon | Allokert per seksjon (kB) | Vertexdata (MB) | Arbeidstråder CPU-s | Til ro etter F3+A (ms) | Rendertråd alloc (MB/s) | Arbeidstråder alloc (MB/s) | Hele JVM alloc (MB/s) |
|---|---|--:|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|
| A_rd12_reload | Vanilje | 1 | 688 | 7,52 / 6,33 / 15,27 / 29,58 / 36 | 6,38 | 142 | 129,2 | 4,47 | 503 | 234 | 54 | 290 |
| A_rd12_reload | Chloride F2 | 1 | 769 | 1,29 / 0,95 / 2,26 / 8,15 / 10 | 1,28 | 2 | 131,1 | 1,07 | 250 | 77 | 5 | 84 |
| A_rd12_reload | Sodium | 1 | ukjent | – | – | – | – | 7,62 | 1 002 | 106 | 80 | 188 |
| A_rd12_turn | Vanilje | 1 | 974 | 9,39 / 8,30 / 18,95 / 28,83 / 44 | 9,30 | 151 | 197,6 | 9,23 | – | 246 | 21 | 271 |
| A_rd12_turn | Chloride F2 | 1 | 951 | 1,67 / 1,34 / 2,77 / 9,62 / 15 | 1,67 | 3 | 189,7 | 1,75 | – | 60 | 4 | 67 |
| A_rd12_turn | Sodium | 1 | ukjent | – | – | – | – | 7,15 | – | 61 | 34 | 98 |
| A_rd20_reload | Vanilje | 2 | 1 420 | 7,88 / 6,46 / 15,89 / 28,41 / 40 | 6,86 | 165 | 284,1 | 9,88 | 1 003 | 221 | 99 | 323 |
| A_rd20_reload | Chloride F1 (samme økt) | 2 | 1 444 | 1,25 / 1,16 / 2,24 / 3,53 / 6 | 1,23 | 3 | 281,2 | 1,91 | 505 | 65 | 7 | 74 |
| A_rd20_reload | Chloride F2 | 2 | 1 518 | 1,19 / 1,07 / 2,26 / 3,47 / 6 | 1,18 | 2 | 284,2 | 2,00 | 756 | 63 | 9 | 74 |
| A_rd20_reload | Sodium | 2 | ukjent | – | – | – | – | 20,33 | 7 767 | 101 | 75 | 177 |
| A_rd20_turn | Vanilje | 2 | 2 142 | 8,12 / 6,50 / 17,23 / 29,53 / 51 | 7,91 | 161 | 425,4 | 17,22 | – | 249 | 47 | 301 |
| A_rd20_turn | Chloride F1 (samme økt) | 2 | 2 154 | 1,99 / 1,51 / 3,25 / 17,59 / 40 | 1,98 | 3 | 420,3 | 4,53 | – | 47 | 6 | 58 |
| A_rd20_turn | Chloride F2 | 2 | 2 138 | 1,77 / 1,40 / 2,93 / 11,00 / 32 | 1,77 | 3 | 413,2 | 4,03 | – | 46 | 5 | 56 |
| A_rd20_turn | Sodium | 2 | ukjent | – | – | – | – | 8,04 | – | 41 | 14 | 59 |
| A_rd32_reload | Vanilje | 1 | 2 593 | 7,07 / 5,60 / 14,84 / 25,05 / 49 | 6,44 | 153 | 489,8 | 16,91 | 1 511 | 269 | 138 | 410 |
| A_rd32_reload | Chloride F1 (samme økt) | 1 | 2 659 | 1,39 / 1,12 / 2,35 / 4,38 / 59 | 1,24 | 3 | 487,6 | 3,55 | 784 | 91 | 12 | 105 |
| A_rd32_reload | Chloride F2 | 1 | 2 646 | 1,33 / 1,16 / 2,46 / 4,24 / 9 | 1,32 | 2 | 479,7 | 3,81 | 1 527 | 79 | 13 | 94 |
| A_rd32_reload | Sodium | 1 | ukjent | – | – | – | – | 55,04 | 32 835 | 62 | 40 | 106 |
| A_rd32_turn | Vanilje | 1 | 3 458 | 8,12 / 6,17 / 16,18 / 46,77 / 93 | 7,87 | 148 | 683,5 | 27,54 | – | 258 | 70 | 339 |
| A_rd32_turn | Chloride F1 (samme økt) | 1 | 3 469 | 2,24 / 1,48 / 3,24 / 28,67 / 68 | 2,13 | 4 | 682,1 | 7,74 | – | 52 | 10 | 73 |
| A_rd32_turn | Chloride F2 | 1 | 3 631 | 2,08 / 1,60 / 3,39 / 18,67 / 32 | 2,07 | 4 | 711,5 | 7,87 | – | 52 | 10 | 73 |
| A_rd32_turn | Sodium | 1 | ukjent | – | – | – | – | 9,22 | – | 28 | 6 | 39 |
| B_rd12_reload | Vanilje | 1 | 631 | 5,98 / 5,55 / 10,67 / 16,55 / 32 | 5,55 | 229 | 146,5 | 3,56 | 503 | 255 | 72 | 330 |
| B_rd12_reload | Chloride F2 | 1 | 742 | 1,25 / 1,02 / 2,50 / 4,45 / 9 | 1,25 | 32 | 149,1 | 1,00 | 250 | 55 | 13 | 71 |
| B_rd12_reload | Sodium | 1 | ukjent | – | – | – | – | 6,16 | 752 | 78 | 279 | 360 |
| B_rd12_turn | Vanilje | 1 | 739 | 5,59 / 5,50 / 8,38 / 11,69 / 14 | 5,57 | 299 | 74,6 | 4,19 | – | 341 | 27 | 373 |
| B_rd12_turn | Chloride F2 | 1 | 735 | 1,31 / 1,24 / 1,96 / 2,90 / 4 | 1,31 | 8 | 72,6 | 1,03 | – | 56 | 1 | 62 |
| B_rd12_turn | Sodium | 1 | ukjent | – | – | – | – | 6,81 | – | 72 | 67 | 143 |
| B_rd20_reload | Vanilje | 2 | 1 418 | 5,44 / 5,00 / 8,94 / 19,27 / 27 | 5,18 | 242 | 255,2 | 7,44 | 752 | 328 | 152 | 483 |
| B_rd20_reload | Chloride F1 (samme økt) | 2 | 1 426 | 1,39 / 1,15 / 2,46 / 4,84 / 9 | 1,36 | 25 | 255,7 | 2,08 | 503 | 60 | 20 | 83 |
| B_rd20_reload | Chloride F2 | 2 | 1 512 | 1,14 / 0,94 / 2,16 / 4,04 / 9 | 1,13 | 24 | 256,7 | 1,86 | 503 | 63 | 21 | 88 |
| B_rd20_reload | Sodium | 2 | ukjent | – | – | – | – | 21,39 | 2 380 | 98 | 348 | 449 |
| B_rd20_turn | Vanilje | 2 | 2 050 | 5,93 / 5,74 / 9,04 / 12,42 / 28 | 5,88 | 309 | 209,8 | 12,23 | – | 364 | 78 | 449 |
| B_rd20_turn | Chloride F1 (samme økt) | 2 | 2 050 | 1,46 / 1,37 / 2,17 / 3,12 / 4 | 1,45 | 8 | 209,6 | 3,15 | – | 47 | 3 | 56 |
| B_rd20_turn | Chloride F2 | 2 | 2 039 | 1,34 / 1,25 / 2,00 / 2,94 / 4 | 1,34 | 8 | 207,6 | 2,91 | – | 45 | 3 | 54 |
| B_rd20_turn | Sodium | 2 | ukjent | – | – | – | – | 7,43 | – | 49 | 21 | 76 |
| C_rd12_fly | Vanilje | 1 | 13 835 | 5,50 / 4,83 / 9,69 / 19,46 / 66 | 5,14 | 119 | 2 338,0 | 85,28 | – | 381 | 165 | 583 |
| C_rd12_fly | Chloride F1 (samme økt) | 1 | 13 840 | 1,84 / 1,64 / 3,07 / 5,16 / 38 | 1,78 | 4 | 2 309,7 | 40,74 | – | 111 | 139 | 287 |
| C_rd12_fly | Chloride F2 | 1 | 16 072 | 1,45 / 1,35 / 2,64 / 4,30 / 55 | 1,41 | 3 | 2 326,1 | 39,02 | – | 107 | 144 | 287 |
| C_rd12_fly | Sodium | 1 | ukjent | – | – | – | – | 116,99 | – | 132 | 235 | 403 |
| C_rd20_fly | Vanilje | 5 | 20 493 | 5,13 / 4,24 / 9,12 / 17,58 / 92 | 4,67 | 122 | 2 851,5 | 119,95 | – | 282 | 276 | 603 |
| C_rd20_fly | Chloride F1 (samme økt) | 4 | 20 864 | 1,60 / 1,40 / 2,68 / 5,10 / 41 | 1,55 | 4 | 2 919,8 | 58,97 | – | 84 | 234 | 370 |
| C_rd20_fly | Chloride F2 | 5 | 23 293 | 1,39 / 1,22 / 2,43 / 4,13 / 83 | 1,32 | 3 | 2 942,9 | 57,79 | – | 85 | 248 | 385 |
| C_rd20_fly | Sodium | 5 | ukjent | – | – | – | – | 175,62 | – | 107 | 331 | 490 |
| C_rd20_fly | Chloride F2 + AI-stakk | 3 | 23 256 | 1,28 / 1,12 / 2,31 / 4,30 / 27 | 1,26 | 3 | 2 927,0 | 53,95 | – | 65 | 145 | 260 |
| C_rd20_fly | Sodium + AI-stakk | 2 | ukjent | – | – | – | – | 152,84 | – | 84 | 225 | 356 |
| C_rd20_fly | Chloride F2, ZGC | 1 | 23 350 | 1,55 / 1,40 / 2,73 / 4,96 / 32 | 1,54 | 4 | 2 954,4 | 65,54 | – | 105 | 272 | 441 |
| C_rd20_fly | Chloride F2 + AI-stakk, ZGC | 1 | 23 342 | 1,41 / 1,23 / 2,49 / 5,99 / 28 | 1,40 | 4 | 2 944,0 | 60,22 | – | 80 | 174 | 316 |
| C_rd20_fly | Sodium, ZGC | 1 | ukjent | – | – | – | – | 184,56 | – | 133 | 381 | 578 |
| C_rd20_fly | Chloride F2 + AI-stakk, G1 pausemål 20 ms | 1 | 23 348 | 1,49 / 1,25 / 2,54 / 6,32 / 124 | 1,42 | 3 | 2 950,3 | 59,56 | – | 65 | 144 | 260 |
| C_rd20_fly | Chloride F2 med Smooth FPS | 2 | 23 326 | 1,54 / 1,30 / 2,58 / 4,90 / 80 | 1,47 | 4 | 2 947,3 | 59,80 | – | 86 | 244 | 382 |
| C_rd20_fly | Chloride F2 uten opplastingsbudsjett | 2 | 23 349 | 1,46 / 1,27 / 2,51 / 4,61 / 61 | 1,44 | 4 | 2 952,5 | 58,98 | – | 84 | 243 | 379 |
| C_rd20_fly | Chloride F2 uten inkrementell plan | 1 | 23 360 | 1,39 / 1,21 / 2,43 / 5,10 / 28 | 1,36 | 4 | 2 948,0 | 57,54 | – | 83 | 247 | 381 |
| C_rd20_fly | Chloride F2 uten vernesone rundt synsfeltet | 2 | 23 094 | 1,49 / 1,28 / 2,57 / 5,75 / 83 | 1,44 | 3 | 2 925,5 | 58,97 | – | 88 | 243 | 383 |

- **CPU-tid per seksjon ved F3+A:** 1,18–1,32 ms i A mot vaniljens 6,38–6,86 ms, og 1,13–1,25 mot 5,18–5,55 ms i B.
  Det er 0,17–0,22 × vanilje (K1.5: ≤ 0,50 ×) og under K2.5-målet på 1,5 ms. Under snuing (`_turn`), der mesheren
  deler kjernene med tegningen, er tallet 1,67–2,07 ms i A – over 1,5, som i Fase 1.
- **Allokering:** 2 kB per seksjon i A og 24–32 kB i B (væsker) mot vaniljens 142–242 kB (K1.6: ≤ 0,25 ×).
- **`A_rd32_turn`-avviket fra dok. 04 er borte.** Der sto Fase 1 med 3,5 CPU-ms per seksjon og p99 41 ms i én kjøring.
  Nå: Fase 2 2,07 CPU-ms og p99 18,7 ms; **samme Fase 1-jar** i samme økt 2,13 CPU-ms og p99 28,7 ms; vanilje 7,87
  CPU-ms og p99 46,8 ms. Avviket var fremmed last, ikke kode.
- **Mot Fase 1 er mesheren selv knapt endret; forskjellen per seksjon er delvis en telleeffekt.** Fase 2 sender flere
  seksjoner gjennom kompilatoren enn Fase 1 og vanilje – 23 293 mot 20 864 og 20 493 i flyging ved RD 20, 1 518 mot
  1 444 og 1 420 ved F3+A i A – men vertexmengden er den samme (2 943 mot 2 920 MB). De ekstra seksjonene gir altså
  ingen geometri: 2 103 seksjoner uten en eneste vertex per flyging, mot 3 hos Fase 1 og vanilje. Tallet er det samme
  ved RD 12 (2 103) og i hver eneste flyging. Det er de 5 × 5 × 5 seksjonene rundt kameraet som byggekøen bygger selv
  om de ikke er synlige (`BACKGROUND_RADIUS = 2` i `BuildQueue`): 84 seksjonsskritt × 25 nye seksjoner per skritt, og
  i 200 blokkers høyde er de luft. Hos vanilje og Fase 1 når slike seksjoner ikke fram til kompilatoren. De er
  billige, men de trekker snittet per seksjon ned. Arbeidstrådenes samlede CPU-tid er det ærlige målet: 57,8 mot 59,0
  CPU-sekunder per flyging (Sodium 176, vanilje 120). Byggekøen bør hoppe over rene luftseksjoner før den kopierer
  omgivelsene deres (kap. 6).
- **«Til ro etter F3+A» er blitt lengre enn i Fase 1 ved høy render-distanse** (oppløsning 250 ms): i A ved RD
  20 756 ms mot Fase 1s 505 ms og vaniljens 1 003 ms; ved RD 32 1 527 mot 784 og 1 511 ms. I B ved RD 20 er det likt
  med Fase 1 (503 ms). Byggekøen mater byggetrådene med et tidsbudsjett per frame i stedet for å levere alt på én
  gang, og opplastingen er budsjettert; ved RD 32 spiser det opp hele forspranget den raske mesheren ga. **K2.6**
  (synlige seksjoner ferdig på ≤ 1,0 × vaniljens tid): 0,50–0,75 × ved RD 12 og 20, men 1,01 × ved RD 32 – på grensen.
  Sodiums tall (7 767 og 32 835 ms) gjelder alle lastede seksjoner og kan ikke sammenlignes.
- **JVM-ens samlede allokering i flyging** (K2.5: ≤ 0,5 × Sodium): 385 MB/s mot Sodiums 490 og vaniljens 603 MB/s,
  altså 0,78 × Sodium. Ikke nådd. Det meste av det som er igjen kommer fra den innebygde serveren som lager chunker,
  ikke fra rendereren: med AI-stakken faller tallet til 260 MB/s (Sodium med stakken: 356 MB/s; kap. 2.7).
- Ingen blokker gikk til reserveløypa (0,00 % i alle pass; K1.8).

### 2.10 Chlorides tellere, grafikkminne og scenestørrelse

| Pass | Oppsett | Rene | Seksjoner tegnet | Indirekte kommandoer | Quads tegnet | Quads cullet | Andel cullet | Plan: fulle ombygginger / lappinger per 1000 frames | `gpu.plan` median / p99 (µs) | Synlige (graf) | Okkludert | Tåke-cullet | Tomme cullet | Mesh: reserveblokker (%) | Sprites tegnet / totalt per tick |
|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| A_rd12_fixed | Chloride F1 (samme økt) | 1 | 635 | 1 921 | 645 609 | 433 480 | 40,2 % | 0,0 / 0 | 1,1 / 2 | 635 | 0 | 0 | 0 | – | 3.3 / 55.9 |
| A_rd12_fixed | Chloride F2 | 1 | 633 | 1 914 | 645 150 | 433 162 | 40,2 % | 0,0 / 0 | 1,5 / 2 | 633 | 0 | 0 | 0 | – | 3.3 / 55.9 |
| A_rd12_pan | Chloride F1 (samme økt) | 1 | 590 | 1 782 | 646 372 | 418 297 | 39,3 % | 66,3 / 0 | 1,2 / 142 | 590 | 0 | 28 | 0 | 0,00 | 2.9 / 56.0 |
| A_rd12_pan | Chloride F2 | 1 | 653 | 1 980 | 716 500 | 463 101 | 39,3 % | 0,0 / 2 | 1,7 / 3 | 653 | 0 | 0 | 0 | – | 2.9 / 56.0 |
| A_rd20_fixed | Chloride F1 (samme økt) | 3 | 1 325 | 4 042 | 1 408 252 | 994 961 | 41,4 % | 0,0 / 0 | 1,2 / 3 | 1 325 | 0 | 0 | 0 | – | 5.2 / 56.1 |
| A_rd20_fixed | Chloride F2 | 3 | 1 367 | 4 194 | 1 456 798 | 1 027 047 | 41,4 % | 0,0 / 0 | 1,6 / 3 | 1 367 | 0 | 0 | 0 | – | 5.2 / 56.1 |
| A_rd20_fixed | Chloride F2 + AI-stakk | 1 | 1 370 | 4 202 | 1 457 804 | 1 027 702 | 41,3 % | 0,0 / 0 | 1,8 / 4 | 1 370 | 0 | 0 | 0 | – | 5.2 / 56.1 |
| A_rd20_fixed | Chloride F2 uten vernesone rundt synsfeltet | 1 | 1 369 | 4 200 | 1 457 171 | 1 027 280 | 41,3 % | 0,0 / 0 | 1,6 / 3 | 1 369 | 0 | 0 | 0 | – | 5.2 / 56.1 |
| A_rd20_pan | Chloride F1 (samme økt) | 3 | 1 210 | 3 737 | 1 309 680 | 903 808 | 40,8 % | 157,4 / 0 | 1,4 / 281 | 1 210 | 0 | 29 | 0 | 0,00 | 4.8 / 56.0 |
| A_rd20_pan | Chloride F2 | 3 | 1 344 | 4 146 | 1 444 499 | 996 602 | 40,8 % | 0,0 / 3 | 1,8 / 5 | 1 344 | 0 | 0 | 0 | 0,00 | 4.8 / 56.0 |
| A_rd20_pan | Chloride F2 + AI-stakk | 1 | 1 292 | 3 986 | 1 391 321 | 960 248 | 40,8 % | 0,0 / 50 | 1,9 / 14 | 1 292 | 1 | 1 | 0 | 0,00 | 4.6 / 56.0 |
| A_rd20_pan | Chloride F2 uten vernesone rundt synsfeltet | 1 | 1 221 | 3 773 | 1 315 045 | 907 242 | 40,8 % | 0,0 / 229 | 2,2 / 20 | 1 221 | 13 | 30 | 0 | 0,00 | 4.6 / 56.0 |
| A_rd32_fixed | Chloride F1 (samme økt) | 1 | 2 530 | 7 752 | 2 548 765 | 1 829 379 | 41,8 % | 0,0 / 0 | 1,2 / 2 | 2 530 | 0 | 0 | 0 | – | 6.2 / 56.1 |
| A_rd32_fixed | Chloride F2 | 1 | 2 608 | 8 029 | 2 640 925 | 1 890 227 | 41,7 % | 0,0 / 0 | 1,9 / 5 | 2 608 | 0 | 0 | 0 | – | 6.2 / 56.1 |
| A_rd32_pan | Chloride F1 (samme økt) | 1 | 1 991 | 6 317 | 2 088 997 | 1 508 900 | 41,9 % | 322,9 / 0 | 1,3 / 608 | 1 991 | 0 | 32 | 0 | – | 5.5 / 56.0 |
| A_rd32_pan | Chloride F2 | 1 | 2 229 | 6 990 | 2 342 131 | 1 686 809 | 41,9 % | 0,0 / 4 | 1,8 / 6 | 2 229 | 0 | 0 | 0 | – | 5.6 / 56.0 |
| B_rd12_fixed | Chloride F1 (samme økt) | 1 | 610 | 1 872 | 1 034 417 | 278 430 | 21,2 % | 0,0 / 0 | 1,1 / 2 | 610 | 0 | 0 | 0 | – | 12.5 / 56.0 |
| B_rd12_fixed | Chloride F2 | 1 | 608 | 1 867 | 1 033 800 | 278 153 | 21,2 % | 0,0 / 0 | 1,5 / 2 | 608 | 0 | 0 | 0 | – | 12.5 / 56.0 |
| B_rd12_pan | Chloride F1 (samme økt) | 1 | 482 | 1 487 | 520 393 | 151 220 | 22,5 % | 42,6 / 0 | 1,3 / 130 | 482 | 0 | 23 | 0 | 0,00 | 9.8 / 56.0 |
| B_rd12_pan | Chloride F2 | 1 | 550 | 1 693 | 593 516 | 171 871 | 22,5 % | 0,0 / 2 | 1,6 / 2 | 550 | 0 | 0 | 0 | – | 10.0 / 56.0 |
| B_rd20_fixed | Chloride F1 (samme økt) | 3 | 1 380 | 4 288 | 1 834 426 | 526 204 | 22,3 % | 0,0 / 0 | 1,2 / 3 | 1 380 | 0 | 0 | 0 | – | 12.7 / 56.0 |
| B_rd20_fixed | Chloride F2 | 3 | 1 389 | 4 322 | 1 838 478 | 529 173 | 22,4 % | 0,0 / 0 | 1,7 / 4 | 1 389 | 0 | 0 | 0 | – | 12.7 / 56.0 |
| B_rd20_fixed | Chloride F2 + AI-stakk | 1 | 1 370 | 4 263 | 1 831 303 | 524 221 | 22,3 % | 0,0 / 0 | 2,1 / 6 | 1 370 | 0 | 0 | 0 | – | 12.7 / 56.0 |
| B_rd20_fixed | Chloride F2 uten vernesone rundt synsfeltet | 1 | 1 400 | 4 352 | 1 842 583 | 532 349 | 22,4 % | 0,0 / 0 | 1,7 / 3 | 1 400 | 0 | 0 | 0 | – | 12.7 / 56.0 |
| B_rd20_pan | Chloride F1 (samme økt) | 3 | 1 169 | 3 603 | 1 080 444 | 336 350 | 23,7 % | 126,5 / 0 | 1,5 / 305 | 1 169 | 0 | 42 | 0 | 0,00 | 9.9 / 56.0 |
| B_rd20_pan | Chloride F2 | 3 | 1 297 | 3 989 | 1 205 223 | 374 210 | 23,7 % | 0,0 / 3 | 1,7 / 3 | 1 297 | 0 | 0 | 0 | 0,00 | 10.1 / 56.0 |
| B_rd20_pan | Chloride F2 uten vernesone rundt synsfeltet | 1 | 1 175 | 3 628 | 1 089 782 | 339 315 | 23,7 % | 0,0 / 182 | 2,0 / 21 | 1 175 | 10 | 42 | 0 | 0,00 | 9.9 / 56.0 |
| C_rd12_fly | Chloride F1 (samme økt) | 1 | 428 | 1 294 | 281 000 | 138 930 | 33,1 % | 35,6 / 0 | 2,6 / 72 | 428 | 0 | 6 | 3 | 0,00 | 5.7 / 56.0 |
| C_rd12_fly | Chloride F2 | 1 | 477 | 1 444 | 310 733 | 153 395 | 33,1 % | 0,1 / 37 | 13,2 / 45 | 477 | 4 | 0 | 0 | 0,00 | 5.7 / 56.0 |
| C_rd20_fly | Chloride F1 (samme økt) | 4 | 1 554 | 4 626 | 920 611 | 477 822 | 34,2 % | 133,5 / 0 | 4,9 / 323 | 1 554 | 0 | 29 | 6 | 0,00 | 6.1 / 55.9 |
| C_rd20_fly | Chloride F2 | 5 | 1 743 | 5 159 | 1 014 501 | 539 220 | 34,7 % | 0,2 / 84 | 35,2 / 146 | 1 743 | 33 | 2 | 0 | 0,00 | 6.2 / 55.9 |
| C_rd20_fly | Chloride F2 + AI-stakk | 3 | 1 746 | 5 169 | 1 013 730 | 537 014 | 34,6 % | 0,1 / 82 | 33,7 / 164 | 1 746 | 28 | 2 | 0 | 0,00 | 6.2 / 55.9 |
| C_rd20_fly | Chloride F2, ZGC | 1 | 1 741 | 5 156 | 1 013 122 | 538 442 | 34,7 % | 0,1 / 88 | 32,8 / 149 | 1 741 | 34 | 2 | 0 | 0,00 | 6.2 / 56.0 |
| C_rd20_fly | Chloride F2 + AI-stakk, ZGC | 1 | 1 743 | 5 161 | 1 012 959 | 537 257 | 34,7 % | 0,1 / 81 | 32,3 / 127 | 1 743 | 31 | 2 | 0 | 0,00 | 6.2 / 56.0 |
| C_rd20_fly | Chloride F2 + AI-stakk, G1 pausemål 20 ms | 1 | 1 743 | 5 162 | 1 013 981 | 537 810 | 34,7 % | 0,1 / 84 | 33,0 / 132 | 1 743 | 32 | 2 | 0 | 0,00 | 6.2 / 56.0 |
| C_rd20_fly | Chloride F2 med Smooth FPS | 2 | 1 744 | 5 163 | 1 014 543 | 539 225 | 34,7 % | 0,1 / 95 | 33,6 / 151 | 1 744 | 37 | 2 | 0 | 0,00 | 6.2 / 55.8 |
| C_rd20_fly | Chloride F2 uten opplastingsbudsjett | 2 | 1 745 | 5 166 | 1 015 596 | 540 507 | 34,7 % | 0,1 / 84 | 32,0 / 144 | 1 745 | 33 | 2 | 0 | 0,00 | 6.2 / 55.7 |
| C_rd20_fly | Chloride F2 uten inkrementell plan | 1 | 1 738 | 5 147 | 1 007 780 | 529 737 | 34,5 % | 73,7 / 0 | 36,0 / 733 | 1 738 | 29 | 2 | 0 | 0,00 | 6.2 / 56.0 |
| C_rd20_fly | Chloride F2 uten vernesone rundt synsfeltet | 2 | 1 612 | 4 776 | 940 194 | 497 361 | 34,6 % | 0,1 / 150 | 30,6 / 139 | 1 612 | 414 | 29 | 0 | 0,00 | 6.1 / 55.8 |

| Pass | Oppsett | GPU-belastning (%) | Grafikkminne (MiB, hele kortet) | Effekt (W) |
|---|---|--:|--:|--:|
| A_rd12_fixed | Vanilje | 93 | 1 253 | 240 |
| A_rd12_fixed | Chloride F1 (samme økt) | 92 | 1 223 | 241 |
| A_rd12_fixed | Chloride F2 | 92 | 1 262 | 241 |
| A_rd12_fixed | Sodium | 94 | 1 257 | 242 |
| A_rd20_fixed | Vanilje | 95 | 1 297 | 241 |
| A_rd20_fixed | Chloride F1 (samme økt) | 95 | 1 297 | 242 |
| A_rd20_fixed | Chloride F2 | 95 | 1 260 | 242 |
| A_rd20_fixed | Sodium | 95 | 1 443 | 242 |
| A_rd20_fixed | Chloride F2 + AI-stakk | 95 | 1 169 | 241 |
| A_rd20_fixed | Sodium + AI-stakk | 95 | 1 421 | 243 |
| A_rd32_fixed | Vanilje | 95 | 1 527 | 238 |
| A_rd32_fixed | Chloride F1 (samme økt) | 96 | 1 542 | 241 |
| A_rd32_fixed | Chloride F2 | 96 | 1 691 | 241 |
| A_rd32_fixed | Sodium | 97 | 2 383 | 242 |
| B_rd12_fixed | Vanilje | 94 | 1 219 | 242 |
| B_rd12_fixed | Chloride F1 (samme økt) | 95 | 1 220 | 242 |
| B_rd12_fixed | Chloride F2 | 95 | 1 238 | 242 |
| B_rd12_fixed | Sodium | 94 | 1 153 | 241 |
| B_rd20_fixed | Vanilje | 91 | 1 037 | 238 |
| B_rd20_fixed | Chloride F1 (samme økt) | 96 | 1 144 | 242 |
| B_rd20_fixed | Chloride F2 | 96 | 1 140 | 243 |
| B_rd20_fixed | Sodium | 96 | 1 205 | 242 |
| B_rd20_fixed | Chloride F2 + AI-stakk | 96 | 1 037 | 243 |
| B_rd20_fixed | Sodium + AI-stakk | 96 | 1 187 | 243 |
| C_rd12_fly | Vanilje | 70 | 1 311 | 204 |
| C_rd12_fly | Chloride F1 (samme økt) | 79 | 1 311 | 218 |
| C_rd12_fly | Chloride F2 | 83 | 1 605 | 218 |
| C_rd12_fly | Sodium | 73 | 1 132 | 211 |
| C_rd20_fly | Vanilje | 42 | 1 650 | 140 |
| C_rd20_fly | Chloride F1 (samme økt) | 74 | 1 680 | 215 |
| C_rd20_fly | Chloride F2 | 82 | 1 703 | 222 |
| C_rd20_fly | Sodium | 75 | 1 421 | 214 |
| C_rd20_fly | Chloride F2 + AI-stakk | 83 | 1 643 | 220 |
| C_rd20_fly | Sodium + AI-stakk | 81 | 1 300 | 222 |

| Scene | RD | Oppsett | Chunker hos klienten | Seksjoner med innhold | Seksjoner tegnet (F3-tallet) |
|---|--:|---|--:|--:|--:|
| A | 12 | Vanilje | 585 | 6 550 | 692 |
| A | 12 | Chloride F1 (samme økt) | 585 | 6 550 | 690 |
| A | 12 | Chloride F2 | 585 | 6 550 | 691 |
| A | 12 | Sodium | 585 | 6 550 | 622 |
| A | 20 | Vanilje | 1 505 | 15 839 | 1 441 |
| A | 20 | Chloride F1 (samme økt) | 1 505 | 15 839 | 1 398 |
| A | 20 | Chloride F2 | 1 505 | 15 839 | 1 449 |
| A | 20 | Sodium | 1 505 | 15 839 | 1 443 |
| A | 32 | Vanilje | 3 649 | 36 523 | 2 679 |
| A | 32 | Chloride F1 (samme økt) | 3 649 | 36 523 | 2 624 |
| A | 32 | Chloride F2 | 3 649 | 36 523 | 2 721 |
| A | 32 | Sodium | 3 649 | 36 523 | 3 019 |
| B | 12 | Vanilje | 585 | 4 908 | 624 |
| B | 12 | Chloride F1 (samme økt) | 585 | 4 908 | 628 |
| B | 12 | Chloride F2 | 585 | 4 908 | 629 |
| B | 12 | Sodium | 585 | 4 908 | 586 |
| B | 20 | Vanilje | 1 505 | 12 339 | 1 411 |
| B | 20 | Chloride F1 (samme økt) | 1 505 | 12 339 | 1 398 |
| B | 20 | Chloride F2 | 1 505 | 12 339 | 1 414 |
| B | 20 | Sodium | 1 505 | 12 339 | 1 450 |

- **Flate-cullingen er uendret:** 40–42 % av quadene culles i A, 21–22 % i B og 35 % i flyging (K1.4).
- **Fase 2 tegner like mange seksjoner som Fase 1 i ro, men 11–12 % flere i bevegelse:** 1 344 mot 1 210 under
  panorering i A ved RD 20, 1 297 mot 1 169 i B og 1 743 mot 1 554 i flyging (i ro: 1 351–1 368 mot 1 320–1 362 i de
  tre kjøringene). Fase 1 fulgte vaniljens sett og tåke-cullet 23–42 seksjoner per frame i bevegelse; Fase 2s egen
  graf tåke-culler 0–2 og holder en vernesone rundt synsfeltet. GPU-en jobber tilsvarende mer i flyging (82 %
  belastning mot 76 % hos Fase 1 og 75 % hos Sodium). Kapittel 2.6 tar følgene.
- **Grafikkminnet (hele kortet)** er som vaniljens og Fase 1s, slik det må være når lageret fortsatt er vaniljens
  (1 260 MiB i A ved RD 20 mot Sodiums 1 443). Tallet gjelder hele kortet, ikke bare terrenget, og sier ikke noe om
  K2.7.
- **Animasjon:** 3–13 av 56 animerte sprites lastes opp per tick, som i Fase 1 (K1.9).

---

## 3. Visuell kontroll og logg under Vulkan

### 3.1 Kontrollbilder

Kontrollbildene er tatt med en egen plan (`shots`): tida er frosset, skyene er av, og hvert oppsett tar 8 bilder –
scene A og B ved RD 12 og 20, fra scenens kamera og fra et kamera snudd 135° og vippet ned 28°. Hvert bilde er lest
piksel for piksel mot vaniljebildet fra samme posisjon; en ny vaniljeoppstart (`vanilla-s2`) gir støygulvet. Bildene
ligger i `/tmp/chloride-f2-bench/shots/` (midlertidig katalog): `<oppsett>-s<N>-<scene>_rd<N>_shot[2].png`,
differansebildene `diff-<oppsett>-vanilla-….png` og utsnittene `crop-…-A_rd20-skraaning.png`.

| Scene | RD | Utsnitt | Vanilje mot vanilje (ny start) | Chloride F2, Better Grass av | Chloride F2 (standard, Better Grass Fin) | Chloride F2 + AI-stakk | Sodium |
|---|--:|---|--:|--:|--:|--:|--:|
| A | 12 | kameraet i scenen | 0,000 % (0,000 %) | 0,001 % (0,002 %) | 0,453 % (1,427 %) | 0,454 % (1,425 %) | 1,504 % (15,097 %) |
| A | 12 | snudd 135°, ned 28° | 0,000 % (0,000 %) | 0,000 % (0,000 %) | 0,278 % (0,828 %) | 0,278 % (0,828 %) | 1,545 % (13,777 %) |
| A | 20 | kameraet i scenen | 0,001 % (0,003 %) | 0,001 % (0,004 %) | 0,474 % (1,427 %) | 0,475 % (1,432 %) | 1,502 % (13,002 %) |
| A | 20 | snudd 135°, ned 28° | 0,000 % (0,000 %) | 0,000 % (0,000 %) | 0,282 % (0,853 %) | 0,282 % (0,853 %) | 1,540 % (13,836 %) |
| B | 12 | kameraet i scenen | 0,130 % (3,376 %) | 0,139 % (3,491 %) | 0,090 % (2,316 %) | 0,176 % (3,984 %) | 0,835 % (11,632 %) |
| B | 12 | snudd 135°, ned 28° | 0,112 % (3,736 %) | 0,112 % (3,736 %) | 0,080 % (2,907 %) | 0,166 % (3,740 %) | 0,669 % (12,353 %) |
| B | 20 | kameraet i scenen | 0,243 % (5,511 %) | 0,000 % (0,000 %) | 0,097 % (3,277 %) | 0,229 % (4,936 %) | 0,568 % (9,001 %) |
| B | 20 | snudd 135°, ned 28° | 0,302 % (11,120 %) | 0,024 % (1,417 %) | 0,029 % (2,911 %) | 0,280 % (8,723 %) | 0,058 % (4,402 %) |
| | | **Størst** | **0,302 %** | **0,139 %** | **0,474 %** | **0,475 %** | **1,545 %** |

- **Ingen hull, ingen artefakter.** Alle 16 bildene fra standardoppsettet og oppsettet uten Better Grass er sett
  gjennom, og to av bildene med AI-stakken: ingen hull i terrenget, ingen manglende eller feilvendte flater etter
  flate-culling, ingen z-kamp, ingen AO-striper eller feil lyssetting, og rekkefølgen på gjennomsiktige flater er
  riktig (vann bak glass, lava bak farget glass). Ingen bilder har svarte felt.
- **Uten Better Grass er Chloride piksel-lik vanilje i skogen:** høyst 0,001 % av pikslene avviker i de fire A-bildene
  (rundt 20 piksler av 2 millioner). **K1.10 (≤ 0,1 %) er oppfylt i A.** I blokkbyen (B) avviker 0,000–0,139 %.
  Kolonnen «Vanilje mot vanilje» er støygulvet: en ny vaniljeoppstart avviker 0,000–0,001 % fra den første i A, men
  **0,112–0,302 % i B**. Differansebildene viser hvorfor: alt ligger i animerte teksturer – havflata, tang,
  vanntårnet, lava og sculk – som er i ulik fase i to oppstarter; faste blokker, glass og kanter er svarte i
  differansen. Chloride ligger altså under vaniljens eget støygulv i B, og ett av B-bildene er piksel-identisk med
  vanilje (0,000 %). Grensen på 0,1 % i K1.10 kan ikke prøves i scene B slik den er bygd; en B-scene uten animerte
  teksturer i bildet, eller en maske over dem, må til for å gjøre det.
- **Better Grass (Fin) virker under Vulkan.** Standardoppsettet avviker 0,28–0,47 % fra vanilje i A, og differansen
  ligger på sidene av gressblokker: grønne sider i trappetrinn og skråninger der vanilje viser jordkant, mens rene
  jordvegger er urørt (`crop-vanilla-vs-chloride-A_rd20-skraaning.png`). Det er en villet forskjell og standardvalget.
- **Sodium avviker mer fra vanilje enn Chloride gjør** (0,06–1,55 %). Der ligger differansen som et fint støymønster
  over hele terrenget (små forskjeller i hvordan teksturene treffer pikslene), ikke i enkeltflater. Chlorides
  differanse med Better Grass på er derimot avgrensede felt på sidene av gressblokker, og ellers svart.
- **Med hele AI-stakken er bildet det samme som uten.** Lyssnar griper inn i lysmotoren og kunne i prinsippet endre
  lyssettingen, men i skogen avviker bildene med stakken høyst 0,001 % fra standardoppsettets (og like mye fra vanilje
  som standardoppsettet gjør: 0,28–0,48 %, alt Better Grass). I blokkbyen ligger avviket mot vanilje på 0,17–0,28 % –
  innenfor vaniljens eget støygulv (0,11–0,30 %), og mot den andre vaniljeoppstarten er det prøvde bildet nede i
  0,03 %.

### 3.2 Logg

| Oppsett | Kjøringer | Unntak utenom Realms/pålogging | `NullPointerException` | Better Grass / Better Snow-advarsler | WARN/ERROR fra Chloride | Mixin-feil | Vulkan-valideringsfeil | Andre WARN/ERROR-linjer utenom de felles |
|---|--:|--:|--:|--:|--:|--:|--:|--:|
| Vanilje | 9 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Sodium | 9 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Chloride F1 (dok. 04-jaren) | 7 | 7 | 7 | 7 | 7 | 0 | 0 | 0 |
| Chloride F2 | 9 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Chloride F2 + AI-stakk | 4 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Chloride F2, kontrollvarianter (Better Grass av, bryterne, Smooth FPS, ZGC) | 10 | 2 | 0 | 0 | 0 | 0 | 0 | 1 |
| Chloride F2 + AI-stakk med ZGC og med G1-pausemål | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Sodium + AI-stakk og Sodium med ZGC | 3 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |

- **Oppstarts-NPE-en fra Fase 1 er borte.** Fase 1-jaren skriver fortsatt advarselen `could not load the Better Grass
  / Better Snow tables` med en `NullPointerException`-stabel i hver eneste oppstart (7 av 7 i tabellen – det viser
  også at kontrollen fanger den). Fase 2-jaren: **0 unntak, 0 `NullPointerException`, 0 Better Grass-advarsler og 0
  WARN- eller ERROR-linjer fra Chloride** i alle 24 kjøringene utenom krasjen (9 med standardoppsett, 4 med
  AI-stakken, 2 med AI-stakken og annen søppeltømmer, og 9 kontrollkjøringer: Better Grass av, bryterne, Smooth FPS og
  ZGC).
- **Ingen mixin-feil og ingen Vulkan-valideringsfeil** i noe oppsett.
- **Det eneste unntaket i en Chloride-kjøring** er krasjen i kontrollkjøringen med opplastingsbudsjettet slått av
  (`-Dchloride.gpu.uploadBudget=false`, kap. 2.8). Tabellen teller linjer, og den ene krasjen står for begge
  unntakslinjene og den ene ERROR-linja i raden for kontrollvariantene. Den gjelder ikke standardoppsettet.
- Linjene alle oppsett har til felles, og som ikke er talt med: Realms- og påloggingsfeil (spillet kjører uten konto),
  «Graphics backend forced to vulkan», «Requested post effect does not exist: minecraft:end_of_frame» og «Negative
  index in crash report handler» (de to siste kommer av benken og profileren, like ofte i vanilje), profilerens
  «Something's taking too long!» i de profilerte flygingene (to ganger hos Chloride, én hos Sodium), og Sodiums egen
  melding om NVIDIA-omveier.
- **Chloride finner søstermoddene:** `Chloride compat: Skarpblikk 1.1.0+26.3, Lyssnar 1.0.0+26.3, Lettfot 2.0.0+26.3,
  Kvikksteg 2.0.0+26.3`. Kvikksteg melder 15 av 15 optimaliseringer på, Lettfot viker for Kvikksteg og Skarpblikk der
  de overlapper, og ingen av de fire skriver feil. **K1.11 (sameksistens) holder** i flyging, i ro og panorering i
  scene A og B og i kontrollbildene.

---

## 4. Hvor er gapet til Sodium nå?

| Område | Fase 1 (samme økt) | Fase 2 | Sodium | Fase 2 mot Sodium |
|---|--:|--:|--:|---|
| Frametid i ro, skog (A, RD 12 / 20 / 32), ms | 0,520 / 0,815 / 1,244 | 0,514 / 0,820 / 1,286 | 0,516 / 0,834 / 1,317 | **Likt** (0,98–1,00 ×) |
| Frametid i ro, blokkby (B, RD 12 / 20), ms | 0,618 / 0,942 | 0,619 / 0,944 | 0,588 / 0,886 | Bak (1,05–1,06 ×), uendret |
| Frametid under panorering, B RD 20, ms | 0,568 | 0,592 | 0,523 | Bak (1,13 ×), litt lenger bak enn Fase 1 |
| Rendertrådens CPU i ro, A RD 20 / 32, ms | 0,521 / 0,604 | 0,362 / 0,354 | 0,453 / 0,524 | **Foran** (0,80 × og 0,68 ×) |
| Tegneforberedelse under panorering, A RD 20 / 32, ms | 0,1516 / 0,2754 | 0,0051 / 0,0064 | 0,0109 / 0,0304 | **Foran** |
| JVM-kjerner under panorering, A RD 20 | 0,72 | 0,55 | 1,66 | **Foran** (en tredel) |
| Flyging RD 20, median FPS | 1 860 | 1 664 | 1 938 | Bak (1,16 × frametid) – **lenger bak enn Fase 1** |
| Flyging RD 20, p99 (ms) | 3,74 | 3,34 | 2,98 | Bak (1,12 ×), halve gapet fra Fase 1 tettet |
| Flyging RD 20, 1 %-lav FPS | 171 | 172 | 209 | Bak (0,82 ×), uendret |
| Flyging RD 12, p99 (ms) / 1 %-lav FPS | 1,47 / 389 | 1,46 / 393 | 1,16 / 445 | Bak (1,26 × og 0,88 ×), uendret |
| Tegnesegmentet i de tregeste 1 % av flyframene, ms | 2,83 | 2,47 | 0,78 | **Her sitter gapet** (3,2 ×) |
| Frames med opplasting over 2 ms per flyging | 11–29 | 1–3 | 0 | Nesten tettet (ikke av budsjettet, kap. 2.8) |
| Ung GC-pause i flyging, snitt (ms) | 71 | 73 | 55 | Bak – vaniljens lager holder mer på haugen |
| Største frame i flyging med ZGC (ms) | – | 19 | 24 | **Foran** (én flyging hver) |
| Arbeidstrådenes CPU-sekunder per flyging | 59 | 58 | 176 | **Foran** (en tredel) |

Kort sagt: **Fase 2 har tatt Chloride forbi Sodium på alt som er rendertrådens CPU-arbeid i ro og under panorering,
holdt stillingen der GPU-en bestemmer, og tettet halve P99-gapet i flyging. Den har ikke flyttet 1 %-lav i flyging, og
den har gitt fra seg rundt en tidel av median-FPS i bevegelse.** Det som står igjen mot Sodium er samlet på ett sted:
det som skjer på rendertråden når ferdige seksjoner tas imot, lastes opp og holdes i vaniljens lager.

---

## 5. Kompakt vertexformat og Fase 3: anbefaling

### 5.1 Hva Fase 2 leverte av de fem tiltakene fra dok. 04

| Tiltak | Levert i `a5a4547`? | Virker det (målt)? |
|---|---|---|
| Eget BFS-graf med inkrementelt synlig sett | Ja (`Visibility=graph`) | Ja: omregning i 0 % av framene under panorering og 5 % i flyging (Fase 1: 100 % og 62–65 %); `blockEntities`-gjennomgangen er borte. Bivirkning: 11–12 % flere seksjoner tegnet i bevegelse |
| Inkrementell tegneplan | Ja | Ja: 0,1–0,2 fulle ombygginger per 1000 frames (Fase 1: 132–137); verdt 13 % av P99 i flyging. Bivirkning: 31–39 µs per frame i flyging |
| Egen byggekø | Ja (`Rebuilds=mesh`) | Ja: `sectionUpdates` 0,081 → 0,007 ms; ingen synkrone bygg. Trolig også grunnen til at lange opplastinger falt fra 11–29 til 1–3 per flyging (ikke prøvd alene). Bivirkninger: F3+A tar lengre tid enn i Fase 1 ved RD 20 og 32; rene luftseksjoner bygges |
| Budsjettert opplasting | Ja, på vaniljens buffere | **Ikke i standardoppsettet:** tallene er like med budsjettet slått av (36–37 frames over 1 ms, 2–3 over 2 ms). Med Smooth FPS: 12–25 frames over 1 ms og tegnesegmentet i de tregeste framene 1,9–2,3 ms. K2.8 ikke nådd |
| Egne GPU-arenaer / eget terrenglager | **Nei** (`TerrainStore=fallback`) | – |
| Kompakt vertexformat | **Nei** (112 byte per quad) | – |

### 5.2 Kompakt vertexformat: ja – sammen med eget terrenglager, og ikke for FPS i skog

- **FPS i ro gir fortsatt ingen grunn.** GPU-tida er 0,85–0,97 × Sodiums i A med vaniljens 28-byte-vertex. Der er det
  ingenting å hente; K2.1 er nådd.
- **Blokkbyen er det ene stedet formatet kan gi FPS:** GPU-tida er 1,02–1,05 × Sodiums og frametida 1,05–1,13 ×. Fase
  2 har ikke rørt dette, og ingenting annet i planen gjør det. Men forvent ikke mer enn noen få prosent: K3.1 (≤
  0,95 × Sodium) krever 10 % i B, og det når ikke et vertexformat alene.
- **Flyging er det sterke argumentet.** En flyging på 45 s ved RD 20 laster opp 2 943 MB vertexdata (65 MB/s). Selv
  med Smooth FPS, der opplastingsbudsjettet utsetter det meste, har 12–25 frames en opplasting over 1 ms, fordi én
  seksjon i 112-byte-formatet kan sprenge budsjettet alene. 64 byte per quad gir 43 % færre byte per seksjon: flere
  seksjoner per budsjett-millisekund og færre utsettelser.
- **Haugen er det nye argumentet.** Under flyging vokser den levende haugen 670–870 MB med vaniljens lager og 290 MB
  hos Sodium, og de unge GC-pausene er 73 mot 55 ms. Med G1 kan største frame (K3.2: ≤ 25 ms) og «ingen frame over
  33 ms» (K2.4) ikke nås uten at det Chloride holder per seksjon flyttes ut av vaniljens strukturer. Med ZGC er
  pausene borte uansett (kap. 2.7); da gjelder argumentet minnebruken og arbeidet søppeltømmeren gjør i bakgrunnen,
  ikke pausene.
- **Grafikkminne (K2.7) og 64-byte-kravet i K2.2** kan ikke engang måles før lageret er Chlorides eget.

Derfor: **bygg eget terrenglager (arenaer utenfor haugen, egen opplastingsløype) og legg det kompakte formatet inn i
samme arbeid.** Å flytte lageret med vaniljens format først og bytte format etterpå er to gjennomganger av de samme
buffer-, plan- og shaderstiene. Forhåndsprøven dok. 04 ba om (SOLID-laget i scene B ved RD 20, GPU-vent med og uten)
er fortsatt billig og bør gjøres først; den avgjør bare forventningen til B, ikke om formatet skal bygges.

### 5.3 Er Chloride klar for Fase 3?

**Nei, ikke som helhet.** Fase 2 er ikke lukket: K2.3 er oppfylt og K2.9 holder for det som er bygd, K2.1, K2.2, K2.5
og K2.6 er delvis oppfylt, K2.4 og K2.8 er ikke nådd, og K2.7 er ikke bygd. Fase 3-målene K3.1 og K3.2 bygger direkte
på det som mangler. Anbefalt rekkefølge:

1. **Rett bivirkningene av Fase 2 først (små endringer, stor sikkerhet).**
   - Klipp tegnelista mot det nøyaktige synsfeltet og tåkegrensen selv om grafens sett står i ro. Mål: like mange
     seksjoner tegnet som Fase 1 i bevegelse (1 554 i flyging, 1 210 under panorering i A).
   - Finn hva `DrawPlan.prepare` gjør i hver frame under flyging (31–39 µs i median) og gjør det bare når noe er
     endret.
   - La byggekøen hoppe over rene luftseksjoner, og se på matingen ved F3+A ved høy render-distanse.
   - Sett standardbudsjettet for opplasting der det faktisk biter (i dag gjør det ingen målbar forskjell), eller la
     Smooth FPS-budsjettet gjelde i bevegelse.
   - **Mål for dette trinnet:** median-FPS i flyging og under panorering tilbake på Fase 1s nivå (1 860 FPS ved RD 20)
     med Fase 2s P99. Kontrollen uten vernesone viser at det er oppnåelig: 1 760 FPS bare ved å tegne færre seksjoner.
2. **Eget terrenglager med kompakt vertexformat og budsjettert opplasting i egen løype.** Mål: tegnesegmentet i de
   tregeste 1 % av flyframene fra 2,47 ms mot Sodiums 0,78 ms; ingen frame med opplasting over 1,0 ms (K2.8);
   haugvekst i flyging på Sodiums nivå; K2.7; GPU-tid i B ≤ 1,00 × Sodium. Det er dette trinnet som skal gi K2.4 (P99
   ≤ 1,10 × og 1 %-lav ≥ 0,90 × Sodium).
3. **Bruk den ledige kapasiteten.** Chloride bruker 2,9 JVM-kjerner i flyging mot Sodiums 5,8, og arbeidstrådene en
   tredel av Sodiums CPU-tid. Når mottaket av seksjoner er Chlorides eget, kan flere seksjoner bygges og tas imot per
   frame uten å belaste rendertråden. Det er her Chloride kan gå forbi Sodium i flyging (K3.2), ikke bare ta det
   igjen.
4. **Avgjør hvilken søppeltømmer pakkene leveres med, og mål KPI-ene med den.** Frames over 33 ms er GC-pauser i alle
   oppsett, og hele AI-stakken fjerner dem ikke. Med ZGC er det ingen, og største frame er 19–20 ms (kap. 2.7).
   Leveres pakkene med ZGC, er den delen av K2.4 og K3.2 i praksis løst; da gjenstår forholdet til Sodium, som ZGC
   ikke endrer.

De delene av Fase 3 som ikke hviler på lageret (K3.3 Lightshade, K3.4 dynamiske lys, K3.5 pakkene) er ikke målt her;
ingenting i disse tallene taler mot å starte dem parallelt med trinn 1 og 2.

### 5.4 For å slå Sodium, ikke bare matche

- **I ro i skog er Chloride allerede 2–3 % foran ved RD 20 og 32** og 21 % foran under panorering ved RD 32, der
  Sodium selv faller. K3.1 (0,95 ×) krever 3 prosentpoeng til, og bare færre eller billigere trekanter gir det:
  strengere okklusjons- og tåkeculling i den egne grafen er rett sted.
- **På CPU er Chloride forbi.** Alt som flytter flaskehalsen fra GPU til CPU – svakere prosessor, sterkere skjermkort,
  lavere oppløsning, en tung server i samme JVM – slår ut i Chlorides favør i ro og under panorering.
- **I flyging skiller ett segment.** Når det er borte, har Chloride 3 kjerner mindre i bruk enn Sodium og en mesher
  som bruker en tredel av CPU-tida.

## 6. Funn som bør følges opp

| Funn | Hvor | Alvor |
|---|---|---|
| Median-FPS i flyging er 10–12 % lavere enn Fase 1 (RD 12 og 20), og 2–8 % lavere under panorering | `graph/ViewCone` (vernesone, nesten ingen tåkeculling) → 11–12 % flere seksjoner tegnet (målt: +5 % median-FPS i flyging og +6–7 % under panorering uten vernesonen); `gpu/DrawPlan.prepare` (31–39 µs per frame i flyging) | **Middels – tilbakegang mot Fase 1**, kap. 2.6 |
| Krasj med `-Dchloride.gpu.uploadBudget=false`: `5s timeout reached when waiting for VK semaphore` under innlasting ved RD 20 – i én av tre kjøringer | `gpu/UploadBudget`, `gpu/mixin/SectionUploadMixin` (den avslåtte løypa) eller driveren | Uavklart – gjentok seg ikke i to omkjøringer; gjelder bare målebryteren |
| F3+A tar 1,5–1,9 × så lang tid som i Fase 1 i A ved RD 20 og 32 (756 mot 505 ms; 1 527 mot 784 ms); K2.6 på grensen ved RD 32 | `mesh/BuildQueue` (tidsbudsjett per frame, `FEED_NANOS`), opplastingsbudsjettet | Middels – to like kjøringer ved RD 20, én ved RD 32; 250 ms oppløsning |
| Byggekøen sender rene luftseksjoner til kompilatoren: 2 103 per flyging, 55–94 per F3+A | `mesh/BuildQueue` (`BACKGROUND_RADIUS = 2`) | Lavt – billig, men unødvendig, og det pynter på CPU-ms per seksjon |
| `sectionUpdates` er 0,027 ms ved RD 32 (0,007 ved RD 20; Sodium 0,001) | `mesh/BuildQueue` | Lavt |
| Opplastingsbudsjettet gir ingen målbar effekt i standardoppsettet: frames med opplasting over 1 ms / over 2 ms er 36–37 / 2–3 uten budsjettet og 22–101 / 1–3 med | `gpu/UploadBudget` (budsjettet i bevegelse uten Smooth FPS) | Middels – mekanismen er levert, men virker bare med Smooth FPS (12–25 / 0–2). K2.8 er ikke nådd |
| Unge GC-pauser er 73 ms hos Chloride mot 55 ms hos Sodium; haugen vokser 670 mot 290 MB per flyging | Vaniljens seksjonslager (`TerrainStore=fallback`) | Middels – løses av eget lager (kap. 5) |
| K2.4 «ingen frame over 33 ms» kan ikke oppfylles av rendereren med G1 og 6 GB haug, heller ikke med hele AI-stakken. Med ZGC: 0 frames over 33 ms og største frame 19–20 ms | KPI-definisjonen (dok. 02 kap. 14) og JVM-innstillingene i pakkene | Bør avgjøres: lever med ZGC, eller skriv om kravet |
| Benken stoppet uten måling da brukerkvoten på `/tmp` var sprengt av andre jobber («Disk quota exceeded»); en resultatlinje ble avkuttet, og den andre runden ved RD 12 og 32 måtte droppes | Benken / delt maskin | Lavt – benken bør sjekke ledig plass før hver kjøring (gjort i `chain4.sh`) og ikke ha arbeidskatalogen på `/tmp` |
| Benkens tillegg fra denne runden finnes bare i `/tmp/chloride-f2-bench/` | `tools/bench` | Bør tas inn: `chloride-f1`-oppsett, bryter- og GC-varianter, `-stack`, `shots`-planen, opplastingskroken i `LevelRenderer.render`, GC-logg per kjøring, `f2.py`, `shottable.py`, `logcheck.py`, `gcheap.py` |
| Oppstarts-NPE-en og Better Grass-advarselen fra dok. 04 | `mesh/MeshModule`, `mesh/BetterGrass` | **Rettet** – 0 forekomster |
| `A_rd32_turn`-avviket fra dok. 04 | `mesh` | **Avkreftet** – var fremmed last (Fase 1-jaren gir 2,1 CPU-ms nå) |
| I kjøringene uten profil- og meshpass planlegges rundt 2 100 seksjoner bygd under panoreringen i A (med og uten AI-stakken, med og uten vernesone); i de fulle kjøringene 0 | Benkens passrekkefølge | Lavt – påvirker ikke median-FPS, men panoreringen i `b5` er ikke helt i ro |

## 7. Forbehold

- Tallene gjelder én maskin, 1080p og ingen visning på skjerm. Alt i ro er GPU-begrenset her. På en maskin med svakere
  prosessor eller sterkere skjermkort bestemmer CPU-tallene i kap. 2.2, og der er Fase 2 nå foran Sodium.
- Forskjeller under 3 % mellom to oppsett i ro og panorering er innenfor støyen fra kjøring til kjøring (se tabellen
  per kjøring i kap. 2.1).
- Flygingen er målt med G1 og fast 6 GB haug. Tallene for frames over 33 ms og største frame sier mer om
  søppeltømmeren enn om rendereren (kap. 2.7).
- Better Grass sto på Fin (standard) i Chloride-kjøringene. Den legger til noen quads vanilje ikke har; Chloride er
  altså målt med litt mer geometri enn vanilje og Sodium.
- Smooth FPS sto av (standard). K2.8 er definert med Smooth FPS på og er målt i to egne flyginger (kap. 2.8).
- Sodium bygger alle lastede seksjoner, ikke bare de synlige. «Til ro etter F3+A» og arbeidstrådenes CPU-sekunder er
  derfor ikke like for like mot Sodium.
- K2.7 (grafikkminne i eget lager) og kravet om 64 byte per quad i K2.2 kan ikke måles før Chloride har eget
  terrenglager; `TerrainStore` er fortsatt vaniljens i `a5a4547`.
- Kontrollkjøringene (bryterne, Smooth FPS, ZGC, G1 med pausemål) har én til to flyginger hver og ble målt på en
  stillere maskin enn standardkjøringene. De viser retning og størrelsesorden; forskjeller på noen få prosent i p99 og
  1 %-lav mellom en kontroll og standard er ikke sikre.

## Vedlegg – slik ble målingene kjørt

Arbeidskatalogen var `/tmp/chloride-f2-bench/` (en kopi av `chloride/tools/bench` med tilleggene i kap. 1). Ingenting
i `chloride/src/` er endret, og ingenting er committet. Kontrollbildene, resultatfilene (`out/results-*.jsonl`),
frame-filene (`out/frames/`), GC-loggene (`out/gc-*.log`) og spilloggene (`logs/game-*.log.gz`) ligger igjen der.

```
run3.sh prepare -Pb_sceneA=3184,100,4368        # verden + scener (frø 2080263), scene A låst til dok. 04
run3.sh bench <oppsett> <kjøring> <plan> [-Pb_lite=true] [-Pb_scenes=AB|C]
    oppsett: vanilla | sodium | chloride | chloride-f1 | chloride-<variant>
    variant: -nograss -nocull -nomesh -nogpu -safe -smooth                (innstillinger)
             -nobudget -noincr -noqueue -noguard                          (-Dchloride.gpu.uploadBudget=false,
                                                                           -Dchloride.gpu.plan.incremental=false,
                                                                           -Dchloride.mesh.queue=false, -Dchloride.graphGuard=false)
    endelser: -stack (Lettfot + Kvikksteg + Skarpblikk + Lyssnar)  -zgc (-XX:+UseZGC)  -g1p (-XX:MaxGCPauseMillis=20)
    plan:    rd12 | rd20 | rd32 | flyprof | shots
batch.sh "<oppsett:kjøring:plan[:lite][:scener]> …" <navn>   # én serie; venter på rolig maskin før hver kjøring
go.sh    "<…>" <navn>                                        # serien gjennom testkøen, den andre køplassen holdt
f2.py --json > out/tables.md     # tabellene i dette dokumentet (forkaster pass med over 4,0 fremmede kjerner)
shottable.py > out/shots.md      # kontrollbildene mot vanilje
logcheck.py  > out/logs.md       # loggkontrollen
gcheap.py    > out/extra.md      # haugen og G1-pausene i flygingen, fra GC-loggene
flyprof2.py p                    # profilert flyging
doc/build05.py                   # setter sammen dette dokumentet
```

Kjøringer i grunnlaget: `a1` (RD 12) og `c1` (RD 32) for vanilje, Sodium, Chloride F2 og Chloride F1; `b1`, `b2` (RD
20, alle pass) og `b5` (RD 20 uten profil- og meshpass) for de samme fire; `b3` og `b4` (bare flyging ved RD 20) for
de fire og for `chloride-stack`; `chloride-stack b1` og `sodium-stack b1` (RD 20 i ro, panorering og flyging) og
`sodium-stack b3` (flyging); kontrollene `chloride-noincr b3`, `chloride-nobudget b3` (krasjet), `b4` og `b5`,
`chloride-noguard b3` (i ro, panorering og flyging) og `b4`, `chloride-smooth b3` og `b4`, `chloride-zgc b3`,
`sodium-zgc b3`, `chloride-stack-zgc b3` og `chloride-stack-g1p b3` (flyging); profilert flyging `p1` for Chloride og
Sodium; og kontrollbildene `s1` for vanilje, Sodium, Chloride, `chloride-nograss` og `chloride-stack`, og `s2` for
vanilje. Flygingen i `chloride-f1 b5` gikk tapt da kvoten på `/tmp` ble sprengt (resultatlinja ble avkuttet og er tatt
ut). Hver kjøring startet spillet på nytt med en fersk kopi av verdenen.
