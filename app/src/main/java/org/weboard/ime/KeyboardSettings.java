package org.weboard.ime;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import org.weboard.ime.SettingsIcon.Kind;
import app.optagent.AgentActivity;
import org.weboard.ime.data.KeyboardTools;
import org.weboard.ime.data.ClipboardHistory;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.Layouts;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.weboard.ime.KeyboardSettings.Section.*;

/** Settings shared by the launcher, keyboard gear and Android's input method list. */
final class KeyboardSettings {
    enum Section {
        LANGUAGES("Languages"), PREFERENCES("Preferences"), THEME("Theme"),
        CORRECTIONS("Corrections & suggestions"), GLIDE("Glide typing"), VOICE("Voice typing"),
        EMOJI("Emojis, stickers & GIFs"), CLIPBOARD("Clipboard"), WE_BOARD("We Board"),
        PRIVACY("Privacy"), ABOUT("About"), HELP("Help & feedback"),
        TOOLBAR("Toolbar"), RESIZE("Resize"), DICTIONARY("Dictionary"), TRIAL("Try it"),
        FORMAT("Dictionary format"), PAIRS("Suggestion languages"), TYPING("Typing & candidates"),
        RANKING("Personalization"), IMPORT("Import keyboard settings");

        final String title;
        Section(String title) { this.title = title; }

        Section parent() {
            return switch (this) {
                case TOOLBAR, RESIZE -> PREFERENCES;
                case DICTIONARY, TRIAL, FORMAT, PAIRS, TYPING, RANKING -> WE_BOARD;
                default -> null;
            };
        }
    }

    private final SettingsActivity activity;
    private final SettingsViews views;
    private final ImePreferences preferences;
    private final Consumer<Section> open;
    private final Runnable refresh;
    private final Runnable clearUsage;

    KeyboardSettings(SettingsActivity activity, SettingsViews views, ImePreferences preferences,
                     Consumer<Section> open, Runnable refresh, Runnable clearUsage) {
        this.activity = activity;
        this.views = views;
        this.preferences = preferences;
        this.open = open;
        this.refresh = refresh;
        this.clearUsage = clearUsage;
    }

    void showIndex(LinearLayout content, boolean enabled) {
        views.refreshLabels(() -> app.optagent.SettingsAdapter.connected(activity));
        if (!enabled) indexGroup(content, link(TRIAL, Kind.KEYBOARD, "Enable and select We Board"));
        List<String> languages = new ArrayList<>();
        for (String id : preferences.enabledLayouts()) languages.add(Layouts.name(id));
        boolean active = preferences.shared().contains(KeyboardTools.KEY);
        indexGroup(content, views.preferenceRow("Connect agent",
                active ? "Custom keys or settings are active. Open to edit or undo."
                       : "Design new keys and layouts with ChatGPT. Typing stays on your device.",
                Kind.AGENT, () -> activity.startActivity(new Intent(activity, AgentActivity.class))));
        indexGroup(content, link(LANGUAGES, Kind.GLOBE, String.join(", ", languages)),
                link(PREFERENCES, Kind.PREFERENCES), link(THEME, Kind.THEME),
                link(IMPORT, Kind.KEYBOARD, "Gboard, Samsung, Apple or a We Board file"));
        indexGroup(content, link(CORRECTIONS, Kind.CORRECTIONS), link(GLIDE, Kind.GLIDE),
                link(VOICE, Kind.VOICE), link(EMOJI, Kind.EMOJI));
        indexGroup(content, link(CLIPBOARD, Kind.CLIPBOARD),
                link(WE_BOARD, Kind.DICTIONARY, "Dictionary, scripts and candidate matching"));
        indexGroup(content, link(PRIVACY, Kind.PRIVACY),
                views.preferenceRow("Share We Board", null, Kind.SHARE, this::share),
                link(ABOUT, Kind.ABOUT), link(HELP, Kind.HELP));
    }

