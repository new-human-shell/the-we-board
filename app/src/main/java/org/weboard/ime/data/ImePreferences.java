package org.weboard.ime.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import org.weboard.core.SuggestionLanguages;
import org.weboard.core.SuggestionLanguages.Pairs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** One preference contract shared by the keyboard and its settings activity. */
public final class ImePreferences {
    public static final String DISABLED_LANGUAGE_PAIRS = "disabled_language_pairs";
    public static final String EXTRA_PAIRS = "disabled_language_pairs_extra";
    public static final String HAPTICS = "haptics";
    public static final String HAPTIC_INTENSITY = "haptic_intensity";
    public static final String ENABLED_LAYOUTS = "enabled_layouts";
    public static final String ACTIVE_LAYOUT = "active_layout";
    public static final String TOOLBAR_ORDER = "toolbar_order";
    public static final String WE_BOARD = "we_board";
    public static final String HIDE_MIC_WHILE_TYPING = "hide_mic_typing";
    public static final boolean DEFAULT_HIDE_MIC_WHILE_TYPING = false;
    public static final String THEME = "theme";
    public static final String DEFAULT_THEME = "slate";
    public static final String NUMBER_ROW = "number_row";
    public static final String SYMBOL_HINTS = "symbol_hints";
    public static final String KEY_PREVIEW = "key_preview";
    public static final String APOSTROPHE_RETURNS_TO_LETTERS = "apostrophe_returns_to_letters";
    public static final String DOUBLE_SPACE_PERIOD = "double_space_period";
    public static final String KEY_HEIGHT = "key_height";
    public static final String LONG_PRESS_DELAY = "long_press_delay";
    public static final int DEFAULT_HAPTIC_INTENSITY = -1;
    public static final int DEFAULT_KEY_HEIGHT = 49;
    public static final int MIN_LONG_PRESS_DELAY = 150;
    public static final int MAX_LONG_PRESS_DELAY = 700;
    private final SharedPreferences preferences;
    private final Map<String, Object> tools;

    public ImePreferences(Context context) { this(context, false); }

    // Keep regular settings and exports independent of temporary agent overrides.
    public static ImePreferences forTyping(Context context) { return new ImePreferences(context, true); }

    private ImePreferences(Context context, boolean typing) {
        preferences = context.getApplicationContext().getSharedPreferences("weboard_settings", Context.MODE_PRIVATE);
        tools = typing ? KeyboardTools.load(preferences) : Collections.emptyMap();
    }

