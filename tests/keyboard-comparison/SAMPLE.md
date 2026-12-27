The 125 cases in prompts.tsv take the first 25 cases in each of five groups
in the frozen WeBoard development sample. They use the development sentences
of Universal Dependencies English EWT, with clean words and deterministic
synthetic touch errors. The target words are references for scoring, never
entered into the editor. The study does not read the held-out split.

Source text: https://github.com/UniversalDependencies/UD_English-EWT
License: CC BY-SA 4.0, https://creativecommons.org/licenses/by-sa/4.0/
Derived TSV fields are group, penultimate word, previous word, typed query,
and expected word. The IMEs run with default English settings on the same
fresh Android 15 Play Store system image, using an external EditText.
