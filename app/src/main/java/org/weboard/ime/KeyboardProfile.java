package org.weboard.ime;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.LocaleList;
import android.provider.Settings;
import android.util.JsonReader;
import android.util.JsonToken;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.Layouts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Only the options listed here can cross devices. A draft never writes preferences before Apply. */
final class KeyboardProfile {
    enum Source {
        GBOARD("Gboard"), SAMSUNG("Samsung Keyboard"), APPLE("Apple Keyboard"), FILE("We Board file");
        final String label;
        Source(String label) { this.label = label; }

        static Source of(String packageName) {
            return switch (packageName) {
                case "com.google.android.inputmethod.latin" -> GBOARD;
                case "com.samsung.android.honeyboard", "com.sec.android.inputmethod",
                        "com.samsung.android.inputmethod" -> SAMSUNG;
                default -> null;
            };
        }

        static Source current(Context context) {
            try {
                String id = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
                ComponentName name = id == null ? null : ComponentName.unflattenFromString(id);
                return name == null ? null : of(name.getPackageName());
            } catch (SecurityException unavailable) {
                return null;
            }
        }
    }

    enum Option {
        CORRECT("auto_correct", "Auto-correction", true, Settings.System.TEXT_AUTO_REPLACE),
        SUGGEST("show_suggestions", "Show suggestions", true, null),
        CAPS("auto_caps", "Auto-capitalization", true, Settings.System.TEXT_AUTO_CAPS),
        PERIOD(ImePreferences.DOUBLE_SPACE_PERIOD, "Double-space period", true, Settings.System.TEXT_AUTO_PUNCTUATE),
        NUMBER(ImePreferences.NUMBER_ROW, "Number row", true, null),
        GLIDE("glide_typing", "Glide typing", true, null),
        PREVIEW(ImePreferences.KEY_PREVIEW, "Key pop-up", true, null),
        VIBRATE(ImePreferences.HAPTICS, "Keyboard vibration", true, null),
        SOUND("sound", "Key sounds", false, null);

        final String key, label, androidSetting;
        final boolean fallback;
        Option(String key, String label, boolean fallback, String androidSetting) {
            this.key = key;
            this.label = label;
            this.fallback = fallback;
            this.androidSetting = androidSetting;
        }

        boolean suggested(Source source) {
            return switch (this) {
                case NUMBER -> source == Source.SAMSUNG;
                case SOUND -> source == Source.APPLE;
                case VIBRATE -> source != Source.APPLE;
                default -> fallback;
            };
        }
    }

    private static final String FORMAT = "weboard-settings-v1";
    final Source source;
    final Bundle values;
    final ArrayList<String> languages;

    private KeyboardProfile(Source source) {
        this.source = source;
        values = new Bundle();
        values.putString("source", source.name());
        languages = new ArrayList<>();
        values.putStringArrayList("languages", languages);
    }

    KeyboardProfile(Bundle saved) {
        source = Source.valueOf(saved.getString("source"));
        values = saved;
        languages = saved.getStringArrayList("languages");
    }

    static KeyboardProfile match(Context context, Source source) {
        KeyboardProfile draft = new KeyboardProfile(source);
        for (Option option : Option.values()) {
            int value = -1;
            if (source != Source.APPLE && option.androidSetting != null) {
                try {
                    value = Settings.System.getInt(context.getContentResolver(), option.androidSetting, -1);
                } catch (SecurityException unavailable) { /* Keep the suggested value. */ }
            }
            boolean fromSystem = value == 0 || value == 1;
            draft.values.putBoolean(option.key, fromSystem ? value == 1 : option.suggested(source));
            if (fromSystem) draft.values.putBoolean("system_" + option.key, true);
        }

        if (source != Source.APPLE) {
            InputMethodManager manager = context.getSystemService(InputMethodManager.class);
            try {
                if (source == Source.current(context)) {
                    draft.addSubtype(manager.getCurrentInputMethodSubtype());
                    draft.addEnabledSubtypes(manager, null);
                } else {
                    for (InputMethodInfo ime : manager.getEnabledInputMethodList()) {
                        if (Source.of(ime.getPackageName()) != source) continue;
                        draft.addEnabledSubtypes(manager, ime);
                    }
                }
            } catch (SecurityException unavailable) { /* Some devices restrict subtype queries. */ }
        }
        if (draft.languages.isEmpty()) {
            draft.values.putBoolean("phone_languages", true);
            LocaleList locales = context.getResources().getConfiguration().getLocales();
            for (int i = 0; i < locales.size(); i++) draft.addLanguage(locales.get(i).toLanguageTag());
        }
        return draft;
    }

