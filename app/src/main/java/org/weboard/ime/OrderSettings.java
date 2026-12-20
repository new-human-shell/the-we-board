package org.weboard.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.Layouts;
import org.weboard.ime.data.Toolbar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Edit the order used by the globe and the toolbar without relying on drag gestures. */
final class OrderSettings {
    private final Activity activity;
    private final SettingsViews views;
    private final ImePreferences preferences;
    private final Runnable refresh;

    OrderSettings(Activity activity, SettingsViews views, ImePreferences preferences, Runnable refresh) {
        this.activity = activity;
        this.views = views;
        this.preferences = preferences;
        this.refresh = refresh;
    }

    void populate(LinearLayout content, boolean languages) {
        List<String> ids = new ArrayList<>(languages ? preferences.enabledLayouts() : preferences.toolbarOrder());
        List<View> rows = new ArrayList<>();
        String key = languages ? ImePreferences.ENABLED_LAYOUTS : ImePreferences.TOOLBAR_ORDER;
        String active = preferences.activeLayout();
        if (!languages) views.section(content, "Toolbar");
        for (int i = 0; i < ids.size(); i++) {
            if (!languages && i == Toolbar.VISIBLE) {
                views.group(content, rows.toArray(new View[0]));
                rows.clear();
                views.section(content, "More tools");
            }
            String id = ids.get(i);
            String label = languages ? Layouts.name(id) : Toolbar.label(id);
            LinearLayout row = views.preferenceRow(label, languages && active.equals(id) ? "Current keyboard" : null,
                    null, languages ? () -> select(ids, id) : null);
            row.addView(move(ids, key, label, i, -1));
            row.addView(move(ids, key, label, i, 1));
            rows.add(row);
        }
        views.group(content, rows.toArray(new View[0]));
        if (languages) {
            List<String> disabled = new ArrayList<>(Layouts.ALL);
            disabled.removeAll(ids);
            if (!disabled.isEmpty()) content.addView(views.button("Add keyboard", () -> {
                String[] available = new String[disabled.size()];
                for (int i = 0; i < available.length; i++) available[i] = Layouts.name(disabled.get(i));
                new AlertDialog.Builder(activity).setTitle("Add keyboard").setItems(available, (dialog, which) -> {
                    ids.add(disabled.get(which));
                    save(ids, key);
                }).setNegativeButton("Cancel", null).show();
            }));
        }
        content.addView(views.button(languages ? "Restore all keyboards" : "Restore default order", () -> {
            preferences.shared().edit().remove(key).apply();
            refresh.run();
        }));
    }

    private TextView move(List<String> ids, String key, String label, int index, int step) {
        TextView button = views.text(step < 0 ? "↑" : "↓", 22, views.accent);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription("Move " + label + (step < 0 ? " up" : " down"));
        button.setLayoutParams(new LinearLayout.LayoutParams(views.dp(48), views.dp(48)));
        int next = index + step;
        if (next < 0 || next >= ids.size()) button.setVisibility(View.INVISIBLE);
        else {
            button.setFocusable(true);
            button.setOnClickListener(view -> {
                Collections.swap(ids, index, next);
                save(ids, key);
            });
        }
        return button;
    }

    private void select(List<String> ids, String id) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle(Layouts.name(id))
                .setPositiveButton("Use keyboard", (d, which) -> {
                    preferences.setActiveLayout(id);
                    refresh.run();
                }).setNegativeButton("Cancel", null);
        if (ids.size() > 1) dialog.setNeutralButton("Remove", (d, which) -> {
            ids.remove(id);
            save(ids, ImePreferences.ENABLED_LAYOUTS);
        });
        dialog.show();
    }

    private void save(List<String> ids, String key) {
        SharedPreferences.Editor edit = preferences.shared().edit().putString(key, String.join(",", ids));
        if (ImePreferences.ENABLED_LAYOUTS.equals(key) && !ids.contains(preferences.activeLayout()))
            edit.putString(ImePreferences.ACTIVE_LAYOUT, ids.get(0));
        edit.apply();
        refresh.run();
    }
}
