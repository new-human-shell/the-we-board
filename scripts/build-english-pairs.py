#!/usr/bin/env python3
"""Supplement the short prediction lists with evidence for less common completions."""
import gzip
import math
from pathlib import Path
import runpy
import struct
import zlib


def write_pairs(assets, counts, frequencies):
    # Row numbers make it possible to score a prefix range without decoding each word.
    source = gzip.decompress((assets / 'en-US.tsv.gzip').read_bytes())
    ids = {line.split('\t')[0]: i for i, line in enumerate(source.decode().splitlines())}
    total = frequencies.total()
    records = []
    for previous, following in counts.items():
        if ' ' in previous or previous not in ids:
            continue
        support = following.total()
        if support < 12:
            continue
        for word, n in following.items():
            if n < 3 or word not in ids:
                continue
            # Smoothed lift. Reward a pair that occurs more than we would expect
            # from the words' individual frequencies. Keep counts below three out.
            expected = support * frequencies[word] / total
            gain = round(9 * math.log2((n + 2) / (expected + 2)))
            if gain > 0:
                records.append((ids[previous], ids[word], min(40, gain)))
    records.sort()
    dest = assets / 'english-pairs.bin.gzip'
    with dest.open('wb') as raw, gzip.GzipFile(fileobj=raw, mode='wb', mtime=0) as out:
        out.write(struct.pack('>4sIII', b'WBP1', zlib.crc32(source), len(ids), len(records)))
        current = -1
        for previous, word, gain in records:
            if previous != current:
                current = previous
                out.write(struct.pack('>I', 0x80000000 | current))
            out.write(struct.pack('>I', (word << 8) | gain))
    print(len(records), 'pairs,', dest.stat().st_size, 'bytes')


if __name__ == '__main__':
    # Use exactly the training partition and sources of the context model.
    context = runpy.run_path(str(Path(__file__).with_name('build-english-context.py')))
    words, _ = context['dictionary']()
    if not context['CACHE'].exists():
        raise SystemExit('Run scripts/build-english-context.py first to cache training inputs.')
    counts, frequencies, _ = context['collect'](context['CACHE'], words, False)
    write_pairs(context['ASSETS'], counts, frequencies)
