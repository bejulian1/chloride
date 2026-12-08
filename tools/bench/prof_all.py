#!/usr/bin/env python3
"""Reads the vanilla profiler ZIPs written by the *_profile passes and prints ms per frame for the main nodes.
The n-th ZIP of a run directory belongs to the n-th profile pass of the plan (A12, B12, A20, B20, A32 per full run)."""
import glob, os, re, statistics as st, sys, zipfile
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
ORDER = ["A_rd12", "B_rd12", "A_rd20", "B_rd20", "A_rd32"]
NODES = [
    ("frame", "frame"),
    ("extract", "frame/extract"),
    ("extract: sectionUpdates", "frame/extract/level/sectionUpdates"),
    ("extract: blockEntities", "frame/extract/level/blockEntities"),
    ("render", "frame/render"),
    ("level", "frame/render/world/level"),
    ("level: setupFrameGraph (draw prep)", "frame/render/world/level/setupFrameGraph"),
    ("level: executeFrameGraph", "frame/render/world/level/executeFrameGraph"),
    ("exec: solidTerrain", "frame/render/world/level/executeFrameGraph/main/solidTerrain"),
    ("exec: translucentTerrain", "frame/render/world/level/executeFrameGraph/main/translucentTerrain"),
    ("exec: sky", "frame/render/world/level/executeFrameGraph/sky"),
    ("level: prepareFeatures", "frame/render/world/level/prepareFeatures"),
    ("level: compileSections", "frame/render/world/level/compileSections"),
    ("level: uploadTerrainBuffers", "frame/render/world/level/uploadTerrainBuffers"),
    ("level: updateSectionOcclusion", "frame/render/world/level/updateSectionOcclusion"),
    ("gui", "frame/render/gui"),
    ("submit (incl. fence wait)", "frame/submit"),
    ("tick", "frame/tick"),
]


def parse(text):
    span = float(re.search(r"Time span: (\d+) ms", text).group(1))
    frames = float(re.search(r"Tick span: (\d+) ticks", text).group(1))
    out, stack = {}, []
    for line in text.splitlines():
        m = re.match(r"\[(\d+)\] ([| ]*)([^(]+)\((\d+)/(\d+)\) - ([\d.]+)%/([\d.]+)%", line)
        if not m:
            continue
        depth = int(m.group(1))
        name = m.group(3).strip()
        stack = stack[:depth] + [name]
        out["/".join(stack)] = float(m.group(7)) / 100 * span / frames
    out["_frames"], out["_span"] = frames, span
    return out


def main():
    import json, time
    maxf = 99.0
    res = defaultdict(list)
    for config in ("vanilla", "sodium"):
        passes = []
        for f in sorted(glob.glob(os.path.join(HERE, "out", f"results-{config}-r*.jsonl"))):
            for line in open(f):
                if line.strip():
                    r = json.loads(line)
                    if r["pass"].endswith("_profile"):
                        passes.append(r)
        for z in sorted(glob.glob(os.path.join(HERE, "out", "prof", config, "*.zip"))):
            stamp = os.path.basename(z)[:19]
            t = time.mktime(time.strptime(stamp, "%Y-%m-%d_%H_%M_%S")) * 1000
            best = min(passes, key=lambda r: abs(r["wallEndMs"] - t), default=None)
            if best is None or abs(best["wallEndMs"] - t) > 8000 or best.get("foreignCores", 0) > maxf:
                continue
            try:
                text = zipfile.ZipFile(z).read("client/profiling.txt").decode()
            except Exception:
                continue
            res[(config, best["pass"][:-len("_profile")])].append(parse(text))
    import json as _json
    _json.dump({f"{c}_{sc}_{label.split(':')[-1].strip().split(' ')[0]}": st.median([x.get(path) for x in v if x.get(path) is not None])
                for (c, sc), v in res.items() for label, path in NODES if any(x.get(path) is not None for x in v)},
               open(os.path.join(HERE, "out", "prof.json"), "w"), indent=1)
    if "--raw" in sys.argv:
        for k, v in res.items():
            print(k, [round(x["frame"], 3) for x in v])
    scenes = [s for s in ORDER if any(k[1] == s for k in res)]
    for config in ("vanilla", "sodium"):
        if not any(k[0] == config for k in res):
            continue
        print(f"\n### {config}: render thread, ms per frame (median of profile passes)\n")
        print("| Node | " + " | ".join(scenes) + " |")
        print("|---|" + "--:|" * len(scenes))
        for label, path in NODES:
            cells = []
            for s in scenes:
                vals = [x.get(path) for x in res.get((config, s), []) if x.get(path) is not None]
                cells.append(f"{st.median(vals):.3f}" if vals else "–")
            print(f"| {label} | " + " | ".join(cells) + " |")
        print("| profiled frame ms (1000/fps) | " + " | ".join(
            f'{st.median([x["_span"] / x["_frames"] for x in res[(config, s)]]):.3f}' if res.get((config, s)) else "–" for s in scenes) + " |")


if __name__ == "__main__":
    main()
