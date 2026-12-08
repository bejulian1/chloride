#!/usr/bin/env python3
"""Reads every kept game log (logs/game-<config>-<run>.log.gz) and counts, per config: exceptions other than the
offline Realms/auth ones every config has, NullPointerExceptions, Better Grass / Better Snow warnings, WARN/ERROR lines from
Chloride's own logger, mixin failures, and Vulkan validation lines.  Markdown table on stdout; --detail lists odd lines."""
import glob, gzip, os, re, sys, collections
HERE = os.path.dirname(os.path.abspath(__file__))
NAMES = [("vanilla", "Vanilje"), ("sodium", "Sodium"), ("chloride-f1", "Chloride F1 (dok. 04-jaren)"), ("chloride", "Chloride F2.5"), ("chloride-stack", "Chloride F2.5 + AI-stakk")]
BENIGN = re.compile(r"MinecraftClientHttpException|Realms|SignedJWT|InvalidCredentials|Failed to fetch user properties|authlib|Couldn't connect to realms")
SHARED = re.compile(r"Disk quota exceeded|Something's taking too long|\(chloridebench\)|lost connection: Internal Exception: java.nio.channels.ClosedChannelException|Negative index in crash report handler|Requested post effect does not exist|Graphics backend forced to vulkan|Sodium-Workarounds")
rows = collections.OrderedDict()
detail = collections.defaultdict(collections.Counter)
for f in sorted(glob.glob(os.path.join(HERE, "logs", "game-*.log.gz"))):
    m = re.match(r"game-(.+)-([a-z]+\d*)\.log\.gz", os.path.basename(f))
    if not m or m.group(2) in ("prepare", "q0"):   # world generation and the smoke run are not part of the basis
        continue
    config = m.group(1)
    group = config
    if config.startswith("chloride") and config not in ("chloride", "chloride-f1", "chloride-stack"):
        group = "chloride-stack*" if "stack" in config else "chloride*"
    elif config.startswith("sodium-"):
        group = "sodium*"
    r = rows.setdefault(group, collections.Counter())
    r["runs"] += 1
    for line in gzip.open(f, "rt", encoding="utf-8", errors="replace"):
        lvl = re.search(r"/(WARN|ERROR|FATAL)\] \(([^)]*)\)", line)
        if "NullPointerException" in line: r["npe"] += 1
        if re.search(r"Better (Grass|Snow)", line) and lvl: r["grass"] += 1
        if lvl and lvl.group(2).startswith("Chloride"): r["chl"] += 1; detail[group][line.strip()[11:160]] += 1
        if re.search(r"[Mm]ixin.*(fail|error|could not|conflict)|InvalidInjectionException|MixinApplyError", line): r["mixin"] += 1; detail[group][line.strip()[:160]] += 1
        if re.search(r"VUID|[Vv]alidation (error|layer)", line): r["vk"] += 1
        if re.search(r"Exception|Error:", line) and not line.startswith("\tat ") and not BENIGN.search(line) and not SHARED.search(line):
            r["exc"] += 1; detail[group][re.sub(r"^\[[\d:]+\] ", "", line.strip())[:170]] += 1
        elif lvl and not BENIGN.search(line) and not SHARED.search(line) and not lvl.group(2).startswith("Chloride"):
            r["otherwarn"] += 1; detail[group][re.sub(r"^\[[\d:]+\] ", "", line.strip())[:170]] += 1
label = dict(NAMES); label.update({"chloride*": "Chloride F2.5, kontrollvarianter (Better Grass av, bryterne, Smooth FPS, ZGC)", "chloride-stack*": "Chloride F2.5 + AI-stakk med ZGC og med G1-pausemål", "sodium*": "Sodium + AI-stakk og Sodium med ZGC"})
order = [k for k, _ in NAMES] + ["chloride*", "chloride-stack*", "sodium*"]
print("**Loggkontroll (alle spillogger fra økten)**\n")
print("| Oppsett | Kjøringer | Unntak utenom Realms/pålogging | `NullPointerException` | Better Grass / Better Snow-advarsler | WARN/ERROR fra Chloride | Mixin-feil | Vulkan-valideringsfeil | Andre WARN/ERROR-linjer utenom de felles |")
print("|---|--:|--:|--:|--:|--:|--:|--:|--:|")
for g in order:
    if g in rows:
        r = rows[g]
        print(f"| {label[g]} | {r['runs']} | {r['exc']} | {r['npe']} | {r['grass']} | {r['chl']} | {r['mixin']} | {r['vk']} | {r['otherwarn']} |")
if "--detail" in sys.argv:
    for g in order:
        for line, c in detail[g].most_common(12):
            print(f"  [{g}] {c}× {line}", file=sys.stderr)
