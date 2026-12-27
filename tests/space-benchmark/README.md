# Android SPACE autocorrection benchmark

The two partitions were frozen independently of the new rules. The first development partition has 1,779 queries. The blind partition contains 1,778 queries. The supplemental 485-query guard was frozen before a later dictionary revision and includes 100 additional attested inflections. No case-insensitive input appears in more than one partition or in the preceding EWT, Wikipedia, Aspell, Norvig and thumb benchmark. The scripts reject altered input files or partition hashes. No corpus text is included in this branch or added to the app.

## Reproduce the measurements

Use Python 3 and JDK 17 or later, in this QA branch. The example builds two isolated worktrees. Replace `CANDIDATE` with the source revision to test. `--download` explicitly downloads missing corpora only on the first run. To run offline, populate the cache with the files and matching digests in `freeze.py` and the earlier `typing-benchmark/run.py`.

```sh
git worktree add --detach ../space-before f61fc34bb1464e4a49cae66d7d8f87c5c183f83d
git worktree add --detach ../space-after CANDIDATE
suite=tests/space-benchmark
cache=build/space-benchmark/data
python3 "$suite/freeze.py" --cache "$cache" --download
python3 "$suite/guard.py" --cache "$cache"
for part in dev blind guard; do
  for version in before after; do
    python3 "$suite/evaluate.py" --source "../space-$version" --cases "$cache/space-$part.tsv" --out "build/space-benchmark/$version/$part.tsv"
  done
  python3 "$suite/compare.py" "build/space-benchmark/before/$part.tsv" "build/space-benchmark/after/$part.tsv"
done
```

The driver loads the release code and assets, warms English and sends each input with up to two preceding words. It applies an automatic change only when the first candidate is a word marked exact and the trigger matches the typed text. It records the committed text, two displayed choices and elapsed model time in nanoseconds. Tests on a device are separately needed for fast taps, delayed result delivery, settings, reversal, privacy, and user mappings.

Both the target and proposed replacement are case-folded when scoring a misspelling. A preserved literal must match exactly. A wrong change under an error means that neither the intended word nor the user's literal survives. A two-thumb case applies two stochastic edit operations, which can occasionally reduce to one spelling edit. The deliberately balanced mix of difficult old misspellings, synthetic typing errors and literal controls is not a population estimate. See [RESULTS.md](RESULTS.md) for counts and timing.

## Sources

- Nathan Schneider, Amir Zeldes and contributors, Universal Dependencies English GUM, release r2.15, development and test, with attribution and source terms at [UD English GUM](https://github.com/UniversalDependencies/UD_English-GUM/tree/r2.15). The token’s observed preceding words supply each context. GUM includes many genres. Documents are disjoint between the development and test files.
- Roger Mitton’s Birkbeck spelling collection supplies development queries. David Holbrook’s collection supplies the independent historical written errors. [Corpora of misspellings](https://titan.dcs.bbk.ac.uk/~roger/corpora.html)
- Frequency and dictionary membership for constructing cases come from the shipped Android 1.16.0 lexicon at `f61fc34`. Previously reserved queries are reproduced using the [earlier benchmark](../typing-benchmark/README.md). The handcrafted technical, proper-name, profanity and chat control lists, random seeds and partition hashes are versioned here.
