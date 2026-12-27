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

## Distribution dictionary and fresh blind guard

The final dictionary adds corroboration from SCOWL. Its SHA-256 is `7bee84bb3bb89daff9fa408db73e64d18be46add56a448d0c17728cc8c585354`. The Java model digest remains the one recorded above. Rerunning the 1,778 cases reproduced every SPACE output from the initial candidate. The supplemental guard uses 485 further queries whose case-folded spellings are absent from the development and first blind partitions. Its inputs have SHA-256 `1f042d86dcaa9dc2fc9b868569e7f731084223b359966ad6471c52a2f46ac5bf`.

| Supplemental group | Cases | Correct changes, before → after | Wrong changes, before → after |
|---|---:|---:|---:|
| Observed misspellings | 75 | 12 → 14 | 7 → 11 |
| Single thumb error | 100 | 75 → 83 | 3 → 3 |
| Two thumb operations | 100 | 28 → 28 | 3 → 3 |
| Missing space | 50 | 3 → 7 | 3 → 3 |
| All errors | 325 | 118 → 132 | 16 → 20 |
| Attested inflections | 100 | 100 → 100 preserved | 0 → 0 |
| Proper names | 60 | 60 → 60 preserved | 0 → 0 |

Across the two blind partitions, the final candidate corrected 617 of 1,515 errors, up from 578. Incorrect replacements rose from 68 to 76. Both versions preserved the same 744 of 748 control inputs. These groups intentionally include difficult spellings and do not estimate the frequency of incorrect rewrites in ordinary prose.

The final source revision is `9a8e53cf03c3129a9528a19a7627c7987c12c749`. Repeating the eight-run balanced JVM timing comparison with this release and the shipping baseline gave median 0.313 → 0.260 ms, p95 3.118 → 3.931 ms and p99 5.716 → 6.757 ms. The shared host's absolute timing varied between comparisons. Both experiments recorded a higher p95 model lookup latency for the candidate.
