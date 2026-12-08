#!/usr/bin/env python3
"""jfrx.py <exec.txt> <results.jsonl> — vanilla-only JFR execution sample breakdown per pass window."""
import sys, re, json, collections, datetime
txt, res = sys.argv[1], sys.argv[2]
mode = sys.argv[3] if len(sys.argv) > 3 else "all"
passes = []
for l in open(res):
    d = json.loads(l)
    passes.append((d['pass'], d['wallStartMs'] / 1000.0, d['wallEndMs'] / 1000.0))
def tod(s):  # seconds of day local from epoch
    t = datetime.datetime.fromtimestamp(s)
    return t.hour * 3600 + t.minute * 60 + t.second + t.microsecond / 1e6
wins = [(n, tod(a), tod(b)) for n, a, b in passes]
ev = []
cur = None
for line in open(txt):
    s = line.strip()
    if s.startswith("jdk.ExecutionSample"):
        cur = {"t": 0, "th": "", "fr": []}
    elif cur is None:
        continue
    elif s.startswith("startTime"):
        m = re.search(r"(\d+):(\d+):(\d+)\.(\d+)", s)
        cur["t"] = int(m[1]) * 3600 + int(m[2]) * 60 + int(m[3]) + int(m[4]) / 1000.0
    elif s.startswith("sampledThread"):
        m = re.search(r'"([^"]*)"', s); cur["th"] = m[1] if m else "?"
    elif s == "}":
        ev.append(cur); cur = None
    elif s and not s.startswith(("state", "stackTrace", "]")):
        f = re.sub(r"\s+line:.*$", "", s)
        f = re.sub(r"\(.*\)$", "", f)
        cur["fr"].append(f)
def group(th):
    if th in ("Render thread", "main"): return "render"
    if th.startswith("Worker-Main"): return "worker"
    if th.startswith("Server thread"): return "server"
    return "other:" + re.sub(r"\d+", "#", th)
def win(t):
    for n, a, b in wins:
        if a <= t <= b: return n
    return None
by = collections.defaultdict(list)
for e in ev:
    w = win(e["t"])
    if w: by[(w, group(e["th"]))].append(e["fr"])
def short(f):
    f = f.replace("net.minecraft.client.renderer.", "r.").replace("net.minecraft.client.", "c.").replace("net.minecraft.", "m.").replace("com.mojang.blaze3d.", "b3d.")
    return f
def report(name, stacks, n=22, under=None):
    if under:
        cut = []
        for st in stacks:
            idx = [i for i, f in enumerate(st) if under in f]
            if idx: cut.append(st[:idx[-1] + 1])
        stacks = cut
    tot = len(stacks)
    if not tot: print(name, "no samples"); return
    selfc = collections.Counter(st[0] for st in stacks if st)
    inc = collections.Counter()
    for st in stacks:
        for f in set(st): inc[f] += 1
    print(f"\n### {name}: {tot} samples" + (f" under {under}" if under else ""))
    print("  self:")
    for f, c in selfc.most_common(n): print(f"    {100*c/tot:5.1f}%  {short(f)}")
    print("  inclusive:")
    for f, c in inc.most_common(n * 2): print(f"    {100*c/tot:5.1f}%  {short(f)}")
if mode == "threads":
    c = collections.Counter()
    for (w, g), st in by.items(): c[(w, g)] = len(st)
    for k in sorted(c): print(k, c[k])
elif mode == "render":
    for w in ("A_rd12_fixed", "B_rd12_fixed"):
        report(w + " render", by[(w, "render")], 25)
elif mode == "worker":
    st = by[("A_rd12_reload", "worker")] + by[("A_rd12_turn", "worker")]
    report("A reload+turn worker", st, 30, under="SectionCompiler.compile")
    st = by[("B_rd12_reload", "worker")] + by[("B_rd12_turn", "worker")]
    report("B reload+turn worker", st, 30, under="SectionCompiler.compile")
elif mode == "fly":
    report("fly render", by[("C_rd12_fly", "render")], 30)
    report("fly worker", by[("C_rd12_fly", "worker")], 25)
