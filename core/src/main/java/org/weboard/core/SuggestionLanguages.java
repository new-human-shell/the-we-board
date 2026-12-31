package org.weboard.core;

import java.util.Locale;
import java.util.StringJoiner;

/** Language pairs carried by dictionary entries and controlled by the settings grid. */
public final class SuggestionLanguages {
    // Append only. The original 7-column layout, including the book shortcut, is on disk.
    public enum Input {
        ENGLISH, PINYIN, ROMAJI, SUMERIAN, EGYPTIAN, PROTO_SINAITIC, PALEO_HEBREW, BOOK_SUMERIAN, KOREAN
    }

    public enum Output {
        CUNEIFORM, EGYPTIAN, PROTO_SINAITIC, PALEO_HEBREW, HANZI, KANJI, OTHER, HANGUL
    }

    /** 8 x 8 visible cells plus book readings no longer fit in one long. */
    public record Pairs(long legacy, long extra) {
        public static final Pairs NONE = new Pairs(0, 0);

        public boolean empty() { return (legacy | extra) == 0; }
        public boolean intersects(Pairs other) {
            return ((legacy & other.legacy) | (extra & other.extra)) != 0;
        }
        public boolean contains(Pairs other) {
            return ((other.legacy & ~legacy) | (other.extra & ~extra)) == 0;
        }
        public Pairs or(Pairs other) {
            return new Pairs(legacy | other.legacy, extra | other.extra);
        }
        public Pairs minus(Pairs other) {
            return new Pairs(legacy & ~other.legacy, extra & ~other.extra);
        }
    }

    private static final Input[] INPUTS = Input.values();
    private static final Output[] OUTPUTS = Output.values();
    private static final Pairs[][] CELLS = buildCells();
    private static final Pairs ALL_PAIRS = supportedPairs();
    public static final Pairs OTHER_CUNEIFORM_READINGS = column(Output.CUNEIFORM)
            .minus(pair(Input.ENGLISH, Output.CUNEIFORM))
            .minus(pair(Input.BOOK_SUMERIAN, Output.CUNEIFORM));

    private SuggestionLanguages() { }

    // Keep existing bits in place. Reserve the second word for additional rows and columns.
    private static Pairs[][] buildCells() {
        Pairs[][] cells = new Pairs[INPUTS.length][OUTPUTS.length];
        for (Input input : INPUTS) {
            for (Output output : OUTPUTS) {
                int i = input.ordinal(), j = output.ordinal();
                if (input == Input.BOOK_SUMERIAN && output != Output.CUNEIFORM) continue;
                if (i < 8 && j < 7) cells[i][j] = new Pairs(1L << (i * 7 + j), 0);
                else {
                    // 0–7 for Hangul on existing inputs, 8–15 for Korean as input.
                    int bit = i < 8 ? i : 8 + (i - 8) * 8 + j;
                    if (bit >= Long.SIZE || j >= 8) throw new IllegalStateException("Extend the pair layout");
                    cells[i][j] = new Pairs(0, 1L << bit);
                }
            }
        }
        return cells;
    }

    public static Pairs pair(Input input, Output output) {
        Pairs pair = CELLS[input.ordinal()][output.ordinal()];
        if (pair == null) throw new IllegalArgumentException("Unsupported input and output language pair.");
        return pair;
    }

    public static Pairs row(Input input) {
        Pairs row = Pairs.NONE;
        for (Pairs pair : CELLS[input.ordinal()]) if (pair != null) row = row.or(pair);
        return row;
    }

    public static Pairs column(Output output) {
        Pairs column = Pairs.NONE;
        for (Pairs[] row : CELLS) if (row[output.ordinal()] != null) column = column.or(row[output.ordinal()]);
        return column;
    }

    private static Pairs supportedPairs() {
        Pairs pairs = Pairs.NONE;
        for (Input input : INPUTS) pairs = pairs.or(row(input));
        return pairs;
    }

    static boolean offers(Pairs pairs, Pairs disabled) {
        return pairs.empty() || !disabled.contains(pairs);
    }

    static Pairs infer(String trigger, String output) {
        for (int i = 0; i < trigger.length(); i++) {
            if (trigger.charAt(i) > 0x7f) return Pairs.NONE;
        }
        boolean nonAscii = false;
        boolean han = false;
        for (int i = 0; i < output.length();) {
            int cp = output.codePointAt(i);
            nonAscii |= cp > 0x7f;
            if ((cp >= 0x12000 && cp <= 0x1254f) || (cp >= 0x10380 && cp <= 0x1039f)) {
                return pair(Input.ENGLISH, Output.CUNEIFORM);
            }
            if (cp >= 0x13000 && cp <= 0x143ff) return pair(Input.ENGLISH, Output.EGYPTIAN);
            if (cp >= 0x10900 && cp <= 0x1091f) return pair(Input.ENGLISH, Output.PALEO_HEBREW);
            switch (Character.UnicodeScript.of(cp)) {
                case HAN:
                    han = true;
                    break;
                case HANGUL:
                    return pair(Input.ENGLISH, Output.HANGUL);
                case HIRAGANA:
                case KATAKANA:
                    return pair(Input.ENGLISH, Output.KANJI);
                default:
                    break;
            }
            i += Character.charCount(cp);
        }
        if (han) return pair(Input.ENGLISH, Output.HANZI).or(pair(Input.ENGLISH, Output.KANJI));
        return nonAscii ? pair(Input.ENGLISH, Output.OTHER) : Pairs.NONE;
    }

    static void validate(Pairs pairs, Pairs inferred) {
        if (!ALL_PAIRS.contains(pairs)) {
            throw new IllegalArgumentException("Unsupported input and output language pair.");
        }
        if (inferred.empty()) {
            throw new IllegalArgumentException("Language pairs require an ASCII trigger and non-ASCII output.");
        }
    }

    static String format(Pairs pairs) {
        StringJoiner result = new StringJoiner(",");
        for (Input input : INPUTS) {
            for (Output output : OUTPUTS) {
                Pairs cell = CELLS[input.ordinal()][output.ordinal()];
                if (cell != null && pairs.intersects(cell)) {
                    result.add(input.name().toLowerCase(Locale.ROOT) + ">" + output.name().toLowerCase(Locale.ROOT));
                }
            }
        }
        return result.toString();
    }

    static Pairs parse(String text) {
        Pairs pairs = Pairs.NONE;
        for (String value : text.toUpperCase(Locale.ROOT).split(",", -1)) {
            String[] parts = value.split(">", -1);
            try {
                if (parts.length == 2) {
                    pairs = pairs.or(pair(Input.valueOf(parts[0]), Output.valueOf(parts[1])));
                    continue;
                }
            } catch (IllegalArgumentException ignored) { }
            throw new IllegalArgumentException("Unknown suggestion language pair: " + value);
        }
        return pairs;
    }
}
