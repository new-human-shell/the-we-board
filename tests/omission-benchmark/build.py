"""Reproduce disjoint omitted-letter tests from pinned corpora and previous benchmark inputs."""
import argparse
from collections import Counter, defaultdict
import csv
import gzip
import hashlib
from pathlib import Path
import random
import re
import sys

HERE = Path(__file__).resolve().parent
SPACE = HERE.parent / 'space-benchmark'
sys.path.insert(0, str(SPACE))
from freeze import ADDITIONAL, INPUTS, OLDER_SUITE, ROOT, SPACE_LEXICON, build, inputs

RAW = 'https://raw.githubusercontent.com/'
WEBOARD = RAW + 'new-human-shell/the-we-board/'
SOURCES = {
    'lines.conllu': (RAW + 'UniversalDependencies/UD_English-LinES/9c1e6e98512f5f198f1689b64ffb165f211ae39f/en_lines-ud-train.conllu',
                     '27609ded288bf3704def21f18d227e3f40957b4981174411f6bed34acf3025b6'),
    'pud.conllu': (RAW + 'UniversalDependencies/UD_English-PUD/983e95d27587d5a6f883aa2a170f6b09bd039695/en_pud-ud-test.conllu',
                   'd6dfadd37e944baad72cec02020c177a5b8f13f0451a16137cb1885e8813aa1f'),
    'en-US-137.tsv.gzip': (WEBOARD + '9a8e53cf03c3129a9528a19a7627c7987c12c749/app/src/main/assets/typing/en-US.tsv.gzip',
                           '7bee84bb3bb89daff9fa408db73e64d18be46add56a448d0c17728cc8c585354'),
    'space-study.tsv': (WEBOARD + '7fb1b01c869aabb35d2e236bf3bb8cb11ef2d85b/tests/space-study/cases.tsv',
                        '9f93642cf5b382a6c67c3684d025cf303e3ea9c62f0a80c547eaa311307b217c'),
    'replayed-25.tsv': (WEBOARD + '7fb1b01c869aabb35d2e236bf3bb8cb11ef2d85b/reports/space/replayed-25.tsv',
                        '26af66d4044f51d8ada14a40b15154ac0468bddf3250c18a85b157b7ca8fa548')
}
EXPECTED = {
    'dev': '0d51d2e0f354aee5a9729131ec213fd38dd292ce7d44f2941909a5da054e2a31',
    'blind': 'a8f1ceab27b9a008d07b9b15fdeef55b2ac3f91cbc701fe0d6c9154d40a3621e',
    'prefix': '79787ee7dc417a3d8547a00d48f24ccd8fbb8fc29f7dfa352e5a21deac037a6c',
    'prefix-dev': '564ceaa2f9fb88eb1f4a919139d3ec07ab35430d64de7484288e8be5ca79089e',
    'safety': 'df07c90066e319c2c1230f9019864ee5301dd749e0cec93c7bd775d3f8f3da6f'
}
WORD = re.compile(r'[A-Za-z]{2,20}\Z').fullmatch


def read_rows(path):
    with path.open(encoding='utf-8') as source:
        return list(csv.reader(source, delimiter='\t', quoting=csv.QUOTE_NONE))


def exclusions(cache):
    old = build(cache, ROOT / 'tests', OLDER_SUITE / 'dictionary-valid.txt')
    # The original exclusion snapshot predates the supplemental dictionary-valid rows.
    used_queries = {r[4].lower() for r in old if r[1] != 'dictionary-valid'}
    for partition in ('dev', 'blind', 'guard'):
        used_queries.update(r[4].lower() for r in read_rows(cache / f'space-{partition}.tsv'))
    used_targets = set()
    for file, start, col in [('space-study.tsv', 0, 5), ('replayed-25.tsv', 1, 2)]:
        for row in read_rows(cache / file)[start:]:
            used_queries.add(row[col].lower())
            used_targets.add(row[col + 1].lower())
    return used_queries, used_targets


def tokens(path):
    rows = []
    for sentence in path.read_text(encoding='utf-8').split('\n\n'):
        words = [r.split('\t') for r in sentence.splitlines() if r.split('\t')[0].isdigit()]
        for older, previous, token in zip(words, words[1:], words[2:]):
            if all(WORD(x[1]) for x in (older, previous, token)):
                rows.append((older[1], previous[1], token[1], token[3]))
    return rows


def observations(path, lexicon):
    targets = defaultdict(set)
    intended = ''
    for line in path.read_text(encoding='latin-1').splitlines():
        if line.startswith('$'):
            intended = line[1:].strip().lower()
            continue
        if not line.strip():
            continue
        query = line.split()[0].lower()
        if not (WORD(query) and WORD(intended)) or query in lexicon or lexicon.get(intended, 0) < 75:
            continue
        if len(intended) == len(query) + 1 and any(query == intended[:i] + intended[i+1:] for i in range(len(intended))):
            targets[query].add(intended)
    return sorted((query, next(iter(options))) for query, options in targets.items() if len(options) == 1)


