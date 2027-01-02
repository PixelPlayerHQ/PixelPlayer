#!/usr/bin/env python3
"""Prints what tools/measure.sh measured: tools/report.py <folder> <small|large>"""
import re
import sys
from bisect import bisect_left
from pathlib import Path

folder, size = Path(sys.argv[1]), sys.argv[2]
MB = 1048576
samples, frames, marks, threads = [], [], [], []
for line in (folder / f"{size}.numbers").read_text().splitlines():
    kind, *rest = line.split(" ")
    if kind == "S" and len(rest) == 7:
        samples.append([float(x) for x in rest])
    elif kind == "F":
        frames.append(float(rest[0]))
    elif kind == "M":
        marks.append((float(rest[0]), rest[1]))
        threads.append({})
    elif kind == "T" and threads:
        threads[-1][rest[0]] = int(rest[1])
frames.sort()
samples.sort()


def percentile(values, share):
    return values[min(int(len(values) * share), len(values) - 1)] if values else 0


def between(start, end):
    return [s for s in samples if start <= s[0] < end]


print(f"\n== {size} window")
for line in (folder / f"{size}.start").read_text().splitlines():
    print("  " + line)

print(f"\n  {'step':14}{'seconds':>8}{'peak':>6}{'mean':>6}{'end':>6}{'CPU':>8} |{'frames':>7}{'p50':>7}{'p95':>7}{'p99':>7}{'max':>7}{'late':>6} | {'ms of CPU a frame: main, render, all':>24}")
for i, (start, name) in enumerate(marks[:-1]):
    end = marks[i + 1][0]
    part = between(start, end)
    if not part:
        continue
    memory = [s[1] / MB for s in part]
    cpu = (part[-1][6] - part[0][6]) / 1e4 / max(part[-1][0] - part[0][0], 1e-3)
    shown = frames[bisect_left(frames, start):bisect_left(frames, end)]
    # A pause between two movements is not a late frame.
    gaps = sorted(g for g in (1000 * (b - a) for a, b in zip(shown, shown[1:])) if g < 120)
    spent = {k: threads[i + 1].get(k, 0) - v for k, v in threads[i].items()}
    main = max((v for k, v in spent.items() if k.startswith(("main", "MainThread", "other"))), default=0)
    render = sum(max(v, 0) for k, v in spent.items() if "TaoMetalRender" in k)
    count = max(len(shown), 1)
    costs = f"{main / 1000 / count:6.2f}{render / 1000 / count:6.2f}{sum(max(v, 0) for v in spent.values()) / 1000 / count:6.2f}" if len(shown) > 60 else ""
    print(
        f"  {name:14}{end - start:8.1f}{max(memory):6.0f}{sum(memory) / len(memory):6.0f}{memory[-1]:6.0f}{cpu:7.1f}% |"
        f"{len(shown):7}{percentile(gaps, .5):7.1f}{percentile(gaps, .95):7.1f}{percentile(gaps, .99):7.1f}{max(gaps, default=0):7.1f}"
        f"{sum(g > 12.5 for g in gaps):6} | {costs}"
    )
memory = [s[1] / MB for s in samples]
seconds = samples[-1][0] - samples[0][0]
print(f"  {'all':14}{seconds:8.1f}{max(memory):6.0f}{sum(memory) / len(memory):6.0f}{memory[-1]:6.0f}{(samples[-1][6] - samples[0][6]) / 1e4 / seconds:7.1f}% |{len(frames):7}")
worst = max(samples, key=lambda s: s[1])
print(f"  at the peak: graphics {worst[2] / MB:.0f} MB, malloc in use {worst[3] / MB:.0f} MB")


def number(text):
    scale = {"K": 1 / 1024, "M": 1, "G": 1024}
    return float(text[:-1]) * scale[text[-1]] if text[-1] in scale else float(text) / MB


print("\n  MB            counted  dirty+swapped  reclaimable  IOSurface (n)  graphics  malloc: in use  dirty  resident")
for word in ("opened", "used", "rested"):
    text = (folder / f"{size}-{word}.vmmap").read_text()
    rows = {}
    for line in text.split("REGION TYPE", 1)[1].split("MALLOC ZONE  ", 1)[0].splitlines():
        found = re.match(r"(.+?)\s{2,}(" + r"[\d.]+[KMG]?\s+" * 7 + r"\d+)", line)
        if found:
            rows[found[1].strip()] = [number(x) for x in found[2].split()[:7]] + [int(found[2].split()[7])]
    total = rows["TOTAL"]
    surfaces = [v for k, v in rows.items() if "IOSurface" in k]
    graphics = [v for k, v in rows.items() if "graphics" in k or "IOAccelerator" in k]
    malloc = [v for k, v in rows.items() if k.lower().startswith("malloc") and "metadata" not in k.lower() and "guard" not in k.lower()]
    zones = re.findall(r"^TOTAL\s+(.+)$", text, re.M)[-1].split()
    counted = number(re.search(r"Physical footprint:\s+(\S+)", text)[1])
    reclaimable = re.search(r"^\s*([\d.]+) (KB|MB|B)\s.*TOTAL", (folder / f"{size}-{word}.footprint").read_text(), re.M)
    clean = re.findall(r"^\s*([\d.]+) (KB|MB|GB|B)\s+([\d.]+) (KB|MB|GB|B)\s+([\d.]+) (KB|MB|GB|B)\s+\d+\s+TOTAL", (folder / f"{size}-{word}.footprint").read_text(), re.M)
    hidden = float(clean[0][4]) * {"B": 1 / MB, "KB": 1 / 1024, "MB": 1, "GB": 1024}[clean[0][5]] if clean else 0
    print(
        f"  {word:12}{counted:9.0f}{total[2] + total[3]:15.0f}{hidden:13.0f}{sum(v[2] + v[3] for v in surfaces):11.0f} ({sum(v[7] for v in surfaces)}){sum(v[2] + v[3] for v in graphics):10.0f}"
        f"{number(zones[5]):16.0f}{sum(v[2] + v[3] for v in malloc):7.0f}{sum(v[1] for v in malloc):10.0f}"
    )
