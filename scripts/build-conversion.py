#!/usr/bin/env python3
"""Rebuild offline conversion tables from pinned public inputs (Python 3.10+)."""

from collections import defaultdict
from math import log2
from pathlib import Path
import re
import unicodedata
from urllib.request import urlretrieve
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / "build" / "conversion"
ASSETS = ROOT / "app" / "src" / "main" / "assets"
OUTPUT = ASSETS / "conversion"

SOURCES = {
    "fxsjy/jieba": "67fa2e36e72f69d9134b8a1037b83fbb070b9775",
    "mozillazg/phrase-pinyin-data": "99b9fa87503f6598c94dd7c083c170b71675410b",
    "BYVoid/OpenCC": "d2d21fda6606efb7b39bcc0225a8d2e567836651",
    "rime/rime-cantonese": "259f0e48bba840c3a2e0d117539e96937f3d89bc",
    "google/mozc": "ab464869f9730206a0d79a38490f25a7bc4d727f",
}


def fetch(url, revision):
    path = CACHE / revision / url.rsplit("/", 1)[-1]
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        download = path.with_suffix(".part")
        urlretrieve(url, download)
        download.replace(path)
    return path


def source(repo, name):
    return fetch(f"https://raw.githubusercontent.com/{repo}/{SOURCES[repo]}/{name}", SOURCES[repo])


def lines(repo, name):
    with source(repo, name).open(encoding="utf8") as data:
        for line in data:
            line = line.strip()
            if line and not line.startswith("#"):
                yield line


def notice(repo, *files):
    text = "\n\n".join(source(repo, f).read_text(encoding="utf8").strip() for f in files)
    (ASSETS / "licenses" / (repo.split("/")[-1] + ".txt")).write_text(text + "\n", encoding="utf8")


def write(tag, records):
    # Keep cost for phrase segmentation, then every output in increasing cost order.
    groups = defaultdict(dict)
    for key, cost, word in records:
        if not key or not word or any(c.isspace() for c in word):
            continue
        group = groups[key]
        group[word] = min(cost, group.get(word, cost))
    path = OUTPUT / (tag + ".tsv")
    with path.open("w", encoding="utf8", newline="\n") as out:
        print("# We Board conversion data. Modified from sources in licenses/conversion.md.", file=out)
        for key, group in sorted(groups.items()):
            ordered = sorted(group, key=group.get)
            print(key, group[ordered[0]], *ordered, sep="\t", file=out)
    print(tag, len(groups), "readings,", sum(map(len, groups.values())), "outputs")


def tones(syllable):
    base = unicodedata.normalize("NFD", syllable.lower())
    accents = "\u0304\u0301\u030c\u0300"
    tone = next((str(accents.index(c) + 1) for c in base if c in accents), "5")
    plain = re.sub("[^a-z]", "", base.replace("u\u0308", "v"))
    return plain + tone


def readings():
    unihan = fetch("https://www.unicode.org/Public/17.0.0/ucd/Unihan.zip", "17.0.0")
    with ZipFile(unihan) as data:
        for line in data.open("Unihan_Readings.txt"):
            if b"\tkMandarin\t" not in line and b"\tkXHC1983\t" not in line:
                continue
            scalar, field, value = line.decode().split("\t")
            if int(scalar[2:], 16) > 0x9fff:
                continue
            word = chr(int(scalar[2:], 16))
            for i, pronunciation in enumerate(value.split()):
                yield word, tones(pronunciation.split(":")[-1]), i == 0 and field == "kMandarin"


def cost(frequency, total):
    return round(100 * log2((total + 1) / (frequency + 1)))


def chinese(key, score, word):
    # Numbered single syllables let readers explicitly request a tone.
    if len(word) == 1:
        yield key, score, word
    yield re.sub("[1-6]", "", key), score, word


def mandarin():
    frequencies = {}
    occurrences = defaultdict(int)
    for line in lines("fxsjy/jieba", "jieba/dict.txt"):
        word, count, category = line.split()
        if category == "zg":
            continue
        frequencies[word] = int(count)
        if len(word) > 1:
            for char in word:
                occurrences[char] += int(count)
    total = sum(frequencies.values())
    phrase = {}
    for line in lines("mozillazg/phrase-pinyin-data", "pinyin.txt"):
        word, pronunciation = line.split("#")[0].split(": ")
        phrase.setdefault(word, "".join(map(tones, pronunciation.split())))
    primary = {}
    for word, key, main in readings():
        if main:
            primary[word] = key
        rank = frequencies.get(word, 0) + occurrences[word] / 10 if main else 0
        yield from chinese(key, cost(rank, total), word)
    for word, count in frequencies.items():
        if len(word) < 2 or count < 20:
            continue
        key = phrase.get(word)
        if key is None:
            if any(c not in primary for c in word):
                continue
            key = "".join(primary[c] for c in word)
        rank = cost(count, total)
        yield from chinese(key, rank, word)
        # An apostrophe before an open syllable distinguishes Xi'an from xian.
        split = re.sub("[1-5](?=[aeo])", "'", key)
        if "'" in split:
            yield from chinese(split, rank, word)


def mapping(name):
    rows = lines("BYVoid/OpenCC", "data/dictionary/" + name + ".txt")
    return {parts[0]: parts[1] for parts in map(str.split, rows)}


def taiwan(records):
    chars = str.maketrans(mapping("STCharacters"))
    phrases = mapping("STPhrases")
    variants = str.maketrans(mapping("TWVariants"))
    for key, score, word in records:
        yield key, score, phrases.get(word, word.translate(chars)).translate(variants)


def cantonese():
    repo = "rime/rime-cantonese"
    frequencies = {word: int(n) for word, n in
                   map(str.split, lines(repo, "essay-cantonese.txt"))}
    total = sum(frequencies.values())
    primary = {}
    for kind in ["chars", "words"]:
        for line in lines(repo, f"jyut6ping3.{kind}.dict.yaml"):
            parts = line.split("\t")
            if len(parts) < 2:
                continue
            word, value = parts[:2]
            reading = value.replace(" ", "")
            weight = float(parts[2].rstrip("%")) / 100 if len(parts) > 2 else 1
            if len(word) == 1 and weight == 1:
                primary.setdefault(word, reading)
            yield from chinese(reading, cost(weight * frequencies.get(word, 0), total), word)
    # Some common compounds are implicit in the source dictionary.
    for word, n in frequencies.items():
        if n >= 1000 and len(word) > 1 and all(c in primary for c in word):
            yield from chinese("".join(primary[c] for c in word), cost(n, total), word)


def japanese():
    for i in range(10):
        for line in lines("google/mozc", f"src/data/dictionary_oss/dictionary{i:02d}.txt"):
            reading, _, _, rank, word, *_ = line.split("\t")
            # Keep common hiragana spellings in rank order with their kanji.
            if int(rank) < 5600 and re.fullmatch("[ぁ-ゖー]+", reading):
                if word == reading or re.search("[一-龥]", word):
                    yield reading, 1000 + int(rank), word


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    pinyin = list(mandarin())
    write("zh-CN", pinyin)
    write("zh-TW", taiwan(pinyin))
    write("zh-HK", cantonese())
    write("ja-JP", japanese())
    notice("fxsjy/jieba", "LICENSE")
    notice("mozillazg/phrase-pinyin-data", "LICENSE")
    notice("BYVoid/OpenCC", "LICENSE")
    notice("rime/rime-cantonese", "LICENSE-CC-BY")
    notice("google/mozc", "LICENSE", "src/data/dictionary_oss/README.txt")
