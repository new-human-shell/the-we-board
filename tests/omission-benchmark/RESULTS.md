# Missing-letter release comparison

On the frozen test of 580 omissions, the candidate committed 252 intended words on Space. Build 137 committed 150. Each made seven incorrect replacements. The candidate gained 102 intended corrections and kept all 150 previous successes.

| Missing-letter input | Cases | Build 137 correct | Candidate correct | Build 137 wrong | Candidate wrong |
| --- | ---: | ---: | ---: | ---: | ---: |
| Initial letter, nonword left | 80 | 31 | 58 | 2 | 3 |
| Interior letter, nonword left | 80 | 60 | 72 | 0 | 0 |
| Final letter, nonword left | 80 | 0 | 34 | 0 | 0 |
| Initial letter, valid word left | 80 | 0 | 3 | 0 | 0 |
| Interior letter, valid word left | 80 | 0 | 4 | 0 | 0 |
| Final letter, valid word left | 80 | 0 | 0 | 0 | 0 |
| Naturally recorded Birkbeck omissions | 100 | 59 | 81 | 5 | 4 |
| **Total** | **580** | **150** | **252** | **7** | **7** |

Both builds preserved the same 259 of 261 intentional literals, including 150 ordinary words and all 31 cases where the same keys were correct in a different natural context. Each changed two of the 80 names.

| Independent checks | Cases | Build 137 | Candidate |
| --- | ---: | ---: | ---: |
| Correct committed words on prior mixed-typing tests | 1,515 errors | 617 | 678 |
| Wrong replacements on those mixed tests | 1,515 errors | 76 | 69 |
| Preserved literals in those mixed tests | 748 literals | 744 | 743 |
| Preserved technical, chat, profanity and abbreviation literals in prose | 197 literals | 188 | 185 |
| Deliberate unfinished search fragments preserved by the **ordinary prose model** | 320 fragments | 316 | 302 |

The separate 197-item safety set exposed three additional unintended replacements. The candidate changed an abbreviation, a chat spelling and a developer term. Fourteen more unfinished search fragments changed on net in the prose model, with one newly preserved and 15 newly changed. These deliberately unfinished strings were tested without previous words, at the model entry point. Editor-level search protections require a separate Android check.

The measured candidate model's SHA-256 is `dc006ec475f68eb945305ded17fbbb386758cbbb11531ace7ab81cae0767b87d`. Both checkouts used the identical packaged English lexicon and phrase files. The [benchmark method and reproduction steps](README.md) describe the fresh corpus, original controls, and scoring.
