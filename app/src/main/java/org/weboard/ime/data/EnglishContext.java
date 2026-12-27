package org.weboard.ime.data;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** Offline conditional word frequencies. Like TypingModel, use on the dictionary worker. */
final class EnglishContext {
    private static final String ASSET = "typing/english-context.tsv";
    private static final Predictions NONE = new Predictions(new String[0], new int[0]);
    private static final EnglishContext EMPTY = new EnglishContext(new byte[0]);
    private final byte[] table;
    private final int[] offsets;
    private int cachedRow = -1;
    private Predictions cached = NONE;

    static EnglishContext load(TypingModel.Assets assets) {
        try (InputStream input = assets.open(ASSET)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] block = new byte[16384];
            int count;
            while ((count = input.read(block)) != -1) {
                if (out.size() + count > 5 * 1024 * 1024) return EMPTY;
                out.write(block, 0, count);
            }
            return new EnglishContext(out.toByteArray());
        } catch (IOException unavailable) {
            return EMPTY;
        }
    }

    private EnglishContext(byte[] table) {
        this.table = table;
        int rows = table.length == 0 ? 0 : 1;
        for (int i = 0; i < table.length - 1; i++) {
            if (table[i] == '\n') rows++;
        }
        offsets = new int[rows];
        int row = 1;
        for (int i = 0; i < table.length - 1; i++) {
            if (table[i] == '\n') offsets[row++] = i + 1;
        }
    }

    Predictions after(String older, String previous) {
        String last = fold(previous);
        if (last.isEmpty() || offsets.length == 0) return NONE;
        String first = fold(older);
        int row = first.isEmpty() ? -1 : find(first + " " + last);
        if (row < 0) row = find(last);
        if (row < 0) return NONE;
        if (row != cachedRow) {
            cached = parse(row);
            cachedRow = row;
        }
        return cached;
    }

    private static String fold(String word) {
        if (word == null || word.isEmpty() || word.length() > 30) return "";
        String key = word.replace('’', '\'').toLowerCase(Locale.ROOT);
        for (int i = 0; i < key.length(); i++) {
            char letter = key.charAt(i);
            if ((letter < 'a' || letter > 'z') && letter != '\'') return "";
        }
        return key;
    }

    private int find(String key) {
        int lo = 0, hi = offsets.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int cmp = compare(offsets[mid], key);
            if (cmp < 0) lo = mid + 1;
            else if (cmp > 0) hi = mid - 1;
            else return mid;
        }
        return -1;
    }

    // Binary search the ASCII context column in place, without allocating one object per corpus row.
    private int compare(int offset, String key) {
        for (int i = 0; i < key.length(); i++) {
            if (offset == table.length || table[offset] == '\t') return -1;
            int diff = (table[offset++] & 255) - key.charAt(i);
            if (diff != 0) return diff;
        }
        return offset < table.length && table[offset] == '\t' ? 0 : 1;
    }

    private Predictions parse(int row) {
        int start = offsets[row];
        int end = row + 1 < offsets.length ? offsets[row + 1] - 1 : table.length;
        if (end > start && table[end - 1] == '\n') end--;
        while (start < end && table[start] != '\t') start++;
        if (++start >= end) return NONE;
        String[] entries = new String(table, start, end - start, StandardCharsets.US_ASCII).split(" ");
        String[] words = new String[entries.length];
        int[] strengths = new int[entries.length];
        int count = 0;
        for (String entry : entries) {
            int divider = entry.lastIndexOf(':');
            if (divider < 1) continue;
            try {
                int strength = Integer.parseInt(entry.substring(divider + 1));
                if (strength < 1 || strength > 32) continue;
                words[count] = entry.substring(0, divider);
                strengths[count++] = strength;
            } catch (NumberFormatException malformed) {
                // Skip a malformed entry without losing the remaining predictions.
            }
        }
        return new Predictions(Arrays.copyOf(words, count), Arrays.copyOf(strengths, count));
    }

    static final class Predictions {
        private final String[] words;
        private final int[] strengths;

        private Predictions(String[] words, int[] strengths) {
            this.words = words;
            this.strengths = strengths;
        }

        int size() { return words.length; }
        String word(int index) { return words[index]; }
        int strength(int index) { return strengths[index]; }

        int bonus(String candidate) {
            for (int i = 0; i < words.length; i++) {
                if (words[i].equalsIgnoreCase(candidate)) return strengths[i];
            }
            return 0;
        }
    }
}
