package org.weboard.ime.data;

import android.content.Context;

import org.weboard.core.Candidate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * Local word completion, spelling and gesture typing. Use on the dictionary worker only.
 * The model retains one language at a time and never saves a query or its context.
 */
public final class TypingModel {
    interface Assets { InputStream open(String name) throws IOException; }
    private final Assets assets;
    private Words words;
    private EnglishContext englishContext;
    private String[][] soundalikes = new String[0][];

    public TypingModel(Context context) {
        this(context.getAssets()::open);
    }

    TypingModel(Assets assets) {
        this.assets = assets;
    }

    /** Load the active layout before the user finishes their first word. */
    public void warmUp(String language) {
        load(language);
    }

    /** An empty query requests likely next words. Only a confident autocorrection is marked exact. */
    public List<Candidate> suggest(String language, String query, String previousWord) {
        return suggest(language, query, "", previousWord);
    }

    public List<Candidate> suggest(String language, String query, String olderWord, String previousWord) {
        if (query.length() > 30 || query.isEmpty() && (previousWord == null || previousWord.isEmpty())
                || !load(language)) return Collections.emptyList();
        String[] next = words.after(previousWord);
        EnglishContext.Predictions context = englishContext == null ? null : englishContext.after(olderWord, previousWord);
        Ranking ranking = new Ranking(query, false, context);
        ranking.inPhrase = previousWord != null && !previousWord.isEmpty();
        if (query.isEmpty()) {
            if (context != null) for (int i = 0; i < context.size(); i++)
                ranking.offer(context.word(i), 64 - i, false);
            for (int i = 0; i < next.length; i++) ranking.offer(next[i], next.length - i, false);
            return ranking.finish();
        }
        String key = fold(query);
        int start = words.lowerBound(key);
        boolean known = words.matches(start, key);
        int literalWeight = known ? words.weight(start) : 0;
        int minimumPhraseEvidence = 0;
        if (known) {
            // Supply a missing tonos or an initial capital, keeping the literal available.
            String display = words.display(start++);
            boolean english = language.equals("en-US");
            int weight = words.weight(start - 1);
            if (english && weight <= 118 && key.length() >= 3 && query.equals(key)) {
                boolean lowercaseAcronym = !display.equals(key) && display.equals(display.toUpperCase(Locale.ROOT));
                minimumPhraseEvidence = weight <= 85 ? 12 : lowercaseAcronym ? 14 : 22;
            }
            // "hel" occurs as a rare word in the dictionary. Let help and hello beat it.
            int score = english && weight < 83 ? weight + 20 : 300;
            ranking.offer(display, score, language.equals("el-GR") || key.length() == 1, english, 10);
        }
        int suffixCost = language.equals("en-US") && key.length() >= 3 ? 6 : 9;
        for (int i = start; words.hasPrefix(i, key); i++) {
            int score = words.weight(i) - suffixCost * (words.length(i) - key.length());
            if (ranking.accepts(score)) ranking.offer(words.display(i), score, false);
        }
        for (int i = 0; i < next.length; i++) {
            String prediction = fold(next[i]);
            if (prediction.startsWith(key) && !prediction.equals(key)) {
                int score = context == null || context.size() == 0 ? 245 - i * 10 : 200 - i * 6;
                ranking.offer(next[i], score, false);
            }
        }
        if (context != null) for (int i = 0; i < context.size(); i++) {
            String prediction = context.word(i);
            String spelling = fold(prediction);
            if (spelling.length() <= key.length()) continue;
            int cost = contextPrefixCost(key, spelling);
            if (cost >= 0) {
                int score = 210 - i * 3 + context.strength(i) - cost - suffixCost * (spelling.length() - key.length());
                // A real word can also be a one-letter omission. Require the strongest
                // observed continuation, a rare literal, and a large frequency difference.
                boolean contextOmission = known && i == 0 && literalWeight <= 60
                        && context.strength(i) >= 28 && key.length() >= 4
                        && internalOmission(key, spelling);
                int index = contextOmission ? words.lowerBound(spelling) : -1;
                boolean correct = contextOmission && words.matches(index, spelling)
                        && words.weight(index) - literalWeight >= 80;
                ranking.offer(prediction, score, correct, false, 28);
            }
        }
        if (minimumPhraseEvidence > 0) {
            // With a valid spelling, the candidate needs positive phrase evidence
            // as well as a much higher word frequency. Preserve plausible literals.
            int requiredEvidence = Math.max(minimumPhraseEvidence, ranking.contextBonus(key, next) + 12);
            if (context != null) for (int i = 0; i < context.size(); i++) {
                contextualOmission(key, literalWeight, requiredEvidence, context.word(i), context.strength(i), ranking);
            }
            for (int i = 0; i < next.length; i++) {
                contextualOmission(key, literalWeight, requiredEvidence, next[i], 32 - 2 * i, ranking);
            }
        }
        if (!language.equals("te-IN") && key.length() >= 2 && key.length() <= 22) {
            // Fix an early mistap while the user is still halfway through a word.
            // Completions are tap choices, independent of the full-word autocorrection search.
            Ranking partials = words.spelling != null && !known && key.length() >= 3
                    ? new Ranking(query, false, context) : null;
            // On Space compare complete one-edit spellings separately from predictions
            // of what the user might still type. Keep literal prefix completions as rivals.
            ranking.collectBoundary = partials != null;
            corrections(key, !known, next, ranking, partials);
            ranking.collectBoundary = false;
            if (!known && words.spelling != null && key.length() == 4) {
                nearbyPairs(key, next, ranking);
            }
            if (!known && words.spelling != null && key.length() >= 5 && !words.hasPrefix(start, key)) {
                words.spelling.suggest(key, next, ranking);
            }
            if (!known && words.spelling != null && key.length() >= 4) {
                soundalikes(key, next, ranking);
                missingSpace(key, previousWord, ranking);
            }
            if (partials != null) {
                for (int i = 0; i < partials.size; i++)
                    ranking.offer(partials.results[i], partials.scores[i], false);
            }
        }
        return ranking.finish();
    }

