#!/usr/bin/env python3
"""Build a compact exact-match English emoji index from pinned Unicode data."""
import argparse
import hashlib
import html
from collections import defaultdict
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'app/src/main/assets/typing/emoji-en.tsv'
SOURCES = {
    'en.xml': ('https://raw.githubusercontent.com/unicode-org/cldr/release-48/common/annotations/en.xml',
               '8511aadd046fdba2f0ffe590266ced8bbf48175ad139b2675d85d7141057b235'),
    'emoji-test.txt': ('https://www.unicode.org/Public/17.0.0/emoji/emoji-test.txt',
                       '1d8a944f88d7952f7ef7c5167fef3c67995bcae24543949710231b03a201acda'),
    'frequency.html': ('https://www.unicode.org/emoji/frequency.html',
                       '84d1c48a5d2eca87d7b41ce47b90d9158f86ce5b05d5ea6bc6943edf3876129b'),
}
# Most search tags are associations, e.g. 'expert' for 'nerd face'. Only a small
# set of conversational synonyms can match without also occurring in the name.
ALIASES = set('''angry aww bday beer bye celebration cheers chocolate coffee cold congrats congratulations cool cry crying cute cuddle dizzy excited exhausted goodbye haha happy hello hi hot hug hungry kiss kisses laugh laughing lmao lol love lucky mad nervous omg oops oof ouch party please poop praying sad scared sleepy smile smiling sorry surprised sweat tea thanks tired wave wink wow yummy'''.split())
# Common grammatical words, body/shape classifiers and directions occur in many
# unrelated emoji names. Keep full names such as 'face with tears of joy' usable.
STOP = set('''round open sweet white black small big smiling pointing closed square mark sign button light medium dark long short a am an and are as at be been being by can did do does down for from get go has have he her here him his how i in into is it its left like may me my no not of off on one or our out over up right she so some that the their them then there they this to two us very was we were what when which who will with you your'''.split())

# Frequent conversational terms can identify a more specific intent than a
# literal word inside an emoji name ('car' in 'police car', 'love' in 'love hotel').
# Override only those ambiguous search results, retaining CLDR's official labels.
COMMON = {
    'angry': ('angry face', 'enraged face'),
    'car': ('automobile', 'oncoming automobile'),
    'coffee': ('hot beverage',),
    'cool': ('smiling face with sunglasses', 'COOL button'),
    'cry': ('crying face', 'loudly crying face'),
    'happy': ('smiling face with smiling eyes', 'grinning face'),
    'heart': ('red heart', 'two hearts'),
    'love': ('red heart', 'smiling face with hearts'),
    'mad': ('enraged face', 'angry face'),
    'music': ('musical notes', 'musical note'),
    'ok': ('OK hand', 'thumbs up'),
    'okay': ('OK hand', 'thumbs up'),
    'party': ('party popper', 'partying face'),
    'sad': ('crying face', 'disappointed face'),
    'sleep': ('sleeping face', 'ZZZ'),
    'smile': ('smiling face with smiling eyes', 'grinning face'),
    'tea': ('teacup without handle', 'hot beverage'),
    'thanks': ('folded hands',),
    'wave': ('waving hand', 'water wave'),
}



def source(name, directory):
    url, digest = SOURCES[name]
    if directory:
        data = (directory / name).read_bytes()
    else:
        with urlopen(url, timeout=40) as stream:
            data = stream.read()
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError('Unexpected Unicode input: ' + name)
    return data.decode('utf-8')


def fully_qualified(lines):
    glyphs = {}
    for line in lines.splitlines():
        fields = line.partition('#')[0].split(';')
        if len(fields) != 2 or fields[1].strip() != 'fully-qualified':
            continue
        points = [int(value, 16) for value in fields[0].split()]
        if any(0x1f3fb <= cp <= 0x1f3ff for cp in points):
            continue
        glyph = ''.join(map(chr, points))
        glyphs[glyph.replace('\ufe0f', '')] = glyph
    return glyphs


def popularity(page):
    # The frequency table is ordered most-used first. It breaks ties between
    # equally good meanings, so a high-frequency unrelated emoji cannot win.
    rows = re.findall(r'<tr>\s*<td>.*?</td>\s*<td>(.*?)</td>\s*</tr>', page, flags=re.S)
    emojis = html.unescape(' '.join(re.sub('<[^>]*>', ' ', row) for row in rows)).split()
    return {glyph.replace('\ufe0f', ''): i for i, glyph in enumerate(emojis)}


def score(key, name):
    if key == name:
        return 10
    if name == key + ' face':
        return 9
    if len(key) >= 4 and ' ' not in name and name.endswith(key):
        return 8  # CLDR keyword and head of a compound, e.g. cake in shortcake.
    words = name.replace('-', ' ').split()
    if key in words:
        return 7 if len(words) <= 2 else 5
    return 2 if key in ALIASES else 0


def build(annotations, glyphs, ranks):
    names, tags = {}, {}
    for annotation in ET.fromstring(annotations).iter('annotation'):
        cp = annotation.get('cp')
        if cp not in glyphs or not annotation.text:
            continue
        if annotation.get('type') == 'tts':
            names[cp] = annotation.text
        else:
            tags[cp] = annotation.text.split(' | ')
    index = defaultdict(list)
    for cp, title in names.items():
        name = title.lower()
        for key in {value.lower() for value in [name, *tags.get(cp, [])]}:
            if key in STOP or len(key) < 2 or len(key) > 64 or not all(c.isalpha() or c in " '-’" for c in key):
                continue
            relevance = score(key, name)
            if relevance:
                index[key].append((relevance, ranks.get(cp, 99999), glyphs[cp], title))
    by_name = {name.lower(): cp for cp, name in names.items()}
    for key, titles in COMMON.items():
        for position, title in enumerate(titles):
            cp = by_name[title.lower()]
            index[key].append((20 - position, ranks.get(cp, 99999), glyphs[cp], names[cp]))
    rows = []
    for key, hits in sorted(index.items()):
        hits.sort(key=lambda item: (-item[0], item[1], len(item[3]), item[3]))
        # Once a direct name match exists, don't fill an empty slot with a
        # secondary or incidental keyword (e.g. pizza -> brown mushroom).
        threshold = 19 if key in COMMON else min(hits[0][0], 5)
        matches = [hit for hit in hits if hit[0] >= threshold][:2]
        cells = [key]
        for _, _, glyph, title in matches:
            cells.extend((glyph, title))
        rows.append('\t'.join(cells))
    return '\n'.join(rows) + '\n'


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source-dir', type=Path, help='Use previously downloaded, checksum-verified inputs')
    args = parser.parse_args()
    result = build(source('en.xml', args.source_dir), fully_qualified(source('emoji-test.txt', args.source_dir)),
                   popularity(source('frequency.html', args.source_dir)))
    DEST.write_bytes(result.encode('utf-8'))
    print(f'{len(result.splitlines())} English emoji triggers → {DEST.stat().st_size} bytes')
