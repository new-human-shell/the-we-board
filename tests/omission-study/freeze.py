"""Choose paired Android Space stimuli without inspecting keyboard outcomes.

Usage: python3 freeze.py GUM-train.conllu 137-en-US.tsv.gzip prior-words.txt output.tsv
"""
import gzip
import hashlib
import random
import re
import sys
from collections import defaultdict
from pathlib import Path
source, dictionary, prior, output = map(Path, sys.argv[1:5])
data = source.read_bytes()
assert hashlib.sha256(data).hexdigest() == '617aaf9a0e537c481cfc7604103c12d3a6e215f3188e7e2da90257a5449681dd'
words = {l.split('\t')[0] for l in gzip.open(dictionary, 'rt')}
used = set(prior.read_text().splitlines())
used_sent = set()
candidates = defaultdict(list)
for block in data.decode().split('\n\n'):
    sid = next((l[12:] for l in block.splitlines() if l.startswith('# sent_id = ')), None)
    tokens = [l.split('\t') for l in block.splitlines() if re.match(r'^\d+\t', l)]
    if not sid: continue
    for i in range(2, len(tokens)):
        a,b,w = [row[1] for row in tokens[i-2:i+1]]
        if not re.fullmatch('[A-Za-z]+', a) or not re.fullmatch('[A-Za-z]+', b): continue
        if not re.fullmatch('[a-z]{3,12}', w) or w in used: continue
        if tokens[i][3] not in {'NOUN','VERB','ADJ','ADV','AUX','ADP','PRON','DET'}: continue
        candidates[w].append((a,b,sid,i))
rng = random.Random(43524071)
pools = defaultdict(list)
for w in candidates:
    if len(w)<4: continue
    for i in range(len(w)):
        q = w[:i] + w[i+1:]
        if q in used or i and w[i-1] == w[i]: continue
        pos = 'initial' if i == 0 else 'terminal' if i+1 == len(w) else 'internal'
        if q in words:
            if q in candidates: pools['real-word'].append((w,q,pos))
        else: pools[pos].append((w,q,pos))
    if w in words: pools['control'].append((w,w,'none'))
for pool in pools.values(): rng.shuffle(pool)
def occurrence(w):
    options = [c for c in candidates[w] if c[2] not in used_sent]
    return rng.choice(options) if options else None
rows=[]
def add(kind,w,q,pos,context):
    a,b,sid,i=context
    used.update((q,w));used_sent.add(sid)
    rows.append([kind,a,b,q,w,sid,str(i),pos])
# Sample the ambiguous pairs first to preserve each query with two natural contexts.
for label in ('real-word','initial','internal','terminal','control'):
    n=0
    for w,q,pos in pools[label]:
        if w in used or q in used: continue
        c=occurrence(w)
        if c is None: continue
        if label=='real-word':
            other=occurrence(q)
            if other is None or other[2]==c[2]: continue
            add('control-paired',q,q,'none',other)
        add(label,w,q,pos,c); n+=1
        if n==30:break
    if n!=30: raise ValueError((label,n))
rng.shuffle(rows)
output.write_text(''.join('\t'.join([str(i+1),str(i%6)]+row)+'\n' for i,row in enumerate(rows)))
