#!/usr/bin/env python3
"""Chloride phase 2.5B: the phase 1 -> 2 -> 2.5 -> Sodium tables and the five phase 2.5 targets, from out/results-*.jsonl.
Doc 05's numbers (its own session, 6 Dec) are constants here; everything else is this session."""
import csv, gzip, json, os, statistics as st, sys
import f2
from f2 import n, med, ratio

# doc 05, "Kortversjon": median fps / 1 % low / median ms / p99 ms
D05 = {
    "A_rd12_fixed": dict(v=(1395, 365, .717, 1.67), f1=(1924, 390, .520, 1.44), f2=(1945, 375, .514, 1.56), s=(1938, 483, .516, 1.38)),
    "A_rd12_pan": dict(v=(1461, 464, .685, 1.51), f1=(1921, 508, .520, 1.29), f2=(1883, 511, .531, 1.43), s=(1898, 528, .527, 1.17)),
    "A_rd20_fixed": dict(v=(786, 318, 1.272, 2.39), f1=(1228, 388, .815, 2.02), f2=(1219, 425, .820, 1.82), s=(1199, 385, .834, 1.82)),
    "A_rd20_pan": dict(v=(874, 308, 1.144, 2.42), f1=(1264, 429, .791, 1.82), f2=(1217, 412, .822, 1.81), s=(1184, 400, .844, 1.77)),
    "A_rd32_fixed": dict(v=(495, 222, 2.021, 3.44), f1=(804, 327, 1.244, 2.48), f2=(777, 277, 1.286, 2.40), s=(760, 374, 1.317, 1.92)),
    "A_rd32_pan": dict(v=(617, 226, 1.621, 2.96), f1=(943, 349, 1.061, 2.27), f2=(874, 406, 1.144, 1.96), s=(687, 339, 1.456, 2.34)),
    "B_rd20_fixed": dict(v=(897, 298, 1.115, 2.61), f1=(1061, 430, .942, 1.82), f2=(1060, 474, .944, 1.65), s=(1128, 449, .886, 1.73)),
    "B_rd20_pan": dict(v=(1277, 346, .783, 2.10), f1=(1761, 485, .568, 1.47), f2=(1688, 490, .592, 1.54), s=(1911, 509, .523, 1.29)),
    "C_rd12_fly": dict(v=(3200, 288, .312, 2.04), f1=(4439, 389, .225, 1.47), f2=(4049, 393, .247, 1.46), s=(4385, 445, .228, 1.16)),
    "C_rd20_fly": dict(v=(693, 90, 1.443, 7.30), f1=(1860, 171, .538, 3.74), f2=(1664, 172, .601, 3.34), s=(1938, 209, .516, 2.98)),
}
LAB = {"fixed": "i ro", "pan": "panorering", "fly": "flyging"}
rows = f2.load()
by, dropped, total, every = f2.clean_groups(rows)
G = lambda p, c: by.get((p, c), [])
c4 = lambda t: "–" if t is None else f"{n(t[0], 0)} / {n(t[1], 0)} / {n(t[2], 3)} / {n(t[3], 2)}"
now = lambda rs: None if not rs else (med(rs, "medianFps"), med(rs, "low1Fps"), med(rs, "medianMs"), med(rs, "p99Ms"))
runs = lambda rs: len(rs)

print(f"Grunnlag: {total} pass, {dropped} forkastet (fremmed last > {f2.MAXF} kjerner); fremmed last median "
      f"{n(st.median(r['foreignCores'] for r in every), 2)}, maks {n(max(r['foreignCores'] for r in every), 2)} kjerner")
cnt = {}
for r in every:
    cnt.setdefault(r["config"], set()).add(r["run"])
print("Kjøringer:", ", ".join(f"{c}: {' '.join(sorted(v))}" for c, v in sorted(cnt.items())), "\n")

