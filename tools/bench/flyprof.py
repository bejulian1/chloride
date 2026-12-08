#!/usr/bin/env python3
"""Profiled flight (plan flyprof): ms per frame of the render thread's profiler nodes for vanilla / chloride / sodium."""
import glob, json, os, re, statistics as st, sys, zipfile
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
NAME = {"vanilla": "Vanilje", "chloride": "Chloride F1", "sodium": "Sodium"}


def parse(text):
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


def n(v, d=3):
    return "–" if v is None else f"{v:,.{d}f}".replace(",", " ").replace(".", ",")


def main():
    pat = sys.argv[1] if len(sys.argv) > 1 else "p"
    res = defaultdict(list)
    for d in sorted(glob.glob(os.path.join(OUT, "prof", f"*-{pat}[0-9]*"))):
        cfg = os.path.basename(d).rsplit("-", 1)[0]
        for z in sorted(glob.glob(os.path.join(d, "*.zip"))):
            try:
                res[cfg].append(parse(zipfile.ZipFile(z).read("client/profiling.txt").decode()))
            except Exception as e:
                print("skip", z, e, file=sys.stderr)
    cfgs = [c for c in ("vanilla", "chloride", "sodium") if c in res] + sorted(set(res) - {"vanilla", "chloride", "sodium"})
    paths = set()
    for c in cfgs:
        for x in res[c]:
            paths |= {p for p, v in x.items() if not p.startswith("_") and v >= float(os.environ.get("MINMS", "0.008"))}
    med = lambda c, p: st.median([x.get(p, 0.0) for x in res[c]]) if res[c] else None
    order = sorted(paths, key=lambda p: tuple(-(max(med(c, "/".join(p.split("/")[:i + 1])) or 0 for c in cfgs)) for i in range(len(p.split("/")))))
    print("| Profilnode (ms per frame) | " + " | ".join(f"{NAME.get(c, c)} ({len(res[c])})" for c in cfgs) + " |")
    print("|---|" + "--:|" * len(cfgs))
    for p in order:
        parts = p.split("/")
        label = "– " * (len(parts) - 1) + "`" + parts[-1] + "`"
        print(f"| {label} | " + " | ".join(n(med(c, p)) for c in cfgs) + " |")
    print("| profilert: frames / s | " + " | ".join(f'{st.median([x["_frames"] for x in res[c]]):.0f} / {st.median([x["_span"] for x in res[c]]) / 1000:.1f}' for c in cfgs) + " |")
    rows = []
    for f in sorted(glob.glob(os.path.join(OUT, f"results-*-{pat}[0-9]*.jsonl"))):
        rows += [json.loads(l) for l in open(f) if l.strip()]
    print()
    for r in rows:
        print(f'<!-- {r["config"]} {r["run"]} {r["pass"]}: foreign {r["foreignCores"]:.1f}, median fps {r["medianFps"]:.0f}, low1 {r["low1Fps"]:.0f}, p99 {r["p99Ms"]:.2f} -->')


if __name__ == "__main__":
    main()
