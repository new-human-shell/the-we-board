# Omitted letters on Space

The tests measure what the Android keyboard's English model would commit after its worker has produced a result in an ordinary text field. Final APK tests use an Android emulator, real taps, and the editor's acknowledgement of Space.

| Partition | Typos | Intended literals | Construction |
| --- | ---: | ---: | --- |
| Development | 580 | 302 | English LinES contexts and observed Wikipedia misspellings |
| Held out | 580 | 261 | English PUD contexts and observed Birkbeck misspellings |
| Safety | 0 | 197 | Conventional abbreviations, technical tokens, chat shorthand and profanity |
| Intentional search fragments | 0 | 320 | Deliberately unfinished terms with at least three common continuations |
| Development fragments | 0 | 160 | Separate intentional fragments for iteration |

Each main partition has 100 naturally observed spelling errors and 480 missing letters generated in natural contexts. Six equal groups cover deleting the first, an interior or the last letter, crossed with whether the result is already a word. Each group contains 80 different targets. The target comes from the original sentence. The score counts a positive when the post-Space spelling matches that target, ignoring case. A changed but incorrect word, a typo left unchanged, and an intended literal left unchanged are counted separately.

The dev and held-out partitions use different corpora and different targets. Inputs from the prior ranking and Space evaluations and targets from the prior 25- and 180-case device trials are excluded. When a shortened spelling appears as an ordinary word elsewhere in the corpus, a paired negative uses the very same keys with that other sentence's two preceding words. Source-word selection favors ordinary spellings in build 137. The deliberately balanced deletion positions give each kind of error equal weight in this diagnostic sample.

The separate unfinished-term test explicitly treats the user's key sequence as deliberate. It selects nonwords with at least three ordinary possibilities in the baseline dictionary and splits equally across four lengths and whether a one-letter continuation exists. It uses no previous words. These are simulated prefix searches in the ordinary prose model. The results are reported separately from genuine valid-word controls and from the behavior of editors that explicitly disable corrections.

## Reproduce

Use Python 3.10+ and JDK 17+. Downloaded corpora stay in the build directory. The generator checks source and output digests. It reuses the previous Space suite to exclude already tested queries.

```sh
suite=tests/omission-benchmark
space=tests/space-benchmark
cache=build/omission-benchmark/data
python3 "$space/freeze.py" --cache "$cache" --download
python3 "$space/guard.py" --cache "$cache"
python3 "$suite/build.py" --cache "$cache" --download
for part in dev blind safety prefix prefix-dev; do
  python3 "$suite/measure.py" --source ../version-before --cases "$cache/omission-$part.tsv" --out "build/omission-benchmark/before-$part.tsv"
  python3 "$suite/measure.py" --source ../version-after --cases "$cache/omission-$part.tsv" --out "build/omission-benchmark/after-$part.tsv"
  python3 "$space/compare.py" "build/omission-benchmark/before-$part.tsv" "build/omission-benchmark/after-$part.tsv"
done
```

The Universal Dependencies r2.17 treebanks supply natural contexts with their original source attribution. Roger Mitton's Birkbeck collection and the dated Wikipedia misspelling collection supply recorded errors. The generated partitions are evaluation inputs only. [UD English LinES and source licenses](https://github.com/UniversalDependencies/UD_English-LinES/tree/9c1e6e98512f5f198f1689b64ffb165f211ae39f) · [UD English PUD and source licenses](https://github.com/UniversalDependencies/UD_English-PUD/tree/983e95d27587d5a6f883aa2a170f6b09bd039695) · [Birkbeck spelling research collection](https://titan.dcs.bbk.ac.uk/~roger/corpora.html)
