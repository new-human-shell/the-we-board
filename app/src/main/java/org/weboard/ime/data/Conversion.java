package org.weboard.ime.data;

import android.content.Context;
import android.util.Log;

import org.weboard.core.Candidate;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A composition keeps the exact keystrokes, even after several keys have become
 * one syllable. Only preedit runs on the UI thread. Lookup owns one language's
 * sorted table on the dictionary worker, independent of We Board's custom words.
 */
public final class Conversion {
    private String language;
    private Table table;

    public static boolean supports(String tag) {
        return "ko-KR".equals(tag) || "ja-JP".equals(tag) || "zh-CN".equals(tag)
                || "zh-HK".equals(tag) || "zh-TW".equals(tag);
    }

    public static String preedit(String tag, String raw) {
        if ("ko-KR".equals(tag)) return Hangul.compose(raw);
        if ("ja-JP".equals(tag)) return Kana.compose(raw);
        return raw;
    }

    public List<Candidate> lookup(Context context, String tag, String raw) {
        if (raw.isEmpty() || !supports(tag) || "ko-KR".equals(tag)) return Collections.emptyList();
        if (!tag.equals(language)) {
            try (InputStream input = context.getAssets().open("conversion/" + tag + ".tsv")) {
                table = new Table(input);
                language = tag;
            } catch (IOException e) {
                Log.w("We Board", "Unable to load " + tag, e);
                return Collections.emptyList();
            }
        }
        return table.convert(tag, raw);
    }

    static final class Table {
        private final String data;
        private final int first;

        Table(InputStream input) throws IOException {
            // No object per word. Search directly in the sorted tab-separated text.
            InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8);
            StringBuilder text = new StringBuilder();
            char[] buffer = new char[8192];
            for (int n; (n = reader.read(buffer)) != -1;) text.append(buffer, 0, n);
            data = text.toString();
            first = data.indexOf('\n') + 1;
        }

        private int lowerBound(String key) {
            int low = first;
            int high = data.length();
            while (low < high) {
                int line = data.lastIndexOf('\n', (low + high) / 2 - 1) + 1;
                int i = 0;
                while (i < key.length() && data.charAt(line + i) == key.charAt(i)) i++;
                if (i < key.length() && data.charAt(line + i) < key.charAt(i)) {
                    low = data.indexOf('\n', line) + 1;
                } else {
                    high = line;
                }
            }
            return low;
        }

        private String[] row(int line) {
            return data.substring(line, data.indexOf('\n', line)).split("\t");
        }

        List<Candidate> convert(String tag, String raw) {
            boolean japanese = "ja-JP".equals(tag);
            String reading = japanese ? Kana.compose(raw) : raw.toLowerCase(Locale.ROOT).replace('ü', 'v');
            Map<String, Candidate> choices = new LinkedHashMap<>();
            int line = lowerBound(reading);
            if (data.startsWith(reading + "\t", line)) {
                String[] fields = row(line);
                for (int i = 2; i < fields.length; i++) {
                    choices.put(fields[i], new Candidate(raw, fields[i], "", true));
                }
            }
            if (japanese) {
                choices.putIfAbsent(reading, new Candidate(raw, reading, "", true));
                String katakana = Kana.katakana(reading);
                choices.putIfAbsent(katakana, new Candidate(raw, katakana, "", true));
            }
            if (reading.length() <= 64) {
                String phrase = segment(reading, japanese);
                if (phrase != null) choices.putIfAbsent(phrase, new Candidate(raw, phrase, "", true));
            }
            // Prefixes are suggestions only. Never auto-commit a partial reading.
            if (choices.size() < 8) complete(reading, line, choices);
            return Collections.unmodifiableList(new ArrayList<>(choices.values()));
        }

        private void complete(String reading, int start, Map<String, Candidate> choices) {
            List<String[]> completions = new ArrayList<>();
            for (int line = start; data.startsWith(reading, line); line = data.indexOf('\n', line) + 1) {
                int end = line + reading.length();
                if (Character.isDigit(data.charAt(end)) || data.charAt(end) == '\t') continue;
                completions.add(row(line));
                if (completions.size() == 256) break;
            }
            completions.sort((a, b) -> Integer.compare(Integer.parseInt(a[1]), Integer.parseInt(b[1])));
            for (String[] fields : completions) {
                choices.putIfAbsent(fields[2], new Candidate(fields[0], fields[2], "", false));
                if (choices.size() >= 8) break;
            }
        }

        /** Find the lowest combined word cost across a run of syllables. */
        private String segment(String reading, boolean japanese) {
            int end = reading.length();
            int[] cost = new int[end + 1];
            Arrays.fill(cost, Integer.MAX_VALUE);
            cost[0] = 0;
            String[] best = new String[end + 1];
            best[0] = "";
            for (int i = 0; i < end; i++) {
                if (best[i] == null) continue;
                if (reading.charAt(i) == '\'') {
                    cost[i + 1] = cost[i];
                    best[i + 1] = best[i];
                    continue;
                }
                if (japanese && cost[i] + 2600 < cost[i + 1]) {
                    // Hiragana particles and endings can sit between kanji.
                    cost[i + 1] = cost[i] + 2600;
                    best[i + 1] = best[i] + reading.charAt(i);
                }
                for (int j = i + 1; j <= end; j++) {
                    String key = reading.substring(i, j);
                    int line = lowerBound(key);
                    if (!data.startsWith(key, line)) break;
                    if (data.charAt(line + key.length()) != '\t') continue;
                    String[] fields = row(line);
                    int next = cost[i] + Integer.parseInt(fields[1]);
                    if (next < cost[j]) {
                        cost[j] = next;
                        best[j] = best[i] + fields[2];
                    }
                }
            }
            return "".equals(best[end]) ? null : best[end];
        }
    }
}
