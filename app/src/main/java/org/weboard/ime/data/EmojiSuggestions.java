package org.weboard.ime.data;

import android.content.Context;

import org.weboard.core.Candidate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Optional English emoji alternatives. Loading and lookup run on the suggestion worker. */
public final class EmojiSuggestions {
    private final Context context;
    private volatile Map<String, String> index;

    public EmojiSuggestions(Context context) { this.context = context.getApplicationContext(); }

    public synchronized void warmUp() {
        if (index != null) return;
        Map<String, String> entries = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("typing/emoji-en.tsv"), StandardCharsets.UTF_8))) {
            String row;
            while ((row = reader.readLine()) != null) {
                int tab = row.indexOf('\t');
                if (tab > 0) entries.put(row.substring(0, tab), row.substring(tab + 1));
            }
        } catch (IOException unreadable) {
            entries.clear();
        }
        index = entries;
    }

    public List<Candidate> suggest(String language, String token) {
        if (token == null || token.length() < 2 || token.length() > 64 || language == null
                || !("en".equalsIgnoreCase(language) || language.regionMatches(true, 0, "en-", 0, 3)))
            return Collections.emptyList();
        if (index == null) warmUp();
        String match = index.get(token.toLowerCase(Locale.ROOT));
        if (match == null) return Collections.emptyList();
        String[] fields = match.split("\t");
        List<Candidate> result = new ArrayList<>(2);
        for (int i = 0; i + 1 < fields.length; i += 2) {
            result.add(Candidate.emoji(token, fields[i], fields[i + 1]));
        }
        return result;
    }
}
