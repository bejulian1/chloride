#!/usr/bin/env python3
"""Chloride phase 0B: aggregates out/results-<config>-<run>.jsonl (one JSON line per pass) and the nvidia-smi logs.

  analyze.py            markdown tables: median over runs (min–max), GPU load per pass
  analyze.py --raw      one line per pass and run
"""
import csv
import glob
import json
import os
import statistics as st
import sys
import time
from collections import defaultdict

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")


def load():
    rows = []
    for f in sorted(glob.glob(os.path.join(OUT, "results-*.jsonl"))):
        for line in open(f):
            line = line.strip()
            if line:
                rows.append(json.loads(line))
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


def gpu_window(pts, t0, t1):
    w = [p for p in pts if t0 + 500 <= p[0] <= t1]
    if not w:
        return None
    return {"util": st.mean(p[1] for p in w), "mem": st.mean(p[3] for p in w), "watt": st.mean(p[4] for p in w)}


def med(vals):
    vals = [v for v in vals if v is not None]
    if not vals:
        return None, None, None
    return st.median(vals), min(vals), max(vals)


def fmt(m, digits=1, rng=True):
    if m[0] is None:
        return "–"
    s = f"{m[0]:.{digits}f}"
    if rng and m[1] != m[2]:
        s += f" ({m[1]:.{digits}f}–{m[2]:.{digits}f})"
    return s


