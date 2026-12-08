#!/usr/bin/env python3
"""Chloride phase 2B: Norwegian markdown tables from out/results-*.jsonl (vanilla / chloride F1 / chloride F2 / sodium + variants).

  f2.py            all tables
  f2.py --raw      every pass of every run (foreign load, median fps) to judge noise
  f2.py --json     key numbers as JSON (out/key.json)
Phase 1's own result files (/tmp/chloride-f1-bench/out, the numbers of doc 04) are read for the phase 1 -> phase 2 table.
"""
import csv, datetime, glob, gzip, json, os, re, statistics as st, sys, time, zipfile
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.environ.get("OUT", os.path.join(HERE, "out"))
F1OUT = "/tmp/chloride-f1-bench/out"
MAXF = float(os.environ.get("MAXF", "4.0"))
CONFIGS = ["vanilla", "chloride-f1", "chloride-f2", "chloride", "sodium"]
NAME = {"vanilla": "Vanilje", "chloride": "Chloride F2.5", "chloride-f1": "Chloride F1 (samme økt)", "chloride-f2": "Chloride F2 (samme økt)", "sodium": "Sodium",
        "chloride-stack": "Chloride F2.5 + AI-stakk", "chloride-stack-zgc": "Chloride F2.5 + AI-stakk, ZGC", "chloride-zgc": "Chloride F2.5, ZGC", "sodium-zgc": "Sodium, ZGC",
        "chloride-stack-g1p": "Chloride F2.5 + AI-stakk, G1 pausemål 20 ms", "chloride-g1p": "Chloride F2.5, G1 pausemål 20 ms", "sodium-g1p": "Sodium, G1 pausemål 20 ms", "sodium-stack": "Sodium + AI-stakk", "vanilla-stack": "Vanilje + AI-stakk",
        "chloride-nobudget": "Chloride F2.5 uten opplastingsbudsjett", "chloride-noincr": "Chloride F2.5 uten inkrementell plan",
        "chloride-noqueue": "Chloride F2.5 uten egen byggekø", "chloride-noguard": "Chloride F2.5 uten vernesone rundt synsfeltet", "chloride-smooth": "Chloride F2.5 med Smooth FPS",
        "chloride-nocull": "Chloride F2.5 uten flate-culling", "chloride-nograss": "Chloride F2.5 uten Better Grass",
        "chloride-nogpu": "Chloride F2.5 uten gpu-modul", "chloride-nomesh": "Chloride F2.5 uten egen mesher"}
VORDER = ["chloride-stack", "sodium-stack", "vanilla-stack", "chloride-zgc", "chloride-stack-zgc", "sodium-zgc", "chloride-g1p", "chloride-stack-g1p", "sodium-g1p", "chloride-smooth", "chloride-nobudget", "chloride-noincr", "chloride-noqueue", "chloride-noguard"]
SCENES = [("A", 12), ("A", 20), ("A", 32), ("B", 12), ("B", 20)]


def n(v, d=1):
    if v is None:
        return "–"
    return f"{v:,.{d}f}".replace(",", " ").replace(".", ",")


def load(out=OUT, pattern="results-*.jsonl"):
    rows = []
    for f in sorted(glob.glob(os.path.join(out, pattern))):
        for line in open(f):
            if line.strip():
                r = json.loads(line)
                if "pass" in r:
                    rows.append(r)
    return rows


def clean_groups(rows, maxf=MAXF):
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
        by[k] = sorted([r for r in rs if r.get("foreignCores", 0) <= maxf], key=lambda r: r["run"])
        total += len(rs)
        dropped += len(rs) - len(by[k])
    return by, dropped, total, list(best.values())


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
SERVER = lambda nm: nm == "Server thread"
ALL = lambda nm: True


def ratio(a, b):
    return None if a is None or b is None or b == 0 else a / b


def closed(v, c, s):
    """Share of the vanilla->Sodium gap that Chloride has closed."""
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


_gc = {}


def gc_pauses(r):
    """GC pauses (ms) inside the pass, from the run's -Xlog:gc file."""
    k = (r["config"], r["run"])
    if k not in _gc:
        ev = []
        f = os.path.join(OUT, f"gc-{k[0]}-{k[1]}.log")
        if os.path.exists(f):
            for line in open(f, errors="replace"):
                m = re.match(r"\[(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d+)([+-]\d{4})\].*\bPause\b(.*?)\s([\d.,]+)ms\s*$", line)
                if m:
                    t = datetime.datetime.strptime(m.group(1) + m.group(2), "%Y-%m-%dT%H:%M:%S.%f%z").timestamp() * 1000
                    ev.append((t, float(m.group(4).replace(",", ".")), m.group(3).strip()))
        _gc[k] = ev
    return [(ms, what) for t, ms, what in _gc[k] if r["wallStartMs"] <= t <= r["wallEndMs"] + 50]


