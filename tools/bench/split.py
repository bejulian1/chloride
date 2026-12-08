#!/usr/bin/env python3
"""GPU split runs (plan "split"): normal view, straight up (no terrain) and straight down, at 1080p (s*) and 540p (h*).
Prints doc/split.md content: GPU ms per frame from the serial passes (wait on the frame's own fence)."""
import glob, json, os, statistics as st
HERE = os.path.dirname(os.path.abspath(__file__))
def n(v, d=2):
    return "–" if v is None else f"{v:.{d}f}".replace(".", ",")
rows = []
for f in sorted(glob.glob(os.path.join(HERE, "out", "results-*-[sh]*.jsonl"))):
    for line in open(f):
        if line.strip():
            rows.append(json.loads(line))
def gpu(cfg, res, rd, view):
    # passes measured under more than 10 foreign busy cores are dropped (shown as "–")
    rs = [r for r in rows if r["config"] == cfg and r["run"].startswith(res) and r["pass"] == f"A_rd{rd}_{view}_sync"
          and r.get("foreignCores", 0) <= 10]
    return st.median(r["segMeanMs"]["gpuWait"] for r in rs) if rs else None
def drawn(cfg, res, rd, view):
    rs = [r for r in rows if r["config"] == cfg and r["run"].startswith(res) and r["pass"] == f"A_rd{rd}_{view}_fixed"]
    return st.median(r.get("renderedSections", 0) for r in rs) if rs else None
print("**GPU-tid per frame etter blikkretning og oppløsning** (scene A, seriekoblet pass, én kjøring per oppløsning; «–» = passet ble forkastet på grunn av fremmed last)\n")
print("| RD | Oppsett | Scene A, 1080p (ms) | Rett opp – ingen terreng, 1080p (ms) | Rett ned, 1080p (ms) | Scene A, 540p (ms) | Rett opp, 540p (ms) | Terreng alene, 1080p (ms) | Terreng alene, 540p (ms) | Seksjoner tegnet |")
print("|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|")
K = {}
for rd in (12, 20):
    for cfg, cl in (("vanilla", "Vanilje"), ("sodium", "Sodium")):
        v, s, d, h, hs = gpu(cfg, "s", rd, "view"), gpu(cfg, "s", rd, "sky"), gpu(cfg, "s", rd, "down"), gpu(cfg, "h", rd, "view"), gpu(cfg, "h", rd, "sky")
        if None in (v, s, h, hs):
            continue
        terrain = v - s
        # a quarter of the pixels: the part of the terrain cost that scales with resolution is 4/3 of the difference
        pix = max(0.0, ((v - s) - (h - hs)) * 4 / 3)
        geo = terrain - pix
        K[(cfg, rd)] = (terrain, pix, geo)
        print(f"| {rd} | {cl} | {n(v)} | {n(s)} | {n(d)} | {n(h)} | {n(hs)} | {n(terrain)} | {n(h - hs)} | {n(drawn(cfg, 's', rd, 'view'), 0)} |")
print()
if all(k in K for k in (("vanilla", 20), ("sodium", 20), ("vanilla", 12), ("sodium", 12))):
    tv, pv, gv = K[("vanilla", 20)]; ts, ps, gs = K[("sodium", 20)]
    tv12, ts12 = K[("vanilla", 12)][0], K[("sodium", 12)][0]
    print(f"- **Terrenget er nesten hele GPU-regningen.** Rett opp, uten terreng i bildet, koster en frame bare "
          f"{n(gpu('vanilla', 's', 20, 'sky'))} ms hos vanilje og {n(gpu('sodium', 's', 20, 'sky'))} ms hos Sodium (himmel, skyer, GUI, kopiering). "
          f"Ved RD 20 står terrenget for {n(100 * tv / gpu('vanilla', 's', 20, 'view'), 0)} % av vaniljens GPU-tid.")
    print(f"- **Det er geometri, ikke piksler.** Med en fjerdedel så mange piksler (960×540) faller GPU-tida ved RD 20 bare fra "
          f"{n(gpu('vanilla', 's', 20, 'view'))} til {n(gpu('vanilla', 'h', 20, 'view'))} ms hos vanilje og fra "
          f"{n(gpu('sodium', 's', 20, 'view'))} til {n(gpu('sodium', 'h', 20, 'view'))} ms hos Sodium. Den delen av terrengkostnaden som følger "
          f"pikseltallet, er altså liten og omtrent lik i begge oppsett ({n(min(pv, ps), 1)}–{n(max(pv, ps), 1)} ms); resten – rundt "
          f"{n(gv, 1)} ms hos vanilje og {n(gs, 1)} ms hos Sodium – er arbeid per vertex og trekant. (Grovt anslag: én kjøring per "
          f"oppløsning, på en maskin med fremmed last.)")
    print(f"- **Sodiums terreng koster {n(100 * ts / tv, 0)} % av vaniljens på GPU-en ved RD 20** ({n(ts)} mot {n(tv)} ms) og "
          f"{n(100 * ts12 / tv12, 0)} % ved RD 12 ({n(ts12)} mot {n(tv12)} ms), med omtrent like mange seksjoner i bildet.")
    dv, ds = gpu('vanilla', 's', 12, 'down'), gpu('sodium', 's', 12, 'down')
    if dv and ds and abs(dv - ds) / max(dv, ds) < 0.15:
        print(f"- Rett ned – få seksjoner, hele skjermen dekket av terreng – er de to like raske ved RD 12 ({n(dv)} og {n(ds)} ms): "
              f"pikselarbeidet er det samme, det er mengden geometri som skiller.")
    print("- **Følge:** færre og mindre vertices er veien til høyere bildefrekvens i ro på dette kortet. *Hvorfor* Sodiums geometri "
          "er billigere, kan ikke ses utenfra. Chlorides to tiltak er derfor hypoteser som måles direkte: ikke send flater som vender "
          "bort fra kameraet (Fase 1, K1.4), og pakk hver vertex tettere enn vaniljens 28 byte (Fase 2, K2.2).")
json.dump({f"{c}_{rd}": v for (c, rd), v in K.items()}, open(os.path.join(HERE, "out", "split.json"), "w"))
