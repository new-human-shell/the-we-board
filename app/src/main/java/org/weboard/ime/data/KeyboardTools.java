package org.weboard.ime.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.List;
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
        if (!java.util.Objects.equals(next, current) && !prefs.edit().putString(KEY, next).commit()) {
            prefs.edit().putString(KEY, current).commit();
            return false;
        }
        return java.util.Objects.equals(next, prefs.getString(KEY, null));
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

    public record Shortcut(String label, String text, int width, String color, String background) {}

    private static String visible(Object value, int max) {
        if (!(value instanceof String s) || s.isEmpty() || s.codePointCount(0, s.length()) > max)
            throw new IllegalArgumentException();
        boolean ink = false;
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            int kind = Character.getType(cp);
            if (kind == Character.CONTROL || kind == Character.SURROGATE ||
                    kind == Character.LINE_SEPARATOR || kind == Character.PARAGRAPH_SEPARATOR ||
                    cp == 0x061c || cp == 0x200e || cp == 0x200f ||
                    (cp >= 0x202a && cp <= 0x202e) || (cp >= 0x2066 && cp <= 0x2069))
                throw new IllegalArgumentException();
            if (kind != Character.FORMAT && !Character.isSpaceChar(cp)) ink = true;
        }
        if (!ink) throw new IllegalArgumentException();
        return s;
    }

    private static String hex(Object value) {
        if (value instanceof String s && s.matches("#[0-9A-Fa-f]{6}")) return s;
        throw new IllegalArgumentException();
    }

    private static JSONArray array(Object value, int max) {
        if (value instanceof JSONArray a && a.length() >= 1 && a.length() <= max) return a;
        throw new IllegalArgumentException();
    }

    private static List<List<Shortcut>> shortcuts(Object value) throws JSONException {
        JSONArray rows = array(value, 3);
        List<List<Shortcut>> result = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONArray row = array(rows.get(i), 10);
            List<Shortcut> keys = new ArrayList<>();
            for (int j = 0; j < row.length(); j++) {
                Object key = row.get(j);
                if (key instanceof String s) {
                    keys.add(new Shortcut(visible(s, 12), s, 1, null, null));
                    continue;
                }
                if (!(key instanceof JSONObject k)) throw new IllegalArgumentException();
                for (Iterator<String> it = k.keys(); it.hasNext();)
                    choice(it.next(), "label", "text", "width", "color", "background");
                keys.add(new Shortcut(visible(k.get("label"), 12), visible(k.get("text"), 100),
                        k.has("width") ? integer(k.get("width"), 1, 3) : 1,
                        k.has("color") ? hex(k.get("color")) : null,
                        k.has("background") ? hex(k.get("background")) : null));
            }
            result.add(Collections.unmodifiableList(keys));
        }
        return Collections.unmodifiableList(result);
    }

    private static JSONArray styles(Object value) throws JSONException {
        JSONArray styles = array(value, 24);
        for (int i = 0; i < styles.length(); i++) {
            JSONObject u = styles.getJSONObject(i);
            choice(u.get("target"), "agent", "globe", "preferences", "theme", "corrections", "glide",
                    "voice", "emoji", "clipboard", "dictionary", "help", "about");
            if (u.length() <= (u.has("when") ? 2 : 1)) throw new IllegalArgumentException();
            for (Iterator<String> it = u.keys(); it.hasNext();) {
                String field = it.next();
                Object v = u.get(field);
                switch (field) {
                    case "target" -> { }
                    case "when" -> choice(v, "connected", "disconnected", "always");
                    case "title" -> visible(v, 60);
                    case "subtitle" -> { if (!"".equals(v)) visible(v, 100); }
                    case "size" -> integer(v, 12, 32);
                    case "subtitleSize" -> integer(v, 10, 24);
                    case "color", "subtitleColor" -> hex(v);
                    default -> throw new IllegalArgumentException();
                }
            }
        }
        return styles;
    }

    public static Map<String, JSONObject> labels(Context context, java.util.function.BooleanSupplier connected) {
        Object value = load(new ImePreferences(context).shared()).get("tool_ui");
        if (!(value instanceof JSONArray rules)) return Collections.emptyMap();
        String state = connected.getAsBoolean() ? "connected" : "disconnected";
        Map<String, JSONObject> result = new HashMap<>();
        for (int i = 0; i < rules.length(); i++) {
            JSONObject rule = rules.optJSONObject(i);
            String when = rule.optString("when", "always");
            if ("always".equals(when) || state.equals(when)) result.put(rule.optString("target"), rule);
        }
        return result;
    }

    static Map<String, Object> decode(String raw) throws JSONException {
        if (raw == null || raw.length() > 32768) throw new IllegalArgumentException();
        JSONObject doc = new JSONObject(raw);
        Map<String, Object> out = new HashMap<>();
        Iterator<String> keys = doc.keys();
        while (keys.hasNext()) {
            String name = keys.next();
            Object value = doc.get(name);
            switch (name) {
                case "rows" -> out.put("tool_rows", shortcuts(value));
                case "ui" -> out.put("tool_ui", styles(value));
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