PROF_NODES = [
    ("Hele framen", "frame"),
    ("`extract`", "frame/extract"),
    ("– `sectionUpdates`", "frame/extract/level/sectionUpdates"),
    ("– `blockEntities`", "frame/extract/level/blockEntities"),
    ("– `applyFrustum`", "frame/extract/level/applyFrustum"),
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


def frames_csv(r):
    for ext, op in ((".csv.gz", lambda p: gzip.open(p, "rt")), (".csv", open)):
        p = os.path.join(OUT, "frames", f'{r["config"]}-{r["run"]}-{r["pass"]}{ext}')
        if os.path.exists(p):
            return [{k: float(v) for k, v in x.items()} for x in csv.DictReader(op(p))]
    return None


def main():
    rows = load()
    present = [c for c in CONFIGS if any(r["config"] == c for r in rows)]
    variants = [c for c in VORDER if any(r["config"] == c for r in rows)]
    variants += sorted({r["config"] for r in rows} - set(CONFIGS) - set(variants))
    if "--raw" in sys.argv:
        for r in sorted(rows, key=lambda r: (r["pass"], r["config"], r["run"])):
            print(f'{r["pass"]:18} {r["config"]:18} {r["run"]:4} try={r.get("try", 1):.0f} foreign={r.get("foreignCores", 0):5.2f} fps={r.get("medianFps", 0):8.1f} '
                  f'low1={r.get("low1Fps", 0):7.1f} p99={r.get("p99Ms", 0):6.3f} max={r.get("maxMs", 0):6.1f} o33={r.get("over33ms", 0):3.0f} cmp={r.get("cmpCalls", 0):6.0f}')
        return
    by, dropped, total, every = clean_groups(rows)
    G = lambda p, c: by.get((p, c), [])
    key = {}
    fo = lambda rs: n(med(rs, "foreignCores"), 1)

    def frame_table(suffix, title):
        print(f"\n**{title}**\n")
        print("| Scene | RD | Oppsett | Rene kjøringer | Fremmed last (kjerner) | Median FPS | 1 % lav FPS | Median (ms) | p99 (ms) | Spenn median FPS | F ÷ vanilje | F ÷ Sodium | p99 ÷ vanilje | p99 ÷ Sodium |")
        print("|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
        for sc, rd in SCENES:
            p = f"{sc}_rd{rd}{suffix}"
            v, s = G(p, "vanilla"), G(p, "sodium")
            for c in present + variants:
                rs = G(p, c)
                if not rs:
                    continue
                fps = [r["medianFps"] for r in rs]
                print(f'| {sc} | {rd} | {NAME.get(c, c)} | {len(rs)} | {fo(rs)} | {n(med(rs, "medianFps"), 0)} | {n(med(rs, "low1Fps"), 0)} | {n(med(rs, "medianMs"), 3)} | '
                      f'{n(med(rs, "p99Ms"), 2)} | {n(min(fps), 0)}–{n(max(fps), 0)} | {n(ratio(med(rs, "medianMs"), med(v, "medianMs")), 3)} | {n(ratio(med(rs, "medianMs"), med(s, "medianMs")), 3)} | '
                      f'{n(ratio(med(rs, "p99Ms"), med(v, "p99Ms")), 2)} | {n(ratio(med(rs, "p99Ms"), med(s, "p99Ms")), 2)} |')
                for k2, f in (("ms", "medianMs"), ("p99", "p99Ms"), ("fps", "medianFps"), ("low1", "low1Fps")):
                    key[f"{p}_{c}_{k2}"] = med(rs, f)
                key[f"{p}_{c}_n"] = len(rs)

    print(f"<!-- {total} pass, {dropped} forkastet (fremmed last > {MAXF} kjerner); kjøringer: "
          + ", ".join(f"{c}: {len({r['run'] for r in rows if r['config'] == c})}" for c in present + variants) + " -->")
    frame_table("_fixed", "Kamera i ro (`_fixed`, 12 s)")
    frame_table("_pan", "Rolig panorering (`_pan`, 20°/s, 18 s)")

    print("\n**Kortversjon (median FPS / 1 %-lav FPS / median frametid ms / p99 ms)**\n")
    print("| Scene | RD | Pass | Vanilje | Chloride Fase 1 (samme økt) | Chloride Fase 2 | Sodium 0.9.3-beta.1 | F2 ÷ vanilje (frametid) | F2 ÷ F1 (frametid) | F2 ÷ Sodium (frametid) | F2 ÷ Sodium (p99) | Andel av Sodium-gapet tettet |")
    print("|---|--:|---|---|---|---|---|--:|--:|--:|--:|--:|")
    cellf = lambda rs: "–" if not rs else f'{n(med(rs, "medianFps"), 0)} / {n(med(rs, "low1Fps"), 0)} / {n(med(rs, "medianMs"), 3)} / {n(med(rs, "p99Ms"), 2)}'
    plist = [(sc, rd, f"{sc}_rd{rd}{suf}", nm) for sc, rd in SCENES for suf, nm in (("_fixed", "i ro"), ("_pan", "panorering"))]
    plist += [("C", 12, "C_rd12_fly", "flyging"), ("C", 20, "C_rd20_fly", "flyging")]
    for sc, rd, p, nm in plist:
        v, f1, c, s = G(p, "vanilla"), G(p, "chloride-f1"), G(p, "chloride"), G(p, "sodium")
        if not c:
            continue
        mm = lambda rs: med(rs, "medianMs")
        print(f'| {sc} | {rd} | {nm} | {cellf(v)} | {cellf(f1)} | **{cellf(c)}** | {cellf(s)} | {n(ratio(mm(c), mm(v)), 2)} | {n(ratio(mm(c), mm(f1)), 2)} | {n(ratio(mm(c), mm(s)), 2)} | '
              f'{n(ratio(med(c, "p99Ms"), med(s, "p99Ms")), 2)} | {n(closed(mm(v), mm(c), mm(s)), 0)} % |')

    print("\n**Hver enkelt kjøring i nøkkelcellene (median FPS / 1 %-lav FPS / p99 ms / fremmed last i kjerner)**\n")
    runs_all = sorted({r["run"] for r in every if r["pass"] in ("A_rd20_fixed", "A_rd20_pan", "B_rd20_fixed", "B_rd20_pan")})
    print("| Pass | Oppsett | " + " | ".join(runs_all) + " |")
    print("|---|---|" + "---|" * len(runs_all))
    for p in ("A_rd20_fixed", "A_rd20_pan", "B_rd20_fixed", "B_rd20_pan"):
        for c in present + variants:
            rr = {r["run"]: r for r in every if r["pass"] == p and r["config"] == c}
            if not rr:
                continue
            cells = []
            for run in runs_all:
                r = rr.get(run)
                cells.append("–" if r is None else f'{n(r["medianFps"], 0)} / {n(r["low1Fps"], 0)} / {n(r["p99Ms"], 2)} / {n(r["foreignCores"], 1)}' + ("" if r["foreignCores"] <= MAXF else " (forkastet)"))
            print(f"| {p} | {NAME.get(c, c)} | " + " | ".join(cells) + " |")

    print("\n**Gapet til Sodium (median frametid, ms)**\n")
    print("| Scene | RD | Pass | Vanilje | Chloride F1 (samme økt) | Chloride F2.5 | Sodium | F2 ÷ vanilje | F2 ÷ F1 | F2 ÷ Sodium | Andel av gapet tettet |")
    print("|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|")
    for sc, rd in SCENES:
        for suf, nm in (("_fixed", "i ro"), ("_pan", "panorering")):
            p = f"{sc}_rd{rd}{suf}"
            v, f1, c, s = (med(G(p, x), "medianMs") for x in ("vanilla", "chloride-f1", "chloride", "sodium"))
            if v is None and c is None:
                continue
            print(f"| {sc} | {rd} | {nm} | {n(v, 3)} | {n(f1, 3)} | {n(c, 3)} | {n(s, 3)} | {n(ratio(c, v), 3)} | {n(ratio(c, f1), 3)} | {n(ratio(c, s), 3)} | {n(closed(v, c, s), 0)} % |")
            key[f"{p}_closed"] = closed(v, c, s)

    # ---- CPU vs GPU (sync pass)
    print("\n**CPU mot GPU per frame (`_sync`: rendertråden venter på GPU-en etter hver frame)**\n")
    print("| Scene | RD | Oppsett | Rene | Fremmed last | Rendertråd CPU (ms) | GPU-vent (ms) | Frame i serie (ms) | CPU ÷ vanilje | CPU ÷ Sodium | GPU ÷ vanilje | GPU ÷ Sodium | Tegneforberedelse (ms, målekrok) |")
    print("|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
    gpu = lambda r: r["segMeanMs"]["gpuWait"]
    prep = lambda r: r["prepMs"] / r["frames"] if r.get("prepCalls") else None
    for sc, rd in SCENES:
        p = f"{sc}_rd{rd}_sync"
        v, s = G(p, "vanilla"), G(p, "sodium")
        for c in present + variants:
            rs = G(p, c)
            if not rs:
                continue
            print(f'| {sc} | {rd} | {NAME.get(c, c)} | {len(rs)} | {fo(rs)} | {n(med(rs, cpu_ms), 3)} | {n(med(rs, gpu), 3)} | {n(med(rs, "medianMs"), 3)} | '
                  f'{n(ratio(med(rs, cpu_ms), med(v, cpu_ms)), 2)} | {n(ratio(med(rs, cpu_ms), med(s, cpu_ms)), 2)} | {n(ratio(med(rs, gpu), med(v, gpu)), 2)} | {n(ratio(med(rs, gpu), med(s, gpu)), 2)} | {n(med(rs, prep), 4)} |')
            key[f"{p}_{c}_cpu"] = med(rs, cpu_ms)
            key[f"{p}_{c}_gpu"] = med(rs, gpu)
            key[f"{p}_{c}_n"] = len(rs)

    print("\n**Rendertrådens CPU delt på segment (`_sync`, snitt per frame, ms)**\n")
    print("| Scene | RD | Oppsett | Kjøringer | Tick | Uthenting (`extract`) | Tegning (opptak) | Innsending | Etterarbeid | Sum CPU | GPU-vent |")
    print("|---|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|")
    for sc, rd in SCENES:
        p = f"{sc}_rd{rd}_sync"
        for c in present + variants:
            rs = G(p, c)
            if not rs:
                continue
            m = lambda k: med(rs, lambda r: r["segMeanMs"][k])
            print(f'| {sc} | {rd} | {NAME.get(c, c)} | {len(rs)} | {n(m("tick"), 3)} | {n(m("pre"), 3)} | {n(m("render"), 3)} | {n(m("submit"), 3)} | {n(m("post"), 3)} | '
                  f'{n(med(rs, cpu_ms), 3)} | {n(m("gpuWait"), 3)} |')
            key[f"{p}_{c}_extract"] = m("pre")
            key[f"{p}_{c}_render"] = m("render")

    # ---- render thread: prepare, allocation
    print("\n**Rendertråden: tegneforberedelse og søppel**\n")
    print("| Pass | Oppsett | Rene | Forberedelse per frame (ms, målekrok) | Største enkeltkall (ms) | Allokert per frame (kB) | Allokering (MB/s) | GC (antall / ms) | Rendertråd-kjerner | Arbeidstråd-kjerner | JVM-kjerner |")
    print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
    for sc, rd in SCENES:
        for suf in ("_fixed", "_pan"):
            p = f"{sc}_rd{rd}{suf}"
            for c in present + variants:
                rs = G(p, c)
                if not rs:
                    continue
                akb = lambda r: thr(r, RENDER)[1] * 1024 / max(1, r["frames"])
                amb = lambda r: thr(r, RENDER)[1] / r["seconds"]
                rc = lambda r: thr(r, RENDER)[0] / 1000 / r["seconds"]
                wc = lambda r: thr(r, WORKERS)[0] / 1000 / r["seconds"]
                print(f'| {p} | {NAME.get(c, c)} | {len(rs)} | {n(med(rs, prep), 4)} | {n(med(rs, "prepMaxMs"), 2)} | {n(med(rs, akb), 0)} | {n(med(rs, amb), 0)} | '
                      f'{n(med(rs, "gcCount"), 0)} / {n(med(rs, "gcMs"), 0)} | {n(med(rs, rc), 2)} | {n(med(rs, wc), 2)} | {n(med(rs, "jvmCores"), 2)} |')
                key[f"{p}_{c}_prep"] = med(rs, prep)
                key[f"{p}_{c}_prepMax"] = med(rs, "prepMaxMs")
                key[f"{p}_{c}_allockb"] = med(rs, akb)
                key[f"{p}_{c}_jvm"] = med(rs, "jvmCores")

    # ---- profiler nodes
    prof = profiles(rows)
    if prof:
        pc = [c for c in present if c != "chloride-f1"] + [c for c in ("chloride-f1",) if c in present]
        for group in ([("A", 12), ("A", 20), ("A", 32)], [("B", 12), ("B", 20)]):
            cols = [(c, f"{sc}_rd{rd}") for sc, rd in group for c in pc if prof.get((c, f"{sc}_rd{rd}"))]
            if not cols:
                continue
            print(f"\n**Rendertråden etter profilnode, scene {group[0][0]} (ms per frame, vaniljens profiler, rene `_profile`-pass)**\n")
            print("| Profilnode | " + " | ".join(f"{NAME[c].replace(' (samme økt)', '')} RD {s.split('_rd')[1]}" for c, s in cols) + " |")
            print("|---|" + "--:|" * len(cols))
            for label, path in PROF_NODES:
                cells = []
                for c, s in cols:
                    vals = [x.get(path) for x in prof[(c, s)] if x.get(path) is not None]
                    cells.append(n(st.median(vals), 3) if vals else "–")
                    if vals:
                        key[f"{s}_{c}_prof_{path.split('/')[-1]}"] = st.median(vals)
                print(f"| {label} | " + " | ".join(cells) + " |")
            print("| (antall profilpass) | " + " | ".join(str(len(prof[k])) for k in cols) + " |")

    # ---- flight
    print("\n**Scene C – flyging inn i nye chunker (45 s, 30 blokker/s)**\n")
    print("| RD | Oppsett | Rene | Fremmed last | Median FPS | 1 % lav FPS | 0,1 % lav FPS | Median (ms) | p99 (ms) | Største frame (ms) | > 16,7 ms | > 33 ms | JVM-kjerner | GC (antall / ms) | p99 ÷ vanilje | 1 %-lav ÷ vanilje | p99 ÷ Sodium | 1 %-lav ÷ Sodium |")
    print("|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
    for rd in (12, 20):
        p = f"C_rd{rd}_fly"
        v, s = G(p, "vanilla"), G(p, "sodium")
        for c in present + variants:
            rs = G(p, c)
            if not rs:
                continue
            print(f'| {rd} | {NAME.get(c, c)} | {len(rs)} | {fo(rs)} | {n(med(rs, "medianFps"), 0)} | {n(med(rs, "low1Fps"), 0)} | {n(med(rs, "low01Fps"), 0)} | {n(med(rs, "medianMs"), 3)} | '
                  f'{n(med(rs, "p99Ms"), 2)} | {n(med(rs, "maxMs"), 1)} | {n(med(rs, "over16ms"), 0)} | {n(med(rs, "over33ms"), 0)} | {n(med(rs, "jvmCores"), 2)} | '
                  f'{n(med(rs, "gcCount"), 0)} / {n(med(rs, "gcMs"), 0)} | {n(ratio(med(rs, "p99Ms"), med(v, "p99Ms")), 2)} | {n(ratio(med(rs, "low1Fps"), med(v, "low1Fps")), 2)} | '
                  f'{n(ratio(med(rs, "p99Ms"), med(s, "p99Ms")), 2)} | {n(ratio(med(rs, "low1Fps"), med(s, "low1Fps")), 2)} |')
            for k2 in ("medianFps", "low1Fps", "low01Fps", "medianMs", "p99Ms", "maxMs", "over16ms", "over33ms", "gcCount", "gcMs", "jvmCores"):
                key[f"{p}_{c}_{k2}"] = med(rs, k2)
            key[f"{p}_{c}_n"] = len(rs)

    print("\n**Hver enkelt flyging**\n")
    print("| RD | Oppsett | Kjøring | Fremmed last (kjerner) | Median FPS | 1 % lav FPS | 0,1 % lav FPS | p99 (ms) | Største frame (ms) | > 16,7 ms | > 33 ms | Tregeste 1 %: hele / uthenting / tegning (ms) | Forberedelse snitt (ms) | Opplasting maks (ms) | Frames med opplasting > 1 ms / > 2 ms | GC (antall / ms) | GC-pauser: største / over 16,7 / over 33 ms | JVM-kjerner |")
    print("|--:|---|---|--:|--:|--:|--:|--:|--:|--:|--:|---|--:|--:|---|--:|---|--:|")
    for rd in (12, 20):
        p = f"C_rd{rd}_fly"
        for c in present + variants:
            for r in sorted([r for r in every if r["pass"] == p and r["config"] == c], key=lambda r: r["run"]):
                w = r["segWorst1pctMs"]
                mark = "" if r["foreignCores"] <= MAXF else " (forkastet)"
                gp = [x[0] for x in gc_pauses(r)]
                gtxt = f'{n(max(gp), 0)} / {sum(1 for x in gp if x > 16.7)} / {sum(1 for x in gp if x > 33.3)}' if gp else "–"
                fc = frames_csv(r)
                utxt = f'{sum(1 for x in fc if x["upload"] > 1.0)} / {sum(1 for x in fc if x["upload"] > 2.0)}' if fc else "–"
                print(f'| {rd} | {NAME.get(c, c)} | {r["run"]}{mark} | {n(r["foreignCores"], 1)} | {n(r["medianFps"], 0)} | {n(r["low1Fps"], 0)} | {n(r["low01Fps"], 0)} | {n(r["p99Ms"], 2)} | {n(r["maxMs"], 0)} | '
                      f'{r["over16ms"]:.0f} | {r["over33ms"]:.0f} | {n(r["worst1pctMeanMs"], 2)} / {n(w["pre"], 2)} / {n(w["render"], 2)} | {n(r.get("prepMs", 0) / r["frames"], 3)} | {n(r.get("uploadMaxMs"), 2)} | {utxt} | '
                      f'{r["gcCount"]:.0f} / {r["gcMs"]:.0f} | {gtxt} | {n(r["jvmCores"], 2)} |')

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
            print(f'| {rd} | {NAME.get(c, c)} | {n(med(rs, "worst1pctMeanMs"), 2)} | {n(med(rs, w("tick")), 2)} | {n(med(rs, w("pre")), 2)} | {n(med(rs, w("render")), 2)} | '
                  f'{n(med(rs, sub), 2)} | {n(med(rs, w("post")), 2)} | {n(med(rs, w("upload")), 2)} | {n(med(rs, prep), 4)} | {n(med(rs, "prepMaxMs"), 2)} | {n(med(rs, "uploadMaxMs"), 2)} |')
            key[f"{p}_{c}_w1"] = med(rs, "worst1pctMeanMs")
            for k2 in ("tick", "pre", "render", "upload"):
                key[f"{p}_{c}_w1_{k2}"] = med(rs, w(k2))
            key[f"{p}_{c}_prep"] = med(rs, prep)
            key[f"{p}_{c}_uploadMax"] = med(rs, "uploadMaxMs")

    print("\n**Tegnesegmentet i de tregeste 1 % av framene (flyging RD 20, fordeling over framene, ms)**\n")
    print("| Oppsett | Kjøringer | Frames i utvalget | Tegning: snitt | median | p90 | p99 | største | Andel der tegning > 2 ms | Andel der tegning > 4 ms | Opplasting i utvalget: snitt / største |")
    print("|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|---|")
    buckets = []
    for c in present + variants:
        rs = G("C_rd20_fly", c)
        sel_all, per_run = [], []
        for r in rs:
            fr = frames_csv(r)
            if not fr:
                continue
            fr.sort(key=lambda x: -x["ms"])
            sel = fr[:max(1, len(fr) // 100)]
            sel_all += sel
            per_run.append((r, fr))
        if not sel_all:
            continue
        d = sorted(x["render"] for x in sel_all)
        q = lambda f: d[min(len(d) - 1, int(f * (len(d) - 1)))]
        print(f'| {NAME.get(c, c)} | {len(per_run)} | {len(d)} | {n(sum(d) / len(d), 2)} | {n(q(0.5), 2)} | {n(q(0.9), 2)} | {n(q(0.99), 2)} | {n(d[-1], 1)} | '
              f'{n(sum(1 for x in d if x > 2) / len(d) * 100, 0)} % | {n(sum(1 for x in d if x > 4) / len(d) * 100, 0)} % | '
              f'{n(sum(x["upload"] for x in sel_all) / len(sel_all), 2)} / {n(max(x["upload"] for x in sel_all), 2)} |')
        key[f"C_rd20_fly_{c}_w1render_median"] = q(0.5)
        key[f"C_rd20_fly_{c}_w1render_p90"] = q(0.9)
        buckets.append((c, min(per_run, key=lambda t: t[0]["foreignCores"])))

    print("\n**Framene fordelt på varighet (den minst forstyrrede flygingen til hvert oppsett, RD 20)**\n")
    print("| Oppsett (kjøring) | Frametid | Andel av framene | Andel av tiden | Tick (ms) | Uthenting (ms) | Tegning (ms) | derav opplasting (ms) |")
    print("|---|---|--:|--:|--:|--:|--:|--:|")
    for c, (r, fr) in buckets:
        tot = sum(x["ms"] for x in fr)
        for lo, hi, lab in ((0, 2, "under 2 ms"), (2, 4, "2–4 ms"), (4, 8, "4–8 ms"), (8, 16.7, "8–16,7 ms"), (16.7, 1e9, "over 16,7 ms")):
            sel = [x for x in fr if lo <= x["ms"] < hi]
            if not sel:
                print(f'| {NAME.get(c, c)} ({r["run"]}) | {lab} | 0 | 0 | – | – | – | – |')
                continue
            m = lambda k: sum(x[k] for x in sel) / len(sel)
            print(f'| {NAME.get(c, c)} ({r["run"]}) | {lab} | {n(len(sel) / len(fr) * 100, 2)} % | {n(sum(x["ms"] for x in sel) / tot * 100, 1)} % | {n(m("tick"), 2)} | {n(m("pre"), 2)} | {n(m("render"), 2)} | {n(m("upload"), 2)} |')

    print("\n**Chlorides egne tidtakere under flyging og panorering**\n")
    print("| Pass | Oppsett | Kjøring | Frames | `graph.update` median / p99 (µs) | Graf: omregninger / inkrementelle (andel av framene) | Nye versjoner av settet (andel) | `gpu.plan` median / p99 (µs) | Plan: fulle ombygginger / lappinger per 1000 frames | Lapping median / p99 (µs) | Ombygging median / p99 (µs) | Opplasting: `gpu.upload` median / p99 (µs) | `gpu.upload.maxMicros` (ms, hittil i kjøringen) | Utsatte seksjoner (`gpu.upload.deferred`) | `mesh.queue` median / p99 (µs) | Kø: planlagt / utsatt / synkront |")
    print("|---|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|---|")
    for p in ("A_rd20_pan", "A_rd32_pan", "B_rd20_pan", "C_rd12_fly", "C_rd20_fly", "C_rd20_flyprof"):
        for c in [x for x in present + variants if x.startswith("chloride")]:
            for r in G(p, c):
                ch = r.get("chl") or {}
                g = lambda k: ch.get(k, 0)
                f = max(1, r["frames"])
                us = lambda k: f'{g(k + ".median") / 1000:.1f} / {g(k + ".p99") / 1000:.0f}' if (k + ".median") in ch else "–"
                print(f'| {p} | {NAME.get(c, c)} | {r["run"]} | {r["frames"]:.0f} | {us("graph.update.nanos")} | {g("graph.recomputes") / f * 100:.0f} % / {g("graph.incremental") / f * 100:.0f} % | '
                      f'{g("graph.versions") / f * 100:.0f} % | {us("gpu.plan.nanos")} | {g("gpu.plan.rebuilds") / f * 1000:.1f} / {g("gpu.plan.patches") / f * 1000:.0f} | {us("gpu.plan.patch.nanos")} | '
                      f'{us("gpu.plan.rebuild.nanos")} | {us("gpu.upload.nanos")} | {n(g("gpu.upload.maxMicros") / 1000, 2) if "gpu.upload.maxMicros" in ch else "–"} | '
                      f'{g("gpu.upload.deferred") if "gpu.upload.deferred" in ch else "–"} | {us("mesh.queue.nanos")} | '
                      f'{g("mesh.queue.scheduled")} / {g("mesh.queue.deferred")} / {g("mesh.queue.sync")} |')

    # ---- meshing
    print("\n**Chunk-meshing (samme målekrok rundt `SectionCompiler.compile` for vanilje og Chloride)**\n")
    print("| Pass | Oppsett | Rene | Seksjoner bygd | Veggtid per seksjon: snitt / median / p90 / p99 / maks (ms) | CPU-ms per seksjon | Allokert per seksjon (kB) | Vertexdata (MB) | Arbeidstråder CPU-s | Til ro etter F3+A (ms) | Rendertråd alloc (MB/s) | Arbeidstråder alloc (MB/s) | Hele JVM alloc (MB/s) |")
    print("|---|---|--:|--:|---|--:|--:|--:|--:|--:|--:|--:|--:|")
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
            jalloc = lambda r: thr(r, ALL)[1] / r["seconds"]
            dist = (f'{n(med(rs, "meshMeanMs"), 2)} / {n(med(rs, "meshMedianMs"), 2)} / {n(med(rs, "meshP90Ms"), 2)} / {n(med(rs, "meshP99Ms"), 2)} / {n(med(rs, "meshMaxMs"), 0)}'
                    if has else "–")
            print(f'| {p} | {NAME.get(c, c)} | {len(rs)} | {n(calls, 0) if has else "ukjent"} | {dist} | {n(med(rs, cpu), 2)} | {n(med(rs, alk), 0)} | {n(med(rs, "meshVertexMb"), 1)} | '
                  f'{n(med(rs, wcpu), 2)} | {n(med(rs, "reloadBusyMs"), 0) if p.endswith("_reload") else "–"} | {n(med(rs, ralloc), 0)} | {n(med(rs, walloc), 0)} | {n(med(rs, jalloc), 0)} |')
            key[f"{p}_{c}_cpuPerSection"] = med(rs, cpu)
            key[f"{p}_{c}_allocKb"] = med(rs, alk)
            key[f"{p}_{c}_workerCpuS"] = med(rs, wcpu)
            key[f"{p}_{c}_busyMs"] = med(rs, "reloadBusyMs")
            key[f"{p}_{c}_vertexMb"] = med(rs, "meshVertexMb")
            key[f"{p}_{c}_sections"] = calls
            key[f"{p}_{c}_emptySections"] = med(rs, lambda r: (r.get("meshSections") or 0) - (r.get("meshNonEmpty") or 0))
            key[f"{p}_{c}_meshP99"] = med(rs, "meshP99Ms")
            key[f"{p}_{c}_jvmAlloc"] = med(rs, jalloc)

    # ---- chloride counters
    chl_cfgs = [c for c in present + variants if c.startswith("chloride")]
    if chl_cfgs:
        print("\n**Chlorides egne tellere (per frame der ikke annet står)**\n")
        print("| Pass | Oppsett | Rene | Seksjoner tegnet | Indirekte kommandoer | Quads tegnet | Quads cullet | Andel cullet | Plan: fulle ombygginger / lappinger per 1000 frames | `gpu.plan` median / p99 (µs) | Synlige (graf) | Okkludert | Tåke-cullet | Tomme cullet | Mesh: reserveblokker (%) | Sprites tegnet / totalt per tick |")
        print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
        for p in [f"{sc}_rd{rd}{suf}" for sc, rd in SCENES for suf in ("_fixed", "_pan")] + ["C_rd12_fly", "C_rd20_fly"]:
            for c in chl_cfgs:
                rs = [r for r in G(p, c) if r.get("chl")]
                if not rs:
                    continue
                fr = lambda r: max(1, r["frames"])
                per = lambda *ks: (lambda r: sum(r["chl"].get(k, 0) for k in ks) / fr(r))
                share = lambda r: (r["chl"].get("gpu.culled.quads", 0) / max(1, r["chl"].get("gpu.culled.quads", 0) + r["chl"].get("gpu.draw.quads", 0)) * 100)
                reb = lambda r: r["chl"].get("gpu.plan.rebuilds", 0) / fr(r) * 1000
                pat = lambda r: r["chl"].get("gpu.plan.patches", 0) / fr(r) * 1000
                fb = lambda r: (r["chl"].get("mesh.fallback.blocks", 0) / r["chl"]["mesh.blocks"] * 100) if r["chl"].get("mesh.blocks") else None
                ticks = lambda r: max(1.0, r["seconds"] * 20)
                spr = lambda r: f'{r["chl"].get("anim.sprites.drawn", 0) / ticks(r):.1f} / {r["chl"].get("anim.sprites.total", 0) / ticks(r):.1f}'
                r0 = rs[len(rs) // 2]
                print(f'| {p} | {NAME.get(c, c)} | {len(rs)} | {n(med(rs, per("gpu.draw.sections")), 0)} | {n(med(rs, per("gpu.draw.commands")), 0)} | {n(med(rs, per("gpu.draw.quads")), 0)} | '
                      f'{n(med(rs, per("gpu.culled.quads")), 0)} | {n(med(rs, share), 1)} % | {n(med(rs, reb), 1)} / {n(med(rs, pat), 0)} | '
                      f'{n(med(rs, lambda r: r["chl"].get("gpu.plan.nanos.median", 0) / 1000), 1)} / {n(med(rs, lambda r: r["chl"].get("gpu.plan.nanos.p99", 0) / 1000), 0)} | '
                      f'{n(med(rs, per("graph.visible")), 0)} | {n(med(rs, per("graph.occluded")), 0)} | {n(med(rs, lambda r: max(r["chl"].get("graph.fogculled", 0), r["chl"].get("graph.fogCulled", 0)) / fr(r)), 0)} | {n(med(rs, per("graph.emptyculled")), 0)} | {n(med(rs, fb), 2)} | {spr(r0)} |')
                key[f"{p}_{c}_culledShare"] = med(rs, share)
                key[f"{p}_{c}_drawSections"] = med(rs, per("gpu.draw.sections"))
                key[f"{p}_{c}_quads"] = med(rs, per("gpu.draw.quads"))

    # ---- nvidia-smi
    logs = {}
    print("\n**nvidia-smi under passene (snitt)**\n")
    print("| Pass | Oppsett | GPU-belastning (%) | Grafikkminne (MiB, hele kortet) | Effekt (W) |")
    print("|---|---|--:|--:|--:|")
    for p in [f"{sc}_rd{rd}_fixed" for sc, rd in SCENES] + ["C_rd12_fly", "C_rd20_fly"]:
        for c in present + [x for x in variants if x.endswith("-stack")]:
            vals = []
            for r in G(p, c):
                k2 = (c, r["run"])
                if k2 not in logs:
                    logs[k2] = gpu_log(*k2)
                w = [x for x in logs[k2] if r["wallStartMs"] + 500 <= x[0] <= r["wallEndMs"]]
                if w:
                    vals.append([st.mean(x[i] for x in w) for i in (1, 3, 4)])
            if vals:
                print(f"| {p} | {NAME.get(c, c)} | {n(st.median(v[0] for v in vals), 0)} | {n(st.median(v[1] for v in vals), 0)} | {n(st.median(v[2] for v in vals), 0)} |")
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
                key[f"{sc}_rd{rd}_{c}_rendered"] = med(rs, "renderedSections")

    # ---- phase 1 (doc 04, its own session) -> phase 2 -> Sodium
    if os.path.isdir(F1OUT):
        b1, _, _, _ = clean_groups(load(F1OUT), 7.5)
        P1 = lambda p, c: b1.get((p, c), [])
        print("\n**Fase 1 → Fase 2 → Sodium (median FPS / 1 %-lav FPS / median ms / p99 ms)**\n")
        print("| Scene | RD | Pass | Vanilje (dok. 04) | Vanilje (nå) | Chloride F1 (dok. 04) | Chloride F1 (nå) | Chloride F2.5 | Sodium (dok. 04) | Sodium (nå) | F2 ÷ F1 nå (frametid) | F2 ÷ Sodium (frametid) | F2 ÷ Sodium (p99) | F1 ÷ Sodium i dok. 04 (frametid / p99) |")
        print("|---|--:|---|---|---|---|---|---|---|---|--:|--:|--:|---|")
        cell = lambda rs: "–" if not rs else f'{n(med(rs, "medianFps"), 0)} / {n(med(rs, "low1Fps"), 0)} / {n(med(rs, "medianMs"), 3)} / {n(med(rs, "p99Ms"), 2)}'
        plist = [(sc, rd, f"{sc}_rd{rd}{suf}", nm) for sc, rd in SCENES for suf, nm in (("_fixed", "i ro"), ("_pan", "panorering"))]
        plist += [("C", 12, "C_rd12_fly", "flyging"), ("C", 20, "C_rd20_fly", "flyging")]
        for sc, rd, p, nm in plist:
            c, f1, s = G(p, "chloride"), G(p, "chloride-f1"), G(p, "sodium")
            o_c, o_s = P1(p, "chloride"), P1(p, "sodium")
            old = f'{n(ratio(med(o_c, "medianMs"), med(o_s, "medianMs")), 2)} / {n(ratio(med(o_c, "p99Ms"), med(o_s, "p99Ms")), 2)}'
            print(f'| {sc} | {rd} | {nm} | {cell(P1(p, "vanilla"))} | {cell(G(p, "vanilla"))} | {cell(o_c)} | {cell(f1)} | **{cell(c)}** | {cell(o_s)} | {cell(s)} | '
                  f'{n(ratio(med(c, "medianMs"), med(f1, "medianMs")), 2)} | {n(ratio(med(c, "medianMs"), med(s, "medianMs")), 2)} | {n(ratio(med(c, "p99Ms"), med(s, "p99Ms")), 2)} | {old} |')
    if "--json" in sys.argv:
        json.dump({k: v for k, v in key.items() if v is not None}, open(os.path.join(OUT, "key.json"), "w"), indent=1)


if __name__ == "__main__":
    main()