def main():
    rows = load()
    logs = {}
    for r in rows:
        key = (r["config"], r["run"])
        if key not in logs:
            logs[key] = gpu_log(*key)
        r["gpu"] = gpu_window(logs[key], r["wallStartMs"], r["wallEndMs"])
    if "--raw" in sys.argv:
        for r in rows:
            g = r["gpu"] or {}
            print(f'{r["config"]:8} {r["run"]:6} {r["pass"]:18} frames={int(r["frames"]):6} med={r.get("medianFps", 0):7.1f} low1={r.get("low1Fps", 0):7.1f} '
                  f'medMs={r.get("medianMs", 0):6.3f} p99={r.get("p99Ms", 0):7.3f} max={r.get("maxMs", 0):7.2f} gpu={g.get("util", -1):5.1f}% '
                  f'foreign={r.get("foreignCores", 0):4.2f} jvm={r.get("jvmCores", 0):4.2f} mesh={int(r.get("meshSections", 0))}')
        return
    # noise control: other agents share this machine; a pass measured while more than MAXF foreign cores were busy is dropped
    maxf = 1.5
    for a in sys.argv:
        if a.startswith("--max-foreign="):
            maxf = float(a.split("=")[1])
    allby = defaultdict(list)
    for r in rows:
        allby[(r["pass"], r["config"])].append(r)
    by = {}
    dropped = []
    for k, rs in allby.items():
        # heavy passes (meshing/uploading) make the kernel and the GPU driver work outside the JVM, which shows up as
        # "foreign" too: there the limit is relative to the calmest run of the same pass
        heavy = k[0].endswith(("_reload", "_turn", "_fly"))
        lim = max(maxf, min(r.get("foreignCores", 0) for r in rs) + 1.0) if heavy else maxf
        clean = [r for r in rs if r.get("foreignCores", 0) <= lim]
        by[k] = clean
        for r in rs:
            if r not in clean:
                dropped.append(f'{r["config"]}/{r["run"]}/{r["pass"]} ({r.get("foreignCores", 0):.1f})')
    print(f"Clean = foreign busy cores <= {maxf}. Dropped {len(dropped)} of {len(rows)} pass measurements: " + ", ".join(dropped) + "\n")
    passes = []
    for r in rows:
        if r["pass"] not in passes:
            passes.append(r["pass"])
    configs = sorted({r["config"] for r in rows}, key=lambda c: {"bare": 0, "vanilla": 1, "sodium": 2}.get(c, 9))

    print("## FPS / frametime (median over runs, min–max in parentheses)\n")
    print("| Pass | Config | Runs | Median FPS | 1 % low FPS | 0.1 % low FPS | Median ms | p99 ms | Max ms | >16.7 ms | >33 ms | GPU % (smi) | Foreign cores |")
    print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
    for p in passes:
        if p.endswith("_profile") or p.endswith("_reload") or p.endswith("_turn"):
            continue
        for c in configs:
            rs = by.get((p, c))
            if not rs:
                continue
            g = lambda k: med([r.get(k) for r in rs])
            gu = med([r["gpu"]["util"] if r["gpu"] else None for r in rs])
            print(f'| {p} | {c} | {len(rs)} | {fmt(g("medianFps"))} | {fmt(g("low1Fps"))} | {fmt(g("low01Fps"), 1, False)} | {fmt(g("medianMs"), 2)} | {fmt(g("p99Ms"), 2)} | '
                  f'{fmt(g("maxMs"), 1, False)} | {fmt(g("over16ms"), 0, False)} | {fmt(g("over33ms"), 0, False)} | {fmt(gu, 0, False)} | {fmt(g("foreignCores"), 2, False)} |')

    print("\n## Frame loop segments, mean ms per frame (render thread)\n")
    print("| Pass | Config | tick+events | update+extract | render (record) | blit+submit | GPU fence wait | rest | of which chunk upload |")
    print("|---|---|--:|--:|--:|--:|--:|--:|--:|")
    for p in passes:
        if p.endswith("_profile") or p.endswith("_reload") or p.endswith("_turn"):
            continue
        for c in configs:
            rs = by.get((p, c))
            if not rs:
                continue
            s = lambda k: fmt(med([r["segMeanMs"].get(k, r["segMeanMs"].get("gpuWait") if k == "present" else None) for r in rs if "segMeanMs" in r]), 3, False)
            print(f'| {p} | {c} | {s("tick")} | {s("pre")} | {s("render")} | {s("submit")} | {s("present")} | {s("post")} | {s("upload")} |')

    print("\n## Slowest 1 % of frames: mean ms per segment\n")
    print("| Pass | Config | frame | tick+events | update+extract | render | blit+submit | GPU fence wait | rest | chunk upload |")
    print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|")
    for p in passes:
        if not (p.endswith("_fly") or p.endswith("_pan")):
            continue
        for c in configs:
            rs = by.get((p, c))
            if not rs:
                continue
            s = lambda k: fmt(med([r["segWorst1pctMs"].get(k, r["segWorst1pctMs"].get("gpuWait") if k == "present" else None) for r in rs if "segWorst1pctMs" in r]), 2, False)
            print(f'| {p} | {c} | {fmt(med([r.get("worst1pctMeanMs") for r in rs]), 2, False)} | {s("tick")} | {s("pre")} | {s("render")} | {s("submit")} | {s("present")} | {s("post")} | {s("upload")} |')

    print("\n## Threads: CPU ms per second of wall time (cores) and allocation MB/s\n")
    print("| Pass | Config | Render thread | Server thread | Other threads (workers) | JVM total cores | Render alloc MB/s | Worker alloc MB/s | GC count | GC ms |")
    print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|")
    for p in passes:
        if p.endswith("_profile"):
            continue
        for c in configs:
            rs = by.get((p, c))
            if not rs:
                continue

            def cores(r, pick):
                secs = max(1e-9, (r["wallEndMs"] - r["wallStartMs"]) / 1000)
                cpu = alloc = 0
                for name, (ms, mb, _n) in r["threads"].items():
                    if pick(name):
                        cpu += ms
                        alloc += mb
                return cpu / 1000 / secs, alloc / secs

            rt = [cores(r, lambda n: n == "Render thread") for r in rs]
            sv = [cores(r, lambda n: n == "Server thread") for r in rs]
            ot = [cores(r, lambda n: n not in ("Render thread", "Server thread")) for r in rs]
            print(f'| {p} | {c} | {fmt(med([x[0] for x in rt]), 2, False)} | {fmt(med([x[0] for x in sv]), 2, False)} | {fmt(med([x[0] for x in ot]), 2, False)} | '
                  f'{fmt(med([r.get("jvmCores") for r in rs]), 2, False)} | {fmt(med([x[1] for x in rt]), 0, False)} | {fmt(med([x[1] for x in ot]), 0, False)} | '
                  f'{fmt(med([r.get("gcCount") for r in rs]), 0, False)} | {fmt(med([r.get("gcMs") for r in rs]), 0, False)} |')

    print("\n## Chunk meshing\n")
    print("| Pass | Config | Client sections (non-air) | Busy ms until workers quiet | Worker CPU ms | Worker CPU ms / section | Vanilla compile calls | mean ms | median ms | p90 ms | p99 ms | max ms | on render thread | vertex MB |")
    print("|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|")
    for p in passes:
        if not (p.endswith("_reload") or p.endswith("_fly") or p.endswith("_turn")):
            continue
        for c in configs:
            rs = by.get((p, c))
            if not rs:
                continue

            def worker(r):
                return sum(ms for n, (ms, _mb, _k) in r["threads"].items() if n not in ("Render thread", "Server thread"))

            g = lambda k: med([r.get(k) for r in rs])
            sect = med([r.get("clientSections") for r in rs])
            w = med([worker(r) for r in rs])
            per = med([worker(r) / r["clientSections"] for r in rs if r.get("clientSections")])
            print(f'| {p} | {c} | {fmt(sect, 0, False)} | {fmt(g("reloadBusyMs") if not p.endswith("_fly") else (None, None, None), 0)} | {fmt(w, 0)} | {fmt(per, 3, False)} | {fmt(g("meshSections"), 0, False)} | {fmt(g("meshMeanMs"), 3, False)} | '
                  f'{fmt(g("meshMedianMs"), 3, False)} | {fmt(g("meshP90Ms"), 3, False)} | {fmt(g("meshP99Ms"), 2, False)} | {fmt(g("meshMaxMs"), 1, False)} | {fmt(g("meshOnRenderThread"), 0, False)} | {fmt(g("meshVertexMb"), 1, False)} |')

    print("\n## Profile passes (vanilla profiler + GPU timer query on)\n")
    print("| Pass | Config | FPS while profiling | GPU busy % of frame (timer query) | GPU ms per frame | GPU % (smi) | sectionStats |")
    print("|---|---|--:|--:|--:|--:|---|")
    for p in passes:
        if not p.endswith("_profile"):
            continue
        for c in configs:
            rs = by.get((p, c))
            if not rs:
                continue
            g = lambda k: med([r.get(k) for r in rs])
            gu = med([r["gpu"]["util"] if r["gpu"] else None for r in rs])
            print(f'| {p} | {c} | {fmt(g("medianFps"), 1, False)} | {fmt(g("gpuUtilTimerPct"), 1)} | {fmt(g("gpuMsPerFrameTimer"), 3, False)} | {fmt(gu, 0, False)} | {rs[0].get("sectionStats", "")} |')


if __name__ == "__main__":
    main()
