# English keyboard suggestion benchmark

Run with Python 3.11+ and JDK 17+ from the repository root. The first command explicitly downloads six checksum-pinned corpus files. Repeated runs use the local cache. The benchmark invokes the production Java model with the selected checkout’s packaged assets. Its two Android stubs supply type signatures only. No APK or emulator is required.

```sh
python3 tests/typing-benchmark/run.py --download --split regression
python3 tests/typing-benchmark/run.py --split dev
# Once the candidate is frozen, compare the same holdout against both checkouts.
python3 tests/typing-benchmark/run.py --source ../weboard-baseline --split holdout --out build/eval/before
python3 tests/typing-benchmark/run.py --source . --split holdout --out build/eval/after
```

| Partition | Workload |
| --- | --- |
| Regression | Both Norvig spelling sets, the project’s 542 simulated two/three-thumb-error cases, the existing literal-retention controls, and 400 sampled words from the 701f0ba English lexicon. |
| Development | Mitton’s Aspell misspellings and the Universal Dependencies English Web Treebank (EWT) v2.15 **dev** sentences. |
| Holdout | Mitton’s Wikipedia editor misspellings and EWT v2.15 **test** sentences. Keep this partition out of training and tuning. |

The spelling pools share neither inputs nor intended words with earlier spelling partitions. Sampling uses seed 837142 and caps the independent spelling suites at one misspelling per target. The natural-context workloads select up to one item per sentence and 375 distinct five-to-sixteen-letter target words per partition. A clean prefix contains roughly half the word and at least three letters. A mistyped prefix uses one neighboring-key substitution, omission, duplicate, or transposition. The same prefixes run with and without their preceding words. The runner automatically falls back to one prior word for older models. The 550 next-word cases use an empty input. Their paired two-key cases include naturally short words that already fit in two keystrokes.

The separate `space-dev` and `space-holdout` partitions remove the space in a natural adjacent EWT word pair. Both halves have at least two letters and a frequency weight of at least 110 in the frozen 701f0ba English lexicon. Their concatenation is absent from that lexicon. Multiword UD tokens and explicit no-space boundaries are excluded. The two 350-case sets have disjoint inputs. For either partition, pass `--download` the first time to cache the pinned reference lexicon. The existing spelling and prefix partitions are unaffected.

Top-1, top-2 and top-5 are counts of the exact intended target (case-insensitive). Automatic counts inspect what the model actually marks for replacement. On an incomplete prefix this is a hypothetical commitment if the user were to press Space; on the observed-literal suite it measures changes to the original text, which can contain genuine spelling mistakes. The dictionary and keep-literal controls test preservation separately. For completions, ideal saved keystrokes assume the user sees and taps every intended top-two suggestion, with one tap deducted. This is an upper-bound opportunity measure. It does not estimate actual acceptance. Times are host-JVM suggestion latencies, excluding model load and UI work.

Each result TSV records split, workload, older word, previous word, query, intended output, rank (zero if absent), auto-replacement, elapsed nanoseconds and up to five suggestions. Corpora and output files stay under the local build directory. The corpus sources are [Peter Norvig’s spelling examples](https://norvig.com/spell-correct.html), [Roger Mitton’s spelling corpora](https://titan.dcs.bbk.ac.uk/~roger/corpora.html), and [Universal Dependencies English EWT](https://github.com/UniversalDependencies/UD_English-EWT/tree/r2.15).
