package org.weboard.ime;

import android.content.Context;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The agent WebView uses the same palette as the native settings page. */
public final class WorkshopTheme {
    public final boolean dark;
    public final int background;
    public final String webPalette;

    public WorkshopTheme(Context context, boolean dark) {
        this.dark = dark;
        SettingsViews settings = new SettingsViews(context, dark);
        background = settings.background;
        Map<String, String> colors = new LinkedHashMap<>();
        colors.put("color-scheme", dark ? "dark" : "light");
        colors.put("--page", hex(background));
        colors.put("--surface", hex(settings.surface));
        colors.put("--ink", hex(settings.ink));
        colors.put("--muted", hex(settings.muted));
        colors.put("--accent", hex(settings.accent));
        colors.put("--accent-soft", hex(settings.accentSoft));
        colors.put("--on-accent", hex(settings.checkedThumb));
        colors.put("--outline", hex(settings.icon));
        webPalette = new JSONObject(colors).toString();
    }

    private static String hex(int color) {
        return String.format(Locale.ROOT, "#%06x", color & 0xffffff);
    }
}
