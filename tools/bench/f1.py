#!/usr/bin/env python3
"""Chloride phase 1B: Norwegian markdown tables from out/results-*.jsonl (vanilla / chloride / sodium, clean passes only).

  f1.py            all tables
  f1.py --raw      every pass of every run (foreign load, median fps) to judge noise
  f1.py --json     key numbers as JSON
"""
import csv, glob, json, os, re, statistics as st, sys, time, zipfile
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
MAXF = float(os.environ.get("MAXF", "7.5"))
CONFIGS = ["vanilla", "chloride", "sodium"]
NAME = {"vanilla": "Vanilje", "chloride": "Chloride F1", "sodium": "Sodium", "chloride-nocull": "Chloride uten flate-culling",
        "chloride-nomesh": "Chloride uten egen mesher", "chloride-nogpu": "Chloride uten gpu-modul", "chloride-nograss": "Chloride uten Better Grass"}
SCENES = [("A", 12), ("A", 20), ("A", 32), ("B", 12), ("B", 20)]
SNAME = {"A": "A – tett skog", "B": "B – blokkby og væsker", "C": "C – flyging"}


def n(v, d=1):
    if v is None:
        return "–"
    return f"{v:,.{d}f}".replace(",", " ").replace(".", ",")


def load(pattern="results-*.jsonl"):
    rows = []
    for f in sorted(glob.glob(os.path.join(OUT, pattern))):
        for line in open(f):
            if line.strip():
                rows.append(json.loads(line))
    return rows


def clean_groups(rows):
    # a pass that was disturbed is measured again inside the same run: keep the least disturbed try of each (config, run, pass)
    best = {}
    for r in rows:
        k = (r["config"], r["run"], r["pass"])
        if k not in best or r.get("foreignCores", 0) < best[k].get("foreignCores", 0):
            best[k] = r
    allby = defaultdict(list)
    for r in best.values():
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
    vals = [key(r) if callable(key) else r.get(key) for r in rs or []]
    vals = [v for v in vals if v is not None]
    return st.median(vals) if vals else None


def cpu_ms(r):
    s = r["segMeanMs"]
    return s["tick"] + s["pre"] + s["render"] + s["submit"] + s["post"]


def thr(r, pick):
    cpu = alloc = 0
    for name, (ms, mb, _n) in r["threads"].items():
        if pick(name):
            cpu += ms
            alloc += mb
    return cpu, alloc


WORKERS = lambda nm: nm.startswith(("Worker-Main", "Chunk Render Task Executor", "Sodium", "Chloride"))
RENDER = lambda nm: nm == "Render thread"


def ratio(a, b):
    return None if a is None or b is None or b == 0 else a / b


def closed(v, c, s):
    """Share of the vanilla→Sodium gap (in ms) that Chloride has closed."""
    if None in (v, c, s) or abs(v - s) < 1e-9:
        return None
    return (v - c) / (v - s) * 100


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


PROF_NODES = [
    ("Hele framen", "frame"),
    ("`extract`", "frame/extract"),
    ("– `sectionUpdates`", "frame/extract/level/sectionUpdates"),
    ("`render`", "frame/render"),
    ("– `level`", "frame/render/world/level"),
    ("– – **`setupFrameGraph`**", "frame/render/world/level/setupFrameGraph"),
    ("– – `executeFrameGraph`", "frame/render/world/level/executeFrameGraph"),
    ("– – – `solidTerrain`", "frame/render/world/level/executeFrameGraph/main/solidTerrain"),
    ("– – – `translucentTerrain`", "frame/render/world/level/executeFrameGraph/main/translucentTerrain"),
    ("– – `compileSections`", "frame/render/world/level/compileSections"),
    ("– – `uploadTerrainBuffers`", "frame/render/world/level/uploadTerrainBuffers"),
    ("– `gui`", "frame/render/gui"),
    ("`submit`", "frame/submit"),
]


