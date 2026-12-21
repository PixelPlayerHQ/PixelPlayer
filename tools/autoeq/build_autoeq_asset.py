#!/usr/bin/env python3
"""Builds the bundled AutoEq headphone correction asset.

Source: AutoEq by Jaakko Pasanen, https://github.com/jaakkopasanen/AutoEq (MIT License).
Only the pre-computed parametric results are used: results/INDEX.md (every profile with its
source and measurement rig), results/README.md (the recommended profile per headphone) and each
"<name> ParametricEQ.txt" (preamp + filters).

Output: a gzip'd UTF-8 text file (named .gzip, not .gz: the Android build stores .gz assets
decompressed under another name). Lines starting with '#' are comments. Every other line is one
profile, tab separated:

    name  source  rig  recommended(0|1)  preamp_db  filters

filters is a comma separated list of TYPE:FC_HZ:GAIN_DB:Q, TYPE being P (peaking),
L (low shelf) or H (high shelf). Values are copied verbatim from the AutoEq files.

Reproducible: the same AutoEq commit always yields the same bytes.

Usage:
    tools/autoeq/build_autoeq_asset.py [--repo PATH] [--ref COMMIT] [--out PATH]

Without --repo the script makes a sparse, blob-filtered clone of AutoEq into a temp directory
(only the index files and the ParametricEQ.txt files are downloaded, ~40 MB).
"""

import argparse
import gzip
import io
import re
import subprocess
import sys
import tempfile
from pathlib import Path
from urllib.parse import unquote

AUTOEQ_URL = "https://github.com/jaakkopasanen/AutoEq.git"
DEFAULT_OUT = Path(__file__).resolve().parents[2] / "app/src/main/assets/autoeq/autoeq_profiles.tsv.gzip"
FORMAT_VERSION = 1

# Names can hold unbalanced parentheses, so the link target runs up to the last ") by ".
INDEX_LINE = re.compile(r"^- \[(?P<name>.+?)\]\(\./(?P<path>.+)\) by (?P<source>.+?)(?: on .+)?$")
LINK = re.compile(r"^- \[.+?\]\(\./(?P<path>.+)\)$")
PREAMP = re.compile(r"^Preamp: (?P<gain>-?\d+(?:\.\d+)?) dB$")
FILTER = re.compile(
    r"^Filter \d+: ON (?P<type>PK|LSC|HSC) Fc (?P<fc>\d+(?:\.\d+)?) Hz "
    r"Gain (?P<gain>-?\d+(?:\.\d+)?) dB Q (?P<q>\d+(?:\.\d+)?)$"
)
TYPE_CODES = {"PK": "P", "LSC": "L", "HSC": "H"}


def run(*args, cwd=None):
    subprocess.run(args, cwd=cwd, check=True)


def clone(ref, target):
    run("git", "clone", "--quiet", "--filter=blob:none", "--no-checkout", AUTOEQ_URL, str(target))
    run("git", "sparse-checkout", "set", "--no-cone",
        "/LICENSE", "/results/INDEX.md", "/results/README.md", "/results/**/*ParametricEQ.txt", cwd=target)
    run("git", "checkout", "--quiet", ref, cwd=target)


def commit_of(repo):
    return subprocess.run(
        ["git", "rev-parse", "HEAD"], cwd=repo, check=True, capture_output=True, text=True
    ).stdout.strip()


def parse_parametric(path):
    preamp = None
    filters = []
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line:
            continue
        if m := PREAMP.match(line):
            preamp = m["gain"]
        elif m := FILTER.match(line):
            filters.append(f'{TYPE_CODES[m["type"]]}:{m["fc"]}:{m["gain"]}:{m["q"]}')
        else:
            raise ValueError(f"{path}: unexpected line {line!r}")
    if preamp is None or not filters:
        raise ValueError(f"{path}: missing preamp or filters")
    return preamp, filters


def build(repo):
    results = repo / "results"
    recommended = {
        unquote(m["path"])
        for line in (results / "README.md").read_text(encoding="utf-8").splitlines()
        if (m := LINK.match(line))
    }
    rows = []
    for line in (results / "INDEX.md").read_text(encoding="utf-8").splitlines():
        m = INDEX_LINE.match(line)
        if not m:
            continue
        rel = unquote(m["path"])
        parts = rel.split("/")
        if len(parts) != 3:
            raise ValueError(f"unexpected result path {rel!r}")
        source, rig, folder = parts
        name = m["name"]
        eq_file = results / rel / f"{folder} ParametricEQ.txt"
        if not eq_file.is_file():
            print(f"skipping {rel}: no ParametricEQ.txt", file=sys.stderr)
            continue
        preamp, filters = parse_parametric(eq_file)
        for field in (name, source, rig):
            if "\t" in field or "\n" in field:
                raise ValueError(f"field with tab/newline: {field!r}")
        rows.append((name, source, rig, "1" if rel in recommended else "0", preamp, ",".join(filters)))
    rows.sort(key=lambda r: (r[0].casefold(), r[3] != "1", r[1].casefold(), r[2].casefold()))
    return rows


def write(rows, commit, out):
    text = io.StringIO()
    text.write(f"#autoeq-profiles\tv{FORMAT_VERSION}\n")
    text.write(f"#source\t{AUTOEQ_URL}\t{commit}\n")
    text.write("#license\tMIT License, Copyright (c) 2018-2022 Jaakko Pasanen\n")
    for row in rows:
        text.write("\t".join(row))
        text.write("\n")
    out.parent.mkdir(parents=True, exist_ok=True)
    with open(out, "wb") as raw:
        # mtime=0 and no file name keep the output byte-for-byte reproducible.
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, compresslevel=9, mtime=0) as gz:
            gz.write(text.getvalue().encode("utf-8"))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--repo", type=Path, help="existing AutoEq checkout (with results/ checked out)")
    parser.add_argument("--ref", default="master", help="AutoEq commit or branch to clone (without --repo)")
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    args = parser.parse_args()

    if args.repo:
        repo = args.repo
        rows = build(repo)
        commit = commit_of(repo)
    else:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp) / "AutoEq"
            clone(args.ref, repo)
            rows = build(repo)
            commit = commit_of(repo)
    write(rows, commit, args.out)
    print(f"{len(rows)} profiles from AutoEq {commit} -> {args.out} ({args.out.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
