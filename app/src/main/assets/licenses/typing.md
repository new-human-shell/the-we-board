# Typing and emoji data

The keyboard reads one local word list at a time. In a source checkout, run
`gzip -dc app/src/main/assets/typing/en-US.tsv.gzip | less` to inspect one.
The columns give the searchable spelling, frequency weight, optional display
spelling and optional next words. To teach the keyboard a phrase, add a line
to `words/conversation.txt` with the layout ID followed by the phrase. Run
`python3 scripts/build-typing.py` and rebuild the APK. The script caches its
downloads in `build/typing-inputs/`.

## Words and phrases

English (US), Hebrew, Greek and Russian spellings and frequencies come from
[LatinIME's word lists](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/127336e9f29d69607eab55982324b210279ae8c5/dictionaries/),
Copyright © 2008 The Android Open Source Project. Includes Dictionaries
© Lexiteria LLC. Used by permission. We Board selects frequent entries,
omits marked offensive entries and shortcuts, and folds case and Greek accents
for lookup. See the [LatinIME notice and Apache License 2.0](LatinIME-NOTICE.txt).

For the same four languages, next words use the
[Leipzig Corpora Collection](https://wortschatz.uni-leipzig.de/)
via [predictive-bigrams](https://github.com/synth-inc/predictive-bigrams/tree/76001baff94965b9cde7e07a4b0f007ead013a1d).
The source corpora are `eng_web_2014_1M`, `heb_newscrawl_2011_1M`,
`ell_web_2011_1M` and `rus_news_2024_1M`. We Board merges repeated
pairs, adds conversational examples and retains up to eight successors per
word. [Creative Commons Attribution 4.0](https://creativecommons.org/licenses/by/4.0/).

The English (US) list in `typing/en-US.tsv.gzip` also uses Hermit Dave's
[50,000 English dialogue frequencies](https://github.com/hermitdave/FrequencyWords/blob/525f9b560de45753a5ea01069454e72e9aa541c6/content/2018/en/en_50k.txt),
derived from OpenSubtitles 2018. We Board blends logarithmic dialogue counts
with LatinIME weights for matching spellings. This adapted data is distributed
under [Creative Commons Attribution-ShareAlike 4.0](FrequencyWords-CC-BY-SA-4.0.txt).

The Telugu list in `typing/te-IN.tsv.gzip` adapts
[FrequencyWords](https://github.com/hermitdave/FrequencyWords/blob/525f9b560de45753a5ea01069454e72e9aa541c6/content/2018/te/te_full.txt)
by Hermit Dave, from [OpenSubtitles 2018](https://opus.nlpl.eu/OpenSubtitles2018.php).
We Board selects Telugu-script words, converts counts to logarithmic weights
and adds conversational examples. This adapted list is distributed under the
same [Creative Commons Attribution-ShareAlike 4.0 license](FrequencyWords-CC-BY-SA-4.0.txt).

## Emoji

`python3 scripts/build-emoji.py` regenerates `Emoji.java` from Unicode's
[version 17.0 emoji keyboard data](https://www.unicode.org/Public/17.0.0/emoji/emoji-test.txt).
We Board groups fully qualified sequences by category and groups tone variants
under their base emoji. © 2025 Unicode, Inc.
[Unicode License V3](Unicode-License-V3.txt)
