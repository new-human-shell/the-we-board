"""Supplemental blind batch frozen before removing unattested inflections from the candidate lexicon."""
import argparse
import gzip
import hashlib
from pathlib import Path
import random
from freeze import observations, passages, mutate, OLDER_SUITE, ROOT, build, space_cases


def batch(cache):
    with gzip.open(cache / 'en-US-136.tsv.gzip', 'rt', encoding='utf-8') as source:
        lexicon = {cells[0]: int(cells[1]) for row in source if (cells := row.split('\t'))}
    prior = build(cache, ROOT / 'tests', OLDER_SUITE / 'dictionary-valid.txt') + space_cases(cache)
    used = {row[4].lower() for row in prior}
    for split in ['dev', 'blind']:
        used.update(line.split('\t')[4].lower() for line in (cache/f'space-{split}.tsv').read_text().splitlines())
    rng = random.Random(2419806661)
    rows = []

    def take(group, items, maximum):
        rng.shuffle(items)
        count = 0
        for older, prev, query, target in items:
            if query.lower() in used:
                continue
            rows.append(('guard', group, older, prev, query, target))
            used.add(query.lower())
            count += 1
            if count == maximum:
                break

    tokens, joins = passages(cache/'gum-test.conllu', lexicon)
    natural = observations(cache/'holbrook.dat', lexicon)
    take('observed-misspellings', [('', '', q, t) for q,t in natural if q not in lexicon], 75)
    take('missing-space', joins, 50)
    literal = [(a,b,t,t) for a,b,t,pos in tokens if t.islower() and 5 <= len(t) <= 18
               and t.endswith(('ing','ed','ers','er','s')) and pos in ('VERB','NOUN','ADJ')]
    take('literal-inflections', literal, 100)
    take('names', [(a,b,t,t) for a,b,t,pos in tokens if pos=='PROPN' and 4 <= len(t) <= 18], 60)
    eligible = [(a,b,t) for a,b,t,pos in tokens if t.islower() and 5<=len(t)<=18 and lexicon.get(t,0)>=95]
    for group,operations in [('one-thumb-edit',1),('two-thumb-edits',2)]:
        errors=[]
        for a,b,t in eligible:
            q=t
            for _ in range(operations):
                q=mutate(q,rng.randrange(4),rng)
            if q not in lexicon:
                errors.append((a,b,q,t))
        take(group,errors,100)
    return rows


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cache',type=Path,required=True)
    args=parser.parse_args()
    rows=batch(args.cache)
    data=''.join('\t'.join(row)+'\n' for row in rows).encode()
    digest=hashlib.sha256(data).hexdigest()
    (args.cache/'space-guard.tsv').write_bytes(data)
    print(len(rows), digest)
