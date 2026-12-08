#!/usr/bin/env python3
"""Chloride phase 0B: prints the Norwegian markdown tables of docs/02 from out/results-*.jsonl (clean passes only).

  report.py            all tables
  report.py --json     the key numbers as JSON (for KPI text)
"""
import csv
import glob
import json
import os
import statistics as st
import sys
import time
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
MAXF = 1.5
CONFIGS = ["vanilla", "sodium"]  # "bare" (kontrollkjøring) omtales bare i teksten: kjøringen var for støyete til tabellene
NAME = {"bare": "Vanilje uten Fabric API", "vanilla": "Vanilje", "sodium": "Sodium"}


def n(v, d=1):
    if v is None:
        return "–"
    s = f"{v:,.{d}f}".replace(",", " ").replace(".", ",")
    return s


def load(pattern="results-*-r*.jsonl"):
    rows = []
    for f in sorted(glob.glob(os.path.join(OUT, pattern))):
        for line in open(f):
            if line.strip():
                d = json.loads(line)
                if d.get("config") in CONFIGS:
                    rows.append(d)
    return rows


def gpu_log(config, run):
    f = os.path.join(OUT, f"gpu-{config}-{run}.csv")
    pts = []
    if not os.path.exists(f):
        return pts
    for r in csv.reader(open(f)):
        if len(r) < 5 or not r[0][:1].isdigit():
            continue
        try:
            t = time.mktime(time.strptime(r[0].strip()[:19], "%Y/%m/%d %H:%M:%S")) * 1000 + float("0" + r[0].strip()[19:]) * 1000
            pts.append((t, float(r[1]), float(r[2]), float(r[3]), float(r[4])))
        except ValueError:
            pass
    return pts


def clean_groups(rows):
    allby = defaultdict(list)
    for r in rows:
        allby[(r["pass"], r["config"])].append(r)
    by, dropped, total = {}, 0, 0
    for k, rs in allby.items():
        heavy = k[0].endswith(("_reload", "_turn", "_fly"))
        lim = max(MAXF, min(r.get("foreignCores", 0) for r in rs) + 1.0) if heavy else MAXF
        by[k] = [r for r in rs if r.get("foreignCores", 0) <= lim]
        total += len(rs)
        dropped += len(rs) - len(by[k])
    return by, dropped, total


def med(rs, key):
    vals = [key(r) if callable(key) else r.get(key) for r in rs]
    vals = [v for v in vals if v is not None]
    return st.median(vals) if vals else None


def rng(rs, key, d=1):
    vals = [key(r) if callable(key) else r.get(key) for r in rs]
    vals = [v for v in vals if v is not None]
    if not vals:
        return "–"
    return f"{n(min(vals), d)}–{n(max(vals), d)}"


def cpu_ms(r):
    s = r["segMeanMs"]
    return s["tick"] + s["pre"] + s["render"] + s["submit"] + s["post"]


def group(r, pick):
    secs = max(1e-9, (r["wallEndMs"] - r["wallStartMs"]) / 1000)
    cpu = alloc = 0
    for name, (ms, mb, _n) in r["threads"].items():
        if pick(name):
            cpu += ms
            alloc += mb
    return cpu, alloc, secs


WORKERS = lambda nm: nm.startswith(("Worker-Main", "Chunk Render Task Executor", "Sodium"))
MESHERS = lambda nm: nm.startswith(("Worker-Main", "Chunk Render Task Executor"))
RENDER = lambda nm: nm == "Render thread"


