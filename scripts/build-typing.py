#!/usr/bin/env python3
"""Build the searchable plain text typing lists without connecting the keyboard to a server."""
import base64
import collections
import gzip
import hashlib
import io
import math
import pathlib
import re
import unicodedata
import urllib.request
import zipfile

REPO = pathlib.Path(__file__).resolve().parents[1]
DEST = REPO / "app/src/main/assets/typing"
CACHE = REPO / "build/typing-inputs"
AOSP = ("https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/"
        "127336e9f29d69607eab55982324b210279ae8c5")
PAIRS = ("https://raw.githubusercontent.com/synth-inc/predictive-bigrams/"
         "76001baff94965b9cde7e07a4b0f007ead013a1d/data")
FREQUENCIES = ("https://raw.githubusercontent.com/hermitdave/FrequencyWords/"
               "525f9b560de45753a5ea01069454e72e9aa541c6/content/2018")


def fetch(name, url):
    cached = CACHE / name
    if not cached.exists():
        with urllib.request.urlopen(url, timeout=40) as source:
            cached.write_bytes(source.read())
    return cached.read_bytes()


def fold(word):
    # A tonos can be supplied from the dictionary when typing plain Greek.
    word = word.lower()
    if word and '\u0370' <= word[0] <= '\u03ff':
        word = ''.join(c for c in unicodedata.normalize('NFD', word) if not unicodedata.combining(c))
    return word


def read_words(tag, excluded=None):
    if tag == 'te-IN':
        for line in fetch("te.txt", FREQUENCIES + "/te/te_full.txt").decode().splitlines():
            word, frequency = line.rsplit(" ", 1)
            if re.fullmatch(r'[ఀ-౿]+', word):
                yield word, int(50 + 12 * math.log2(int(frequency)))
        return
    language = {'en-US': 'en_US', 'en-GB': 'en_GB'}.get(tag, tag.split('-')[0])
    name = f"{language}_wordlist.combined.gz"
    encoded = fetch(name + ".b64", f"{AOSP}/dictionaries/{name}?format=TEXT")
    for line in gzip.decompress(base64.b64decode(encoded)).decode().splitlines():
        match = re.match(r" word=([\w']+),f=(\d+),", line)
        if "not_a_word=true" in line:
            if excluded is not None and match:
                excluded.add(fold(match[1]))
            continue
        if not match or not match[1].replace("'", "").isalpha():
            continue
        frequency = int(match[2])
        # LatinIME sometimes zeroed an otherwise frequent word because of this tag.
        if "possibly_offensive=true" in line:
            original = re.search(r",originalFreq=(\d+)", line)
            if original:
                frequency = max(frequency, int(original[1]))
        if frequency >= 26:
            yield match[1], frequency


def english_dialogue():
    lines = fetch("en_dialogue.txt", FREQUENCIES + "/en/en_50k.txt").decode().splitlines()
    return {word: int(count) for word, count in (line.rsplit(" ", 1) for line in lines)}


def attested_inflections():
    name = "hunspell-en_US-2026.02.25.zip"
    data = fetch(name, "https://github.com/en-wl/wordlist/releases/download/rel-2026.02.25/" + name)
    if hashlib.sha256(data).hexdigest() != "ac8e73310e951d88c52c2cf2ba54ceaca34f8486a81630ac8a75dc5f931179f9":
        raise ValueError("Unexpected SCOWL US dictionary contents")
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        affixes = archive.read("en_US.aff").decode().splitlines()
        dictionary = archive.read("en_US.dic").decode().splitlines()
    # Only use explicit lowercase entries and their licensed -ing, past-tense
    # and plural/third-person suffixes. Do not admit a spelling from a name.
    rules = collections.defaultdict(list)
    for line in affixes:
        fields = line.split()
        if len(fields) == 5 and fields[0] == "SFX" and fields[1] in {"G", "D", "S"}:
            _, flag, strip, add, condition = fields
            rules[flag].append(("" if strip == "0" else strip, add, re.compile(condition + "$")))
    forms = set()
    for line in dictionary:
        base, _, flags = line.partition("/")
        if not re.fullmatch("[a-z]+", base) or "c" in flags:
            continue
        forms.add(base)
        for flag in flags:
            for strip, add, condition in rules.get(flag, ()):
                if base.endswith(strip) and condition.search(base):
                    forms.add(base.removesuffix(strip) + add)
    return forms


def dialogue_weight(weight, count):
    # Compress subtitle counts to the same range as the LatinIME frequency weights.
    return round(0.4 * weight + 0.6 * (15 + 8 * math.log2(count))) if count else weight


