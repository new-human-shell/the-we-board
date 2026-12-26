package org.weboard.ime;

/** Separators for a phrase inserted at a caret. Existing text is never rewritten. */
final class DictationSpacing {
    private DictationSpacing() {}

    static String atCursor(CharSequence before, String words, CharSequence after) {
        if (words.isEmpty()) return words;
        int left = before == null || before.length() == 0 ? -1
                : Character.codePointBefore(before, before.length());
        int right = after == null || after.length() == 0 ? -1 : Character.codePointAt(after, 0);
        if (spacedWord(left) && spacedWord(right)) return words; // The caret splits a word.
        boolean leading = needsSpace(left, words.codePointAt(0));
        boolean trailing = needsSpace(words.codePointBefore(words.length()), right);
        return (leading ? " " : "") + words + (trailing ? " " : "");
    }

    private static boolean needsSpace(int left, int right) {
        return spacedWord(right) && (spacedWord(left) || ".,;:!?)]}…؟".indexOf(left) >= 0);
    }

    private static boolean spacedWord(int cp) {
        if (cp < 0) return false;
        if (cp >= '0' && cp <= '9') return true;
        if (!Character.isLetterOrDigit(cp)) return false;
        return switch (Character.UnicodeScript.of(cp)) {
            case LATIN, CYRILLIC, GREEK, ARMENIAN, GEORGIAN, HEBREW, ARABIC,
                    DEVANAGARI, BENGALI, GURMUKHI, GUJARATI, ORIYA, TAMIL, TELUGU,
                    KANNADA, MALAYALAM, SINHALA, ETHIOPIC, HANGUL -> true;
            default -> false;
        };
    }
}