    private void showSavedRecordings(LinearLayout content) {
        DictationDrafts drafts = new DictationDrafts(activity);
        for (String key : drafts.recordings()) {
            java.io.File file = drafts.audio(key);
            String date = java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(file.lastModified()));
            long seconds = (file.length() - DictationRecording.HEADER) / (2 * DictationRecording.RATE);
            String label = DictationDrafts.inserted(key) ? "Most recent dictation" : "Saved recording";
            views.group(content, views.preferenceRow(label + " · " + date, seconds + " seconds · Export or delete",
                    null, () -> {
                        String words = drafts.words(key);
                        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(label)
                            .setMessage(words == null || words.isEmpty() ? date : words)
                            .setPositiveButton("Export WAV", (d, w) -> activity.exportRecording(key))
                            .setNegativeButton("Close", null)
                            .setNeutralButton("Delete…", (d, w) -> confirmDeleteRecording(drafts, key))
                            .show();
                        TextView message = dialog.findViewById(android.R.id.message);
                        if (message != null) message.setTextIsSelectable(true);
                    }));
        }
    }

    private void confirmDeleteRecording(DictationDrafts drafts, String key) {
        new AlertDialog.Builder(activity).setMessage("Delete this saved dictation?")
                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                    drafts.remove(key);
                    refresh.run();
                }).show();
    }

    private void indexGroup(LinearLayout content, View... rows) {
        views.group(content, rows);
        View group = content.getChildAt(content.getChildCount() - 1);
        ((LinearLayout.LayoutParams) group.getLayoutParams()).bottomMargin = views.dp(28);
    }

    private View link(Section section, Kind icon) { return link(section, icon, null); }

    private View link(Section section, Kind icon, String detail) {
        return views.preferenceRow(section.title, detail, icon, () -> open.accept(section));
    }

    void populate(LinearLayout content, Section section) {
        switch (section) {
            case LANGUAGES, TOOLBAR -> new OrderSettings(activity, views, preferences, refresh)
                    .populate(content, section == LANGUAGES);
            case PREFERENCES -> showPreferences(content);
            case THEME -> showTheme(content);
            case RESIZE -> views.group(content, slider("Key height", ImePreferences.KEY_HEIGHT,
                    40, 68, ImePreferences.DEFAULT_KEY_HEIGHT, " dp"));
            case CORRECTIONS -> views.group(content,
                    toggle("Show suggestion strip", "Show suggestions and access features", "show_suggestions", true),
                    toggle("Auto-correction", "Correct words as you type", "auto_correct", true),
                    toggle("Auto-capitalization", "Capitalize the first word of each sentence", "auto_caps", true));
            case GLIDE -> views.group(content,
                    toggle("Enable glide typing", "Slide your finger across letters to enter words", "glide_typing", true),
                    toggle("Enable gesture delete", "Slide left from the delete key to delete words", "swipe_delete", true),
                    toggle("Enable gesture cursor control", "Slide across the spacebar to move the cursor", "space_swipe", true));
            case VOICE -> {
                View voice = toggle("Use voice typing", "Use the device’s speech input service", "voice_typing", true);
                View hide = toggle("Hide microphone while typing", "Make room for more suggestions",
                        ImePreferences.HIDE_MIC_WHILE_TYPING, ImePreferences.DEFAULT_HIDE_MIC_WHILE_TYPING);
                dependsOn(hide, voice, true);
                View cleanup = toggle("Clean up dictation with ChatGPT",
                        app.optagent.DictationPlan.connected(activity)
                                ? "Uses your selected account. May use plan allowance or credits."
                                : "No account connected. Dictation uses the original words until you connect.",
                        DictationSession.CLEANUP, true);
                views.group(content, voice, cleanup, hide);
                views.addParagraph(content, "With a connected account, tap the mic to record. Pause as long as you like. "
                        + "Tap stop to transcribe the recording on this device and send the words to ChatGPT for editing. "
                        + "If interrupted, return to the field to retry. Your latest completed recording and its original words are available here for up to seven days. With cleanup off, Android handles voice typing.");
                showSavedRecordings(content);
            }
            case EMOJI -> views.group(content, toggle("Emoji suggestions",
                    "Show matching emoji as you type in English", "emoji_suggestions", true), emojiKey(), emojiSize());
            case CLIPBOARD -> showClipboard(content);
            case WE_BOARD -> showWeBoard(content);
            case PAIRS -> new SuggestionSettings(activity, views, preferences).populate(content);
            case TYPING -> showTyping(content);
            case RANKING -> showRanking(content);
            case PRIVACY -> {
                views.group(content, toggle("Incognito", "Ignore and pause candidate-choice history", "incognito", false));
                views.addParagraph(content, "Your keyboard, dictionary and candidate choices work locally. ChatGPT receives requests you send in Connect agent. Connected dictation records audio privately and transcribes it on this device. ChatGPT receives only the recognized words. With cleanup off, your Android speech service handles dictation. Change this in Voice typing.");
            }
            case ABOUT -> showAbout(content);
            case HELP -> {
                views.group(content, link(TRIAL, Kind.KEYBOARD, "Enable and select We Board"),
                        link(FORMAT, Kind.DICTIONARY, "Learn how to write and import mappings"));
                views.addParagraph(content, "Tap the globe to switch languages. Slide across the spacebar to move the cursor. Hold a letter to insert its corner symbol or choose an accent.");
                views.addParagraph(content, "To suggest a change, visit the project on GitHub.");
                views.addParagraph(content, REPOSITORY + "/issues").setTextIsSelectable(true);
            }
            case DICTIONARY, FORMAT, TRIAL, IMPORT -> throw new IllegalStateException("Expected a dedicated page");
        }
    }

    private void showPreferences(LinearLayout content) {
        View numberRow = toggle("Number row", "Always show digits above the letters", ImePreferences.NUMBER_ROW, true);
        View passwordRow = toggle("Number row for passwords", "Always show digits when entering passwords", "password_number_row", true);
        dependsOn(passwordRow, numberRow, false);
        views.group(content, numberRow, passwordRow, emojiKey(),
                toggle("Language switch key", "Change languages with a dedicated key. This hides the emoji key.", "language_switch_key", true),
                toggle("Comma key", "Show on keyboard for applicable languages", "comma_key", true),
                toggle("Period key", "Show on keyboard for applicable languages", "period_key", true));
        views.section(content, "Appearance");
        views.group(content,
                choice("Font", "font_family", new String[]{"Default", "Medium", "Serif", "Monospace"},
                        new String[]{"sans-serif", "sans-serif-medium", "serif", "monospace"}, "sans-serif"),
                appearanceSize("Font size", "font_size", 100, 10, "%"), emojiSize());
        views.section(content, "Layout");
        views.group(content,
                toggle("Suggestion strip", "Show suggestions and access features", "show_suggestions", true),
                choice("One-handed keyboard", "one_handed", new String[]{"Off", "Left", "Right"},
                        new String[]{"off", "left", "right"}, "off"),
                link(RESIZE, null), link(TOOLBAR, null));
        views.section(content, "Shortcuts");
        views.group(content,
                toggle("Double-space period", "Tap twice on spacebar to add period followed by a space",
                        ImePreferences.DOUBLE_SPACE_PERIOD, true),
                toggle("Auto-space after punctuation", null, "auto_space", false),
                toggle("Auto-switch after apostrophes", "Automatically switch back to the letter keyboard after an apostrophe (’)",
                        ImePreferences.APOSTROPHE_RETURNS_TO_LETTERS, true),
                toggle("Touch & hold keys for symbols", null, ImePreferences.SYMBOL_HINTS, true),
                toggle("Flick keys to enter symbols", "Touch a key and pull downward to enter its hinted symbol", "flick_symbols", false),
                choice("Flick input sensitivity", "flick_distance", new String[]{"Low", "Normal", "High"},
                        new String[]{"24", "16", "8"}, "16"));
        views.section(content, "Key tap");
        View sound = toggle("Sound", "Play when tapping keys", "sound", false);
        View volume = slider("Volume", "key_volume", -1, 100, -1, "%");
        View vibration = toggle("Keyboard vibration", null, ImePreferences.HAPTICS, true);
        boolean managedVibration = KeyHaptics.systemControlled(activity);
        View strength = managedVibration
                ? views.preferenceRow("Vibration strength on keypress", "Android keyboard settings", null,
                        () -> activity.startActivity(KeyHaptics.systemSettings()))
                : slider("Vibration strength on keypress", ImePreferences.HAPTIC_INTENSITY,
                        -1, 100, ImePreferences.DEFAULT_HAPTIC_INTENSITY,
                        " ms");
        dependsOn(volume, sound, true);
        if (managedVibration) vibration.setVisibility(View.GONE);
        else dependsOn(strength, vibration, true);
        views.group(content, sound, volume, vibration, strength,
                toggle("Key pop-up", "Show indicator to see which key you're pressing", ImePreferences.KEY_PREVIEW, true),
                slider("Touch & hold duration", ImePreferences.LONG_PRESS_DELAY, ImePreferences.MIN_LONG_PRESS_DELAY,
                        ImePreferences.MAX_LONG_PRESS_DELAY, ImePreferences.MIN_LONG_PRESS_DELAY, " ms"));
    }

    private View emojiKey() {
        return toggle("Emoji key", "Access emoji with a dedicated key. This hides the language switch key.", "emoji_key", false);
    }

    private View emojiSize() {
        return appearanceSize("Emoji size", "emoji_size", 24, 4, " sp");
    }

    private View appearanceSize(String title, String key, int defaultSize, int step, String unit) {
        boolean emoji = "emoji_size".equals(key);
        LinearLayout box = views.column();
        box.setPadding(views.dp(16), views.dp(14), views.dp(16), views.dp(16));
        box.addView(views.text(title, 16, views.ink));
        TextView value = views.text("", 14, views.muted);
        box.addView(value);
        TextView preview = views.text("😂 😘 😀 ❤️ 😭 😎 🔥 🎉", defaultSize, views.ink);
        if (emoji) {
            preview.setSingleLine();
            preview.setGravity(Gravity.CENTER);
            preview.setPadding(0, views.dp(12), 0, views.dp(6));
            box.addView(preview);
        }
        LinearLayout row = views.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(views.text(emoji ? "☺" : "Tᴛ", 18, views.inactive));
        SeekBar slider = new SeekBar(activity);
        slider.setMax(6);
        slider.setContentDescription(title);
        row.addView(slider, new LinearLayout.LayoutParams(0, views.dp(48), 1));
        row.addView(views.text(emoji ? "☺" : "Tᴛ", 32, views.inactive));
        box.addView(row);
        View reset = views.button(emoji ? "Use default" : "Use device font size", () -> {
            preferences.shared().edit().remove(key).apply();
            slider.setProgress(2);
        });
        box.addView(reset);
        Runnable update = () -> {
            int size = defaultSize + (slider.getProgress() - 2) * step;
            if (emoji) {
                preview.setTextSize(size);
                value.setText(R.string.settings_emoji_preview);
            } else {
                value.setText(valueLabel(key, size, unit));
                value.setTextSize(14f * size / 100);
                value.setTypeface(Typeface.create(preferences.fontFamily(), Typeface.NORMAL));
            }
            reset.setEnabled(size != defaultSize);
            reset.setAlpha(reset.isEnabled() ? 1f : 0.5f);
        };
        slider.setProgress(2 + (preferences.integer(key, defaultSize) - defaultSize) / step);
        update.run();
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int amount, boolean fromUser) {
                if (fromUser) preferences.shared().edit().putInt(key, defaultSize + (amount - 2) * step).apply();
                update.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        return box;
    }

    private void showTheme(LinearLayout content) {
        views.group(content, choice("Theme", ImePreferences.THEME,
                new String[]{"Default dark", "Follow system", "Light gray", "Dark gray"},
                new String[]{ImePreferences.DEFAULT_THEME, "system", "light", "dark"}, ImePreferences.DEFAULT_THEME),
                toggle("Key borders", "Use separate rounded keys", "key_borders", true));
    }

    private void showClipboard(LinearLayout content) {
        views.group(content, toggle("Clipboard", "Paste or pin text and images", "clipboard_enabled", true),
                toggle("Clipboard history", "Keep recent clips for one hour. Pinned clips stay until removed.", ClipboardHistory.ENABLED, false),
                toggle("Show recent clip in suggestions", "Offer recently copied text and images while clipboard history is on", "clipboard_suggestions", true),
                toggle("Save recent screenshots", "Add new images from the Screenshots folder when clipboard history is on. Requires photo access.", ScreenshotClipboard.ENABLED, false),
                views.preferenceRow("Remove pinned clips", null, null, () ->
                        new AlertDialog.Builder(activity).setTitle("Remove pinned clips?")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Remove", (dialog, which) ->
                                        new ClipboardHistory(activity).clear(true, System.currentTimeMillis())).show()));
    }

    private void showWeBoard(LinearLayout content) {
        views.group(content, toggle("Use We Board suggestions",
                "Show mappings alongside English suggestions. Try sky for 𒀭 or alpha for α.",
                ImePreferences.WE_BOARD, preferences.weBoardEnabled()));
        views.section(content, "Mappings");
        views.group(content, link(DICTIONARY, Kind.DICTIONARY, "Search, edit, import and export mappings"),
                link(PAIRS, Kind.GLOBE), link(TYPING, Kind.PREFERENCES), link(RANKING, Kind.PRIVACY));
        views.section(content, "Learn the goddamn alphabet");
        views.group(content, link(TRIAL, Kind.KEYBOARD, "Choose keyboard or look up a trigger"),
                link(FORMAT, Kind.HELP, "Examples and built-in words"));
    }

    private void showTyping(LinearLayout content) {
        views.group(content,
                toggle("Prefix suggestions", "Show completions while you type a trigger", "prefix_matching", true),
                toggle("Case-sensitive triggers", "Treat gal and Gal as different triggers", "case_sensitive", false),
                toggle("Space selects exact matches", "Use Space to accept the first exact match", "space_selects_candidate", false),
                toggle("Space after a candidate", "Add a space after choosing a candidate", "append_space", false),
                toggle("Candidate notes", "Show # comments in the expanded panel", "show_comments", true),
                slider("Candidates in the strip", "strip_count", 3, 6, 6, ""),
                slider("Candidate text size", "candidate_size", 18, 36, 24, " sp"));
    }

    private void showRanking(LinearLayout content) {
        views.group(content, toggle("Learn candidate choices",
                        "Move frequently chosen mappings toward the front", "learn_usage", true),
                toggle("Incognito", "Ignore and pause candidate-choice history", "incognito", false),
                views.preferenceRow("Clear learned ranking", null, null, () -> new AlertDialog.Builder(activity)
                        .setTitle("Reset candidate ranking?").setMessage("Candidate ordering returns to file order.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Reset", (dialog, which) -> clearUsage.run()).show()));
    }

    private static final String REPOSITORY = "https://github.com/new-human-shell/the-we-board";

    private void share() {
        Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, activity.getString(R.string.app_name) + "\n" + REPOSITORY);
        activity.startActivity(Intent.createChooser(intent, "Share We Board"));
    }

    private void showAbout(LinearLayout content) {
        String version = "";
        try { version = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { }
        views.group(content, views.preferenceRow(activity.getString(R.string.app_name), version, Kind.KEYBOARD, null));
        views.addParagraph(content, REPOSITORY).setTextIsSelectable(true);
    }

    private final List<PreferenceSwitch> switches = new ArrayList<>();

    private LinearLayout toggle(String title, String detail, String key, boolean fallback) {
        PreferenceSwitch control = new PreferenceSwitch(activity, views);
        control.setContentDescription(title);
        control.setTag(key);
        control.setChecked(preferences.bool(key, fallback));
        switches.add(control);
        control.setOnCheckedChangeListener((button, checked) -> {
            if (ScreenshotClipboard.ENABLED.equals(key)) {
                activity.setSaveScreenshots(checked);
                return;
            }
            if ("incognito".equals(key)) ScreenshotClipboard.privacyBoundary(activity);
            if (ClipboardHistory.ENABLED.equals(key) || "clipboard_enabled".equals(key)) {
                ScreenshotClipboard.privacyBoundary(activity);
                ClipboardHistory history = new ClipboardHistory(activity);
                if (checked) history.ignoreThrough(System.currentTimeMillis());
                else history.clear(false, System.currentTimeMillis());
            }
            SharedPreferences.Editor editor = preferences.shared().edit().putBoolean(key, checked);
            if (checked && ("emoji_key".equals(key) || "language_switch_key".equals(key))) {
                String other = "emoji_key".equals(key) ? "language_switch_key" : "emoji_key";
                editor.putBoolean(other, false);
                for (PreferenceSwitch row : switches) if (other.equals(row.getTag())) row.setChecked(false);
            }
            editor.apply();
        });
        LinearLayout row = views.preferenceRow(title, detail, null, control::toggle);
        row.addView(control);
        return row;
    }

    private void dependsOn(View child, View parent, boolean whenChecked) {
        PreferenceSwitch control = (PreferenceSwitch) ((LinearLayout) parent).getChildAt(1);
        Runnable update = () -> {
            child.setEnabled(control.isChecked() == whenChecked);
            child.setAlpha(child.isEnabled() ? 1f : 0.38f);
            if (child instanceof ViewGroup group)
                for (int i = 0; i < group.getChildCount(); i++) group.getChildAt(i).setEnabled(child.isEnabled());
        };
        control.setOnClickListener(view -> update.run());
        parent.setOnClickListener(view -> control.performClick());
        update.run();
    }

    private View choice(String title, String key, String[] labels, String[] values, String fallback) {
        String selected = preferences.string(key, fallback);
        int chosen = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(selected)) chosen = i;
        final int current = chosen;
        return views.preferenceRow(title, labels[current], null, () -> new AlertDialog.Builder(activity)
                .setTitle(title).setSingleChoiceItems(labels, current, (dialog, which) -> {
                    preferences.shared().edit().putString(key, values[which]).apply();
                    dialog.dismiss();
                    if (ImePreferences.THEME.equals(key)) activity.recreate(); else refresh.run();
                }).setNegativeButton("Cancel", null).show());
    }

    private View slider(String title, String key, int min, int max, int fallback, String unit) {
        int initial = Math.max(min, Math.min(max, preferences.integer(key, fallback)));
        String value = valueLabel(key, initial, unit);
        return views.preferenceRow(title, value, null, () -> {
            LinearLayout content = views.column();
            content.setPadding(views.dp(20), views.dp(12), views.dp(20), views.dp(8));
            TextView label = views.text(value, 16, views.ink);
            content.addView(label);
            SeekBar bar = new SeekBar(activity);
            bar.setMax(max - min);
            bar.setProgress(initial - min);
            bar.setContentDescription(title);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar slider, int amount, boolean fromUser) {
                    label.setText(valueLabel(key, amount + min, unit));
                }
                @Override public void onStartTrackingTouch(SeekBar slider) { }
                @Override public void onStopTrackingTouch(SeekBar slider) { }
            });
            content.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, views.dp(48)));
            new AlertDialog.Builder(activity).setTitle(title).setView(content)
                    .setNegativeButton("Cancel", null)
                    .setNeutralButton("Default", (dialog, which) -> {
                        preferences.shared().edit().remove(key).apply();
                        refresh.run();
                    }).setPositiveButton("OK", (dialog, which) -> {
                        preferences.shared().edit().putInt(key, bar.getProgress() + min).apply();
                        refresh.run();
                    }).show();
        });
    }

    private String valueLabel(String key, int value, String unit) {
        if (("key_volume".equals(key) && value < 0)
                || (ImePreferences.HAPTIC_INTENSITY.equals(key) && value == ImePreferences.DEFAULT_HAPTIC_INTENSITY))
            return "System default";
        if ("font_size".equals(key) && value == 100) return "Same as device";
        return activity.getString(R.string.settings_slider_value, value, unit);
    }
}
