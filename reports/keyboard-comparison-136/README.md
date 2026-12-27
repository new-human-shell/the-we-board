# English suggestions on Android

WeBoard 1.16.0 (build 136) put the intended word in its first two visible suggestions in 72 of 125 trials. WeBoard 1.15.3 (build 134) did so in 60. The Gboard 14.2 preload did so in 74.

| First two suggestions contained the reference word | Gboard 14.2 | WeBoard 134 | WeBoard 136 |
| --- | ---: | ---: | ---: |
| Clean contextual prefix | 16/25 | 16/25 | 16/25 |
| Mistyped contextual prefix | 6/25 | 0/25 | 8/25 |
| Full word with one edit | 21/25 | 20/25 | 20/25 |
| Next word | 6/25 | 2/25 | 6/25 |
| Complete literal word | 25/25 | 22/25 | 22/25 |
| All cases | 74/125 | 60/125 | 72/125 |

Each first-two result counts what was on screen, including a literal typed suggestion in Gboard’s first slot. A corpus reference is only one possible continuation. A person could reasonably choose a different word.

All three keyboards retained 24 of the 25 literal targets when Space was pressed, ignoring capitalization. Each changed the corpus spelling `prettty` to `pretty`. On the full one-edit words the intended target appeared in the editor after Space on 18/25 Gboard trials, 15/25 WeBoard 134 trials and 14/25 WeBoard 136 trials. The single difference between the WeBoard builds was a 136 trial that retained `mmidnight` with no trailing space during the observation window. Its strip offered `midnight` first.

## Method

The sample was fixed before the runs. It contains the first 25 development examples in each of the five categories derived from Universal Dependencies English EWT. Comparison is case-insensitive. Each row was scored only after verifying the editor contained the intended typed stimulus. The result includes all 125 matched cases for each keyboard. Initial cases with an incomplete input-method window or different typed text were filled from the second run. [Sample and attribution](../../tests/keyboard-comparison/SAMPLE.md)

An external Android EditText enabled sentence capitalization and autocorrection. Every letter of the query was sent as a touchscreen down/up pair at the center of the visible key. For next-word predictions the harness typed the final context word and touched Space. It seeded earlier context in the editor. The devices were Pixel 2 emulators running Google's Android 15 Play Store image with its actual Gboard 14.2.09.629370537-preload-x86_64 package. The two WeBoard APKs were production-signed downloads. Android accessibility labels supplied the candidate text, and captured strips were checked independently with OCR. One screenshot-only capital I in the Gboard strip was verified visually.

[Per-case measurements](measurements.tsv) · [Reference screenshots and JSON](https://github.com/new-human-shell/the-we-board/actions/runs/52137689204) · [Signed build 136 screenshots and JSON](https://github.com/new-human-shell/the-we-board/actions/runs/52138605003) · [Successful in-place 134→136 update](https://github.com/new-human-shell/the-we-board/actions/runs/52138605003/job/161222030605)

The five candidate sample jobs and signed upgrade check passed. A separate detailed-example job in the same run received an empty Android instrumentation argument, so the run has a failed job independent of the 125-case measurements. The [targeted detailed-example rerun](https://github.com/new-human-shell/the-we-board/actions/runs/52139058226) passed all 15 cases on both keyboards. Build 136 preserved the typed fragment on Space after offering a profanity completion, kept the explicitly typed word, and showed Cake / Came / 🍰 / 🎂 at sentence start. Both keyboards offered morning / at / night after “See you tomorrow ”. The original reference run includes two interrupted Gboard sessions. The supplemental Gboard JSON from the signed-build run fills those cases in the accompanying table.
