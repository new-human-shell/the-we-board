#!/usr/bin/env python3
"""Rebuild the offline English prediction table using Python's standard library."""
import argparse
from collections import Counter, defaultdict
import gzip
import hashlib
import json
import math
from pathlib import Path
import re
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/typing"
CACHE = ROOT / "build/english-context/oanc.zip"
REVISION = "0e93b4f9a19a9931fe00799c404269259068c848"
SOURCE = "https://codeload.github.com/jly02/ngram/zip/" + REVISION
# Hash member names and contents below rather than GitHub's regenerable zip envelope.
INPUT_DIGEST = "6f69adead3440ec7e25c27a3eca988e55854280bd14d8613d2a5d4b4f9344e93"
SECTIONS = re.compile(r"[A-Za-z]+(?:'[A-Za-z]+)*|[^\sA-Za-z]+")
FILLERS = {"uh", "um", "huh", "hum", "uhh", "uhm", "hmm"}
SPOKEN = re.compile(r"sw\d+-ms98-[ab]-trans\.txt")
ARTICLES = re.compile(r"Article(?:IP_)?\d+\.txt")


TASKMASTER = ("https://raw.githubusercontent.com/google-research-datasets/Taskmaster/"
              "d92cb6af3005f1dc09c39e75e7daf4a04905e00b/TM-1-2019/")
TASK_FILES = {
    "self-dialogs.json": "1e590ed0ccee279e40c2fb9e083d3b9417477c6bfe35ce5b2277167698dd858d",
    "train-dev-test/train.csv": "88e48f53524ed123dfc57733ccc23f80e176d1e057d7ea46a62a01ddce02626e",
}
# The telephone transcripts omit punctuation around fillers and false starts.
DISCOURSE = re.compile(r"\byou know\b|\bi mean\b")
QUESTION = re.compile(r"\b(?:do|did|don't|didn't|would|how|let|what|if|as|unless|sure|that) $")

def written_requests(directory):
    for name, expected in TASK_FILES.items():
        local = directory / Path(name).name
        if not local.exists():
            urllib.request.urlretrieve(TASKMASTER + name, local)
        if hashlib.sha256(local.read_bytes()).hexdigest() != expected:
            raise ValueError("Taskmaster input digest mismatch: " + name)
    train = {s.strip(",") for s in (directory / "train.csv").read_text().splitlines()}
    for dialogue in json.loads((directory / "self-dialogs.json").read_bytes()):
        if dialogue["conversation_id"] in train:
            yield [u["text"] for u in dialogue["utterances"] if u["speaker"] == "USER"]


def dictionary():
    spellings = {}
    baseline = {}
    with gzip.open(ASSETS / "en-US.tsv.gzip", "rt", encoding="utf-8") as words:
        for line in words:
            fields = line.rstrip("\n").split("\t")
            key = fields[0]
            display = fields[2] if len(fields) > 2 and fields[2] else key
            if (re.fullmatch("[a-z]+(?:'[a-z]+)*", key) and key not in FILLERS
                    and (display == key or display == "I" or display.startswith("I'"))):
                spellings[key] = display
                if len(fields) > 3:
                    baseline[key] = fields[3].lower().split()
    return spellings, baseline


def tokens(line, words, spoken):
    normalized = line.lower().replace("’", "'").replace("‘", "'")
    if spoken:
        def discourse(match):
            if match.group() == "you know" and QUESTION.search(normalized[:match.start()]):
                return match.group()
            return "|"
        normalized = DISCOURSE.sub(discourse, normalized)
    for token in SECTIONS.findall(normalized):
        yield token if token in words else None


def documents(archive):
    digest = hashlib.sha256()
    with zipfile.ZipFile(archive) as data:
        for path in sorted(data.namelist()):
            name = path.rsplit("/", 1)[-1]
            spoken = SPOKEN.fullmatch(name)
            if "/oanc/" not in path or not (spoken or ARTICLES.fullmatch(name)):
                continue
            raw = data.read(path)
            digest.update(name.encode("ascii") + b"\0" + hashlib.sha256(raw).digest())
            # Entire articles / conversations hold out together. There is no cross-turn context.
            holdout = int.from_bytes(hashlib.sha256(name.encode()).digest()[:4], "big") % 20 == 0
            yield spoken, holdout, raw.decode("utf-8").splitlines()
    checksum = digest.hexdigest()
    if checksum != INPUT_DIGEST:
        raise ValueError("OANC input digest mismatch: " + checksum)


def collect(archive, words, evaluate):
    counts = defaultdict(Counter)
    frequencies = Counter()
    held = [Counter(), Counter()]
    docs = Counter()
    def add(lines, spoken, weight, holdout=False):
        for line in lines:
            older = previous = None
            for word in tokens(line, words, spoken):
                if word and previous and not (spoken and word == previous):
                    if holdout:
                        held[int(bool(spoken))][older or "", previous, word] += 1
                    else:
                        counts[previous][word] += weight
                        frequencies[word] += weight
                        if older:
                            counts[older + " " + previous][word] += weight
                if spoken and word == previous:
                    older = None
                else:
                    older, previous = previous, word

    for spoken, holdout, lines in documents(archive):
        docs[("telephone" if spoken else "article", "held" if holdout else "training")] += 1
        if holdout and not evaluate:
            continue
        # Conversational speech is the largest source, supplemented with edited prose.
        add(lines, bool(spoken), 2 if spoken else 1, holdout)
    for lines in written_requests(archive.parent):
        docs["written requests", "training"] += 1
        add(lines, False, 1)
    # Keep the project's editable everyday phrases as a small prior for their exact contexts.
    for line in (ROOT / "words/conversation.txt").read_text().splitlines():
        if line.startswith("en-US "):
            add([line[6:]], False, 36)
    print("Documents:", sorted(docs.items()))
    return counts, frequencies, held