print("**T1 Fase 1 → Fase 2 → Fase 2.5 → Sodium (median FPS / 1 %-lav FPS / median ms / p99 ms)**\n")
print("| Scene | RD | Pass | Vanilje (dok. 05) | Vanilje (nå) | F1 (dok. 05) | F1 (nå) | F2 (dok. 05) | F2 (nå) | **F2.5 (nå)** | Sodium (dok. 05) | Sodium (nå) | Rene F2.5 / Sodium | F2.5 ÷ Sodium nå (frametid) | F2.5 ÷ Sodium nå (p99) | 1 %-lav F2.5 ÷ Sodium | F2 ÷ Sodium i dok. 05 (frametid / p99) | F2.5 ÷ F2 nå (frametid) | F2.5 ÷ F1 nå (frametid) |")
print("|---|--:|---|---|---|---|---|---|---|---|---|---|--:|--:|--:|--:|---|--:|--:|")
key = {}
for p, d in D05.items():
    sc, rd, kind = p[0], p[4:6], p.split("_")[2]
    c, s, v, f1, f2n = (now(G(p, x)) for x in ("chloride", "sodium", "vanilla", "chloride-f1", "chloride-f2"))
    R = lambda a, b, i: None if not a or not b else a[i] / b[i]
    print(f"| {sc} | {rd} | {LAB[kind]} | {c4(d['v'])} | {c4(v)} | {c4(d['f1'])} | {c4(f1)} | {c4(d['f2'])} | {c4(f2n)} | **{c4(c)}** | {c4(d['s'])} | {c4(s)} | "
          f"{runs(G(p, 'chloride'))} / {runs(G(p, 'sodium'))} | {n(R(c, s, 2), 2)} | {n(R(c, s, 3), 2)} | {n(R(c, s, 1), 2)} | {n(d['f2'][2] / d['s'][2], 2)} / {n(d['f2'][3] / d['s'][3], 2)} | {n(R(c, f2n, 2), 2)} | {n(R(c, f1, 2), 2)} |")
    key[p] = dict(c=c, s=s, v=v, f1=f1, f2=f2n)

print("\n**T2 Hver kjøring (median FPS / 1 %-lav / p99 ms / fremmed last)**\n")
cfgs = sorted({r["config"] for r in every})
for p in D05:
    for c in cfgs:
        rs = sorted([r for r in every if r["pass"] == p and r["config"] == c], key=lambda r: r["run"])
        if rs:
            print(f"- {p} {c}: " + "; ".join(f"{r['run']} {r['medianFps']:.0f} / {r['low1Fps']:.0f} / {r['p99Ms']:.2f} / {r['foreignCores']:.1f}" for r in rs))

print("\n**T3 Flyging – hver kjøring**\n")
print("| RD | Oppsett | Kjøring | Fremmed | Median FPS | 1 %-lav | 0,1 %-lav | Median ms | p99 ms | Største frame | > 16,7 | > 33 | Seksjoner tegnet/frame | `gpu.plan` median / p99 (µs) | `graph.update` median / p99 (µs) | Forberedelse snitt (ms) | Opplasting maks (ms) | Frames opplasting > 0,75 / > 1 / > 2 ms | Chlorides egen teller > 1 ms | GC antall / ms | JVM-kjerner | JVM alloc MB/s |")
print("|--:|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|---|---|--:|--:|---|--:|---|--:|--:|")
for p in ("C_rd12_fly", "C_rd20_fly"):
    for c in cfgs:
        for r in sorted([r for r in every if r["pass"] == p and r["config"] == c], key=lambda r: r["run"]):
            ch = r.get("chl") or {}
            fr = f2.frames_csv(r)
            u = "–" if not fr else " / ".join(str(sum(1 for x in fr if x["upload"] > t)) for t in (0.75, 1.0, 2.0))
            us = lambda k: f'{ch[k + ".median"] / 1000:.1f} / {ch[k + ".p99"] / 1000:.0f}' if (k + ".median") in ch else "–"
            ds = f'{ch["gpu.draw.sections"] / r["frames"]:.0f}' if "gpu.draw.sections" in ch else "–"
            alloc = f2.thr(r, f2.ALL)[1] / r["seconds"]
            print(f'| {p[4:6]} | {f2.NAME.get(c, c)} | {r["run"]} | {n(r["foreignCores"], 1)} | {n(r["medianFps"], 0)} | {n(r["low1Fps"], 0)} | {n(r["low01Fps"], 0)} | {n(r["medianMs"], 3)} | {n(r["p99Ms"], 2)} | {n(r["maxMs"], 1)} | '
                  f'{r["over16ms"]:.0f} | {r["over33ms"]:.0f} | {ds} | {us("gpu.plan.nanos")} | {us("graph.update.nanos")} | {n(r.get("prepMs", 0) / r["frames"], 4)} | {n(r.get("uploadMaxMs"), 2)} | {u} | {ch.get("gpu.upload.over1ms", "–")} | '
                  f'{r["gcCount"]:.0f} / {r["gcMs"]:.0f} | {n(r["jvmCores"], 2)} | {n(alloc, 0)} |')

