# Space outcomes on the original 25 one-edit items

Every outcome in [the trial table](original-25.tsv) comes from the external editor's text after touchscreen Space. The table marks each space with ␠ so a missed separator is visible. Expected words come from the original corpus sentence, including elongated spellings and capitalized names. Scores ignore case.

| Last observed editor state | Gboard 14.2 | WeBoard 134 | WeBoard 136 |
| --- | ---: | ---: | ---: |
| Intended word plus Space | 18 | 15 | 14 |
| Literal input plus Space | 5 | 10 | 10 |
| Other word plus Space | 1 | 0 | 0 |
| No separator in the 260 ms observation window | 1 | 0 | 1 |

Relative to build 136, Gboard committed the intended word for `advie`, `yeas`, `crtain`, `cheerleadig`, `memhis` and `mmidnight`. Build 136 committed the intended word for `ndver` and `listeed`. Gboard retained `ndver` and selected `listened` after `listeed`, where the source sentence called for `listed`. Both keyboards preserved unusual strings including `soooo` and `peettty`, whose corpus targets were `sooooo` and `prettty`.

The 134 and 136 engine traces both ranked and selected `midnight` for `for a mmidnight`. The only difference in observed editor output between those releases was a missing separator on that 136 trial. Gboard also had a missing separator on `at my hous`. The original single snapshot cannot establish whether either touch reached the editor later. The new trial records editor mutations and InputConnection calls, observes Space for up to three seconds, and records delivery retries.

[Original matched device comparison](https://github.com/new-human-shell/the-we-board/tree/2b7a727925951b50e8ee160501059296b89f64e9/reports/keyboard-comparison-136)
