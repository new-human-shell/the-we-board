package org.weboard.ime.data;

import android.content.Context;

import org.weboard.core.Candidate;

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
        if (query.length() > 30 || query.isEmpty() && (previousWord == null || previousWord.isEmpty())
                || !load(language)) return Collections.emptyList();
        String[] next = words.after(previousWord);
        Ranking ranking = new Ranking(query, false);
        if (query.isEmpty()) {
            for (int i = 0; i < next.length; i++) ranking.offer(next[i], next.length - i, false);
            return ranking.finish();
        }
        String key = fold(query);
        int start = words.lowerBound(key);
        boolean known = words.matches(start, key);
        if (known) {
            // Supply a missing tonos or an initial capital, keeping the literal available.
            String display = words.display(start++);
            ranking.offer(display, 300, language.equals("el-GR") || key.length() == 1);
        }
        for (int i = start; words.hasPrefix(i, key); i++) {
            int score = words.weight(i) - 9 * (words.length(i) - key.length());
            if (ranking.accepts(score)) ranking.offer(words.display(i), score, false);
        }
        for (int i = 0; i < next.length; i++) {
            String prediction = fold(next[i]);
            if (prediction.startsWith(key) && !prediction.equals(key)) {
                ranking.offer(next[i], 245 - i * 10, false);
            }
        }
        if (!language.equals("te-IN") && key.length() >= 2 && key.length() <= 22) {
            corrections(key, !known, ranking);
        }
        return ranking.finish();
    }

    /**
     * Give two of the initial three cells to normal typing. Preserve the order of
     * each source and every mapping (including its font, note and usage tracking).
     * An exact mapping protects its spelling from accidental replacement on Space.
     */
    public static List<Candidate> combine(List<Candidate> words, List<Candidate> mappings) {
        if (mappings.isEmpty()) return words;
        if (words.isEmpty()) return mappings;
        List<Candidate> unique = new ArrayList<>(words.size());
        words: for (Candidate word : words) {
            for (Candidate mapping : mappings) {
                if (mapping.output.equals(word.output)) continue words;
            }
            unique.add(word);
        }
        if (unique.isEmpty()) return mappings;
        List<Candidate> result = new ArrayList<>(mappings.size() + unique.size());
        int count = Math.min(2, unique.size());
        if (mappings.get(0).exact) result.add(mappings.get(0));
        result.addAll(unique.subList(0, count));
        if (!mappings.get(0).exact) result.add(mappings.get(0));
        result.addAll(mappings.subList(1, mappings.size()));
        result.addAll(unique.subList(count, unique.size()));
        return Collections.unmodifiableList(result);
    }

    /** Trail contains the letter keys crossed in order, including keys between turns. */
    public List<Candidate> glide(String language, String trail) {
        if (trail.length() < 2 || trail.length() > 128 || language.equals("te-IN") || !load(language)) {
            return Collections.emptyList();
        }
        String key = fold(trail);
        Ranking ranking = new Ranking(trail, true);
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
            return true;
        } catch (IOException unavailable) {
            return false; // Missing language data must not prevent literal typing.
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
    private void corrections(String key, boolean unknown, Ranking result) {
        boolean auto = unknown && key.length() >= 3;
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
                correction(left + "'" + right, contraction ? -60 : 0, contraction || !english && unknown, result);
            }
            if (key.length() < 3) continue;
            if (i < key.length()) {
                char typed = key.charAt(i);
                String rest = right.substring(1);
                boolean doubled = i > 0 && key.charAt(i - 1) == typed;
                correction(left + rest, doubled ? 22 : 75, auto && (doubled || key.length() >= 5), result);
                if (!rest.isEmpty() && typed != rest.charAt(0)) {
                    correction(left + rest.charAt(0) + typed + rest.substring(1), 24, auto, result);
                }
                for (char c : words.keyboard.letters) {
                    if (typed == c) continue;
                    boolean close = words.keyboard.near(typed, c);
                    correction(left + c + rest, close ? 54 : 96, close && auto, result);
                }
            }
            if (key.length() >= 4) {
                for (char c : words.keyboard.letters) {
                    boolean doubled = i > 0 && key.charAt(i - 1) == c;
                    correction(left + c + right, doubled ? 15 : 64, auto && i < key.length(), result);
                }
            }
        }
    }

    private void correction(String key, int cost, boolean auto, Ranking ranking) {
        int index = words.lowerBound(key);
        if (!words.matches(index, key)) return;
        int score = words.weight(index) - cost;
        if (ranking.accepts(score)) ranking.offer(words.display(index), score, auto && score >= 65);
    }

    /** Fixed-size shortlist shared by completion, edits, prediction and glide. */
    private static final class Ranking {
        private final String query;
        private final boolean initial, upper, gesture;
        private final String[] results = new String[6];
        private final int[] scores = new int[results.length];
        private int size;
        private boolean auto;

        Ranking(String query, boolean gesture) {
            this.query = query;
            this.gesture = gesture;
            initial = !query.isEmpty() && Character.isUpperCase(query.charAt(0));
            upper = initial && query.length() > 1 && query.equals(query.toUpperCase(Locale.ROOT));
        }

        boolean accepts(int score) {
            return size < results.length || score > scores[size - 1];
        }

        void offer(String text, int score, boolean correct) {
            if (upper) text = text.toUpperCase(Locale.ROOT);
            else if (initial) text = Character.toUpperCase(text.charAt(0)) + text.substring(1);
            if (!gesture && text.equals(query)) return;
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
            if (slot == 0) auto = correct;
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
            boolean confident = auto && !upper && plainWord()
                    && (size == 1 || scores[0] - scores[1] >= 10);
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
        }

        int lowerBound(String key) {
            int low = 0, high = offsets.length;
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

        private int end(int index) { return text.indexOf('\t', offsets[index]); }
        int length(int index) { return end(index) - offsets[index]; }
        char last(int index) { return text.charAt(end(index) - 1); }
        String key(int index) { return text.substring(offsets[index], end(index)); }

        int weight(int index) {
            int value = 0;
            for (int j = end(index) + 1; text.charAt(j) >= '0'; j++) value = 10 * value + text.charAt(j) - '0';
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

    private static final class Geometry {
        final char[] letters;
        final float[] x, y;
        final String keys;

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
        }

        boolean near(char a, char b) {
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
