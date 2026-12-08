#!/usr/bin/env python3
"""Builds doc/final.md: head + method + results (tables and numbers filled from the measurement files) + architecture."""
import json, os, re, subprocess, sys
HERE = os.path.dirname(os.path.abspath(__file__))
D = os.path.join(HERE, "doc")
def run(*a):
    return subprocess.run([sys.executable, *a], cwd=HERE, capture_output=True, text=True, check=True).stdout
tables_txt = run("report.py", "--json")
prof_txt = run("prof.py")
K = json.load(open(os.path.join(HERE, "out", "key.json")))
P = json.load(open(os.path.join(HERE, "out", "prof.json")))
_rec = os.path.join(HERE, "out", "prof_recovered.json")
if os.path.exists(_rec):  # clean r1-r3 readings (ZIPs were overwritten); they win over later, contaminated runs
    P.update(json.load(open(_rec)))
comment = tables_txt.split("\n", 1)[0]
blocks = {}
for b in re.split(r"\n(?=\*\*)", tables_txt.split("\n", 2)[2]):
    m = re.match(r"\*\*(.+?)\*\*", b)
    if m:
        blocks[m.group(1)] = b.strip()
def n(v, d):
    return f"{v:,.{d}f}".replace(",", " ").replace(".", ",")
missing = []
def fill(text):
    def table(m):
        for title, b in blocks.items():
            if title.startswith(m.group(1)):
                return b
        missing.append("T:" + m.group(1)); return "**(mangler tabell: " + m.group(1) + ")**"
    def key(m):
        v = K.get(m.group(1))
        if v is None:
            missing.append("k:" + m.group(1)); return "?"
        return n(v, int(m.group(2)))
    def expr(m):
        try:
            return n(eval(m.group(1), {"K": K, "P": P}), int(m.group(2)))
        except Exception as e:
            missing.append("e:" + m.group(1) + " -> " + repr(e)); return "?"
    text = re.sub(r"\{\{T:([^}]+)\}\}", table, text)
    text = re.sub(r"\{\{k:([^|}]+)\|(\d)\}\}", key, text)
    text = re.sub(r"\{\{e:([^|]+)\|(\d)\}\}", expr, text)
    for name in ("SPLIT", "JFR", "BARE", "PROF"):
        f = os.path.join(D, name.lower() + ".md")
        text = text.replace("{{" + name + "}}", open(f).read().rstrip("\n") if os.path.exists(f) else "")
    return text
_fixed = os.path.join(D, "prof_fixed.md")
open(os.path.join(D, "prof.md"), "w").write((open(_fixed).read() if os.path.exists(_fixed) else prof_txt).strip() + "\n")
parts = [open(os.path.join(D, f)).read() for f in ("head.md", "part1_method.md", "part1_results.md", "arch.md", "arch2.md", "tail.md") if os.path.exists(os.path.join(D, f))]
out = fill("\n".join(p.rstrip("\n") + "\n" for p in parts))
out = out.replace("{{RUNS}}", comment.replace("<!-- ", "").replace(" -->", ""))
open(os.path.join(D, "final.md"), "w").write(out)
print(comment)
print("missing:", missing)
print("left placeholders:", sorted(set(re.findall(r"\{\{[^}]*\}\}", out))))
print("lines", out.count("\n"))
