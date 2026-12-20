package org.weboard.ime.data;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Common Hepburn and keyboard spellings. Incomplete consonants stay editable. */
final class Kana {
    private static final String VOWELS = "aiueo";
    private static final Map<String, String> KANA = new HashMap<>();
    private static int longest;

    static {
        row("", "あいうえお");
        row("k", "かきくけこ");
        row("s", "さしすせそ");
        row("t", "たちつてと");
        row("n", "なにぬねの");
        row("h", "はひふへほ");
        row("m", "まみむめも");
        row("y", "やいゆえよ");
        row("r", "らりるれろ");
        row("w", "わ---を");
        row("g", "がぎぐげご");
        row("z", "ざじずぜぞ");
        row("d", "だぢづでど");
        row("b", "ばびぶべぼ");
        row("p", "ぱぴぷぺぽ");
        row("x", "ぁぃぅぇぉ");
        row("l", "ぁぃぅぇぉ");
        for (String consonant : "k s t n h m r g z d b p".split(" ")) {
            glide(consonant + "y", KANA.get(consonant + "i"), "ゃぃゅぇょ");
        }
        glide("sh", "し", "ゃ-ゅぇょ");
        glide("ch", "ち", "ゃ-ゅぇょ");
        glide("j", "じ", "ゃ-ゅぇょ");
        glide("jy", "じ", "ゃぃゅぇょ");
        glide("f", "ふ", "ぁぃ-ぇぉ");
        glide("v", "ゔ", "ぁぃ-ぇぉ");
        glide("ts", "つ", "ぁぃ-ぇぉ");
        glide("w", "う", "-ぃ-ぇ-");
        glide("th", "て", "ゃぃゅぇょ");
        glide("dh", "で", "ゃぃゅぇょ");
        add("し", "shi");
        add("ち", "chi");
        add("つ", "tsu");
        add("じ", "ji");
        add("ふ", "fu");
        add("ゔ", "vu");
        add("っ", "xtu", "ltu", "xtsu", "ltsu");
        add("ゃ", "xya", "lya");
        add("ゅ", "xyu", "lyu");
        add("ょ", "xyo", "lyo");
        add("ゎ", "xwa", "lwa");
        add("ー", "-");
    }

    private static void row(String initial, String syllables) {
        glide(initial, "", syllables);
    }

    private static void glide(String initial, String base, String endings) {
        for (int i = 0; i < VOWELS.length(); i++) {
            if (endings.charAt(i) != '-') add(base + endings.charAt(i), initial + VOWELS.charAt(i));
        }
    }

    private static void add(String kana, String... spellings) {
        for (String spelling : spellings) {
            KANA.put(spelling, kana);
            longest = Math.max(longest, spelling.length());
        }
    }

    static String compose(String keys) {
        String raw = keys.toLowerCase(Locale.ROOT);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < raw.length();) {
            char c = raw.charAt(i);
            char next = i + 1 < raw.length() ? raw.charAt(i + 1) : 0;
            if (c == 'n' && VOWELS.indexOf(next) < 0 && next != 'y') {
                // "nn" ends a syllable, but "nna" has the second n opening な.
                result.append('ん');
                i++;
                if (next == '\'' || next == 'n' && (i + 1 == raw.length()
                        || "aiueoy".indexOf(raw.charAt(i + 1)) < 0)) i++;
            } else if ((c == next && "bcdfghjklmpqrstvwxyz".indexOf(c) >= 0)
                    || (c == 't' && raw.startsWith("ch", i + 1))) {
                result.append('っ');
                i++;
            } else {
                int end = Math.min(i + longest, raw.length());
                while (end > i && !KANA.containsKey(raw.substring(i, end))) end--;
                if (end == i) result.append(raw.charAt(i++));
                else {
                    result.append(KANA.get(raw.substring(i, end)));
                    i = end;
                }
            }
        }
        return result.toString();
    }

    static String katakana(String hiragana) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < hiragana.length(); i++) {
            char c = hiragana.charAt(i);
            result.append(c >= 'ぁ' && c <= 'ゖ' ? (char) (c + 'ァ' - 'ぁ') : c);
        }
        return result.toString();
    }
}
