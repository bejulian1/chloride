#!/usr/bin/env python3
"""Heap after GC and young-pause lengths during the flight, from the GC logs (out/gc-<config>-<run>.log, G1 runs).
The flight window is taken from the C_rd20_fly line of the run's results file (wall clock) and matched to the GC log.  Markdown table on stdout, appended to out/extra.md by the caller."""
import glob, os, re, statistics as st
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")
NAME = [("vanilla", "Vanilje"), ("chloride-f1", "Chloride F1 (samme økt)"), ("chloride", "Chloride F2"), ("sodium", "Sodium"),
        ("chloride-stack", "Chloride F2 + AI-stakk"), ("sodium-stack", "Sodium + AI-stakk"), ("chloride-stack-g1p", "Chloride F2 + AI-stakk, G1 pausemål 20 ms")]
n = lambda v, d=0: f"{v:,.{d}f}".replace(",", " ").replace(".", ",")
import json, datetime
rows = {}
rng = lambda v: (lambda lo, hi: n(lo) if lo == hi else n(lo) + "–" + n(hi))(min(x[4] for x in v), max(x[4] for x in v))
for f in sorted(glob.glob(os.path.join(OUT, "gc-*-b[0-9].log"))):
    c, run = re.match(r"gc-(.+)-(b\d)\.log", os.path.basename(f)).groups()
    res = os.path.join(OUT, f"results-{c}-{run}.jsonl")
    win = None
    if os.path.exists(res):
        for line in open(res, encoding="utf-8"):
            if line.strip():
                d = json.loads(line)
                if d.get("pass") == "C_rd20_fly":
                    win = (d["wallStartMs"] / 1000, d["wallEndMs"] / 1000)
    if not win:
        continue
    ps = []
    for l in open(f, encoding="utf-8", errors="replace"):
        g = re.search(r"^\[([0-9T:\.\-+]+)\].*Pause Young.*? (\d+)M->(\d+)M\(\d+M\) ([\d,\.]+)ms", l)
        if g:
            t = datetime.datetime.strptime(g.group(1), "%Y-%m-%dT%H:%M:%S.%f%z").timestamp()
            if win[0] <= t <= win[1]:
                ps.append((int(g.group(2)), int(g.group(3)), float(g.group(4).replace(",", "."))))
    if len(ps) >= 2:
        rows.setdefault(c, []).append((ps[-1][1] - ps[0][1], st.mean(p[2] for p in ps), max(p[2] for p in ps), st.mean(p[0] - p[1] for p in ps), len(ps)))
print("**Haugen og G1-pausene under flyging ved RD 20 (unge samlinger innenfor de 45 sekundene, fra GC-loggene)**\n")
print("| Oppsett | Flyginger | Unge samlinger per flyging | Levende haug etter GC: fra første til siste samling (MB, median) | Ung pause: snitt (ms) | Ung pause: største (ms) | Frigjort per samling (MB) |")
print("|---|--:|--:|--:|--:|--:|--:|")
for c, name in NAME:
    v = rows.get(c)
    if v:
        print(f"| {name} | {len(v)} | {rng(v)} | {n(st.median(x[0] for x in v))} | {n(st.median(x[1] for x in v), 1)} | {n(max(x[2] for x in v), 1)} | {n(st.median(x[3] for x in v))} |")