def partition(split, corpus, observed, seed, lexicon, used_queries, used_targets):
    rng = random.Random(seed)
    passages = tokens(corpus)
    rng.shuffle(passages)
    contexts = {}
    for older, previous, target, pos in passages:
        if pos not in ('PROPN', 'SYM', 'X'):
            contexts.setdefault(target, (older, previous))
    rows = []

    def take(query, target):
        if query in used_queries or target in used_targets:
            return False
        used_queries.add(query)
        used_targets.add(target)
        return True

    spelled = observations(observed, lexicon)
    rng.shuffle(spelled)
    for query, target in spelled:
        if take(query, target):
            rows.append((split, 'observed', '', '', query, target))
            if len(rows) == 100:
                break

    pools = defaultdict(list)
    for older, previous, target, pos in passages:
        if pos in ('PROPN', 'SYM', 'X') or not target.islower() or not 4 <= len(target) <= 18 or lexicon.get(target, 0) < 85:
            continue
        for i, letter in enumerate(target):
            if i and letter == target[i-1]:
                continue
            query = target[:i] + target[i+1:]
            location = 'initial' if i == 0 else 'final' if i == len(target)-1 else 'interior'
            group = location + ('-word' if query in lexicon else '-nonword')
            pools[group].append((older, previous, query, target))
    for group in sorted(pools):
        rng.shuffle(pools[group])

    # Round-robin sampling prevents one stratum exhausting the common shorter targets.
    counts = Counter()
    while True:
        added = False
        for group in sorted(pools):
            if counts[group] >= 80:
                continue
            while pools[group]:
                older, previous, query, target = pools[group].pop()
                if take(query, target):
                    rows.append((split, group, older, previous, query, target))
                    counts[group] += 1
                    added = True
                    if query in contexts and query in lexicon:
                        rows.append((split, 'same-keys-literal', *contexts[query], query, query))
                    break
        if not added:
            break
    for group, limit in [('natural-literal', 150), ('proper-name', 80)]:
        for older, previous, word, pos in passages:
            key = word.lower()
            if (pos == 'PROPN') != (group == 'proper-name') or key in used_queries or key in used_targets:
                continue
            if group == 'natural-literal' and (not word.islower() or lexicon.get(word, 0) < 65):
                continue
            rows.append((split, group, older, previous, word, word))
            used_queries.add(key)
            limit -= 1
            if not limit:
                break
    rng.shuffle(rows)
    return rows


def safety(cases):
    seen = {r[4].lower() for rows in cases.values() for r in rows}
    rows = []
    for line in (HERE / 'safety.txt').read_text().splitlines():
        if line.startswith('#'):
            continue
        group, context, *words = line.split('|')
        for word in words:
            if word not in seen:
                rows.append(('safety', group, *context.split(), word, word))
                seen.add(word)
    return rows


def prefixes(cases, forms):
    seen = {s.lower() for rows in cases.values() for row in rows for s in row[4:6]}
    extensions = defaultdict(set)
    for word, (weight, display) in forms.items():
        if weight >= 85 and display == word:
            for n in (4, 5, 6, 7, 8):
                if len(word) > n:
                    extensions[word[:n]].add(word)
    pools = defaultdict(list)
    for prefix, words in extensions.items():
        if prefix in seen or prefix in forms or len({w.rstrip('s') for w in words}) < 3:
            continue
        group = 'one-letter-extension' if any(len(w) == len(prefix) + 1 for w in words) else 'longer-extensions'
        pools[(group, min(len(prefix), 7))].append(prefix)
    rng = random.Random(89162718)
    sealed, dev = [], []
    for (group, length), words in sorted(pools.items()):
        rng.shuffle(words)
        label = f'{group}-{length}'
        for out, split, sample in [(sealed, 'prefix', words[:40]), (dev, 'prefix-dev', words[40:60])]:
            out.extend((split, label, '', '', word, word) for word in sample)
    rng.shuffle(sealed)
    return sealed, dev


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, required=True)
    parser.add_argument('--download', action='store_true')
    args = parser.parse_args()
    cache = args.cache
    inputs(cache, args.download, {**INPUTS, **SPACE_LEXICON, **ADDITIONAL, **SOURCES})
    used = exclusions(cache)
    lexicon, forms = {}, {}
    with gzip.open(cache / 'en-US-137.tsv.gzip', 'rt', encoding='utf-8') as file:
        for line in file:
            f = line.rstrip('\n').split('\t')
            key = f[0]
            lexicon[key] = int(f[1])
            if key.isascii() and key.isalpha() and key.islower():
                forms[key] = (int(f[1]), f[2] if len(f) > 2 and f[2] else key)
    batches = {}
    for split, corpus, observed, seed in [('dev','lines.conllu','wikipedia.dat',813610),
                                           ('blind','pud.conllu','missp.dat',560799)]:
        batches[split] = partition(split, cache / corpus, cache / observed, seed, lexicon, *used)
    batches['safety'] = safety(batches)
    batches['prefix'], batches['prefix-dev'] = prefixes(batches, forms)
    for name, rows in batches.items():
        data = ''.join('\t'.join(r) + '\n' for r in rows).encode()
        if hashlib.sha256(data).hexdigest() != EXPECTED[name]:
            raise ValueError(f'Unexpected partition {name}')
        (cache / f'omission-{name}.tsv').write_bytes(data)
        print(name, len(rows), EXPECTED[name])


if __name__ == '__main__':
    main()