    /** Reserve two slots for everyday typing, then keep all mapping actions in dictionary order. */
    public static List<Candidate> combine(List<Candidate> words, List<Candidate> mappings) {
        return combine(words, mappings, Collections.emptyList());
    }

    public static List<Candidate> combine(List<Candidate> words, List<Candidate> mappings, List<Candidate> emoji) {
        if (mappings.isEmpty() && emoji.isEmpty()) return words;
        if (words.isEmpty() && emoji.isEmpty()) return mappings;
        int leading = Math.min(2, words.size());
        List<Candidate> result = new ArrayList<>(words.size() + mappings.size() + emoji.size());
        result.addAll(words.subList(0, leading));
        boolean exactMapping = !mappings.isEmpty() && mappings.get(0).exact;
        if (!exactMapping) result.addAll(emoji);
        result.addAll(mappings);
        if (exactMapping) result.addAll(emoji);
        // A mapping with the same label as a leading word is still a separate
        // action (phrase replacement, spacing, annotation and usage learning).
        for (int i = leading; i < words.size(); i++) {
            Candidate word = words.get(i);
            if (mappings.stream().noneMatch(mapping -> mapping.output.equals(word.output))) result.add(word);
        }
        return Collections.unmodifiableList(result);
    }

    /** Trail contains the letter keys crossed in order, including keys between turns. */
    public List<Candidate> glide(String language, String trail) {
        if (trail.length() < 2 || trail.length() > 128 || language.equals("te-IN") || !load(language)) {
            return Collections.emptyList();
        }
        String key = fold(trail);
        Ranking ranking = new Ranking(trail, true, null);
        String first = key.substring(0, 1);
        char last = key.charAt(key.length() - 1);
        Gesture input = new Gesture(), path = new Gesture();
        if (!input.trace(key, words.keyboard)) return Collections.emptyList();
        // Anchor the initial and final keys, then compare paths at equal fractions of
        // their length. This makes the score independent of finger speed and dwell.
        for (int i = words.lowerBound(first); words.hasPrefix(i, first); i++) {
            if (words.last(i) != last || words.length(i) < 2) continue;
            String spelling = words.key(i);
            if (!path.trace(spelling, words.keyboard)) continue;
            int score = words.weight(i) - Math.round(130 * input.distance(path));
            // Penalize unexplained turns without insisting that a fast swipe
            // generate an event on every intended key.
            int cursor = 0;
            for (int j = 0; j < spelling.length(); j++) {
                char letter = spelling.charAt(j);
                if (letter == '\'' || j > 0 && letter == spelling.charAt(j - 1)) continue;
                int crossed = key.indexOf(letter, cursor);
                if (crossed < 0) score -= 60;
                else cursor = crossed + 1;
            }
            if (spelling.equals(key)) score += 45;
            if (ranking.accepts(score)) ranking.offer(words.display(i), score, false);
        }
        return ranking.finish();
    }

    private boolean load(String language) {
        if (words != null && words.language.equals(language)) return true;
        switch (language) {
            case "en-US": case "iw-IL": case "el-GR": case "ru-RU": case "te-IN": break;
            default: return false;
        }
        try (InputStream input = assets.open("typing/" + language + ".tsv.gzip")) {
            words = new Words(language, input);
            englishContext = words.spelling == null ? null : EnglishContext.load(assets);
            soundalikes = words.spelling == null ? new String[0][] : loadSoundalikes();
            return true;
        } catch (IOException unavailable) {
            return false; // Missing language data must not prevent literal typing.
        }
    }

