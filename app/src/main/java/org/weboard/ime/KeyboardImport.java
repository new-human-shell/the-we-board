package org.weboard.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.weboard.ime.KeyboardProfile.Option;
import org.weboard.ime.KeyboardProfile.Source;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.Layouts;

import java.util.ArrayList;
import java.util.List;

/** Two steps, with an editable preview between reading the source and applying any changes. */
final class KeyboardImport {
    static final String OFFERED = "keyboard_import_offered";
    private final Activity owner;
    private final SettingsViews views;
    private final ImePreferences preferences;
    private final Runnable refresh, leave;
    private KeyboardProfile draft;

    KeyboardImport(Activity owner, SettingsViews views, ImePreferences preferences,
                   Runnable refresh, Runnable leave, Bundle saved) {
        this.owner = owner;
        this.views = views;
        this.preferences = preferences;
        this.refresh = refresh;
        this.leave = leave;
        if (saved != null) draft = new KeyboardProfile(saved);
    }

    Bundle save() { return draft == null ? null : draft.values; }

    void review(KeyboardProfile profile) {
        draft = profile;
        refresh.run();
    }

    void back() {
        if (draft != null) {
            draft = null;
            refresh.run();
        } else {
            preferences.shared().edit().putBoolean(OFFERED, true).apply();
            leave.run();
        }
    }

    void populate(LinearLayout page) {
        if (draft == null) chooseSource(page);
        else showReview(page);
    }

    private void chooseSource(LinearLayout page) {
        Source current = Source.current(owner);
        LinearLayout prompt = views.card();
        prompt.addView(views.text(current == null ? "Match your usual keyboard?"
                : "Import your " + current.label + " settings?", 20, views.ink));
        views.addParagraph(prompt, "We Board can use languages and typing options Android shares. "
                + "You can adjust private settings by hand before applying anything.");
        if (current != null) prompt.addView(views.button("Review " + current.label,
                () -> review(KeyboardProfile.match(owner, current))));
        prompt.addView(views.button("Skip for now", this::back));
        page.addView(prompt, views.cardParams());

        views.section(page, current == null ? "Choose your keyboard" : "Other keyboards");
        List<View> rows = new ArrayList<>();
        for (Source source : Source.values()) {
            if (source == Source.FILE || source == current) continue;
            rows.add(views.preferenceRow(source.label, source == Source.APPLE
                    ? "Match iPhone settings by hand" : "Check Android for shared settings",
                    null, () -> review(KeyboardProfile.match(owner, source))));
        }
        views.group(page, rows.toArray(new View[0]));
        views.section(page, "We Board settings file");
        views.group(page,
                views.preferenceRow("Import a file", "Review settings from another device", null, () -> chooseFile(false)),
                views.preferenceRow("Export current settings", "Typing options and languages only", null, () -> chooseFile(true)));
    }

    private void chooseFile(boolean write) {
        Intent intent = new Intent(write ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(write ? "application/json" : "*/*");
        if (write) intent.putExtra(Intent.EXTRA_TITLE, "weboard-settings.json");
        try {
            owner.startActivityForResult(intent, write ? SettingsActivity.EXPORT_SETTINGS : SettingsActivity.IMPORT_SETTINGS);
        } catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(owner, "Enable the Android file picker to use settings files.", Toast.LENGTH_LONG).show();
        }
    }

    // Some keyboards expose a public settings activity but keep their values
    // private. Let people compare the switches without losing this draft.
    private void addComparison(LinearLayout page) {
        if (draft.source != Source.GBOARD && draft.source != Source.SAMSUNG) return;
        InputMethodManager manager = owner.getSystemService(InputMethodManager.class);
        try {
            for (InputMethodInfo ime : manager.getEnabledInputMethodList()) {
                if (Source.of(ime.getPackageName()) != draft.source) continue;
                String screen = ime.getSettingsActivity();
                if (screen == null || screen.isEmpty()) continue;
                if (screen.startsWith(".")) screen = ime.getPackageName() + screen;
                Intent intent = new Intent(Intent.ACTION_MAIN).setClassName(ime.getPackageName(), screen);
                page.addView(views.button("Check " + draft.source.label + " settings", () -> {
                    try {
                        owner.startActivity(intent);
                    } catch (ActivityNotFoundException | SecurityException unavailable) {
                        Toast.makeText(owner, "Open the keyboard’s settings from Android Settings.",
                                Toast.LENGTH_SHORT).show();
                    }
                }));
                return;
            }
        } catch (SecurityException unavailable) {
            // The review is usable even if the device hides the IME list.
        }
    }

