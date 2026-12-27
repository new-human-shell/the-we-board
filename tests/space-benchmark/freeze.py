"""Reproduce the keyboard SPACE evaluation partitions without bundling third-party text."""
import argparse
from collections import Counter, defaultdict
import gzip
import hashlib
from pathlib import Path
import random
import re
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
OLDER_SUITE = HERE.parent / 'typing-benchmark'
sys.path.insert(0, str(OLDER_SUITE))
from cases import build, mutate, space_cases
from run import INPUTS, SPACE_LEXICON, inputs

GUM = 'https://raw.githubusercontent.com/UniversalDependencies/UD_English-GUM/r2.15/en_gum-ud-'
SPELLING = 'https://titan.dcs.bbk.ac.uk/~roger/'
BASELINE = 'f61fc34bb1464e4a49cae66d7d8f87c5c183f83d'
ADDITIONAL = {
    'gum-dev.conllu': (GUM + 'dev.conllu', '6625c7dcdf8440cc8d098aef13e84ed5585c7a9484c47a07ac9f15e73a6b02a6'),
    'gum-test.conllu': (GUM + 'test.conllu', '99deb5746618d8ab83e5cafc2d07851e76389b2c8babf5ad9e5ef176a4619114'),
    'missp.dat': (SPELLING + 'missp.dat', 'ed7d8c91961a1201632351943571e77af2011cdf45d24304c4d7cad6cf77ea15'),
    'holbrook.dat': (SPELLING + 'holbrook-missp.dat', 'e2f0f0564954d049a1f663f3c7e72899382570a4fe575015169b1117de85ae3c'),
    'en-US-136.tsv.gzip': (f'https://raw.githubusercontent.com/new-human-shell/the-we-board/{BASELINE}/app/src/main/assets/typing/en-US.tsv.gzip', 'b1b7813705b80086ccce9b3788b0725b820b4356205a31d392876718bc990e46'),
}
EXPECTED = {
    'dev': 'a7297c2e83cb8ab37b5d3552c81cb1717ee6b0f3d9d163a0afecd5ad6048235a',
    'blind': '051e8c76d66cec853c95b60ec628f625fb6ef71d07a34e6681e8b2bfa53e1b4d',
}


def observations(path, lexicon):
    possible = defaultdict(set)
    target = ''
    for line in path.read_text(encoding='latin-1').splitlines():
        if line.startswith('$'):
            target = line[1:].strip()
            continue
        query = line.split()[0] if line.strip() else ''
        if (query != target and re.fullmatch('[a-z]{3,20}', query)
                and re.fullmatch('[a-z]{3,20}', target)):
            possible[query].add(target)
    return sorted((query, next(iter(targets))) for query, targets in possible.items()
                  if len(targets) == 1 and lexicon.get(next(iter(targets)), 0) >= 80)


def passages(path, lexicon):
    words, phrases = [], []
    for sentence in path.read_text(encoding='utf-8').split('\n\n'):
        tokens, multiword = [], set()
        for row in sentence.splitlines():
            fields = row.split('\t')
            if len(fields) != 10:
                continue
            if '-' in fields[0]:
                first, last = map(int, fields[0].split('-'))
                multiword.update(range(first, last + 1))
            elif fields[0].isdigit():
                tokens.append(fields)
        for i in range(2, len(tokens)):
            token = tokens[i]
            if int(token[0]) in multiword:
                continue
            older, previous, word = (tokens[j][1] for j in (i-2, i-1, i))
            if all(s.isascii() and s.isalpha() for s in (older, previous, word)):
                words.append((older, previous, word, token[3]))
            if i+1 == len(tokens) or int(tokens[i+1][0]) in multiword or 'SpaceAfter=No' in token[9]:
                continue
            right = tokens[i+1][1]
            joined = word + right
            if (all(re.fullmatch('[a-z]{2,}', w) and lexicon.get(w, 0) >= 110 for w in (word, right))
                    and joined not in lexicon and len(joined) <= 21):
                phrases.append((older if older.isalpha() else '', previous if previous.isalpha() else '',
                                joined, word + ' ' + right))
    return words, phrases


def generate(cache):
    rng = random.Random(46932384)
    with gzip.open(cache / 'en-US-136.tsv.gzip', 'rt', encoding='utf-8') as stream:
        lexicon = {cells[0]: int(cells[1]) for line in stream if (cells := line.rstrip('\n').split('\t'))}
    prior = build(cache, ROOT / 'tests', OLDER_SUITE / 'dictionary-valid.txt') + space_cases(cache)
    used = {row[4].lower() for row in prior}
    partitions = {}
    for split, gum, spelling in [('dev', 'dev', 'missp.dat'), ('blind', 'test', 'holbrook.dat')]:
        rows, counts = [], Counter()

        def add(group, older, previous, query, intended, limit):
            key = query.lower()
            if counts[group] < limit and key not in used:
                used.add(key)
                rows.append((split, group, older, previous, query, intended))
                counts[group] += 1

        errors = observations(cache / spelling, lexicon)
        rng.shuffle(errors)
        for query, intended in errors:
            if query in lexicon:
                add('real-word-ambiguous', '', '', query, query, 75)
            else:
                add('observed-misspellings', '', '', query, intended, 350)

        tokens, joins = passages(cache / f'gum-{gum}.conllu', lexicon)
        rng.shuffle(tokens)
        rng.shuffle(joins)
        for older, previous, query, intended in joins:
            add('missing-space', older, previous, query, intended, 180)
        for older, previous, target, pos in tokens:
            if not 4 <= len(target) <= 16:
                continue
            if pos == 'PROPN':
                add('names', older, previous, target, target, 110)
                continue
            if not target.islower() or target not in lexicon:
                continue
            add('literal-corpus', older, previous, target, target, 250)
            if lexicon[target] < 100:
                continue
            query = mutate(target, rng.randrange(4), rng)
            if query not in lexicon:
                add('one-thumb-edit', older, previous, query, target, 400)
            query = mutate(query, rng.randrange(4), rng)
            if query not in lexicon:
                add('two-thumb-edits', older, previous, query, target, 260)
        partitions[split] = rows

    for line in (HERE / 'controls.tsv').read_text(encoding='utf-8').splitlines():
        group, words = line.split('\t')
        ordered = sorted(set(words.split()), key=lambda w: hashlib.sha256(('space-key-guard42/'+w).encode()).digest())
        for i, word in enumerate(ordered):
            if word.lower() not in used:
                split = ('dev', 'blind')[i % 2]
                partitions[split].append((split, group, '', '', word, word))
                used.add(word.lower())
    return partitions


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache', type=Path, default=ROOT / 'build/space-benchmark/data')
    parser.add_argument('--download', action='store_true', help='Fetch missing pinned data from the named publishers')
    args = parser.parse_args()
    inputs(args.cache, args.download, {**INPUTS, **SPACE_LEXICON, **ADDITIONAL})
    for split, rows in generate(args.cache).items():
        data = ''.join('\t'.join(row) + '\n' for row in rows).encode()
        digest = hashlib.sha256(data).hexdigest()
        if digest != EXPECTED[split]:
            raise RuntimeError(f'Unexpected {split} partition {digest}')
        (args.cache / f'space-{split}.tsv').write_bytes(data)
        print(split, len(rows), digest)
