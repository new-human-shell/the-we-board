"""Generate predeclared English workloads using Python's fixed-seed random generator."""
import random
import re
from math import hypot

WORD = re.compile(r"[A-Za-z]+")
TOKEN = re.compile(r"[A-Za-z']{2,22}")
KEYS = {ch: (i + offset, row) for row, (keys, offset) in enumerate(
    [("qwertyuiop", 0), ("asdfghjkl", .25), ("zxcvbnm", .75)]) for i, ch in enumerate(keys)}


def spelling_pairs(source):
    target = ""
    for raw in source.read_text(encoding="latin-1").splitlines():
        value = raw.strip()
        if value.startswith("$"):
            target = value[1:]
        elif (TOKEN.fullmatch(value) and TOKEN.fullmatch(target) and len(target) >= 3
              and value.lower() != target.lower()):
            yield value, target


def mutate(word, kind, rng):
    word = word.lower()
    i = rng.randrange(len(word))
    ch = word[i]
    if kind == 0:
        x, y = KEYS[ch]
        near = [c for c, (xx, yy) in KEYS.items() if c != ch and hypot(xx - x, yy - y) <= 1.5]
        return word[:i] + rng.choice(near) + word[i+1:]
    if kind == 1:
        return word[:i] + word[i+1:]
    if kind == 2:
        return word[:i] + ch + word[i:]
    for offset in range(len(word) - 1):
        j = (i + offset) % (len(word) - 1)
        if word[j] != word[j+1]:
            return word[:j] + word[j:j+2][::-1] + word[j+2:]
    return word


def treebank(path, rng):
    contexts, longer = [], []
    for sentence in path.read_text(encoding="utf-8").split("\n\n"):
        tokens = []
        for raw in sentence.splitlines():
            fields = raw.split("\t")
            if len(fields) == 10 and fields[0].isdigit():
                tokens.append(fields[1])
        trigrams = [tuple(tokens[i-2:i+1]) for i in range(2, len(tokens))
                    if all(WORD.fullmatch(w) for w in tokens[i-2:i+1]) and len(tokens[i]) <= 18]
        if trigrams:
            contexts.append(rng.choice(trigrams))
        choices = [x for x in trigrams if 5 <= len(x[2]) <= 16]
        if choices:
            longer.append(rng.choice(choices))
    rng.shuffle(longer)
    rng.shuffle(contexts)
    return contexts, longer


def build(data, tests, controls):
    rng = random.Random(837142)
    rows, reserved = [], set()
    for corpus in ("norvig1", "norvig2"):
        for line in (data / (corpus + ".txt")).read_text().splitlines():
            target, inputs = line.split(":")
            for query in inputs.split():
                rows.append(("regression", corpus, "", "", query, target))
                reserved.update([query.lower(), target.lower()])
    for line in (tests / "english-thumb-errors.tsv").read_text().splitlines():
        if line and not line.startswith("#"):
            query, target = line.split("\t")
            rows.append(("regression", "thumb542", "", "", query, target))
            reserved.update([query.lower(), target.lower()])
    for word in (tests / "english-keep-literal.txt").read_text().splitlines():
        if word and not word.startswith("#"):
            rows.append(("regression", "keep-literal", "", "", word, word))
    for split, corpus in [("dev", "aspell.dat"), ("holdout", "wikipedia.dat")]:
        pairs = sorted(set(spelling_pairs(data / corpus)))
        rng.shuffle(pairs)
        count = 0
        for query, target in pairs:
            if target.lower() in reserved or query.lower() in reserved:
                continue
            rows.append((split, "observed-spelling", "", "", query, target))
            reserved.update([target.lower(), query.lower()])
            count += 1
            if count == 450:
                break
    for split, source in [("dev", "dev"), ("holdout", "test")]:
        contexts, longer = treebank(data / ("ewt-" + source + ".conllu"), rng)
        for a, b, target in contexts[:550]:
            rows.append((split, "next-word", a, b, "", target))
            rows.append((split, "context-2-keys", a, b, target[:2], target))
        chosen = set()
        for a, b, target in longer:
            if target.lower() in chosen:
                continue
            chosen.add(target.lower())
            prefix = target[:max(3, (len(target) + 1) // 2)]
            edit = len(chosen) % 4
            misspelled = mutate(prefix, edit, rng)
            for label, query in [("prefix", prefix), ("typo-prefix", misspelled)]:
                rows.append((split, label, "", "", query, target))
                rows.append((split, label + "-context", a, b, query, target))
            rows.append((split, "one-edit-context", a, b, mutate(target, edit, rng), target))
            rows.append((split, "literal", a, b, target, target))
            if len(chosen) == 375:
                break
    for word in controls.read_text().splitlines():
        if word and not word.startswith("#"):
            rows.append(("regression", "dictionary-valid", "", "", word, word))
    return rows


def space_cases(data):
    """Actual consecutive words with a documented space and individually familiar spellings."""
    import gzip

    with gzip.open(data / "en-US-701f0ba.tsv.gzip", "rt", encoding="utf-8") as source:
        lexicon = {cells[0]: int(cells[1]) for line in source if (cells := line.split("\t"))}
    seen = set()
    rng = random.Random(921217)
    rows = []
    for split, source in (("space-dev", "dev"), ("space-holdout", "test")):
        candidates = []
        for sentence in (data / ("ewt-" + source + ".conllu")).read_text(encoding="utf-8").split("\n\n"):
            tokens, multiword = [], set()
            for raw in sentence.splitlines():
                cells = raw.split("\t")
                if len(cells) != 10:
                    continue
                identifier = cells[0]
                if "-" in identifier:
                    first, last = map(int, identifier.split("-"))
                    multiword.update(range(first, last + 1))
                elif identifier.isdigit():
                    tokens.append((int(identifier), cells[1], cells[9]))
            pairs = []
            for i in range(len(tokens) - 1):
                left_id, left, attrs = tokens[i]
                right_id, right, _ = tokens[i+1]
                if left_id in multiword or right_id in multiword or "SpaceAfter=No" in attrs:
                    continue
                joined = left + right.lower()
                if not (2 <= len(left) and 2 <= len(right) and 5 <= len(joined) <= 22
                        and WORD.fullmatch(joined) and joined.lower() not in lexicon
                        and min(lexicon.get(left.lower(), 0), lexicon.get(right.lower(), 0)) >= 110):
                    continue
                previous = tokens[i-1][1] if i >= 1 and WORD.fullmatch(tokens[i-1][1]) else ""
                older = tokens[i-2][1] if previous and i >= 2 and WORD.fullmatch(tokens[i-2][1]) else ""
                pairs.append((split, "missing-space", older, previous, joined, left + " " + right))
            if pairs:
                candidates.append(rng.choice(pairs))
        rng.shuffle(candidates)
        count = 0
        for row in candidates:
            key = row[4].lower()
            if key in seen:
                continue
            seen.add(key)
            rows.append(row)
            count += 1
            if count == 350:
                break
    return rows
