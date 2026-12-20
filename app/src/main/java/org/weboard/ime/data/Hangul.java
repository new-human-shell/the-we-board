package org.weboard.ime.data;

/** Dubeolsik. Replaying the keys lets Delete undo one stroke, even inside a syllable. */
final class Hangul {
    // Unicode orders precomposed syllables by onset, vowel, and optional coda.
    private static final String ONSETS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String CODAS = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";
    private static final String LATIN = "qwertyuiopasdfghjklzxcvbnmQWERTOP";
    private static final String JAMO =  "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡㅃㅉㄸㄲㅆㅒㅖ";
    private static final String[] COMPOUNDS = {
            "ㅗㅏㅘ", "ㅗㅐㅙ", "ㅗㅣㅚ", "ㅜㅓㅝ", "ㅜㅔㅞ", "ㅜㅣㅟ", "ㅡㅣㅢ",
            "ㄱㅅㄳ", "ㄴㅈㄵ", "ㄴㅎㄶ", "ㄹㄱㄺ", "ㄹㅁㄻ", "ㄹㅂㄼ", "ㄹㅅㄽ",
            "ㄹㅌㄾ", "ㄹㅍㄿ", "ㄹㅎㅀ", "ㅂㅅㅄ"
    };

    private static char merge(char first, char second) {
        for (String triple : COMPOUNDS) {
            if (triple.charAt(0) == first && triple.charAt(1) == second) return triple.charAt(2);
        }
        return 0;
    }

    static String compose(String keys) {
        char[] letters = keys.toCharArray();
        for (int i = 0; i < letters.length; i++) {
            int index = LATIN.indexOf(letters[i]);
            if (index < 0) index = LATIN.indexOf(Character.toLowerCase(letters[i]));
            if (index >= 0) letters[i] = JAMO.charAt(index);
        }
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < letters.length;) {
            char first = letters[i++];
            int onset = ONSETS.indexOf(first);
            if (onset < 0 || i == letters.length || VOWELS.indexOf(letters[i]) < 0) {
                char compound = i < letters.length && VOWELS.indexOf(first) >= 0
                        ? merge(first, letters[i]) : 0;
                result.append(compound == 0 ? first : compound);
                if (compound != 0) i++;
                continue;
            }
            char vowel = letters[i++];
            char compound = i < letters.length ? merge(vowel, letters[i]) : 0;
            if (compound != 0) {
                vowel = compound;
                i++;
            }
            int coda = 0;
            if (isCoda(letters, i)) {
                char last = letters[i++];
                compound = isCoda(letters, i) ? merge(last, letters[i]) : 0;
                if (compound != 0) {
                    last = compound;
                    i++;
                }
                coda = CODAS.indexOf(last);
            }
            result.append((char) (0xac00 + (onset * VOWELS.length() + VOWELS.indexOf(vowel))
                    * CODAS.length() + coda));
        }
        return result.toString();
    }

    // A consonant before the next vowel moves to the onset of the next syllable.
    private static boolean isCoda(char[] letters, int index) {
        return index < letters.length && CODAS.indexOf(letters[index]) > 0
                && (index + 1 == letters.length || VOWELS.indexOf(letters[index + 1]) < 0);
    }
}
