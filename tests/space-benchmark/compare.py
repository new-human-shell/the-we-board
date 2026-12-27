"""Paired release comparison. Reports paired changes in accuracy and wrong rewrites."""
from collections import Counter, defaultdict
import csv
from pathlib import Path
import sys

def load(path):
    rows = {}
    with path.open() as source:
        for split, group, older, previous, query, target, value, top, ns in csv.reader(source, delimiter='\t', quoting=csv.QUOTE_NONE):
            if query == target:
                decision = 'preserved' if value == query else 'wrong'
            elif value == query:
                decision = 'abstained'
            else:
                decision = 'correct' if value.casefold() == target.casefold() else 'wrong'
            key = (group, older, previous, query, target)
            if key in rows:
                raise ValueError('duplicate evaluation')
            rows[key] = decision
    return rows

def compare(old, new):
    if old.keys() != new.keys():
        raise ValueError('case sets differ')
    groups = defaultdict(list)
    for key, prior in old.items():
        group = key[0]
        goals = 'controls' if key[3] == key[4] else 'errors'
        for name in [group, goals]:
            groups[name].append((prior, new[key]))
    print('suite n old_correct new_correct old_wrong new_wrong gained_correct lost_correct')
    for group, pairs in groups.items():
        right = {'preserved','correct'}
        print(group, len(pairs), sum(o in right for o,n in pairs), sum(n in right for o,n in pairs),
              sum(o=='wrong' for o,n in pairs), sum(n=='wrong' for o,n in pairs),
              sum(o not in right and n in right for o,n in pairs), sum(o in right and n not in right for o,n in pairs))
    for name in ('errors', 'controls'):
        t=Counter(groups[name]);print(name, dict(sorted(t.items())))

if __name__=='__main__':
    compare(*(load(Path(arg)) for arg in sys.argv[1:]))
