package org.weboard.ime.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Top row followed by overflow pages, in the order the user sees them. */
public final class Toolbar {
    private Toolbar() {}
    public static final int VISIBLE = 5;
    private static final Map<String, String> names = new LinkedHashMap<>();
    static {
        names.put("jarvis", "Writing tools");
        names.put("translate", "Translate");
        names.put("clipboard", "Clipboard");
        names.put("settings", "Settings");
        names.put("undo", "Undo");
        names.put("gif_search", "GIF");
        names.put("sticker", "Sticker");
        names.put("smiley", "Emoji");
        names.put("theme_setting", "Theme");
        names.put("textediting", "Text editing");
        names.put("keyboard_resize", "Resize");
        names.put("one_handed", "One-handed");
        names.put("floating_keyboard", "Floating");
        names.put("language_switcher", "Languages");
        names.put("share", "Share");
        names.put("ocr", "Scan text");
        names.put("signboard", "Signboard");
    }
    public static final List<String> ALL = Collections.unmodifiableList(new ArrayList<>(names.keySet()));

    public static String label(String id) { return names.get(id); }
}