    private String[][] loadSoundalikes() {
        List<String[]> pairs = new ArrayList<>();
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
                assets.open("typing/english-soundalikes.tsv"), StandardCharsets.US_ASCII))) {
            String line;
            while ((line = input.readLine()) != null) {
                String[] pair = line.split("\t");
                if (pair.length == 2 && !pair[0].isEmpty()) pairs.add(pair);
            }
        } catch (IOException unavailable) {
            // Keyboard geometry and ordinary spelling corrections still work.
        }
        return pairs.toArray(new String[0][]);
    }

    // Match the typed letters against likely continuations before the word is finished.
    private int contextPrefixCost(String key, String word) {
        int at = 0;
        while (at < key.length() && key.charAt(at) == word.charAt(at)) at++;
        if (at == key.length()) return 0;
        if (key.length() < 3) return -1;
        int tail = key.length() - at - 1;
        char typed = key.charAt(at);
        if (tail > 0 && typed == word.charAt(at + 1) && key.charAt(at + 1) == word.charAt(at)
                && key.regionMatches(at + 2, word, at + 2, tail - 1)) return 40;
        if (words.keyboard.near(typed, word.charAt(at)) && key.regionMatches(at + 1, word, at + 1, tail)) return 58;
        if (key.regionMatches(at + 1, word, at, tail)) return at > 0 && typed == key.charAt(at - 1) ? 40 : 75;
        return key.regionMatches(at, word, at + 1, tail + 1) ? 60 : -1;
    }

    private static boolean internalOmission(String typed, String word) {
        int i = missingLetterAt(typed, word);
        return i > 0 && i < typed.length();
    }

    private static int missingLetterAt(String typed, String word) {
        if (word.length() != typed.length() + 1) return -1;
        int i = 0;
        while (i < typed.length() && typed.charAt(i) == word.charAt(i)) i++;
        return typed.regionMatches(i, word, i + 1, typed.length() - i) ? i : -1;
    }

    private void contextualOmission(String key, int literalWeight, int requiredEvidence,
                                   String word, int evidence, Ranking ranking) {
        if (evidence < requiredEvidence || word.isEmpty() || Character.isUpperCase(word.charAt(0))) return;
        int at = missingLetterAt(key, word);
        if (at < 0 || !Character.isLetter(word.charAt(at))) return;
        int index = words.lowerBound(word);
        if (!words.matches(index, word) || words.weight(index) - literalWeight < 50) return;
        ranking.offer(word, 310 + evidence + (words.weight(index) - literalWeight) / 4, true, false, 22);
    }

    // A single sound substitution can span several letters (e.g. "fone" → "phone").
    // Offer it for selection; a pronunciation match alone cannot change text on space.
    private void soundalikes(String key, String[] next, Ranking ranking) {
        for (String[] pair : soundalikes) {
            for (int at = key.indexOf(pair[0]); at >= 0; at = key.indexOf(pair[0], at + 1)) {
                String spelling = key.substring(0, at) + pair[1] + key.substring(at + pair[0].length());
                correction(spelling, 54, false, next, ranking, null);
            }
        }
    }

    private void missingSpace(String key, String previousWord, Ranking ranking) {
        for (int cut = 1; cut < key.length(); cut++) {
            String left = key.substring(0, cut), right = key.substring(cut);
            if (left.length() == 1 && !left.equals("a") && !left.equals("i") || right.length() < 2) continue;
            int first = words.lowerBound(left), second = words.lowerBound(right);
            if (!words.matches(first, left) || !words.matches(second, right)) continue;
            int weight = Math.min(words.weight(first), words.weight(second));
            if (weight < 80) continue;
            String a = words.display(first), b = words.display(second);
            if (Character.isUpperCase(b.charAt(0)) || Character.isUpperCase(a.charAt(0)) && !a.equals("I")) continue;
            int evidence = englishContext.after(previousWord, a).bonus(b);
            if (previousWord != null && !previousWord.isEmpty() && evidence < 22) {
                int pair = englishContext.after("", a).bonus(b);
                evidence = Math.max(evidence, pair - 3);
            }
            if (key.length() < 7 && evidence < 7) continue;
            int score = weight - 55 + evidence;
            // A longer, common two-word phrase needs less contextual evidence
            // than a short string that happens to split into dictionary entries.
            boolean automatic = key.length() >= 5 && evidence >= 22 && weight >= 115
                    || key.length() >= 7 && evidence >= 10 && weight >= 120
                    || key.length() >= 8 && weight >= 125 && evidence >= 5;
            ranking.offer(a + " " + b, score, automatic, false, 28);
        }
    }

    private static String fold(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('’', '\'');
        if (!lower.isEmpty() && lower.charAt(0) >= '\u0370' && lower.charAt(0) <= '\u03ff') {
            return Normalizer.normalize(lower, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        }
        return lower;
    }

    /** Search one edit from the typed spelling, bounding work by keyboard size and word length. */
    private void corrections(String key, boolean unknown, String[] next, Ranking result, Ranking partials) {
        boolean auto = unknown && key.length() >= 3;
        boolean knownEnglish = !unknown && words.spelling != null;
        for (int i = 0; i <= key.length(); i++) {
            String left = key.substring(0, i), right = key.substring(i);
            if (i > 0 && !left.endsWith("'") && !right.startsWith("'")) {
                // Missing apostrophes are much more likely than an unrelated
                // letter substitution. Leave real words like "were" untouched.
                boolean english = words.language.equals("en-US");
                boolean contraction = english && (unknown || key.equals("cant") || key.equals("wont")
                        || key.equals("whats") || key.equals("hows")) && switch (right) {
                    case "t", "m", "d", "ve", "ll", "re" -> true;
                    case "s" -> switch (left) {
                        case "he", "she", "that", "what", "who", "how", "there", "here", "where", "when" -> true;
                        default -> false;
                    };
                    default -> false;
                };
                correction(left + "'" + right, contraction ? (unknown ? -60 : -290) : 0,
                        contraction || !english && unknown, next, result, partials);
            }
            if (key.length() < 3) continue;
            if (i < key.length()) {
                char typed = key.charAt(i);
                String rest = right.substring(1);
                if (!knownEnglish) {
                    boolean doubled = i > 0 && key.charAt(i - 1) == typed;
                    correction(left + rest, doubled ? 22 : 75, auto && (doubled && (i != 1 || key.length() > 4) || key.length() >= 5 && (words.spelling == null || i < key.length() - 1)), next, result, partials);
                }
                if (!rest.isEmpty() && typed != rest.charAt(0)) {
                    correction(left + rest.charAt(0) + typed + rest.substring(1), knownEnglish ? 42 : 24, auto, next, result, partials);
                }
                for (char c : words.keyboard.letters) {
                    if (typed == c) continue;
                    boolean close = words.keyboard.near(typed, c);
                    // For a valid word, a neighboring-key alternative competes with
                    // suffix completions on frequency and context, only as a manual choice.
                    if (knownEnglish && !close) continue;
                    correction(left + c + rest, close ? 54 : 96, close && auto, next, result, partials);
                }
            }
            if (!knownEnglish && (words.spelling != null || key.length() >= 4)) {
                for (char c : words.keyboard.letters) {
                    boolean doubled = i > 0 && key.charAt(i - 1) == c;
                    correction(left + c + right, doubled ? 15 : 64, auto && i < key.length(), next, result,
                            key.length() >= 4 ? partials : null, i);
                }
            }
        }
    }

    // Short words cannot use the five-letter index. Two adjacent-key misses
    // still make useful manual suggestions when the frequency evidence is strong.
    private void nearbyPairs(String key, String[] next, Ranking ranking) {
        char[] typed = key.toCharArray();
        for (int i = 0; i < typed.length; i++) {
            for (int j = i + 1; j < typed.length; j++) {
                for (char a : words.keyboard.letters) {
                    if (a == key.charAt(i) || !words.keyboard.near(a, key.charAt(i))) continue;
                    typed[i] = a;
                    for (char b : words.keyboard.letters) {
                        if (b == key.charAt(j) || !words.keyboard.near(b, key.charAt(j))) continue;
                        typed[j] = b;
                        correction(new String(typed), 74, false, next, ranking, null);
                    }
                    typed[j] = key.charAt(j);
                }
                typed[i] = key.charAt(i);
            }
        }
    }

    private void correction(String key, int cost, boolean auto, String[] next, Ranking ranking, Ranking partials) {
        correction(key, cost, auto, next, ranking, partials, -1);
    }

    private void correction(String key, int cost, boolean auto, String[] next, Ranking ranking, Ranking partials,
                            int insertedAt) {
        int index = words.lowerBound(key);
        if (partials != null && cost > 0 && cost <= 75 && key.length() >= 3) {
            for (int i = index; words.hasPrefix(i, key); i++) {
                int suffix = words.length(i) - key.length();
                if (suffix == 0 || suffix > 10) continue;
                int score = words.weight(i) - cost - 13 - 8 * suffix;
                if (partials.accepts(score)) partials.offer(words.display(i), score, false);
            }
        }
        if (!words.matches(index, key)) return;
        String display = words.display(index);
        boolean english = words.spelling != null;
        int context = english ? ranking.contextBonus(display, next) : 0;
        boolean omission = english && insertedAt >= 0;
        boolean finalLetter = omission && insertedAt == ranking.query.length();
        if (omission && cost == 64) {
            // The partial-word search above still prices an unfinished prediction
            // separately. At a word boundary, missing vowels and internal letters
            // have fewer competing explanations than missing first or last keys.
            if (finalLetter) cost = 50;
            else if (insertedAt == 0) cost = 49;
            else cost = "aeiou".indexOf(key.charAt(insertedAt)) >= 0 ? 40 : 45;
        }
        int score = words.weight(index) - cost + context;
        if (ranking.collectBoundary) {
            boolean name = Character.isUpperCase(display.charAt(0));
            boolean anchored = key.charAt(0) == Character.toLowerCase(ranking.query.charAt(0))
                    && key.charAt(key.length() - 1) == Character.toLowerCase(ranking.query.charAt(ranking.query.length() - 1));
            // Preserve the stricter strip margin for weak deletions and unanchored
            // substitutions. Both can turn an unknown name into an unrelated word.
            boolean plausibleEdit = cost < 50 || anchored && key.length() >= ranking.query.length();
            int typedLength = ranking.query.length();
            boolean enoughLetters = typedLength >= 5 || (typedLength == 4 && ranking.inPhrase);
            boolean supportedEnding = finalLetter && !name && (enoughLetters || context >= 14)
                    && score >= (key.length() >= 7 ? 35 : 65);
            boolean eligible = (auto && plausibleEdit || supportedEnding)
                    && (ranking.query.length() >= 5 || omission && score >= 85) && (!ranking.initial || name || score >= 90)
                    && (score >= (key.length() >= 5 ? 47 : 65)
                    || key.length() >= 7 && anchored && score >= (key.length() >= 9 ? 25 : 31))
                    && (!name || cost < 0 || key.length() >= 6 && anchored && words.weight(index) >= 95);
            // Lowercase prose rarely means a capitalized name. Keep it in the strip.
            int boundaryScore = score - (name && !ranking.initial && cost >= 0 ? 12 : 0);
            int lead = typedLength < 5 || finalLetter ? 20 : 14;
            if (name && cost >= 0) lead = 26;
            ranking.boundary.consider(display, boundaryScore, eligible, lead, omission);
        }
        if (!ranking.accepts(score)) return;
        boolean shortOmission = omission && ranking.query.length() <= 4 && !ranking.inPhrase;
        boolean canCorrect = auto && score >= (shortOmission ? 85 : english && key.length() >= 5 ? 47 : 65)
                && (!english || cost < 0 || !Character.isUpperCase(display.charAt(0)));
        ranking.offer(display, score, canCorrect, false, english && (cost >= 50 || omission && cost > 15) ? 22 : 10);
    }

    /** Top two distinct complete spellings, independent of display-only completion scores. */
    private static final class Boundary {
        String best = "";
        int bestScore = Integer.MIN_VALUE, secondScore = Integer.MIN_VALUE;
        int lead;
        boolean eligible, omission;

        void consider(String word, int score, boolean canApply, int requiredLead, boolean missingLetter) {
            if (word.equals(best)) {
                if (score >= bestScore) {
                    eligible = canApply || (eligible && score == bestScore);
                    omission = missingLetter || (omission && score == bestScore);
                    bestScore = score;
                    lead = requiredLead;
                }
            } else if (score > bestScore) {
                secondScore = bestScore;
                best = word;
                bestScore = score;
                eligible = canApply;
                omission = missingLetter;
                lead = requiredLead;
            } else if (score > secondScore) {
                secondScore = score;
            }
        }

        boolean hasLead() {
            return eligible && (secondScore == Integer.MIN_VALUE || bestScore - secondScore >= lead);
        }
    }

    /** Fixed-size shortlist shared by completion, edits, prediction and glide. */
    private static final class Ranking {
        private final String query;
        private final boolean initial, upper, gesture;
        private final String[] results = new String[6];
        private final int[] scores = new int[results.length];
        private int size;
        final Boundary boundary = new Boundary();
        boolean collectBoundary, inPhrase;
        private boolean auto;
        private int requiredLead = 10;

        private final EnglishContext.Predictions context;

        Ranking(String query, boolean gesture, EnglishContext.Predictions context) {
            this.context = context;
            this.query = query;
            this.gesture = gesture;
            initial = !query.isEmpty() && Character.isUpperCase(query.charAt(0));
            upper = initial && query.length() > 1 && query.equals(query.toUpperCase(Locale.ROOT));
        }

        int contextBonus(String spelling, String[] next) {
            int bonus = context == null ? 0 : context.bonus(spelling);
            for (int i = 0; i < next.length; i++) {
                if (spelling.equalsIgnoreCase(next[i])) return Math.max(bonus, 32 - i * 2);
            }
            return bonus;
        }

        boolean accepts(int score) {
            return size < results.length || score > scores[size - 1];
        }

        void offer(String text, int score, boolean correct) {
            offer(text, score, correct, false, 10);
        }

        void offer(String text, int score, boolean correct, boolean keepLiteral, int lead) {
            if (upper) text = text.toUpperCase(Locale.ROOT);
            else if (initial) text = Character.toUpperCase(text.charAt(0)) + text.substring(1);
            if (!keepLiteral && !gesture && text.equals(query)) return;
            int slot = 0;
            while (slot < size && scores[slot] >= score) {
                if (results[slot].equals(text)) return;
                slot++;
            }
            if (slot == results.length) return;
            int end = slot;
            while (end < size && !results[end].equals(text)) end++;
            if (end == size && size < results.length) size++;
            end = Math.min(end, size - 1);
            System.arraycopy(results, slot, results, slot + 1, end - slot);
            System.arraycopy(scores, slot, scores, slot + 1, end - slot);
            results[slot] = text;
            scores[slot] = score;
            if (slot == 0) {
                auto = correct;
                requiredLead = lead;
            }
        }

        // Avoid rewriting identifiers, product names and mixed-case abbreviations.
        private boolean plainWord() {
            for (int i = 0; i < query.length(); i++) {
                char c = query.charAt(i);
                if (i > 0 && Character.isUpperCase(c)) return false;
                if (!Character.isLetter(c) && c != '\'' && c != '’') return false;
            }
            return true;
        }

        List<Candidate> finish() {
            // One key short of a word may also be the start of several longer
            // completions. Keep that choice manual if the phrase cannot resolve it.
            boolean resolvedOmission = boundary.omission && boundary.hasLead();
            if (resolvedOmission && boundary.best.regionMatches(true, 0, query, 0, query.length())
                    && context != null && context.bonus(boundary.best) < 10) {
                int alternatives = 0;
                for (int i = 0; i < size; i++) {
                    if (!results[i].equalsIgnoreCase(boundary.best)
                            && results[i].regionMatches(true, 0, query, 0, query.length())
                            && scores[i] > boundary.bestScore) alternatives++;
                }
                if (alternatives >= 2) resolvedOmission = false;
            }
            // A display-only prefix can edge out the best complete word in the strip.
            // Promote the supported spelling so a tap and a Space agree.
            if (resolvedOmission && size > 0 && !auto && !results[0].equalsIgnoreCase(boundary.best)
                    && scores[0] - boundary.bestScore <= 16) {
                offer(boundary.best, scores[0] + 1, true);
            }
            boolean stripLead = auto && (size == 1 || scores[0] - scores[1] >= requiredLead);
            boolean boundaryLead = size > 0 && (boundary.omission ? resolvedOmission : boundary.hasLead())
                    && boundary.best.equalsIgnoreCase(results[0]);
            if (boundaryLead && !resolvedOmission) {
                // "hous" may be an unfinished "house"; typing Space alone cannot
                // distinguish that from an intentional abbreviation.
                for (int i = 0; i < size; i++) {
                    if (results[i].regionMatches(true, 0, query, 0, query.length())
                            && scores[i] >= boundary.bestScore - boundary.lead) boundaryLead = false;
                }
            }
            int n = query.length();
            boolean stretchedEnding = n >= 3 && query.charAt(n - 1) == query.charAt(n - 2)
                    && query.charAt(n - 2) == query.charAt(n - 3);
            boolean confident = (stripLead || boundaryLead) && !results[0].equals(query) && !upper && plainWord()
                    && !(context != null && stretchedEnding);
            List<Candidate> candidates = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                candidates.add(Candidate.word(query, results[i], i == 0 && confident));
            }
            return Collections.unmodifiableList(candidates);
        }
    }

    /** A sorted, inspectable TSV plus one offset per row instead of thousands of Java objects. */
    private static final class Words {
        final String language;
        final Geometry keyboard;
        private final String text;
        private final int[] offsets;
        final EnglishSpelling spelling;
        private final int[] bucketStart, bucketEnd;
        private final byte[] lengths, weights;

        Words(String language, InputStream input) throws IOException {
            this.language = language;
            keyboard = new Geometry(KeyRows.rows(language));
            StringBuilder data = new StringBuilder();
            try (InputStreamReader reader = new InputStreamReader(new GZIPInputStream(input, 16384),
                    StandardCharsets.UTF_8)) {
                char[] buffer = new char[16384];
                int n;
                while ((n = reader.read(buffer)) != -1) data.append(buffer, 0, n);
            }
            if (data.length() != 0 && data.charAt(data.length() - 1) != '\n') data.append('\n');
            text = data.toString();
            int[] starts = new int[16384];
            int count = 0;
            for (int at = 0; at < text.length(); at = text.indexOf('\n', at) + 1) {
                if (count == starts.length) starts = Arrays.copyOf(starts, starts.length * 2);
                starts[count++] = at;
            }
            offsets = Arrays.copyOf(starts, count);
            boolean english = language.equals("en-US");
            bucketStart = english ? new int[26 * 26] : null;
            bucketEnd = english ? new int[26 * 26] : null;
            lengths = english ? new byte[count] : null;
            weights = english ? new byte[count] : null;
            if (english) for (int i = 0; i < offsets.length; i++) {
                int offset = offsets[i];
                int end = text.indexOf('\t', offset);
                lengths[i] = (byte) (end - offset);
                weights[i] = (byte) parseWeight(end);
                int bucket = bucket(text.charAt(offset), text.charAt(offset + 1));
                if (bucket < 0) continue;
                if (bucketEnd[bucket] == 0) bucketStart[bucket] = i;
                bucketEnd[bucket] = i + 1;
            }
            spelling = language.equals("en-US") ? new EnglishSpelling(this) : null;
        }

        private static int bucket(char a, char b) {
            return a >= 'a' && a <= 'z' && b >= 'a' && b <= 'z' ? (a - 'a') * 26 + b - 'a' : -1;
        }

        int lowerBound(String key) {
            int low = 0, high = offsets.length;
            if (bucketStart != null && key.length() >= 2) {
                int bucket = bucket(key.charAt(0), key.charAt(1));
                if (bucket >= 0) {
                    if (bucketEnd[bucket] == 0) return offsets.length;
                    low = bucketStart[bucket];
                    high = bucketEnd[bucket];
                }
            }
            while (low < high) {
                int mid = (low + high) >>> 1;
                int pos = offsets[mid], j = 0;
                while (j < key.length() && text.charAt(pos + j) == key.charAt(j)) j++;
                if (j < key.length() && text.charAt(pos + j) < key.charAt(j)) low = mid + 1;
                else high = mid;
            }
            return low;
        }

        boolean hasPrefix(int index, String key) {
            return index < offsets.length && text.startsWith(key, offsets[index]);
        }

        boolean matches(int index, String key) {
            return hasPrefix(index, key) && text.charAt(offsets[index] + key.length()) == '\t';
        }

        private int end(int index) { return lengths == null ? text.indexOf('\t', offsets[index]) : offsets[index] + lengths[index]; }
        int length(int index) { return lengths == null ? end(index) - offsets[index] : lengths[index]; }
        char last(int index) { return text.charAt(end(index) - 1); }
        String key(int index) { return text.substring(offsets[index], end(index)); }

        int weight(int index) {
            return weights == null ? parseWeight(end(index)) : Byte.toUnsignedInt(weights[index]);
        }

        private int parseWeight(int end) {
            int value = 0;
            for (int j = end + 1; text.charAt(j) >= '0'; j++) value = 10 * value + text.charAt(j) - '0';
            return value;
        }

        String display(int index) {
            int j = end(index) + 1;
            while (text.charAt(j) >= '0') j++;
            if (text.charAt(j) == '\n' || text.charAt(j + 1) == '\t') return key(index);
            int pos = ++j;
            while (text.charAt(j) > '\t' && text.charAt(j) != '\n') j++;
            return text.substring(pos, j);
        }

        String[] after(String previous) {
            if (previous == null || previous.isEmpty() || previous.length() > 30) return new String[0];
            String word = fold(previous);
            int index = lowerBound(word);
            if (!matches(index, word)) return new String[0];
            String line = text.substring(offsets[index], text.indexOf('\n', offsets[index]));
            String[] fields = line.split("\t");
            return fields.length == 4 ? fields[3].split(" ") : new String[0];
        }
    }

    /**
     * Symmetric deletion, restricted to the first five letters. Any two edits including
     * adjacent swaps leave a shared three-letter subsequence of those prefixes. Verify
     * the whole spelling before ranking it. Index frequent English words only; the full
     * dictionary still handles completions, literal spellings and all single edits.
     */
    private static final class EnglishSpelling {
        private static final int BUCKETS = 26 * 26 * 26;
        private final Words words;
        private final int[] begin = new int[BUCKETS + 1];
        private final int[] rows;
        private final int[] seen;
        private final int[] letters;
        private final int[] keys = new int[10]; // five choose three
        private final int[][] distance = new int[3][26]; // query limit 22, plus three edits and the empty prefix
        private int searchId;

        EnglishSpelling(Words words) {
            this.words = words;
            seen = new int[words.offsets.length];
            letters = new int[seen.length];
            for (int row = 0; row < seen.length; row++) {
                int count = indexKeys(row);
                if (count == 0) continue;
                letters[row] = letterMask(words.text, words.offsets[row], words.length(row));
                for (int k = 0; k < count; k++) begin[keys[k] + 1]++;
            }
            for (int i = 1; i < begin.length; i++) begin[i] += begin[i - 1];
            rows = new int[begin[BUCKETS]];
            int[] cursor = begin.clone();
            for (int row = 0; row < seen.length; row++) {
                int count = indexKeys(row);
                for (int k = 0; k < count; k++) rows[cursor[keys[k]]++] = row;
            }
        }

        private int indexKeys(int row) {
            return words.weight(row) >= 80 && words.length(row) >= 5
                    ? signatures(words.text, words.offsets[row]) : 0;
        }

        private static int letterMask(String text, int offset, int length) {
            int mask = 0;
            for (int i = 0; i < length; i++) {
                char c = text.charAt(offset + i);
                if (c >= 'a' && c <= 'z') mask |= 1 << (c - 'a');
            }
            return mask;
        }

        private int signatures(String text, int offset) {
            for (int i = 0; i < 5; i++) {
                char c = text.charAt(offset + i);
                if (c < 'a' || c > 'z') return 0;
            }
            int count = 0;
            for (int a = 0; a < 3; a++) {
                for (int b = a + 1; b < 4; b++) {
                    for (int c = b + 1; c < 5; c++) {
                        int ab = 26 * (text.charAt(offset + a) - 'a') + text.charAt(offset + b) - 'a';
                        int key = ab * 26 + text.charAt(offset + c) - 'a';
                        int i = 0;
                        while (i < count && keys[i] != key) i++;
                        if (i == count) keys[count++] = key;
                    }
                }
            }
            return count;
        }

        // Reserve enough bits for the sum of three penalties. Prefer the fewest
        // edits, then the most plausible thumb movement within that distance.
        private static final int EDIT = 512;
        private static final int FAR = 4 * EDIT;

        void suggest(String key, String[] next, Ranking ranking) {
            int limit = key.length() >= 8 ? 3 : 2;
            boolean noStrongAlternative = ranking.size == 0 || ranking.scores[0] < 45 && ranking.boundary.bestScore < 35;
            int count = signatures(key, 0);
            int typedLetters = letterMask(key, 0, key.length());
            if (++searchId == 0) {
                Arrays.fill(seen, 0);
                searchId++;
            }
            for (int k = 0; k < count; k++) {
                for (int entry = begin[keys[k]]; entry < begin[keys[k] + 1]; entry++) {
                    int row = rows[entry];
                    if (seen[row] == searchId) continue;
                    seen[row] = searchId;
                    if (Integer.bitCount(typedLetters & ~letters[row]) > limit
                            || Integer.bitCount(letters[row] & ~typedLetters) > limit) continue;
                    int length = words.length(row);
                    if (Math.abs(key.length() - length) > limit) continue;
                    int weight = words.weight(row);
                    if (!ranking.accepts(weight - 44 + (next.length == 0 && ranking.context == null ? 0 : 32))) continue;
                    int cost = editCost(key, row, length, limit);
                    int edits = cost / EDIT;
                    if (edits < 2 || edits > limit) continue;
                    int penalty = cost % EDIT;
                    String display = words.display(row);
                    int score = weight - penalty + ranking.contextBonus(display, next);
                    boolean anchored = key.charAt(0) == display.charAt(0)
                            && key.charAt(key.length() - 1) == display.charAt(display.length() - 1);
                    boolean correct = noStrongAlternative && key.length() >= 7 && weight >= 108 && anchored
                            && edits == 2 && penalty <= 128 && !Character.isUpperCase(display.charAt(0));
                    ranking.offer(display, score, correct, false, 28);
                }
            }
        }

        /** Banded optimal string alignment with QWERTY substitutions and repeated-letter gaps. */
        private int editCost(String key, int row, int length, int limit) {
            int[] before = distance[0], previous = distance[1], current = distance[2];
            int offset = words.offsets[row];
            for (int j = 0; j <= length; j++) previous[j] = j * (EDIT + 60);
            for (int i = 1; i <= key.length(); i++) {
                int first = Math.max(1, i - limit), last = Math.min(length, i + limit);
                current[first - 1] = first == 1 ? i * (EDIT + 60) : FAR;
                if (last < length) current[last + 1] = FAR;
                int best = FAR;
                char typed = key.charAt(i - 1);
                int deletion = EDIT + (i > 1 && typed == key.charAt(i - 2) ? 22 : 60);
                for (int j = first; j <= last; j++) {
                    char actual = words.text.charAt(offset + j - 1);
                    int insertion = EDIT + (j > 1 && actual == words.text.charAt(offset + j - 2) ? 22 : 60);
                    int cost = Math.min(previous[j] + deletion, current[j - 1] + insertion);
                    int substitution = typed == actual ? 0 : EDIT + (words.keyboard.near(typed, actual) ? 37 : 83);
                    cost = Math.min(cost, previous[j - 1] + substitution);
                    if (i > 1 && j > 1 && key.charAt(i - 2) == actual
                            && typed == words.text.charAt(offset + j - 2)) {
                        cost = Math.min(cost, before[j - 2] + EDIT + 24);
                    }
                    current[j] = cost;
                    best = Math.min(best, cost);
                }
                if (best >= (limit + 1) * EDIT) return FAR;
                int[] swap = before; before = previous; previous = current; current = swap;
            }
            return previous[length];
        }
    }

    private static final class Geometry {
        final char[] letters;
        final float[] x, y;
        final String keys;
        private final boolean[][] asciiNear = new boolean[26][26];

        Geometry(String[] rows) {
            keys = String.join("", rows);
            letters = keys.toCharArray();
            x = new float[keys.length()];
            y = new float[keys.length()];
            int at = 0;
            for (int r = 0; r < rows.length; r++) {
                for (int c = 0; c < rows[r].length(); c++) {
                    x[at] = c - rows[r].length() * .5f;
                    y[at++] = r;
                }
            }
            for (char a : letters) for (char b : letters) {
                if (a >= 'a' && a <= 'z' && b >= 'a' && b <= 'z')
                    asciiNear[a - 'a'][b - 'a'] = nearOnLayout(a, b);
            }
        }

        boolean near(char a, char b) {
            if (a >= 'a' && a <= 'z' && b >= 'a' && b <= 'z') return asciiNear[a - 'a'][b - 'a'];
            return nearOnLayout(a, b);
        }

        private boolean nearOnLayout(char a, char b) {
            int i = keys.indexOf(a), j = keys.indexOf(b);
            return i >= 0 && j >= 0 && Math.hypot(x[i] - x[j], y[i] - y[j]) <= 1.5;
        }
    }

    private static final class Gesture {
        private final float[] x = new float[128], y = new float[128], length = new float[128];
        private final float[] samples = new float[48];
        private float total;

        boolean trace(String spelling, Geometry keys) {
            int count = 0;
            for (int i = 0; i < spelling.length(); i++) {
                char c = spelling.charAt(i);
                if (c == '\'') continue;
                int key = keys.keys.indexOf(c);
                if (key == -1) return false;
                if (count > 0 && x[count - 1] == keys.x[key] && y[count - 1] == keys.y[key]) continue;
                x[count] = keys.x[key];
                y[count] = keys.y[key];
                if (count != 0) {
                    length[count] = length[count - 1] + (float) Math.hypot(
                            x[count] - x[count - 1], y[count] - y[count - 1]);
                }
                count++;
            }
            if (count < 2) return false;
            total = length[count - 1];
            int to = 1;
            for (int i = 0; i < samples.length; i += 2) {
                float d = total * i / (samples.length - 2);
                while (to < count - 1 && length[to] < d) to++;
                float t = (d - length[to - 1]) / (length[to] - length[to - 1]);
                samples[i] = x[to - 1] + t * (x[to] - x[to - 1]);
                samples[i + 1] = y[to - 1] + t * (y[to] - y[to - 1]);
            }
            return true;
        }

        float distance(Gesture other) {
            float sum = 0;
            for (int i = 0; i < samples.length; i++) {
                float d = samples[i] - other.samples[i];
                sum += d * d;
            }
            return (float) Math.sqrt(2 * sum / samples.length) + .11f * Math.abs(total - other.total);
        }
    }
}
