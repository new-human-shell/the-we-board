package org.weboard.ime.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * A replaceable layer above manual keyboard preferences. Treat the local
 * document as untrusted. Unknown or invalid fields reject the entire edit.
 * No access to the input connection, dictionary, clipboard or typing history.
 */
public final class KeyboardTools {
    public static final String KEY = "keyboard_tools_v1";
    private KeyboardTools() {}

    public static boolean save(Context context, String raw) {
        final Map<String, Object> active;
        try { active = decode(raw); }
        catch (JSONException | IllegalArgumentException invalid) { return false; }
        SharedPreferences prefs = new ImePreferences(context).shared();
        String next = active.isEmpty() ? null : raw;
        String current = prefs.getString(KEY, null);
        if (java.util.Objects.equals(next, current)) return true;
        return prefs.edit().putString(KEY, next).commit();
    }

    static Map<String, Object> load(SharedPreferences prefs) {
        String raw = prefs.getString(KEY, null);
        if (raw != null) {
            try { return decode(raw); }
            catch (JSONException | IllegalArgumentException ignored) { /* use manual settings */ }
        }
        return Collections.emptyMap();
    }

    private static int integer(Object value, int min, int max) {
        if (value instanceof Number n && n.doubleValue() == n.intValue()
                && n.intValue() >= min && n.intValue() <= max) return n.intValue();
        throw new IllegalArgumentException();
    }

    private static String choice(Object value, String... choices) {
        for (String choice : choices) if (choice.equals(value)) return choice;
        throw new IllegalArgumentException();
    }

    private static String symbols(Object value) {
        if (!(value instanceof String text) || text.isEmpty()
                || text.codePointCount(0, text.length()) > 10) throw new IllegalArgumentException();
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 0x115f || cp == 0x1160 || cp == 0x3164 || cp == 0xffa0 || cp == 0x2800)
                throw new IllegalArgumentException();
            switch (Character.getType(cp)) {
                case Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
                     Character.MODIFIER_LETTER, Character.OTHER_LETTER, Character.DECIMAL_DIGIT_NUMBER,
                     Character.LETTER_NUMBER, Character.OTHER_NUMBER, Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL,
                     Character.MODIFIER_SYMBOL, Character.OTHER_SYMBOL, Character.CONNECTOR_PUNCTUATION,
                     Character.DASH_PUNCTUATION, Character.START_PUNCTUATION, Character.END_PUNCTUATION,
                     Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
                     Character.OTHER_PUNCTUATION -> { }
                default -> throw new IllegalArgumentException();
            }
        }
        return text;
    }

    static Map<String, Object> decode(String raw) throws JSONException {
        if (raw == null || raw.length() > 4096) throw new IllegalArgumentException();
        JSONObject doc = new JSONObject(raw);
        Map<String, Object> out = new HashMap<>();
        Iterator<String> keys = doc.keys();
        while (keys.hasNext()) {
            String name = keys.next();
            Object value = doc.get(name);
            switch (name) {
                case "symbols" -> out.put("tool_symbols", symbols(value));
                case "accent" -> {
                    if (!(value instanceof String color) || !color.matches("#[0-9A-Fa-f]{6}"))
                        throw new IllegalArgumentException();
                    out.put("tool_accent", color);
                }
                case "keyHeight" -> out.put(ImePreferences.KEY_HEIGHT, integer(value, 40, 68));
                case "cornerRadius" -> out.put("tool_radius", integer(value, 0, 22));
                case "fontPercent" -> out.put("font_size", integer(value, 80, 140));
                case "holdMs" -> out.put(ImePreferences.LONG_PRESS_DELAY,
                        integer(value, ImePreferences.MIN_LONG_PRESS_DELAY, ImePreferences.MAX_LONG_PRESS_DELAY));
                case "candidateCount" -> out.put("strip_count", integer(value, 3, 6));
                case "candidateSize" -> out.put("candidate_size", integer(value, 18, 36));
                case "theme" -> out.put(ImePreferences.THEME, choice(value, "system", "slate", "dark", "light"));
                case "fontFamily" -> out.put("font_family", choice(value, "sans-serif", "sans-serif-medium", "serif", "monospace"));
                default -> {
                    if (!(value instanceof Boolean)) throw new IllegalArgumentException();
                    String key = switch (name) {
                        case "numberRow" -> ImePreferences.NUMBER_ROW;
                        case "keyBorders" -> "key_borders";
                        case "symbolHints" -> ImePreferences.SYMBOL_HINTS;
                        case "keyPreview" -> ImePreferences.KEY_PREVIEW;
                        case "autoCorrect" -> "auto_correct";
                        case "autoCapitalize" -> "auto_caps";
                        case "glideTyping" -> "glide_typing";
                        case "doubleSpacePeriod" -> ImePreferences.DOUBLE_SPACE_PERIOD;
                        default -> throw new IllegalArgumentException();
                    };
                    out.put(key, value);
                }
            }
        }
        return Collections.unmodifiableMap(out);
    }
}
