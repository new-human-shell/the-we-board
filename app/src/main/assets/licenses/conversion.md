# Offline conversion data

We Board builds the tab-separated tables in `assets/conversion/` with
`python3 scripts/build-conversion.py` in the source checkout. The script downloads
fixed revisions into `build/conversion/`. Each row contains a reading, the cost
of its most likely word, then outputs ordered from lowest to highest cost.
The keyboard uses these costs to join words without requiring spaces.

## Mandarin Pinyin

The simplified Chinese table uses [Unicode 17 Unihan](https://www.unicode.org/Public/17.0.0/ucd/Unihan.zip)
Mandarin readings, [Jieba](https://github.com/fxsjy/jieba/tree/67fa2e36e72f69d9134b8a1037b83fbb070b9775)
word frequencies and [phrase-pinyin-data](https://github.com/mozillazg/phrase-pinyin-data/tree/99b9fa87503f6598c94dd7c083c170b71675410b)
to resolve pronunciations for words with more than one possible reading.
We Board selects frequent words and single characters, strips tones for ordinary
input and adds numbered single-syllable readings.

The traditional table adapts those entries using character and phrase mappings
and Taiwan variants from [OpenCC](https://github.com/BYVoid/OpenCC/tree/d2d21fda6606efb7b39bcc0225a8d2e567836651).
We Board combines and filters the mappings, using the first variant and merging
duplicate outputs.

The corresponding notices are [Unicode License V3](Unicode-License-V3.txt),
[Jieba MIT](jieba.txt), [phrase-pinyin-data MIT](phrase-pinyin-data.txt) and
[OpenCC Apache 2.0](OpenCC.txt).

## Cantonese Jyutping

We Board adapts the character, word and frequency lists from
[Rime Cantonese](https://github.com/rime/rime-cantonese/tree/259f0e48bba840c3a2e0d117539e96937f3d89bc)
by the Cantonese Computational Linguistics Infrastructure Development Workgroup
(CanCLID), under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
We Board removes spaces and tone numbers, retains alternate numbered readings
for individual syllables, derives additional compound readings and ranks the
results by frequency. [Full license](rime-cantonese.txt).

## Japanese QWERTY

We Board selects common kana-to-kanji conversions from the
[Mozc open source dictionary](https://github.com/google/mozc/tree/ab464869f9730206a0d79a38490f25a7bc4d727f/src/data/dictionary_oss),
combines duplicate entries and orders the results by cost.
[Mozc, IPAdic, ICOT and Okinawa notices](mozc.txt).
