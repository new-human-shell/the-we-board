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
omits non-word shortcuts, includes words regardless of the source’s “possibly offensive” tag, and folds case and Greek accents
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
with LatinIME weights for matching spellings. Frequent lowercase words attested in both dialogue and the British English LatinIME dictionary supplement the US vocabulary, including regional spellings such as “theatre” and “colour”. This adapted data is distributed
under [Creative Commons Attribution-ShareAlike 4.0](FrequencyWords-CC-BY-SA-4.0.txt).

The Telugu list in `typing/te-IN.tsv.gzip` adapts
[FrequencyWords](https://github.com/hermitdave/FrequencyWords/blob/525f9b560de45753a5ea01069454e72e9aa541c6/content/2018/te/te_full.txt)
by Hermit Dave, from [OpenSubtitles 2018](https://opus.nlpl.eu/OpenSubtitles2018.php).
We Board selects Telugu-script words, converts counts to logarithmic weights
and adds conversational examples. This adapted list is distributed under the
same [Creative Commons Attribution-ShareAlike 4.0 license](FrequencyWords-CC-BY-SA-4.0.txt).

The optional sound-based matches use the English Hunspell dictionary’s REP
spelling rules. We Board extracts its single-word letter substitutions from
[en_US.aff](https://github.com/LibreOffice/dictionaries/blob/208a9fd80b2a182fe20f224cd615119c6323ae2e/en/en_US.aff).
[English dictionary copyright and license notices](Hunspell-en-US-NOTICE.txt)

New dialogue-derived inflections must occur as a lowercase headword or an authorized
inflection of a lowercase headword in the standard SCOWL US English speller.
The generator checks the release archive by SHA-256 and retains the source
dictionary’s existing apostrophized spellings.
[SCOWL US English dictionary, release 2026.02.25](https://github.com/en-wl/wordlist/releases/tag/rel-2026.02.25)

## Emoji

`python3 scripts/build-emoji.py` regenerates `Emoji.java` from Unicode's
[version 17.0 emoji keyboard data](https://www.unicode.org/Public/17.0.0/emoji/emoji-test.txt).
We Board groups fully qualified sequences by category and groups tone variants
under their base emoji. © 2025 Unicode, Inc.
[Unicode License V3](Unicode-License-V3.txt)

The optional English suggestions use Unicode CLDR 48 English short names and
keywords, fully qualified Unicode 17 emoji sequences, and Unicode's published
emoji frequency order to resolve ties. The offline index contains exact
matches and up to two possible insertions per trigger. Regenerate it with
`python3 scripts/build-emoji-suggestions.py`. The script verifies all three
source files by SHA-256. © 1991–2025 Unicode, Inc.
[CLDR 48 English annotations](https://github.com/unicode-org/cldr/blob/release-48/common/annotations/en.xml)
· [Unicode emoji frequency](https://www.unicode.org/emoji/frequency.html)
· [Unicode License V3](Unicode-License-V3.txt)

## English context predictions

The shared asset `typing/english-context.tsv` contains conditional frequency
estimates for words following one or two preceding words. It uses telephone
conversations and magazine articles from the Open American National Corpus
(ANC Second Release). The ANC project permits research and commercial use and
redistribution of the Open ANC. [Open American National Corpus](https://anc.org/data/oanc/)
· [Pinned text mirror](https://github.com/jly02/ngram/tree/0e93b4f9a19a9931fe00799c404269259068c848/oanc)

Written requests are drawn from the user turns of the official training split of
Taskmaster-1’s self-dialogues. Taskmaster-1 is the work of Bill Byrne, Karthik
Krishnamoorthi, Chinnadhurai Sankar, Arvind Neelakantan, Amit Dubey, Kyu-Young
Kim and Andy Cedilnik at Google LLC. We Board aggregates counts, interpolates
them with the other sources, and distributes the resulting prediction table
under Creative Commons Attribution-ShareAlike 4.0. The English dictionary
credited above supplies the vocabulary, and `words/conversation.txt` supplies
additional everyday phrases.
[Taskmaster-1 dataset and attribution](https://github.com/google-research-datasets/Taskmaster/tree/d92cb6af3005f1dc09c39e75e7daf4a04905e00b/TM-1-2019)
· [Taskmaster license CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)
· [Adapted table license CC BY-SA 4.0](FrequencyWords-CC-BY-SA-4.0.txt)

Run `python3 scripts/build-english-context.py --evaluate` with Python 3.10+
to rebuild the asset and report top-two recall on the 5% of OANC documents
held out from training. The generator validates its source text by SHA-256
and stores downloaded inputs in `build/english-context/`. The app reads only
the resulting table, entirely on device. Original two-word messaging cues in
`words/english-messages.tsv` supplement the learned continuations.

Run `python3 scripts/build-english-pairs.py` after building the context table.
It uses the same training documents and licensing terms as the context model.
The result, `typing/english-pairs.bin.gzip`, records how much more often two
words occur together than their individual frequencies would predict. Rebuild
it whenever the English word list changes. Both keyboards check the word list
checksum before using these row numbers and fall back to ordinary suggestions
if the table is unavailable.

## SCOWL US English dictionary notice

The English dictionaries come directly from SCOWL and is thus under
the same copyright terms as SCOWL.  The affix file is a heavily
modified version of the original english.aff file, which was
released as part of Geoff Kuenning's Ispell and as such is covered by
his BSD license.

Copyright 2000-2026 by Kevin Atkinson

Permission to use, copy, modify, distribute, and sell any part of SCOWLv2, or
word lists created from it, is hereby granted without fee, provided that the
above copyright notice appears in all copies and that both the above
copyright notice and this notice appear in supporting documentation.  Kevin
Atkinson makes no representations about the suitability of this database for
any purpose.  It is provided "as is" without express or implied warranty.

SCOWL is derived from many sources, most of which are in the Public Domain.
Data from the Corpus of Contemporary American English (COCA) was also used.

All data from COCA comes from 3-gram data that is not freely available;
however, the usage is within the rights given by the NDA that was signed when
purchasing the data.  More information on COCA is available at
https://www.english-corpora.org/coca/.

The primary source of words for SCOWL comes from 12dicts and ENABLE2K.  Both
are in the Public Domain, but Alan Beale <biljir@pobox.com> deserves special
credit as he is the author of 12dicts and a major contributor to ENABLE2K.  In
addition, he gave me an incredible amount of feedback and created a number of
special lists in order to help improve the overall quality of SCOWL.

The initial information for Australian English comes from Benjamin Titze:

  Copyright 2016 by Benjamin Titze

  Permission to use, copy, modify, distribute and sell this array, the
  associated software, and its documentation for any purpose is hereby
  granted without fee, provided that the above copyright notice appears
  in all copies and that both that copyright notice and this permission
  notice appear in supporting documentation. Benjamin Titze makes no
  representations about the suitability of this array for any
  purpose. It is provided "as is" without express or implied warranty.

Affix file Copyright:

  Copyright 1993, Geoff Kuenning, Granada Hills, CA
  All rights reserved.

  Redistribution and use in source and binary forms, with or without
  modification, are permitted provided that the following conditions
  are met:

  1. Redistributions of source code must retain the above copyright
     notice, this list of conditions and the following disclaimer.
  2. Redistributions in binary form must reproduce the above copyright
     notice, this list of conditions and the following disclaimer in the
     documentation and/or other materials provided with the distribution.
  3. All modifications to the source code must be clearly marked as
     such.  Binary redistributions based on modified source code
     must be clearly marked as modified versions in the documentation
     and/or other materials provided with the distribution.
  (clause 4 removed with permission from Geoff Kuenning)
  5. The name of Geoff Kuenning may not be used to endorse or promote
     products derived from this software without specific prior
     written permission.

  THIS SOFTWARE IS PROVIDED BY GEOFF KUENNING AND CONTRIBUTORS ``AS IS'' AND
  ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
  IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
  ARE DISCLAIMED.  IN NO EVENT SHALL GEOFF KUENNING OR CONTRIBUTORS BE LIABLE
  FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
  DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS
  OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION)
  HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT
  LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY
  OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF
  SUCH DAMAGE.

Build Date: Wed Feb 25 15:40:53 EST 2026
Wordlist Command: mk-list --accents=strip en_US 60
