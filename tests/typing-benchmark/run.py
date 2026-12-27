#!/usr/bin/env python3
"""Evaluate the production English model on an ordinary JVM. Network is opt-in."""
import argparse
import csv
import hashlib
import math
import os
from pathlib import Path
import shutil
import statistics
import subprocess
import tempfile
from collections import defaultdict
from urllib.request import Request, urlopen

from cases import build, space_cases

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
EWT = "https://raw.githubusercontent.com/UniversalDependencies/UD_English-EWT/r2.15/"
MITTON = "https://titan.dcs.bbk.ac.uk/~roger/"
INPUTS = {
    "norvig1.txt": ("https://norvig.com/spell-testset1.txt", "a5a152f32d66001fd9762e6745357a744e415eae064bd8cb2f4a42471f850724"),
    "norvig2.txt": ("https://norvig.com/spell-testset2.txt", "72f64bbfa60ef1a41eabd408fb3f6daff6c54f1944cb919efbf1e1449296b0a3"),
    "aspell.dat": (MITTON + "aspell.dat", "0198fa5c343f82f0541ae39a0116b534e14bfadc54144377cadee2bd6d288988"),
    "wikipedia.dat": (MITTON + "wikipedia.dat", "061ec33aa12a4aea718a7bb121360812c8348770833e730124af1eecdc2cd380"),
    "ewt-dev.conllu": (EWT + "en_ewt-ud-dev.conllu", "14a82ce2c4c4648c3e7c4efc76872c85c5f4c39643fcb7f9c91a45a58157a270"),
    "ewt-test.conllu": (EWT + "en_ewt-ud-test.conllu", "0612e45914359e4b36d187ef2bfeaf66fc8933210925be985c5fbf6a9e311036"),
}


SPACE_LEXICON = {"en-US-701f0ba.tsv.gzip": (
    "https://raw.githubusercontent.com/new-human-shell/the-we-board/701f0ba903ed3442ed5025a2aa8adca6746ee05d/app/src/main/assets/typing/en-US.tsv.gzip",
    "cc7c579741c98014050b3c586a527fa767ac8e40713a768fc0d4d21f4ec298bc",
)}


def inputs(cache, download, manifest):
    cache.mkdir(parents=True, exist_ok=True)
    for filename, (url, expected) in manifest.items():
        path = cache / filename
        if not path.exists():
            if not download:
                raise SystemExit(f"Missing {path}. Run once with --download or supply this file manually.")
            with urlopen(Request(url, headers={"User-Agent": "WeBoard typing benchmark"}), timeout=90) as response:
                data = response.read()
            if hashlib.sha256(data).hexdigest() != expected:
                raise SystemExit(f"Unexpected digest from {url} for {filename}")
            path.write_bytes(data)
        if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
            raise SystemExit(f"Unexpected data in {path}, expected SHA-256 {expected}")


def summarize(result_path):
    groups = defaultdict(list)
    with result_path.open(encoding="utf-8") as data:
        for row in csv.reader(data, delimiter="\t", quoting=csv.QUOTE_NONE):
            _, group, _, _, query, intended, rank, replacement, ns, _ = row
            groups[group].append((query, intended, int(rank), replacement, int(ns) / 1e6))
    print("suite,n,top1,top2,top5,correct_auto,wrong_auto,ideal_saved_pct,p50_ms,p95_ms")
    for group, group_rows in groups.items():
        hits = [sum(0 < rank <= limit for _, _, rank, _, _ in group_rows) for limit in (1, 2, 5)]
        automatic = [(a.casefold() == t.casefold()) for _, t, _, a, _ in group_rows if a]
        saved = sum(max(0, len(t) - len(q) - 1) for q, t, rank, _, _ in group_rows if 0 < rank <= 2)
        total_letters = sum(len(t) for _, t, _, _, _ in group_rows)
        times = sorted(ms for _, _, _, _, ms in group_rows)
        print(group, len(times), *hits, sum(automatic), len(automatic) - sum(automatic),
              round(saved * 100 / total_letters, 2), round(statistics.median(times), 3),
              round(times[math.ceil(len(times) * .95) - 1], 3), sep=",")


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("--download", action="store_true", help="Fetch any missing version-pinned evaluation inputs")
    args.add_argument("--cache", type=Path, default=REPO / "build/typing-benchmark/data")
    args.add_argument("--source", type=Path, default=REPO, help="Source checkout with the model and its matching assets")
    args.add_argument("--out", type=Path, default=REPO / "build/typing-benchmark/results")
    args.add_argument("--split", choices=("regression", "dev", "holdout", "space-dev", "space-holdout", "all"), default="dev")
    options = args.parse_args()
    with_spaces = options.split == "all" or options.split.startswith("space-")
    manifest = {**INPUTS, **SPACE_LEXICON} if with_spaces else INPUTS
    inputs(options.cache, options.download, manifest)
    all_cases = build(options.cache, REPO / "tests", HERE / "dictionary-valid.txt")
    if with_spaces:
        all_cases.extend(space_cases(options.cache))
    src = options.source.resolve()
    app = src / "app/src/main/java"
    model = app / "org/weboard/ime/data"
    core = src / "core/src/main/java"
    options.out.mkdir(parents=True, exist_ok=True)
    compiler = [shutil.which("javac")] if shutil.which("javac") else ["java", "-m", "jdk.compiler/com.sun.tools.javac.Main"]
    with tempfile.TemporaryDirectory(prefix="weboard-typing-") as temp:
        classpath = Path(temp) / "classes"
        classpath.mkdir()
        sources = os.pathsep.join(map(str, (app, core, HERE / "stubs")))
        subprocess.run(compiler + ["-encoding", "UTF-8", "-source", "17", "-target", "17",
                                   "-d", classpath, "-sourcepath", sources,
                                   HERE / "Benchmark.java", model / "TypingModel.java"], check=True)
        for split in ("regression", "dev", "holdout", "space-dev", "space-holdout"):
            if options.split not in ("all", split):
                continue
            cases = Path(temp) / f"{split}.tsv"
            selected = ["\t".join(row) for row in all_cases if row[0] == split]
            cases.write_text("\n".join(selected) + "\n", encoding="utf-8")
            result = options.out / f"{split}.tsv"
            subprocess.run(["java", "-XX:-UsePerfData", "-Xmx350m", "-cp", classpath, "org.weboard.ime.data.Benchmark",
                            src / "app/src/main/assets", cases, result], check=True)
            print(f"{split} ({len(selected)} cases, input SHA-256 {hashlib.sha256(cases.read_bytes()).hexdigest()})")
            summarize(result)


if __name__ == "__main__":
    main()