def main():
    rows = load()
    by, dropped, total = clean_groups(rows)
    logs = {}
    for r in rows:
        k = (r["config"], r["run"])
        if k not in logs:
            logs[k] = gpu_log(*k)
        w = [p for p in logs[k] if r["wallStartMs"] + 500 <= p[0] <= r["wallEndMs"]]
        r["smi"] = {"util": st.mean(p[1] for p in w), "mem": st.mean(p[3] for p in w), "watt": st.mean(p[4] for p in w)} if w else None
    configs = [c for c in CONFIGS if any(k[1] == c for k in by)]
    key = {}

    def G(p, c):
        return by.get((p, c), [])

    runs = defaultdict(set)
    for r in rows:
        runs[r["config"]].add(r["run"])
    print(f"<!-- {total} passmålinger, {dropped} forkastet (fremmed last > {MAXF} kjerner); kjøringer: "
          + ", ".join(f"{c}: {len(runs[c])}" for c in configs) + " -->\n")

    scenes = [("A", 12), ("A", 20), ("A", 32), ("B", 12), ("B", 20)]
    for kind, title in (("fixed", "Kamera i ro"), ("pan", "Rolig panorering (20°/s)")):
        print(f"**{title}**\n")
        print("| Scene | RD | Oppsett | Rene kjøringer | Median FPS | 1 % lav FPS | Median frametid (ms) | p99 frametid (ms) | Spenn median FPS |")
        print("|---|--:|---|--:|--:|--:|--:|--:|--:|")
        for sc, rd in scenes:
            for c in configs:
                rs = G(f"{sc}_rd{rd}_{kind}", c)
                if not rs:
                    continue
                key[f"{sc}{rd}_{kind}_{c}_fps"] = med(rs, "medianFps")
                key[f"{sc}{rd}_{kind}_{c}_ms"] = med(rs, "medianMs")
                key[f"{sc}{rd}_{kind}_{c}_p99"] = med(rs, "p99Ms")
                key[f"{sc}{rd}_{kind}_{c}_low1"] = med(rs, "low1Fps")
                print(f'| {sc} | {rd} | {NAME[c]} | {len(rs)} | {n(med(rs, "medianFps"), 0)} | {n(med(rs, "low1Fps"), 0)} | {n(med(rs, "medianMs"), 3)} | '
                      f'{n(med(rs, "p99Ms"), 2)} | {rng(rs, "medianFps", 0)} |')
        print()

    print("**Sodium mot vanilje (forholdstall, median FPS)**\n")
    print("| Scene | RD | I ro | Panorering | p99 frametid i ro (Sodium / vanilje) |")
    print("|---|--:|--:|--:|--:|")
    for sc, rd in scenes:
        cells = []
        for kind in ("fixed", "pan"):
            a, b = key.get(f"{sc}{rd}_{kind}_sodium_fps"), key.get(f"{sc}{rd}_{kind}_vanilla_fps")
            cells.append(n(a / b, 2) + " ×" if a and b else "–")
        a, b = key.get(f"{sc}{rd}_fixed_sodium_p99"), key.get(f"{sc}{rd}_fixed_vanilla_p99")
        cells.append(n(a / b, 2) + " ×" if a and b else "–")
        print(f"| {sc} | {rd} | " + " | ".join(cells) + " |")
    print()

    print("**Scene C – flyging inn i nye chunker (45 s, 30 blokker/s)**\n")
    print("| RD | Oppsett | Rene kjøringer | Median FPS | 1 % lav FPS | 0,1 % lav FPS | Median (ms) | p99 (ms) | Største frame (ms) | Frames > 16,7 ms | Frames > 33 ms | JVM-kjerner i bruk |")
    print("|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
    for rd in (12, 20):
        for c in configs:
            rs = G(f"C_rd{rd}_fly", c)
            if not rs:
                continue
            key[f"C{rd}_{c}_rtalloc"] = med(rs, lambda r: group(r, RENDER)[1] / group(r, RENDER)[2])
            key[f"C{rd}_{c}_walloc"] = med(rs, lambda r: group(r, WORKERS)[1] / group(r, WORKERS)[2])
            key[f"C{rd}_{c}_gc"] = med(rs, "gcCount")
            key[f"C{rd}_{c}_gcms"] = med(rs, "gcMs")
            key[f"C{rd}_{c}_sections"] = med(rs, "meshSections")
            for k2, f in (("fps", "medianFps"), ("low1", "low1Fps"), ("p99", "p99Ms"), ("max", "maxMs"), ("ms", "medianMs"), ("o16", "over16ms"), ("o33", "over33ms"), ("cores", "jvmCores")):
                key[f"C{rd}_{c}_{k2}"] = med(rs, f)
            print(f'| {rd} | {NAME[c]} | {len(rs)} | {n(med(rs, "medianFps"), 0)} | {n(med(rs, "low1Fps"), 0)} | {n(med(rs, "low01Fps"), 0)} | {n(med(rs, "medianMs"), 3)} | '
                  f'{n(med(rs, "p99Ms"), 2)} | {n(med(rs, "maxMs"), 1)} | {n(med(rs, "over16ms"), 0)} | {n(med(rs, "over33ms"), 0)} | {n(med(rs, "jvmCores"), 2)} |')
    print()

    print("**Slik fordeler de tregeste 1 % av framene seg under flyging (ms, snitt av de tregeste)**\n")
    print("| RD | Oppsett | Hele framen | Tick | Uthenting | Tegning (opptak) | Innsending + GPU-kø | Resten | derav chunk-opplasting |")
    print("|--:|---|--:|--:|--:|--:|--:|--:|--:|")
    for rd in (12, 20):
        for c in configs:
            rs = [r for r in G(f"C_rd{rd}_fly", c) if "segWorst1pctMs" in r]
            if not rs:
                continue
            s = lambda k2: n(med(rs, lambda r: r["segWorst1pctMs"].get(k2)), 2)
            key[f"__worst_{c[0]}{rd}_render"] = med(rs, lambda r: r["segWorst1pctMs"].get("render"))
            key[f"__worst_{c[0]}{rd}_frame"] = med(rs, "worst1pctMeanMs")
            print(f'| {rd} | {NAME[c]} | {n(med(rs, "worst1pctMeanMs"), 2)} | {s("tick")} | {s("pre")} | {s("render")} | {s("submit")} | {s("post")} | {s("upload")} |')
    print()

    print("**Chunk-meshing**\n")
    print("| Pass | Oppsett | Rene kjøringer | Seksjoner bygd (vanilje teller selv) | Tid per seksjon: snitt / median / p90 / p99 / maks (ms) | Arbeidstråder: CPU-sekunder | CPU-ms per bygd seksjon | Allokert per bygd seksjon (MB) | Til ro etter F3+A (ms) |")
    print("|---|---|--:|--:|---|--:|--:|--:|--:|")
    for sc, rd in scenes:
        for kind in ("reload", "turn"):
            for c in configs:
                rs = G(f"{sc}_rd{rd}_{kind}", c)
                if not rs:
                    continue
                wc = med(rs, lambda r: group(r, MESHERS)[0] / 1000)
                per = med(rs, lambda r: group(r, MESHERS)[0] / r["meshSections"] if r.get("meshSections") else None)
                al = med(rs, lambda r: group(r, MESHERS)[1] / r["meshSections"] if r.get("meshSections") else None)
                ms = med(rs, "meshSections")
                dist = "–"
                if ms:
                    dist = " / ".join(n(med(rs, k2), 2) for k2 in ("meshMeanMs", "meshMedianMs", "meshP90Ms", "meshP99Ms")) + " / " + n(med(rs, "meshMaxMs"), 0)
                    key[f"{sc}{rd}_{kind}_{c}_meshp99"] = med(rs, "meshP99Ms")
                    key[f"{sc}{rd}_{kind}_{c}_meshsections"] = ms
                    key[f"{sc}{rd}_{kind}_{c}_meshmean"] = med(rs, "meshMeanMs")
                    key[f"{sc}{rd}_{kind}_{c}_meshmed"] = med(rs, "meshMedianMs")
                    key[f"{sc}{rd}_{kind}_{c}_alloc"] = al
                    key[f"{sc}{rd}_{kind}_{c}_cpuper"] = per
                key[f"{sc}{rd}_{kind}_{c}_busy"] = med(rs, "reloadBusyMs")
                key[f"{sc}{rd}_{kind}_{c}_wcpu"] = wc
                print(f'| {sc} RD {rd} {"F3+A" if kind == "reload" else "360°-sving"} | {NAME[c]} | {len(rs)} | {n(ms, 0) if ms else "ukjent"} | {dist} | {n(wc, 2)} | {n(per, 2)} | {n(al, 3)} | {n(med(rs, "reloadBusyMs"), 0) if kind == "reload" else "–"} |')
    for rd in (12, 20):
        for c in configs:
            rs = G(f"C_rd{rd}_fly", c)
            if not rs:
                continue
            wc = med(rs, lambda r: group(r, MESHERS)[0] / 1000)
            per = med(rs, lambda r: group(r, MESHERS)[0] / r["meshSections"] if r.get("meshSections") else None)
            al = med(rs, lambda r: group(r, MESHERS)[1] / r["meshSections"] if r.get("meshSections") else None)
            ms = med(rs, "meshSections")
            dist = "–"
            if ms:
                dist = " / ".join(n(med(rs, k2), 2) for k2 in ("meshMeanMs", "meshMedianMs", "meshP90Ms", "meshP99Ms")) + " / " + n(med(rs, "meshMaxMs"), 0)
                key[f"C{rd}_{c}_meshmean"] = med(rs, "meshMeanMs")
                key[f"C{rd}_{c}_meshmed"] = med(rs, "meshMedianMs")
                key[f"C{rd}_{c}_alloc"] = al
            key[f"C{rd}_{c}_wcpu"] = wc
            print(f'| C RD {rd} flyging | {NAME[c]} | {len(rs)} | {n(ms, 0) if ms else "ukjent"} | {dist} | {n(wc, 1)} | {n(per, 2)} | {n(al, 3)} | – |')
    print()

    print("**CPU mot GPU per frame**\n")
    print("| Scene | RD | Oppsett | Rendertråd CPU (ms) | GPU (ms, ventetid på gjerde) | GPU (ms, tidsstempler) | Frametid i vanlig pass (ms) | Flaskehals | CPU som andel av GPU |")
    print("|---|--:|---|--:|--:|--:|--:|---|--:|")
    for sc, rd in scenes:
        for c in configs:
            rs = [r for r in G(f"{sc}_rd{rd}_sync", c) if "segMeanMs" in r]
            if not rs:
                continue
            cpu = med(rs, lambda r: cpu_ms(r))
            gpu = med(rs, lambda r: r["segMeanMs"].get("gpuWait"))
            fx = [r for r in G(f"{sc}_rd{rd}_fixed", c) if "segMeanMs" in r]
            cpu_fixed = med(fx, lambda r: r["segMeanMs"]["tick"] + r["segMeanMs"]["pre"] + r["segMeanMs"]["render"] + r["segMeanMs"]["post"]) if fx else None
            tq = med(G(f"{sc}_rd{rd}_profile", c), "gpuMsPerFrameTimer")
            fr = key.get(f"{sc}{rd}_fixed_{c}_ms")
            key[f"{sc}{rd}_{c}_cpu"] = cpu
            key[f"{sc}{rd}_{c}_cpufixed"] = cpu_fixed
            key[f"{sc}{rd}_{c}_gpu"] = gpu
            key[f"{sc}{rd}_{c}_gputq"] = tq
            # CPU per frame without waiting: the pipelined pass (tick, extract, render, rest) plus the submit call itself, which is
            # only visible in the serial pass (in the pipelined pass that segment also holds the wait for the previous frame)
            sub = med(rs, lambda r: r["segMeanMs"]["submit"])
            cpu = cpu_fixed + sub if cpu_fixed is not None else None
            key[f"{sc}{rd}_{c}_cpu"] = cpu
            neck = "–" if not (gpu and cpu) else ("GPU" if gpu > cpu * 1.1 else ("CPU" if cpu > gpu * 1.1 else "jevnt"))
            print(f'| {sc} | {rd} | {NAME[c]} | {n(cpu, 3)} | {n(gpu, 3)} | {n(tq, 3)} | {n(fr, 3)} | {neck} | {n(100 * cpu / gpu, 0) + " %" if cpu and gpu else "–"} |')
    print()

    print("**Rendertråden per frame i ro (ms, snitt)**\n")
    print("| Scene | RD | Oppsett | Tick + hendelser | Oppdatering + uthenting | Tegning (opptak av kommandoer) | Innsending + venting på forrige frame | Resten | Allokert per frame (kB) | GC-pauser i passet (antall / ms) |")
    print("|---|--:|---|--:|--:|--:|--:|--:|--:|--:|")
    for sc, rd in scenes:
        for c in configs:
            rs = [r for r in G(f"{sc}_rd{rd}_fixed", c) if "segMeanMs" in r]
            if not rs:
                continue
            s = lambda k2: n(med(rs, lambda r: r["segMeanMs"].get(k2)), 3)
            alloc = med(rs, lambda r: group(r, RENDER)[1] * 1024 / r["frames"])
            key[f"{sc}{rd}_{c}_rtalloc"] = alloc
            print(f'| {sc} | {rd} | {NAME[c]} | {s("tick")} | {s("pre")} | {s("render")} | {s("submit")} | {s("post")} | {n(alloc, 0)} | {n(med(rs, "gcCount"), 0)} / {n(med(rs, "gcMs"), 0)} |')
    print()

    print("**Tråder: CPU-kjerner i bruk og allokering**\n")
    print("| Pass | Oppsett | Rendertråd | Servertråd | Mesh-/arbeidstråder | Hele JVM | Rendertråd allokering (MB/s) | Arbeidstråder allokering (MB/s) |")
    print("|---|---|--:|--:|--:|--:|--:|--:|")
    for p in ("A_rd12_fixed", "A_rd20_fixed", "A_rd20_pan", "B_rd20_pan", "A_rd32_fixed", "C_rd12_fly", "C_rd20_fly"):
        for c in configs:
            rs = G(p, c)
            if not rs:
                continue
            f = lambda pick, i: med(rs, lambda r: group(r, pick)[i] / (1000 if i == 0 else 1) / group(r, pick)[2])
            print(f'| {p} | {NAME[c]} | {n(f(RENDER, 0), 2)} | {n(f(lambda x: x == "Server thread", 0), 2)} | {n(f(WORKERS, 0), 2)} | {n(med(rs, "jvmCores"), 2)} | {n(f(RENDER, 1), 0)} | {n(f(WORKERS, 1), 0)} |')
    print()

    print("**nvidia-smi under passene (snitt)**\n")
    print("| Pass | Oppsett | GPU-belastning (%) | Grafikkminne brukt (MiB, hele kortet) | Effekt (W) |")
    print("|---|---|--:|--:|--:|")
    for p in ("A_rd12_fixed", "A_rd20_fixed", "A_rd32_fixed", "B_rd12_fixed", "B_rd20_fixed", "C_rd20_fly"):
        for c in configs:
            rs = [r for r in G(p, c) if r.get("smi")]
            if not rs:
                continue
            key[f"{p}_{c}_vram"] = med(rs, lambda r: r["smi"]["mem"])
            print(f'| {p} | {NAME[c]} | {n(med(rs, lambda r: r["smi"]["util"]), 0)} | {n(med(rs, lambda r: r["smi"]["mem"]), 0)} | {n(med(rs, lambda r: r["smi"]["watt"]), 0)} |')
    print()

    stats = {}
    for sc, rd in scenes:
        for c in configs:
            rs = G(f"{sc}_rd{rd}_fixed", c)
            if rs:
                stats[(sc, rd, c)] = (med(rs, "clientChunks"), med(rs, "clientSections"), med(rs, "renderedSections"))
                key[f"{sc}{rd}_{c}_sections"] = med(rs, "clientSections")
                key[f"{sc}{rd}_{c}_rendered"] = med(rs, "renderedSections")
    print("**Scenestørrelse**\n")
    print("| Scene | RD | Oppsett | Chunker hos klienten | Seksjoner med innhold | Seksjoner tegnet (F3-tallet) |")
    print("|---|--:|---|--:|--:|--:|")
    for (sc, rd, c), v in stats.items():
        print(f"| {sc} | {rd} | {NAME[c]} | {n(v[0], 0)} | {n(v[1], 0)} | {n(v[2], 0)} |")

    if "--json" in sys.argv:
        json.dump({k: v for k, v in key.items() if v is not None}, open(os.path.join(OUT, "key.json"), "w"), indent=1)


if __name__ == "__main__":
    main()
