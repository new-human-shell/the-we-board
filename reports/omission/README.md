# On-device English missing-letter results

The external Android 15 editor observed the exact query and the word committed on Space. Google Play Gboard 14.2 and installed WeBoard were tested on the same Pixel 2 emulator configuration. The score is the number that committed the source sentence’s target and a trailing space.

| Trial | Gboard | WeBoard 1.16.1, build 137 | WeBoard 1.16.2 candidate |
| --- | ---: | ---: | ---: |
| Initial missing letter | 12/30 | 4/30 | 12/30 |
| Interior missing letter | 22/30 | 18/30 | 27/30 |
| Final missing letter | 18/30 | 0/30 | 9/30 |
| Missing letter that left a real word | 0/30 | 0/30 | 0/30 |
| All fresh omissions | 52/120 | 22/120 | 48/120 |
| Matched real-word controls | 30/30 | 30/30 | 30/30 |
| Other literal controls | 30/30 | 30/30 | 30/30 |
| Original omissions replay | 21/30 | 14/30 | 23/30 |

| After Space on the 120 fresh omissions | Gboard | Previous WeBoard | Candidate |
| --- | ---: | ---: | ---: |
| Intended word | 52 | 22 | 48 |
| Input left literal | 64 | 94 | 67 |
| A different word | 4 | 4 | 5 |

The four fresh error categories have equal weight by design. Historical cases are scored separately. Half the controls pair the same real-word typo input with an authentic context where the literal is correct. Prior keyboard and offline experiment spellings were excluded when selecting this fresh set, so it specifically tests unfamiliar examples.

The historical experiment measured Gboard at 24/30 and WeBoard build 137 at 14/30. On this separate replay the same installed IME versions committed 21 and 14 respectively. All 30 trials in the replay had confirmed inputs and separators. Source target and each replay are preserved; the protocol does not isolate why Gboard varied.

Against baseline, the candidate gained 26 fresh words and lost 0 on the matched inputs (two-sided exact paired test p=2.98e-08).

Against gboard, the candidate gained 15 fresh words and lost 19 on the matched inputs (two-sided exact paired test p=0.6076).

[All 210 observed outcomes](outcomes.tsv) · [Frozen selection, method and generator](../../tests/omission-study) · [Case table at freeze](https://github.com/new-human-shell/the-we-board/blob/fd2785127ba12a5a438a8f7512f5983384527d3b/tests/omission-study/cases.tsv).

[Signed 137 and Gboard run](https://github.com/new-human-shell/the-we-board/actions/runs/52163263020) · [Replacement for emulator boot failure](https://github.com/new-human-shell/the-we-board/actions/runs/52164043543) · [Candidate APK and device test](https://github.com/new-human-shell/the-we-board/actions/runs/52163987392).

The optimized APK was built from [f89876d](https://github.com/new-human-shell/the-we-board/commit/f89876d1b2973261ace13f0ae51051f4bf6cd5ae) and signed for this emulator trial. The comparison used the original production-signed build 137 and Android 15's Play Store image with Gboard 14.2.09.629370537. On the 18-item quick-Space diagnostic, both immediate and settled timing committed 11/12 intended corrections and preserved 6/6 controls. The measured median gap between last-letter release and immediate Space touch was 42.5 ms. All 210 case IDs (180 fresh plus 30 replay) have confirmed editor outcomes from all three keyboards.