    public SharedPreferences shared() { return preferences; }
    public boolean bool(String key, boolean fallback) {
        return tools.get(key) instanceof Boolean value ? value : preferences.getBoolean(key, fallback);
    }
    public int integer(String key, int fallback) {
        return tools.get(key) instanceof Integer value ? value : preferences.getInt(key, fallback);
    }
    public String string(String key, String fallback) {
        return tools.get(key) instanceof String value ? value : preferences.getString(key, fallback);
    }
    @SuppressWarnings("unchecked")
    public List<List<KeyboardTools.Shortcut>> toolRows() {
        return (List<List<KeyboardTools.Shortcut>>) tools.getOrDefault("tool_rows", Collections.emptyList());
    }
    public String toolSymbols() { return (String) tools.getOrDefault("tool_symbols", ""); }
    public String toolAccent() { return (String) tools.getOrDefault("tool_accent", ""); }
    public int toolRadius() { return (int) tools.getOrDefault("tool_radius", 6); }
    public String theme() { return string(THEME, DEFAULT_THEME); }
    public boolean usesDarkTheme(Configuration configuration) {
        String theme = theme();
        return DEFAULT_THEME.equals(theme) || "dark".equals(theme) || (!"light".equals(theme)
                && (configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
    }
    public List<String> enabledLayouts() {
        return order(ENABLED_LAYOUTS, Layouts.ALL, false);
    }

    public String activeLayout() {
        List<String> enabled = enabledLayouts();
        String active = string(ACTIVE_LAYOUT, enabled.get(0));
        return enabled.contains(active) ? active : enabled.get(0);
    }

    public void setActiveLayout(String id) {
        if (enabledLayouts().contains(id)) preferences.edit().putString(ACTIVE_LAYOUT, id).apply();
    }

    public List<String> toolbarOrder() {
        return order(TOOLBAR_ORDER, Toolbar.ALL, true);
    }

    // Layouts may be disabled. Tools can be rearranged but must always be reachable.
    private List<String> order(String key, List<String> all, boolean includeMissing) {
        String saved = string(key, "");
        if (saved.isEmpty()) return all;
        LinkedHashSet<String> items = new LinkedHashSet<>();
        for (String id : saved.split(",")) if (all.contains(id)) items.add(id);
        if (items.isEmpty()) return all;
        if (includeMissing) items.addAll(all);
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    public boolean weBoardEnabled() { return bool(WE_BOARD, true); }
    public boolean showSuggestions() { return bool("show_suggestions", true); }
    public boolean spaceSwipe() { return bool("space_swipe", true); }
    public boolean autoCorrect() { return bool("auto_correct", true); }
    public boolean glideTyping() { return bool("glide_typing", true); }
    public boolean swipeDelete() { return bool("swipe_delete", true); }
    public boolean popupOnPress() { return keyPreview(); }
    public boolean languageSwitchKey() { return bool("language_switch_key", true); }
    public boolean emojiKey() { return !languageSwitchKey() && bool("emoji_key", false); }
    public boolean commaKey() { return bool("comma_key", true); }
    public boolean periodKey() { return bool("period_key", true); }
    public boolean flickSymbols() { return bool("flick_symbols", false); }
    public boolean autoSpace() { return bool("auto_space", false); }
    public boolean voiceTyping() { return bool("voice_typing", true); }
    public boolean hideMicWhileTyping() { return bool(HIDE_MIC_WHILE_TYPING, DEFAULT_HIDE_MIC_WHILE_TYPING); }
    public boolean clipboardEnabled() { return bool("clipboard_enabled", true); }
    public float fontScale() { return integer("font_size", 100) / 100f; }
    public String fontFamily() { return string("font_family", "sans-serif"); }
    public int flickDistance() { return Integer.parseInt(string("flick_distance", "16")); }
    public int emojiSize() { return integer("emoji_size", 24); }
    public float keyVolume() {
        int level = integer("key_volume", -1);
        return level < 0 ? -1f : level / 100f;
    }

    public boolean keyBorders() { return bool("key_borders", true); }
    public boolean numberRow() { return bool(NUMBER_ROW, true); }
    public boolean passwordNumberRow() { return numberRow() || bool("password_number_row", true); }
    public boolean symbolHints() { return bool(SYMBOL_HINTS, true); }
    public boolean keyPreview() { return bool(KEY_PREVIEW, true); }
    public boolean apostropheReturnsToLetters() { return bool(APOSTROPHE_RETURNS_TO_LETTERS, true); }
    public boolean doubleSpacePeriod() { return bool(DOUBLE_SPACE_PERIOD, true); }
    public boolean sound() { return bool("sound", false); }
    public boolean haptics() { return bool(HAPTICS, true); }
    public int hapticIntensity() {
        return Math.max(DEFAULT_HAPTIC_INTENSITY, Math.min(100, integer(HAPTIC_INTENSITY, DEFAULT_HAPTIC_INTENSITY)));
    }
    public int keyHeight() { return integer(KEY_HEIGHT, DEFAULT_KEY_HEIGHT); }
    public int candidateSize() { return integer("candidate_size", 24); }
    public int stripCount() { return integer("strip_count", 6); }
    public boolean prefixMatching() { return bool("prefix_matching", true); }
    public boolean caseSensitive() { return bool("case_sensitive", false); }
    public boolean learnUsage() { return bool("learn_usage", true); }
    public boolean spaceSelectsCandidate() { return bool("space_selects_candidate", false); }
    public boolean appendSpace() { return bool("append_space", false); }
    public boolean autoCaps() { return bool("auto_caps", true); }
    public int longPressDelay() {
        return Math.max(MIN_LONG_PRESS_DELAY, Math.min(MAX_LONG_PRESS_DELAY,
                integer(LONG_PRESS_DELAY, MIN_LONG_PRESS_DELAY)));
    }
    public boolean showComments() { return bool("show_comments", true); }
    public boolean incognito() { return bool("incognito", false); }
    public String oneHanded() { return string("one_handed", "off"); }

    public Pairs disabledLanguagePairs() {
        Pairs defaults = SuggestionLanguages.OTHER_CUNEIFORM_READINGS;
        return new Pairs(preferences.getLong(DISABLED_LANGUAGE_PAIRS, defaults.legacy()),
                preferences.getLong(EXTRA_PAIRS, defaults.extra()));
    }

    public void toggleLanguagePairs(Pairs group) {
        Pairs disabled = disabledLanguagePairs();
        Pairs updated = disabled.intersects(group) ? disabled.minus(group) : disabled.or(group);
        preferences.edit().putLong(DISABLED_LANGUAGE_PAIRS, updated.legacy())
                .putLong(EXTRA_PAIRS, updated.extra()).apply();
    }
}
