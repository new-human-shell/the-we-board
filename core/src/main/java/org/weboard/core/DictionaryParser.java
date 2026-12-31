package org.weboard.core;

import org.weboard.core.SuggestionLanguages.Pairs;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * With the header, rows use one tab between the keyword and the output.
 * Legacy files use the first whitespace to separate a one-word keyword from its output.
 * Escape a literal backslash as \\ and a literal hash as \#.
 * Repeated readings create multiple candidates. In v2, #@ starts an optional
 * list of input>output language pairs, followed by whitespace and the note.
 */
public final class DictionaryParser {
    private static final String HEADER = "# weboard dictionary";
    private static final String LANGUAGE_HEADER = HEADER + " v2";

    private DictionaryParser() { }

    public static ParseResult parse(String source) {
        Objects.requireNonNull(source, "source");
        try {
            return parse(new StringReader(source));
        } catch (IOException impossible) {
            throw new AssertionError("StringReader unexpectedly failed", impossible);
        }
    }

    /** Does not close the supplied reader. Invalid rows are reported, never silently accepted. */
    public static ParseResult parse(Reader source) throws IOException {
        Objects.requireNonNull(source, "source");
        BufferedReader reader = source instanceof BufferedReader
                ? (BufferedReader) source : new BufferedReader(source);
        Map<String, Entry> entries = new LinkedHashMap<>();
        List<Diagnostic> diagnostics = new ArrayList<>();
        String line;
        int lineNumber = 0;
        boolean tabSeparated = false;
        boolean tagged = false;
        while ((line = reader.readLine()) != null) {
            lineNumber++;
            if (lineNumber == 1 && !line.isEmpty() && line.charAt(0) == '\ufeff') {
                line = line.substring(1);
            }
            line = TextFormat.trim(line);
            if (lineNumber == 1) {
                tagged = line.equals(LANGUAGE_HEADER);
                tabSeparated = tagged || line.equals(HEADER);
            }
            if (line.isEmpty() || line.charAt(0) == '#') continue;

            int separator = tabSeparated ? line.indexOf('\t') : firstWhitespace(line);
            if (separator < 0) {
                diagnostics.add(new Diagnostic(lineNumber, tabSeparated
                        ? "Separate the keyword and output with a tab."
                        : "Separate the keyword and output with whitespace."));
                continue;
            }

            String trigger = unescape(TextFormat.trim(line.substring(0, separator)));
            String tail = TextFormat.trim(line.substring(separator));
            int commentAt = findComment(tail);
            String output = unescape(TextFormat.trim(commentAt >= 0 ? tail.substring(0, commentAt) : tail));
            String comment = commentAt >= 0 ? tail.substring(commentAt + 1) : "";
            try {
                Pairs languagePairs = Pairs.NONE;
                if (tagged && comment.startsWith("@")) {
                    int end = firstWhitespace(comment);
                    languagePairs = SuggestionLanguages.parse(comment.substring(1, end < 0 ? comment.length() : end));
                    comment = end < 0 ? "" : comment.substring(end);
                }
                Entry entry = new Entry(trigger, output, TextFormat.trim(comment), languagePairs);
                // First row supplies order and note. Any of the pair's languages can offer it.
                entries.merge(entry.identity(), entry, Entry::withLanguagePairsFrom);
            } catch (IllegalArgumentException invalid) {
                diagnostics.add(new Diagnostic(lineNumber, invalid.getMessage()));
            }
        }
        return new ParseResult(new ArrayList<>(entries.values()), diagnostics);
    }

    /** Writes a lossless, portable text representation, including annotations. */
    public static String export(List<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        StringBuilder text = new StringBuilder();
        boolean tagged = false;
        for (Entry entry : entries) {
            text.append(escape(entry.trigger)).append('\t').append(escape(entry.output));
            if (!entry.languagePairs.equals(SuggestionLanguages.infer(entry.trigger, entry.output))) {
                text.append("\t#@").append(SuggestionLanguages.format(entry.languagePairs));
                if (!entry.comment.isEmpty()) text.append(' ').append(entry.comment);
                tagged = true;
            } else if (!entry.comment.isEmpty()) {
                text.append("\t# ").append(entry.comment);
            }
            text.append('\n');
        }
        return text.insert(0, (tagged ? LANGUAGE_HEADER : HEADER) + "\n").toString();
    }

    private static int firstWhitespace(String line) {
        for (int i = 0; i < line.length(); i++) {
            if (TextFormat.whitespace(line.charAt(i))) return i;
        }
        return -1;
    }

    private static int findComment(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\' && i + 1 < value.length()
                    && (value.charAt(i + 1) == '#' || value.charAt(i + 1) == '\\')) {
                i++;
            } else if (ch == '#' && (i == 0 || TextFormat.whitespace(value.charAt(i - 1)))) {
                return i;
            }
        }
        return -1;
    }

    private static String unescape(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\' && i + 1 < value.length()
                    && (value.charAt(i + 1) == '\\' || value.charAt(i + 1) == '#')) {
                result.append(value.charAt(++i));
            } else {
                result.append(ch);
            }
        }
        return result.toString();
    }

    private static String escape(String value) {
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\\' || ch == '#') result.append('\\');
            result.append(ch);
        }
        return result.toString();
    }
}