def prof_parse(text):
    span = float(re.search(r"Time span: (\d+) ms", text).group(1))
    frames = float(re.search(r"Tick span: (\d+) ticks", text).group(1))
    out, stack = {}, []
    for line in text.splitlines():
        m = re.match(r"\[(\d+)\] ([| ]*)([^(]+)\((\d+)/(\d+)\) - ([\d.]+)%/([\d.]+)%", line)
        if not m:
            continue
        depth = int(m.group(1))
        stack = stack[:depth] + [m.group(3).strip()]
        out["/".join(stack)] = float(m.group(7)) / 100 * span / frames
    out["_frames"], out["_span"] = frames, span
    return out


def profiles(rows):
    res = defaultdict(list)
    passes = defaultdict(list)
    for r in rows:
        if r["pass"].endswith("_profile"):
            passes[(r["config"], r["run"])].append(r)
    for d in sorted(glob.glob(os.path.join(OUT, "prof", "*"))):
        cr = os.path.basename(d)
        m = re.match(r"(.+)-([a-z]+\d+)$", cr)
        if not m:
            continue
        ps = passes.get((m.group(1), m.group(2)), [])
        for z in sorted(glob.glob(os.path.join(d, "*.zip"))):
            stamp = os.path.basename(z)[:19]
            try:
                t = time.mktime(time.strptime(stamp, "%Y-%m-%d_%H_%M_%S")) * 1000
            except ValueError:
                continue
            best = min(ps, key=lambda r: abs(r["wallEndMs"] - t), default=None)
            if best is None or abs(best["wallEndMs"] - t) > 8000 or best.get("foreignCores", 0) > MAXF:
                continue
            try:
                text = zipfile.ZipFile(z).read("client/profiling.txt").decode()
            except Exception:
                continue
            res[(m.group(1), best["pass"][:-len("_profile")])].append(prof_parse(text))
    return res