print("\n**T4 Flyging – median per oppsett og forhold til Sodium med samme søppeltømmer**\n")
print("| RD | Oppsett | Rene | Median FPS | 1 %-lav | p99 ms | Største frame | > 33 ms | p99 ÷ Sodium | 1 %-lav ÷ Sodium | median frametid ÷ Sodium |")
print("|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
for p in ("C_rd12_fly", "C_rd20_fly"):
    for c in cfgs:
        rs = G(p, c)
        if not rs:
            continue
        ref = G(p, "sodium-zgc" if c.endswith("-zgc") else "sodium")
        print(f'| {p[4:6]} | {f2.NAME.get(c, c)} | {len(rs)} | {n(med(rs, "medianFps"), 0)} | {n(med(rs, "low1Fps"), 0)} | {n(med(rs, "p99Ms"), 2)} | {n(med(rs, "maxMs"), 1)} | {n(med(rs, "over33ms"), 0)} | '
              f'{n(ratio(med(rs, "p99Ms"), med(ref, "p99Ms")), 2)} | {n(ratio(med(rs, "low1Fps"), med(ref, "low1Fps")), 2)} | {n(ratio(med(rs, "medianMs"), med(ref, "medianMs")), 2)} |')

print("\n**T5 F3+A: til ro, og når opplastingen var ferdig (fra frame-filene)**\n")
print("| Pass | Oppsett | Kjøring | Seksjoner bygd | derav tomme | CPU-ms per seksjon | Arbeidstråder CPU-s | Til ro (ms, 250 ms-vinduer) | 50 % / 90 % / 99 % av opplastingen ferdig etter (ms) | Siste opplasting (ms) | `airSkipped` | Fremmed |")
print("|---|---|---|--:|--:|--:|--:|--:|---|--:|--:|--:|")
for r in sorted([r for r in every if r["pass"].endswith("_reload")], key=lambda r: (r["pass"], r["config"], r["run"])):
    fr = f2.frames_csv(r)
    marks, last = {}, 0
    if fr:
        tot = sum(x["upload"] for x in fr) or 1
        t = acc = 0
        for x in fr:
            t += x["ms"]
            acc += x["upload"]
            if x["upload"] > 0.05:
                last = t
            for q in (0.5, 0.9, 0.99):
                if q not in marks and acc >= q * tot:
                    marks[q] = t
    ch = r.get("chl") or {}
    calls = r.get("cmpCalls") or 0
    print(f'| {r["pass"]} | {f2.NAME.get(r["config"], r["config"])} | {r["run"]} | {n(calls, 0) if calls else "ukjent"} | {n((r.get("meshSections") or 0) - (r.get("meshNonEmpty") or 0), 0) if calls else "–"} | '
          f'{n(r["cmpCpuMs"] / calls, 2) if calls else "–"} | {n(f2.thr(r, f2.WORKERS)[0] / 1000, 2)} | {n(r.get("reloadBusyMs"), 0)} | '
          f'{" / ".join(n(marks.get(q), 0) for q in (0.5, 0.9, 0.99))} | {n(last, 0)} | {ch.get("mesh.queue.airSkipped", "–")} | {n(r["foreignCores"], 1)} |')

print("\n**T6 Seksjoner og quads tegnet per frame (Chlorides tellere)**\n")
print("| Pass | Oppsett | Rene | Seksjoner tegnet | Quads tegnet | Tåke-cullet | Synsfelt-cullet | `gpu.plan` median (µs) | `graph.update` median (µs) | Graf regnet om (andel av framene) | Forberedelse snitt (ms) |")
print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
for p in D05:
    for c in [x for x in cfgs if x.startswith("chloride")]:
        rs = [r for r in G(p, c) if r.get("chl")]
        if not rs:
            continue
        per = lambda k: (lambda r: r["chl"].get(k, 0) / max(1, r["frames"]))
        print(f'| {p} | {f2.NAME.get(c, c)} | {len(rs)} | {n(med(rs, per("gpu.draw.sections")), 0)} | {n(med(rs, per("gpu.draw.quads")), 0)} | {n(med(rs, lambda r: max(r["chl"].get("graph.fogculled", 0), r["chl"].get("graph.fogCulled", 0)) / r["frames"]), 0)} | '
              f'{n(med(rs, per("graph.frustumculled")), 0)} | {n(med(rs, lambda r: r["chl"].get("gpu.plan.nanos.median", 0) / 1000), 1)} | {n(med(rs, lambda r: r["chl"].get("graph.update.nanos.median", 0) / 1000), 1)} | '
              f'{n(med(rs, lambda r: r["chl"].get("graph.recomputes", 0) / r["frames"] * 100), 0)} % | {n(med(rs, lambda r: r.get("prepMs", 0) / r["frames"]), 4)} |')
json.dump({k: v for k, v in key.items()}, open(os.path.join(f2.OUT, "key25.json"), "w"), indent=1)