def build(counts, frequencies):
    total = frequencies.total()
    rows = {}
    # Bigram backoff distributions must precede trigram interpolation.
    for length in (1, 2):
        for context, following in counts.items():
            if context.count(" ") + 1 != length:
                continue
            support = following.total()
            min_events = 12 if length == 1 else 24
            if support < min_events:
                continue
            prior = {}
            if length == 2:
                previous = context.split(" ", 1)[1]
                prior = rows.get(previous, {})
                if not prior:
                    continue
            smoothing = 14 if length == 2 else 8
            options = {word for word, count in following.items() if count >= (4 if length == 2 else 3)}
            options.update(prior)
            scored = []
            observed = False
            for word in options:
                background = prior[word][0] if word in prior else frequencies[word] / total
                probability = (following[word] + smoothing * background) / (support + smoothing)
                if following[word] >= 4 and probability > 0.035 and probability > background * 1.5:
                    observed = True
                # Conditional probability controls order. Contextual lift controls correction bonus.
                lift = math.log2(max(1, probability * total / frequencies[word]))
                strength = round(min(32, 70 * math.sqrt(probability)) * min(1, (lift + 1) / 5))
                scored.append((word, probability, max(1, strength)))
            if not scored or (length == 2 and not observed):
                continue
            limit = 14 if length == 1 else 8
            scored.sort(key=lambda item: (-item[1], item[0]))
            # Leave the next-word leaders in order, then keep credible alternatives for
            # letters that those leaders miss when the user starts typing the next word.
            selected = scored[:limit]
            if support >= 60:
                initials = Counter(item[0][0] for item in selected)
                for item in scored[limit:]:
                    word, probability, _ = item
                    slots = 2 if support >= 1000 else 1
                    if (initials[word[0]] < slots and following[word] >= 6
                            and probability >= 0.001):
                        selected.append(item)
                        initials[word[0]] += 1
                        if len(selected) >= limit + 14:
                            break
            rows[context] = {word: (p, strength) for word, p, strength in selected}
    return rows


def add_messages(rows, words):
    """Apply short, original messaging cues after training, before evaluation."""
    seen = set()
    for line in (ROOT / "words/english-messages.tsv").read_text(encoding="ascii").splitlines():
        if not line or line.startswith("#"):
            continue
        contexts, entries = line.split("\t")
        choices = entries.split()
        if not choices or len(set(choices)) != len(choices) or set(choices) - words.keys():
            raise ValueError("Invalid message completions: " + entries)
        for key in contexts.split("|"):
            if (key in seen or not re.fullmatch("[a-z']+ [a-z']+", key)
                    or set(key.split()) - words.keys() or key.split()[1] in choices):
                raise ValueError("Invalid message context: " + key)
            seen.add(key)
            # Keep learned strengths, including the one-word backoff where there
            # was no exact row. New choices have modest bonuses, below the minimum
            # phrase evidence needed to change a correctly spelled word.
            prior = rows.get(key, rows.get(key.split()[1], {}))
            # Mix learned alternatives into the expanded list; dict insertion
            # order keeps the earlier rank when both sources predict a word.
            others = [w for w in prior if w not in choices[:4]]
            order = choices[:4] + others[:2] + choices[4:] + others[2:]
            rows[key] = {w: prior.get(w, (None, 11 if i < 2 else 7))
                         for i, w in enumerate(order)}


def evaluate(held, rows, baseline):
    for name, events in zip(("written", "telephone"), held):
        trials = Counter()
        for (older, previous, target), count in events.items():
            trials["tokens"] += count
            current = rows.get(older + " " + previous, rows.get(previous, {}))
            before = baseline.get(previous, [])
            for start in (0, 1, 2):
                if len(target) <= start:
                    continue
                trials[start, "count"] += count
                for label, candidates in (("previous", before), ("context", current)):
                    matches = [w for w in candidates if w.startswith(target[:start])][:2]
                    if target in matches:
                        trials[start, label] += count
        print(name, trials["tokens"], "targets; top-two recall by number of prefix letters")
        for start in range(3):
            n = trials[start, "count"]
            print(start, "baseline %.2f%%, context %.2f%%" % (
                100 * trials[start, "previous"] / n, 100 * trials[start, "context"] / n))


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("--archive", type=Path, default=CACHE)
    args.add_argument("--evaluate", action="store_true", help="report recall on 5% held-out documents")
    options = args.parse_args()
    if not options.archive.exists():
        options.archive.parent.mkdir(parents=True, exist_ok=True)
        temp = options.archive.with_suffix(".part")
        urllib.request.urlretrieve(SOURCE, temp)
        temp.replace(options.archive)
    words, baseline = dictionary()
    counts, frequencies, held = collect(options.archive, words, options.evaluate)
    rows = build(counts, frequencies)
    add_messages(rows, words)
    dest = ASSETS / "english-context.tsv"
    with dest.open("w", encoding="ascii", newline="\n") as out:
        for context, options_for_word in sorted(rows.items()):
            entries = [words[w] + ":" + str(strength) for w, (_, strength) in options_for_word.items()]
            out.write(context + "\t" + " ".join(entries) + "\n")
    print(len(rows), "contexts,", dest.stat().st_size, "bytes")
    if options.evaluate:
        evaluate(held, rows, baseline)


if __name__ == "__main__":
    main()
