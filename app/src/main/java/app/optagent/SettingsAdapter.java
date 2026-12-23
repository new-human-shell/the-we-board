package app.optagent;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.KeyboardTools;

/** Numeric display settings for local tool widgets. No editor or IME service reference. */
public final class SettingsAdapter {
    private SettingsAdapter() {}

    public static boolean connected(Context context) {
        return ChatAssistant.connected(context);
    }

    public static String read(Context context) throws JSONException {
        ImePreferences prefs = ImePreferences.forTyping(context);
        String symbols = prefs.toolSymbols();
        int count = symbols.codePointCount(0, symbols.length());
        for (var row : prefs.toolRows()) count += row.size();
        return new JSONObject().put("height", prefs.keyHeight())
                .put("typeSize", Math.round(prefs.fontScale() * 100))
                .put("extraKeys", count)
                .put("longPress", prefs.longPressDelay())
                .put("suggestions", prefs.stripCount()).toString();
    }

    public static boolean apply(Context context, String options) {
        return KeyboardTools.save(context, options);
    }
}
