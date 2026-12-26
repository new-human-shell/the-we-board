package org.weboard.ime.data;

import android.view.inputmethod.InputMethodSubtype;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Globe order, picker names and spacebar labels. The two IPA keyboards share a language tag. */
public final class Layouts {
    private static final Map<String, Layouts> entries = new LinkedHashMap<>();
    static {
        add("en-US", "English (US)", "QWERTY", "English");
        add("iw-IL", "עברית", "עברית", "עברית");
        add("el-GR", "Ελληνικά (Ελλάδα)", "Ελληνική", "Ελληνικά");
        add("ru-RU", "Русский (Россия)", "Русская", "Русский");
        add("mul-chart", "International Phonetic Alphabet", "IPA Chart", "IPA Chart");
        add("zh-CN", "简体中文", "拼音", "简体中文");
        add("ja-JP", "日本語", "QWERTY", "日本語");
        add("ko-KR", "한국어", "두벌식", "한국어");
        add("zh-HK", "粵語", "粵拼", "粵語");
        add("zh-TW", "繁體中文 (台灣)", "拼音", "繁體中文");
        add("mul-qwerty", "International Phonetic Alphabet", "QWERTY", "IPA");
        add("te-IN", "తెలుగు (భారతదేశం)", "అక్షరమాల", "తెలుగు");
    }
    public static final List<String> ALL = Collections.unmodifiableList(new ArrayList<>(entries.keySet()));

    private final String language, keyboard, label;

    private Layouts(String language, String keyboard, String label) {
        this.language = language;
        this.keyboard = keyboard;
        this.label = label;
    }

    private static void add(String id, String language, String keyboard, String label) {
        entries.put(id, new Layouts(language, keyboard, label));
    }

    public static String name(String id) {
        return "te-IN".equals(id) ? language(id) : language(id) + " (" + keyboard(id) + ")";
    }
    public static String language(String id) { return entries.get(id).language; }
    public static String keyboard(String id) { return entries.get(id).keyboard; }
    public static String label(String id) { return entries.get(id).label; }

    public static String fromSubtype(InputMethodSubtype subtype) {
        if (subtype == null) return null;
        String id = subtype.getExtraValueOf("layout");
        return entries.containsKey(id) ? id : null;
    }
}
