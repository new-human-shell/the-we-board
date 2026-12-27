# Pressing Space on WeBoard and Gboard

On 120 independently frozen, physically typed misspellings, Space committed the intended word on **99 trials with WeBoard 1.16.1**, **98 with Gboard**, and **94 with the previous WeBoard**. Each keyboard preserved every one of 60 ordinary control words. All 540 editor outcomes include the terminal space.

| Fresh misspelling or control | Gboard 14.2 | WeBoard 1.16.0 build 136 | WeBoard 1.16.1 QA |
| --- | ---: | ---: | ---: |
| Adjacent-key substitution | 18/30 | 24/30 | 26/30 |
| Missing letter | 24/30 | 11/30 | 14/30 |
| Doubled letter | 29/30 | 30/30 | 30/30 |
| Transposed letters | 27/30 | 29/30 | 29/30 |
| All typo targets correctly committed | 98/120 | 94/120 | 99/120 |
| Typo input preserved literally | 20/120 | 22/120 | 19/120 |
| Replaced by a different, unintended word | 2/120 | 4/120 | 2/120 |
| Ordinary control word preserved | 60/60 | 60/60 | 60/60 |

The candidate gained five intended corrections over the previous WeBoard, with zero losses. It beat Gboard on 14 words and lost on 13. The one-word difference is within sampling uncertainty (two-sided exact paired test, p = 1.00). Omitted letters remain the largest gap. [All 180 outcomes](fresh-outcomes.tsv) · [Frozen method and corpus](fresh-method.md)

## Replaying the original 25

On the original 25 items, the new editor-acknowledged replay scored **WeBoard 1.16.1 21/25**, **Gboard 19/25**, and **previous WeBoard 15/25**. The earlier single-read study recorded 18 and 14 for Gboard and previous WeBoard. The original missing-separator cases (`hous` on Gboard and `mmidnight` on WeBoard) both received the intended correction and a space in this replay. [Old snapshots and diagnosis](original-25.md) · [Replayed editor text](replayed-25.tsv)

## Fast Space

Both WeBoard builds corrected 11/12 common errors on Space and preserved all six controls in both timing conditions. In the fast condition, Space followed the final letter immediately in the test driver. Measured final-letter release to Space press was 21–92 ms (median 44.5 ms) on build 136 and 16–155 ms (median 41 ms) on the candidate. All 72 separator trials were acknowledged. The slower condition allowed the strip to settle before the finger pressed Space.

## Evidence

Tests used Google’s Android 15 Play Store Pixel 2 emulator image and its installed Gboard 14.2.09.629370537 preload. The runner installed the released production-signed build 136 or an optimized release APK built from [candidate 9a8e53c](https://github.com/new-human-shell/the-we-board/commit/9a8e53cf03c3129a9528a19a7627c7987c12c749), test-signed specifically for the emulator. After verifying the typed input, the probe sent touchscreen down/up at Space and monitored the editor for the resulting text. Inputs with a missing or incorrect physical stimulus were remeasured. An acknowledged but incorrect word was scored as observed. The six targeted retests concerned stimulus delivery. All failed attempts are retained in the raw evidence.

[Baseline and Gboard](https://github.com/new-human-shell/the-we-board/actions/runs/52141522006) · [Gboard stimulus recovery](https://github.com/new-human-shell/the-we-board/actions/runs/52142530415) · [Final candidate, timing and original prompts](https://github.com/new-human-shell/the-we-board/actions/runs/52142769588) · [Candidate stimulus recovery](https://github.com/new-human-shell/the-we-board/actions/runs/52143770715) · [Previous WeBoard timing](https://github.com/new-human-shell/the-we-board/actions/runs/52142303059) · [Reference original-25 replay](https://github.com/new-human-shell/the-we-board/actions/runs/52142795483)


## Production upgrade

The live 1.16.1 build 137 APK updated the previously released 136 APK in place under their shared signing certificate. Android retained the disabled number row, disabled comma key, and personal dictionary entry. The physical keyboard inserted that entry from the foldout both before and after the update. With 137 installed, typing `teh` and Space committed `the `. Backspace immediately restored `teh`. [Signed production upgrade and typing checks](https://github.com/new-human-shell/the-we-board/actions/runs/52144873305/job/161242025694)