    private void showReview(LinearLayout page) {
        boolean file = draft.source == Source.FILE;
        views.section(page, draft.source.label);
        if (!file) views.addParagraph(page, draft.source == Source.APPLE
                ? "Apple keeps your settings private. Match the switches to Settings → General → Keyboard on your iPhone."
                : "Android settings can differ from your keyboard’s own preferences. Suggested values are estimates.");
        addComparison(page);
        if (draft.values.getBoolean("unsupported"))
            views.addParagraph(page, "Some languages have no matching We Board layout. Choose the ones you want below.");
        List<View> detected = new ArrayList<>(), suggested = new ArrayList<>();
        if (!file || !draft.languages.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (String id : draft.languages) names.add(Layouts.label(id));
            String origin = file ? "From file" : draft.values.getBoolean("phone_languages")
                    ? "Phone languages" : "Reported by Android";
            views.group(page, views.preferenceRow("Keyboards · " + origin, names.isEmpty()
                    ? "Keep current languages" : "Replace list with " + String.join(", ", names),
                    SettingsIcon.Kind.GLOBE, this::editLanguages));
        }
        for (Option option : Option.values()) {
            if (!draft.values.containsKey(option.key)) continue;
            PreferenceSwitch control = new PreferenceSwitch(owner, views);
            control.setContentDescription(option.label);
            control.setChecked(draft.values.getBoolean(option.key));
            control.setOnCheckedChangeListener((button, checked) -> draft.values.putBoolean(option.key, checked));
            LinearLayout row = views.preferenceRow(option.label, null, null, control::toggle);
            row.addView(control);
            if (file || draft.values.getBoolean("system_" + option.key)) detected.add(row);
            else suggested.add(row);
        }
        if (!detected.isEmpty()) {
            views.section(page, file ? "From file" : "From Android settings");
            views.group(page, detected.toArray(new View[0]));
        }
        if (!suggested.isEmpty()) {
            views.section(page, "Suggested settings");
            views.group(page, suggested.toArray(new View[0]));
        }
        views.addParagraph(page, "Only the settings shown here will change. Your dictionary stays as it is.");
        page.addView(views.button("Apply settings", () -> {
            draft.apply(preferences);
            draft = null;
            back();
            Toast.makeText(owner, "Keyboard settings applied", Toast.LENGTH_SHORT).show();
        }));
        page.addView(views.button("Cancel", this::back));
    }

    private void editLanguages() {
        List<String> selected = new ArrayList<>(draft.languages);
        String[] labels = new String[Layouts.ALL.size()];
        boolean[] checked = new boolean[labels.length];
        for (int index = 0; index < labels.length; index++) {
            String id = Layouts.ALL.get(index);
            labels[index] = Layouts.name(id);
            checked[index] = selected.contains(id);
        }
        new AlertDialog.Builder(owner).setTitle("Choose keyboards")
                .setMultiChoiceItems(labels, checked, (dialog, index, on) -> {
                    String id = Layouts.ALL.get(index);
                    if (on) selected.add(id); else selected.remove(id);
                }).setNegativeButton("Cancel", null)
                .setNeutralButton("Keep current", (dialog, which) -> {
                    draft.languages.clear();
                    refresh.run();
                }).setPositiveButton("Done", (dialog, which) -> {
                    draft.languages.clear();
                    draft.languages.addAll(selected);
                    refresh.run();
                }).show();
    }
}