    private void addEnabledSubtypes(InputMethodManager manager, InputMethodInfo ime) {
        List<InputMethodSubtype> enabled = manager.getEnabledInputMethodSubtypeList(ime, false);
        if (enabled != null) for (InputMethodSubtype subtype : enabled) addSubtype(subtype);
    }

    private void addSubtype(InputMethodSubtype subtype) {
        if (subtype == null || !"keyboard".equalsIgnoreCase(subtype.getMode())) return;
        String tag = subtype.getLanguageTag();
        addLanguage(tag.isEmpty() ? subtype.getLocale() : tag);
    }

    private void addLanguage(String tag) {
        String id = layoutFor(tag);
        if (id == null) values.putBoolean("unsupported", true);
        else if (!languages.contains(id)) languages.add(id);
    }

    static String layoutFor(String tag) {
        if (Layouts.ALL.contains(tag)) return tag;
        Locale language = Locale.forLanguageTag(tag.replace('_', '-'));
        return switch (language.getLanguage()) {
            case "en" -> "en-US";
            case "he", "iw" -> "iw-IL";
            case "el" -> "el-GR";
            case "ru" -> "ru-RU";
            case "ja" -> "ja-JP";
            case "ko" -> "ko-KR";
            case "te" -> "te-IN";
            case "yue" -> "zh-HK";
            case "zh" -> {
                if ("HK".equals(language.getCountry()) || "MO".equals(language.getCountry())) yield "zh-HK";
                yield "Hant".equals(language.getScript()) || "TW".equals(language.getCountry()) ? "zh-TW" : "zh-CN";
            }
            default -> null;
        };
    }

    void apply(ImePreferences preferences) {
        SharedPreferences.Editor editor = preferences.shared().edit();
        for (Option option : Option.values()) {
            if (values.containsKey(option.key)) editor.putBoolean(option.key, values.getBoolean(option.key));
        }
        if (!languages.isEmpty()) {
            editor.putString(ImePreferences.ENABLED_LAYOUTS, String.join(",", languages));
            editor.putString(ImePreferences.ACTIVE_LAYOUT, languages.get(0));
        }
        editor.apply();
    }

    static String export(ImePreferences preferences) throws JSONException {
        JSONObject data = new JSONObject().put("format", FORMAT);
        for (Option option : Option.values()) data.put(option.key, preferences.bool(option.key, option.fallback));
        ArrayList<String> ids = new ArrayList<>(preferences.enabledLayouts());
        ids.remove(preferences.activeLayout());
        ids.add(0, preferences.activeLayout());
        return data.put("languages", new JSONArray(ids)).toString(2);
    }

    static KeyboardProfile read(InputStream input) throws IOException {
        if (input == null) throw new IOException("Could not open this file.");
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        for (int n; (n = input.read(chunk)) != -1;) {
            if (buffer.size() + n > 65536) throw new IOException("Choose a settings file smaller than 64 KiB.");
            buffer.write(chunk, 0, n);
        }
        KeyboardProfile draft = new KeyboardProfile(Source.FILE);
        Set<String> keys = new HashSet<>();
        boolean matched = false;
        try (JsonReader reader = new JsonReader(new StringReader(buffer.toString(StandardCharsets.UTF_8.name())))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                if (!keys.add(key)) throw new IOException("Duplicate setting in file.");
                if ("format".equals(key)) {
                    if (!FORMAT.equals(reader.nextString())) throw new IOException("Unknown settings format.");
                } else if ("languages".equals(key)) {
                    reader.beginArray();
                    while (reader.hasNext()) {
                        if (reader.peek() != JsonToken.STRING) throw new IOException("Invalid language list.");
                        draft.addLanguage(reader.nextString());
                    }
                    reader.endArray();
                } else {
                    Option found = null;
                    for (Option option : Option.values()) if (option.key.equals(key)) found = option;
                    if (found == null) reader.skipValue();
                    else {
                        draft.values.putBoolean(found.key, reader.nextBoolean());
                        matched = true;
                    }
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || !keys.contains("format"))
                throw new IOException("Choose a We Board settings file.");
        } catch (IllegalStateException malformed) {
            throw new IOException("Invalid We Board settings file.", malformed);
        }
        if (!matched && draft.languages.isEmpty()) throw new IOException("No supported settings in this file.");
        return draft;
    }
}