def main():
    rows = load()
    present = [c for c in CONFIGS if any(r["config"] == c for r in rows)]
    variants = sorted({r["config"] for r in rows} - set(CONFIGS))
    if "--raw" in sys.argv:
        for r in sorted(rows, key=lambda r: (r["pass"], r["config"], r["run"])):
            print(f'{r["pass"]:18} {r["config"]:16} {r["run"]:4} try={r.get("try", 1):.0f} foreign={r.get("foreignCores", 0):5.2f} fps={r.get("medianFps", 0):8.1f} '
                  f'low1={r.get("low1Fps", 0):7.1f} p99={r.get("p99Ms", 0):6.3f} max={r.get("maxMs", 0):6.1f} cmp={r.get("cmpCalls", 0):6.0f}')
        return
    by, dropped, total = clean_groups(rows)
    G = lambda p, c: by.get((p, c), [])
    key = {}

    def frame_table(suffix, title):
        print(f"\n**{title}**\n")
        print("| Scene | RD | Oppsett | Rene kjøringer | Median FPS | 1 % lav FPS | Median (ms) | p99 (ms) | Spenn median FPS | F ÷ vanilje | p99 ÷ vanilje |")
        print("|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|")
        for sc, rd in SCENES:
            p = f"{sc}_rd{rd}{suffix}"
            v = G(p, "vanilla")
            for c in present + variants:
                rs = G(p, c)
                if not rs:
                    continue
                fps = [r["medianFps"] for r in rs]
                print(f'| {sc} | {rd} | {NAME.get(c, c)} | {len(rs)} | {n(med(rs, "medianFps"), 0)} | {n(med(rs, "low1Fps"), 0)} | {n(med(rs, "medianMs"), 3)} | '
                      f'{n(med(rs, "p99Ms"), 2)} | {n(min(fps), 0)}–{n(max(fps), 0)} | {n(ratio(med(rs, "medianMs"), med(v, "medianMs")), 3)} | '
                      f'{n(ratio(med(rs, "p99Ms"), med(v, "p99Ms")), 2)} |')
                key[f"{p}_{c}_ms"] = med(rs, "medianMs")
                key[f"{p}_{c}_p99"] = med(rs, "p99Ms")
                key[f"{p}_{c}_fps"] = med(rs, "medianFps")
                key[f"{p}_{c}_low1"] = med(rs, "low1Fps")

    print(f"<!-- {total} pass, {dropped} forkastet (fremmed last > {MAXF} kjerner); kjøringer: "
          + ", ".join(f"{c}: {len({r['run'] for r in rows if r['config'] == c})}" for c in present + variants) + " -->")
    frame_table("_fixed", "Kamera i ro (`_fixed`, 12 s)")
    frame_table("_pan", "Rolig panorering (`_pan`, 20°/s, 18 s)")

    print("\n**Gapet til Sodium (median frametid, ms) – hvor mye er tettet?**\n")
    print("| Scene | RD | Pass | Vanilje | Chloride F1 | Sodium | Chloride ÷ vanilje | Chloride ÷ Sodium | Andel av gapet tettet |")
    print("|---|--:|---|--:|--:|--:|--:|--:|--:|")
    for sc, rd in SCENES:
        for suf, nm in (("_fixed", "i ro"), ("_pan", "panorering")):
            p = f"{sc}_rd{rd}{suf}"
            v, c, s = (med(G(p, x), "medianMs") for x in ("vanilla", "chloride", "sodium"))
            if v is None and c is None:
                continue
            print(f"| {sc} | {rd} | {nm} | {n(v, 3)} | {n(c, 3)} | {n(s, 3)} | {n(ratio(c, v), 3)} | {n(ratio(c, s), 3)} | {n(closed(v, c, s), 0)} % |")
            key[f"{p}_closed"] = closed(v, c, s)

    # ---- CPU vs GPU (sync pass)
    print("\n**CPU mot GPU per frame (`_sync`: rendertråden venter på GPU-en etter hver frame)**\n")
    print("| Scene | RD | Oppsett | Rene | Rendertråd CPU (ms) | GPU-vent (ms) | Frame i serie (ms) | CPU ÷ vanilje | GPU ÷ vanilje | Tegneforberedelse (ms, målekrok) |")
    print("|---|--:|---|--:|--:|--:|--:|--:|--:|--:|")
    for sc, rd in SCENES:
        p = f"{sc}_rd{rd}_sync"
        v = G(p, "vanilla")
        for c in present + variants:
            rs = G(p, c)
            if not rs:
                continue
            gpu = lambda r: r["segMeanMs"]["gpuWait"]
            prep = lambda r: r["prepMs"] / r["frames"] if r.get("prepCalls") else None
            print(f'| {sc} | {rd} | {NAME.get(c, c)} | {len(rs)} | {n(med(rs, cpu_ms), 3)} | {n(med(rs, gpu), 3)} | {n(med(rs, "medianMs"), 3)} | '
                  f'{n(ratio(med(rs, cpu_ms), med(v, cpu_ms)), 2)} | {n(ratio(med(rs, gpu), med(v, gpu)), 2)} | {n(med(rs, prep), 4)} |')
            key[f"{p}_{c}_cpu"] = med(rs, cpu_ms)
            key[f"{p}_{c}_gpu"] = med(rs, gpu)

    # ---- render thread: prepare, allocation
    print("\n**Rendertråden: tegneforberedelse og søppel**\n")
    print("| Pass | Oppsett | Rene | Forberedelse per frame (ms, målekrok) | Største enkeltkall (ms) | Allokert per frame (kB) | Allokering (MB/s) | GC (antall / ms) | Rendertråd-kjerner | Arbeidstråd-kjerner |")
    print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|")
    for sc, rd in SCENES:
        for suf in ("_fixed", "_pan"):
            p = f"{sc}_rd{rd}{suf}"
            for c in present + variants:
                rs = G(p, c)
                if not rs:
                    continue
                prep = lambda r: r["prepMs"] / r["frames"] if r.get("prepCalls") else None
                akb = lambda r: thr(r, RENDER)[1] * 1024 / max(1, r["frames"])
                amb = lambda r: thr(r, RENDER)[1] / r["seconds"]
                rc = lambda r: thr(r, RENDER)[0] / 1000 / r["seconds"]
                wc = lambda r: thr(r, WORKERS)[0] / 1000 / r["seconds"]
                print(f'| {p} | {NAME.get(c, c)} | {len(rs)} | {n(med(rs, prep), 4)} | {n(med(rs, "prepMaxMs"), 2)} | {n(med(rs, akb), 0)} | {n(med(rs, amb), 0)} | '
                      f'{n(med(rs, "gcCount"), 0)} / {n(med(rs, "gcMs"), 0)} | {n(med(rs, rc), 2)} | {n(med(rs, wc), 2)} |')
                key[f"{p}_{c}_prep"] = med(rs, prep)
                key[f"{p}_{c}_allockb"] = med(rs, akb)

    # ---- profiler nodes
    prof = profiles(rows)
    if prof:
        cols = [(c, f"{sc}_rd{rd}") for sc, rd in SCENES for c in present if prof.get((c, f"{sc}_rd{rd}"))]
        print("\n**Rendertråden etter profilnode (ms per frame, vaniljens profiler, rene `_profile`-pass)**\n")
        print("| Profilnode | " + " | ".join(f"{NAME[c]} {s.replace('_rd', ' RD ')}" for c, s in cols) + " |")
        print("|---|" + "--:|" * len(cols))
        for label, path in PROF_NODES:
            cells = []
            for c, s in cols:
                vals = [x.get(path) for x in prof[(c, s)] if x.get(path) is not None]
                cells.append(n(st.median(vals), 3) if vals else "–")
                if vals and path.endswith("setupFrameGraph"):
                    key[f"{s}_{c}_setupFrameGraph"] = st.median(vals)
            print(f"| {label} | " + " | ".join(cells) + " |")
        print("| (antall profilpass) | " + " | ".join(str(len(prof[k])) for k in cols) + " |")

    # ---- flight
    print("\n**Scene C – flyging inn i nye chunker (45 s, 30 blokker/s)**\n")
    print("| RD | Oppsett | Rene | Median FPS | 1 % lav FPS | 0,1 % lav FPS | Median (ms) | p99 (ms) | Største frame (ms) | > 16,7 ms | > 33 ms | JVM-kjerner | GC (antall / ms) | p99 ÷ vanilje | 1 %-lav ÷ vanilje |")
    print("|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
    for rd in (12, 20):
        p = f"C_rd{rd}_fly"
        v = G(p, "vanilla")
        for c in present + variants:
            rs = G(p, c)
            if not rs:
                continue
            print(f'| {rd} | {NAME.get(c, c)} | {len(rs)} | {n(med(rs, "medianFps"), 0)} | {n(med(rs, "low1Fps"), 0)} | {n(med(rs, "low01Fps"), 0)} | {n(med(rs, "medianMs"), 3)} | '
                  f'{n(med(rs, "p99Ms"), 2)} | {n(med(rs, "maxMs"), 1)} | {n(med(rs, "over16ms"), 0)} | {n(med(rs, "over33ms"), 0)} | {n(med(rs, "jvmCores"), 2)} | '
                  f'{n(med(rs, "gcCount"), 0)} / {n(med(rs, "gcMs"), 0)} | {n(ratio(med(rs, "p99Ms"), med(v, "p99Ms")), 2)} | {n(ratio(med(rs, "low1Fps"), med(v, "low1Fps")), 2)} |')
            for k2 in ("medianFps", "low1Fps", "low01Fps", "medianMs", "p99Ms", "maxMs", "over16ms", "over33ms"):
                key[f"{p}_{c}_{k2}"] = med(rs, k2)
    print("\n**De tregeste 1 % av framene under flyging (ms, snitt)**\n")
    print("| RD | Oppsett | Hele framen | Tick | Uthenting | Tegning (opptak) | Innsending + GPU-kø | Resten | derav chunk-opplasting | Forberedelse snitt (ms) | Forberedelse maks (ms) | Opplasting maks (ms) |")
    print("|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
    for rd in (12, 20):
        p = f"C_rd{rd}_fly"
        for c in present + variants:
            rs = G(p, c)
            if not rs:
                continue
            w = lambda k: (lambda r: r["segWorst1pctMs"][k])
            sub = lambda r: r["segWorst1pctMs"]["submit"] + r["segWorst1pctMs"]["gpuWait"]
            prep = lambda r: r["prepMs"] / r["frames"] if r.get("prepCalls") else None
            print(f'| {rd} | {NAME.get(c, c)} | {n(med(rs, "worst1pctMeanMs"), 2)} | {n(med(rs, w("tick")), 2)} | {n(med(rs, w("pre")), 2)} | {n(med(rs, w("render")), 2)} | '
                  f'{n(med(rs, sub), 2)} | {n(med(rs, w("post")), 2)} | {n(med(rs, w("upload")), 2)} | {n(med(rs, prep), 4)} | {n(med(rs, "prepMaxMs"), 2)} | {n(med(rs, "uploadMaxMs"), 2)} |')

    # ---- meshing
    print("\n**Chunk-meshing (samme målekrok rundt `SectionCompiler.compile` for vanilje og Chloride)**\n")
    print("| Pass | Oppsett | Rene | Seksjoner bygd | Veggtid per seksjon: snitt / median / p90 / p99 / maks (ms) | CPU-ms per seksjon | Allokert per seksjon (kB) | Vertexdata (MB) | Arbeidstråder CPU-s | Til ro etter F3+A (ms) | Rendertråd alloc (MB/s) | Arbeidstråder alloc (MB/s) |")
    print("|---|---|--:|--:|---|--:|--:|--:|--:|--:|--:|--:|")
    mesh_passes = [f"{sc}_rd{rd}{suf}" for sc, rd in SCENES for suf in ("_reload", "_turn")] + ["C_rd12_fly", "C_rd20_fly"]
    for p in mesh_passes:
        for c in present + variants:
            rs = G(p, c)
            if not rs:
                continue
            calls = med(rs, "cmpCalls")
            has = calls and calls > 0
            cpu = lambda r: r["cmpCpuMs"] / r["cmpCalls"] if r.get("cmpCalls") else None
            alk = lambda r: r["cmpAllocMb"] * 1024 / r["cmpCalls"] if r.get("cmpCalls") else None
            wcpu = lambda r: thr(r, WORKERS)[0] / 1000
            walloc = lambda r: thr(r, WORKERS)[1] / r["seconds"]
            ralloc = lambda r: thr(r, RENDER)[1] / r["seconds"]
            dist = (f'{n(med(rs, "meshMeanMs"), 2)} / {n(med(rs, "meshMedianMs"), 2)} / {n(med(rs, "meshP90Ms"), 2)} / {n(med(rs, "meshP99Ms"), 2)} / {n(med(rs, "meshMaxMs"), 0)}'
                    if has else "–")
            print(f'| {p} | {NAME.get(c, c)} | {len(rs)} | {n(calls, 0) if has else "ukjent"} | {dist} | {n(med(rs, cpu), 2)} | {n(med(rs, alk), 0)} | {n(med(rs, "meshVertexMb"), 1)} | '
                  f'{n(med(rs, wcpu), 2)} | {n(med(rs, "reloadBusyMs"), 0) if p.endswith("_reload") else "–"} | {n(med(rs, ralloc), 0)} | {n(med(rs, walloc), 0)} |')
            key[f"{p}_{c}_cpuPerSection"] = med(rs, cpu)
            key[f"{p}_{c}_allocKb"] = med(rs, alk)
            key[f"{p}_{c}_workerCpuS"] = med(rs, wcpu)
            key[f"{p}_{c}_busyMs"] = med(rs, "reloadBusyMs")
            key[f"{p}_{c}_vertexMb"] = med(rs, "meshVertexMb")
            key[f"{p}_{c}_sections"] = calls

    # ---- chloride counters
    chl_cfgs = [c for c in present + variants if c.startswith("chloride")]
    if chl_cfgs:
        print("\n**Chlorides egne tellere (per frame der ikke annet står)**\n")
        print("| Pass | Oppsett | Rene | Seksjoner tegnet | Indirekte kommandoer | Quads tegnet | Quads cullet | Andel cullet | Plan-ombygginger per 1000 frames | `gpu.plan` median / p99 (µs) | Synlige (graf) | Tåke-cullet | Mesh: reserveblokker (%) | Sprites tegnet / totalt per tick |")
        print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
        for p in [f"{sc}_rd{rd}{suf}" for sc, rd in SCENES for suf in ("_fixed", "_pan")] + ["C_rd12_fly", "C_rd20_fly"]:
            for c in chl_cfgs:
                rs = [r for r in G(p, c) if r.get("chl")]
                if not rs:
                    continue
                pf = lambda k: (lambda r: r["chl"].get(k, 0) / max(1, r["chl"].get("gpu.plan.nanos.count", r["frames"]) or r["frames"]))
                fr = lambda r: max(1, r["frames"])
                per = lambda k: (lambda r: r["chl"].get(k, 0) / fr(r))
                share = lambda r: (r["chl"].get("gpu.culled.quads", 0) / max(1, r["chl"].get("gpu.culled.quads", 0) + r["chl"].get("gpu.draw.quads", 0)) * 100)
                reb = lambda r: r["chl"].get("gpu.plan.rebuilds", 0) / fr(r) * 1000
                fb = lambda r: (r["chl"].get("mesh.fallback.blocks", 0) / r["chl"]["mesh.blocks"] * 100) if r["chl"].get("mesh.blocks") else None
                ticks = lambda r: max(1.0, r["seconds"] * 20)
                spr = lambda r: f'{r["chl"].get("anim.sprites.drawn", 0) / ticks(r):.1f} / {r["chl"].get("anim.sprites.total", 0) / ticks(r):.1f}'
                r0 = rs[len(rs) // 2]
                print(f'| {p} | {NAME.get(c, c)} | {len(rs)} | {n(med(rs, per("gpu.draw.sections")), 0)} | {n(med(rs, per("gpu.draw.commands")), 0)} | {n(med(rs, per("gpu.draw.quads")), 0)} | '
                      f'{n(med(rs, per("gpu.culled.quads")), 0)} | {n(med(rs, share), 1)} % | {n(med(rs, reb), 1)} | '
                      f'{n(med(rs, lambda r: r["chl"].get("gpu.plan.nanos.median", 0) / 1000), 1)} / {n(med(rs, lambda r: r["chl"].get("gpu.plan.nanos.p99", 0) / 1000), 0)} | '
                      f'{n(med(rs, per("graph.visible")), 0)} | {n(med(rs, per("graph.fogculled")), 0)} | {n(med(rs, fb), 2)} | {spr(r0)} |')
                key[f"{p}_{c}_culledShare"] = med(rs, share)

    # ---- nvidia-smi
    logs = {}
    print("\n**nvidia-smi under passene (snitt)**\n")
    print("| Pass | Oppsett | GPU-belastning (%) | Grafikkminne (MiB, hele kortet) | Effekt (W) |")
    print("|---|---|--:|--:|--:|")
    for p in [f"{sc}_rd{rd}_fixed" for sc, rd in SCENES] + ["C_rd12_fly", "C_rd20_fly"]:
        for c in present:
            vals = []
            for r in G(p, c):
                k2 = (c, r["run"])
                if k2 not in logs:
                    logs[k2] = gpu_log(*k2)
                w = [x for x in logs[k2] if r["wallStartMs"] + 500 <= x[0] <= r["wallEndMs"]]
                if w:
                    vals.append([st.mean(x[i] for x in w) for i in (1, 3, 4)])
            if vals:
                print(f"| {p} | {NAME[c]} | {n(st.median(v[0] for v in vals), 0)} | {n(st.median(v[1] for v in vals), 0)} | {n(st.median(v[2] for v in vals), 0)} |")
                key[f"{p}_{c}_vramMiB"] = st.median(v[1] for v in vals)

    # ---- scene sizes
    print("\n**Scenestørrelse**\n")
    print("| Scene | RD | Oppsett | Chunker hos klienten | Seksjoner med innhold | Seksjoner tegnet (F3-tallet) |")
    print("|---|--:|---|--:|--:|--:|")
    for sc, rd in SCENES:
        for c in present:
            rs = G(f"{sc}_rd{rd}_fixed", c)
            if rs:
                print(f'| {sc} | {rd} | {NAME[c]} | {n(med(rs, "clientChunks"), 0)} | {n(med(rs, "clientSections"), 0)} | {n(med(rs, "renderedSections"), 0)} |')
    if "--json" in sys.argv:
        json.dump({k: v for k, v in key.items() if v is not None}, open(os.path.join(OUT, "key.json"), "w"), indent=1)


if __name__ == "__main__":
    main()