def build_soundalikes():
    # REP entries are the English Hunspell dictionary's spelling suggestions.
    revision = '208a9fd80b2a182fe20f224cd615119c6323ae2e'
    source = f'https://raw.githubusercontent.com/LibreOffice/dictionaries/{revision}/en/'
    affixes = fetch('en_US.aff', source + 'en_US.aff').decode()
    pairs = set(re.findall(r'^REP ([a-z]+) ([a-z]+)$', affixes, re.MULTILINE))
    if not pairs:
        raise ValueError('Missing English spelling replacements')
    (DEST / 'english-soundalikes.tsv').write_text(
        ''.join(a + '\t' + b + '\n' for a, b in sorted(pairs)), encoding='ascii')
    notice = fetch('README_en_US.txt', source + 'README_en_US.txt')
    (DEST.parent / 'licenses/Hunspell-en-US-NOTICE.txt').write_bytes(
        b'\n'.join(line.rstrip() for line in notice.splitlines()) + b'\n')


def build(tag):
    words = {}
    pairs = collections.defaultdict(collections.Counter)
    excluded = set() if tag == 'en-US' else None
    for word, frequency in read_words(tag, excluded):
        key = fold(word)
        if len(key) <= 30 and key not in words:
            words[key] = (word, frequency)
    if len(words) > 110000:
        words = dict(sorted(words.items(), key=lambda row: -row[1][1])[:110000])

    dialogue = english_dialogue() if tag == 'en-US' else {}
    if tag == 'en-US':
        # Retain established regional spellings on the US layout. Require both
        # dictionary and dialogue evidence before expanding its vocabulary.
        for word, frequency in read_words('en-GB'):
            if (word.isascii() and word.islower() and 4 <= len(word) <= 30
                    and word not in excluded and frequency >= 52 and dialogue.get(word, 0) >= 80):
                words.setdefault(word, (word, frequency))

        # Dialogue supplies frequency, not proof of spelling. Require a separately
        # attested spelling, an existing family, and no omitted-apostrophe collision.
        attested = attested_inflections()
        unpunctuated = {key.replace("'", "") for key in words if "'" in key}
        base_words = words.copy()
        for word, count in dialogue.items():
            if (word in words or word in excluded or word in unpunctuated or word not in attested
                    or count < 100 or not re.fullmatch(r'[a-z]{6,24}', word)):
                continue
            for ending in ('ing', 'ed', 'ers', 'er', 's'):
                if not word.endswith(ending):
                    continue
                stem = word[:-len(ending)]
                siblings = [stem + suffix for suffix in ('', 'e', 'ed', 'ing', 'er', 'ers', 's')]
                weight = max((base_words[w][1] for w in siblings if w in base_words
                              and base_words[w][0].islower()), default=0)
                if len(stem) >= 4 and weight >= 60:
                    words[word] = (word, min(weight, 90))
                break

    if tag != 'te-IN':
        language = 'he' if tag == 'iw-IL' else tag.split('-')[0]
        name = f"{language}_bigrams_50k.txt"
        for line in fetch(name, f"{PAIRS}/{name}").decode().splitlines():
            a, b, count = line.split('\t')
            if fold(b) in words:
                pairs[fold(a)][fold(b)] += int(count)

    # Balance the news and encyclopaedia corpora with short everyday conversations.
    for line in (REPO / 'words/conversation.txt').read_text(encoding='utf8').splitlines():
        if line.startswith(tag + ' '):
            previous = None
            for word in line.split()[1:]:
                key = fold(word)
                display, weight = words.get(key, (word, 0))
                words[key] = display, max(weight, 135)
                if previous:
                    pairs[previous][key] += 2000
                previous = key

    # Sorted by folded spelling, so exact matches and their completions are neighbours.
    # Preserve display spelling only when different. Empty trailing columns are optional.
    with (DEST / f'{tag}.tsv.gzip').open("wb") as raw, gzip.GzipFile(fileobj=raw, mode='wb', mtime=0) as output:
        for key, (word, weight) in sorted(words.items()):
            next_words = [words[k][0] for k, _ in pairs[key].most_common(8)] if key in pairs else []
            fields = [key, str(dialogue_weight(weight, dialogue.get(key))), '' if key == word else word, ' '.join(next_words)]
            output.write(('\t'.join(fields).rstrip('\t') + '\n').encode())
    print(tag, len(words), 'words')


if __name__ == '__main__':
    CACHE.mkdir(exist_ok=True, parents=True)
    DEST.mkdir(exist_ok=True, parents=True)
    notice = fetch("AOSP.notice", f"{AOSP}/NOTICE?format=TEXT")
    (DEST.parent / "licenses/LatinIME-NOTICE.txt").write_bytes(base64.b64decode(notice))
    build_soundalikes()
    for tag in ('en-US', 'iw-IL', 'el-GR', 'ru-RU', 'te-IN'):
        build(tag)
