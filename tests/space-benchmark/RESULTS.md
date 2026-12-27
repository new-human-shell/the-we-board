# Completed SPACE comparisons

Android 1.16.0 build 136 (`f61fc34`) was compared to QA candidate `c82b1b8`. The initial frozen candidate's model has SHA-256 `63741da2678153183b4cfa4931bd2a57eab5f11e52710cdb8cf93b8995e227c3`. The candidate lexicon has SHA-256 `1e334a85716a51e74a4c810fe74b7ca9f20cf3faa59ec6bfdb66f5832c1e6487`.

| Blind group | Cases | Correct changes, before → after | Wrong changes, before → after |
|---|---:|---:|---:|
| Handwritten misspellings | 350 | 63 → 69 | 30 → 33 |
| Single thumb error | 400 | 318 → 326 | 5 → 5 |
| Two thumb operations | 260 | 56 → 55 | 17 → 18 |
| Missing space | 180 | 23 → 35 | 0 → 0 |
| All errors | 1,190 | 460 → 485 | 52 → 56 |
| Literal controls | 588 | 584 → 584 preserved | 4 → 4 |

Twenty-nine erroneous inputs gained the intended correction, four lost a correction and passed through literally, and four newly received an incorrect rewrite. Each correctly preserved control stayed intact, including all 34 profanity controls. On development inputs, correct changes went from 431 to 467 of 1,190. Wrong rewrites on mistyped words went from 29 to 31 and wrong changes on the 589 controls decreased from six to five.

Warm desktop JVM lookup latency across the blind set increased from 0.308 to 0.449 ms at the median, 5.384 to 5.991 ms at p95, and 10.147 to 10.852 ms at p99. These are the medians of four complete serial process runs per build, in balanced order. A previously warmed English dictionary and a new JVM were used in each process, with the same case order. These measurements cover the lookup worker, and exclude rendering and editor dispatch.
