package org.weboard.ime.data;

import java.util.Locale;

/** Rows in physical left-to-right order, including when the editor is RTL. */
public final class KeyRows {
    private KeyRows() {}

    public static String[] rows(String layout) {
        return switch (layout) {
            case "iw-IL" -> new String[]{"קראטוןםפ", "שדגכעיחלךף", "זסבהנמצתץ"};
            case "el-GR" -> new String[]{";ςερτυθιοπ", "ασδφγηξκλ", "ζχψωβνμ"};
            case "ru-RU" -> new String[]{"йцукенгшщзх", "фывапролджэ", "ячсмитьбю"};
            case "ko-KR" -> new String[]{"ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"};
            case "te-IN" -> new String[]{"అఆఇఈఉఊఋౠఎఏ", "ఐఒఓఔంఃకఖగఘ", "్చఛజఝటఠడఢణ", "తథదధనపఫబభమ", "యరలవళశషసహ"};
            case "mul-qwerty" -> new String[]{"qwertyuiop", "asdfɡhjkl", "zxcvbnm"};
            case "mul-chart" -> new String[]{"pbtdʈɖcɟkɡqɢ", "mɱʙnrɳɽɲŋɴʀʔ", "ɸfθɬsʃʂçxχħh", "βvðɮzʒʐʝɣʁʕɦ", "wʋɹlɻɭɥjʎɰ"};
            default -> new String[]{"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        };
    }

    public static boolean autoCaps(String id) {
        return id.equals("en-US") || id.equals("ru-RU") || id.equals("el-GR");
    }

    public static String shift(String layout, String key) {
        String from = "", to = "";
        switch (layout) {
            case "ko-KR" -> { from = "ㅂㅈㄷㄱㅅㅐㅔ"; to = "ㅃㅉㄸㄲㅆㅒㅖ"; }
            case "mul-qwerty" -> { from = "qwertyuiopasdfɡhjklzxcvbnm"; to = "ɒʍɛʁθʏʊɪɔʋɑʃðɱɣɥɲɬʎʒχçʌβŋɯ"; }
            case "el-GR" -> { from = ";ς"; to = ":΅"; }
        }
        int index = from.indexOf(key);
        return index >= 0 ? to.substring(index, index + 1) : key.toUpperCase(Locale.ROOT);
    }

    public static String alternates(String layout, char value) {
        if (layout.startsWith("mul-")) {
            return switch (value) {
                case 'a' -> "æ ä ɒ ɑ ɒ̈"; case 'e' -> "ə ɘ ɛ e̞ ɚ ᵊ";
                case 'i' -> "ɪ ɪ̈ ɨ"; case 'o' -> "ɔ o̞ ø œ"; case 'u' -> "ʉ ʊ ʊ̈";
                case 'r' -> "ɽ ɹ ɻ ɺ ʁ ʀ ɾ ɿ ˞"; case 's' -> "ʂ ɕ ʃ sʼ ts tʃ";
                case 't' -> "ʈ θ tʼ ts tʃ tɕ t̪θ tɬ"; case 'd' -> "ɖ ɗ ð dz dʒ dʑ";
                case 'n' -> "ŋ ɳ ɲ ⁿ"; case 'h' -> "ɦ ħ ʰ"; case 'p' -> "ɸ pʼ pɸ";
                case 'k' -> "kx kʼ"; case 'l' -> "ɭ ɫ ɬ ʎ ɮ"; case 'ɡ' -> "ɣ ɢ ɠ";
                case 'z' -> "ʒ ʐ ʑ"; case 'b' -> "β ɓ"; case 'w' -> "ʍ ʷ";
                case 'ʔ' -> "ʡ ʢ ˀ"; case 'ə' -> "ɘ ɚ ᵊ"; case 'ʃ' -> "tʃ ɧ ʅ ʆ ᶴ";
                default -> "";
            };
        }
        return switch (value) {
            case 'a' -> "à á â ä æ ã å ā"; case 'c' -> "ç"; case 'e' -> "é è ê ë ē";
            case 'i' -> "í î ï ī ì"; case 'n' -> "ñ"; case 'o' -> "ó ô ö ò œ ø ō õ";
            case 's' -> "ß"; case 'u' -> "ú û ü ù ū"; case 'v' -> "ü";
            case 'е' -> "ё"; case 'ь' -> "ъ"; case 'α' -> "ά"; case 'ε' -> "έ";
            case 'η' -> "ή"; case 'ι' -> "ί ϊ ΐ"; case 'ο' -> "ό"; case 'υ' -> "ύ ϋ ΰ";
            case 'ω' -> "ώ"; case 'σ' -> "ς";
            case 'ק' -> "ָ ֳ ֻ"; case 'ר' -> "ֿ"; case 'ו' -> "וּ וֹ"; case 'פ' -> "ַ ֲ";
            case 'ש' -> "ְ שׂ שׁ"; case 'ד' -> "ּ"; case 'ג' -> "ג׳"; case 'ע' -> "֫";
            case 'י' -> "ײַ"; case 'ח' -> "ח׳ ִ ֹ"; case 'ז' -> "ז׳"; case 'ס' -> "ֶ ֱ";
            case 'צ' -> "צ׳ ֵ"; case 'ת' -> "ת׳"; case 'ץ' -> "ץ׳";
            case 'ఘ' -> "ఙ"; case 'ఝ' -> "ఞ"; case 'ర' -> "ఱ"; case 'క' -> "క్ష క్ర క్క";
            case 'జ' -> "జ్ఞ జ్య"; case 'చ' -> "ౘ"; case 'ం' -> "ఁ"; case 'అ' -> "ఽ";
            default -> "";
        };
    }

    /** Independent Telugu vowels become vowel signs after a consonant. */
    public static String telugu(String raw) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            int vowel = "అఆఇఈఉఊఋౠఎఏఐఒఓఔ".indexOf(c);
            if (vowel >= 0 && i > 0 && raw.charAt(i-1) >= 'క' && raw.charAt(i-1) <= 'హ') {
                if (vowel != 0) out.append(" ాిీుూృౄెేైొోౌ".charAt(vowel));
            } else out.append(c);
        }
        return out.toString();
    }
}
