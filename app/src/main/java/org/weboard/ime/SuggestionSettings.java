package org.weboard.ime;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.weboard.core.SuggestionLanguages;
import org.weboard.core.SuggestionLanguages.Pairs;
import org.weboard.core.SuggestionLanguages.Input;
import org.weboard.core.SuggestionLanguages.Output;
import org.weboard.ime.data.ImePreferences;

import java.util.ArrayList;
import java.util.List;

/** Keeps the input labels and row controls visible while the scripts scroll. */
final class SuggestionSettings {
    private final Context context;
    private final SettingsViews views;
    private final ImePreferences preferences;
    private final List<LanguageToggle> toggles = new ArrayList<>();

    SuggestionSettings(Context context, SettingsViews views, ImePreferences preferences) {
        this.context = context;
        this.views = views;
        this.preferences = preferences;
    }

    void populate(LinearLayout content) {
        LinearLayout card = views.card();
        float fontScale = context.getResources().getConfiguration().fontScale;
        int rowHeight = views.dp(Math.max(52, 38 * fontScale));
        LinearLayout han = views.row();
        addShortcut(han, SuggestionLanguages.column(Output.HANZI), "ASCII to Hanzi", rowHeight);
        addShortcut(han, SuggestionLanguages.column(Output.KANJI), "ASCII to Kanji", rowHeight);
        card.addView(han);

        LinearLayout korean = views.row();
        addShortcut(korean, SuggestionLanguages.column(Output.HANGUL), "ASCII to Hangul", rowHeight);
        addShortcut(korean, SuggestionLanguages.pair(Input.KOREAN, Output.HANGUL), "Korean readings", rowHeight);
        card.addView(korean);
        views.addParagraph(card, "Try g → ㄱ, ga → 가, han → 한 or hangul → 한글. Open the arrow above the keys for all matches.");

        LinearLayout cuneiform = views.row();
        addShortcut(cuneiform, SuggestionLanguages.row(Input.BOOK_SUMERIAN), inputName(Input.BOOK_SUMERIAN), rowHeight);
        addShortcut(cuneiform, SuggestionLanguages.OTHER_CUNEIFORM_READINGS, "Other cuneiform readings", rowHeight);
        card.addView(cuneiform);
        views.addParagraph(card, "English and A Taste of Cun cuneiform start enabled. Tap a row or column label to change the whole group.");
        LinearLayout matrix = views.row();
        matrix.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout inputs = views.column();
        int inputWidth = views.dp(Math.max(107, 84 * fontScale));
        int outputWidth = views.dp(Math.max(68, 63 * fontScale));
        int headerHeight = views.dp(Math.max(70, 62 * fontScale));
        matrix.addView(inputs, new LinearLayout.LayoutParams(inputWidth, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView directions = views.text("Output →\nASCII input ↓", 12, views.muted);
        directions.setGravity(Gravity.CENTER_VERTICAL);
        directions.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        inputs.addView(directions, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, headerHeight));
        for (Input input : Input.values()) {
            if (input == Input.BOOK_SUMERIAN) continue;
            String name = inputName(input);
            addToggle(inputs, SuggestionLanguages.row(input), name, "All suggestions from " + name,
                    inputWidth, rowHeight, false);
        }

        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setScrollbarFadingEnabled(false);
        scroll.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_INSET);
        scroll.setPadding(0, 0, 0, views.dp(7));
        LinearLayout columns = views.row();
        scroll.addView(columns);
        // Keep Hangul within the first screen on phones without changing stored pair IDs.
        List<Output> scripts = new ArrayList<>(java.util.Arrays.asList(Output.values()));
        scripts.remove(Output.HANGUL);
        scripts.add(1, Output.HANGUL);
        for (Output output : scripts) {
            String script = outputName(output);
            LinearLayout column = views.column();
            addToggle(column, SuggestionLanguages.column(output), script.replace("-", "-\n"), "All suggestions in " + script,
                    outputWidth, headerHeight, true);
            for (Input input : Input.values()) {
                if (input == Input.BOOK_SUMERIAN) continue;
                addToggle(column, SuggestionLanguages.pair(input, output), "", inputName(input) + " to " + script,
                        outputWidth, rowHeight, false);
            }
            columns.addView(column);
        }
        matrix.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(matrix);
        views.addParagraph(card, "Swipe across for more scripts. Proto-Sinaitic previews the early forms and inserts Egyptian mnemonic signs.");
        content.addView(card, views.cardParams());
        refresh();
    }

    private void addToggle(LinearLayout parent, Pairs group, String label, String description,
                           int width, int height, boolean header) {
        addToggle(parent, group, label, description, header,
                new LinearLayout.LayoutParams(width - views.dp(4), height - views.dp(4)));
    }

    private void addShortcut(LinearLayout parent, Pairs group, String label, int height) {
        addToggle(parent, group, label, label, false,
                new LinearLayout.LayoutParams(0, height - views.dp(4), 1));
    }

    private void addToggle(LinearLayout parent, Pairs group, String label, String description,
                           boolean header, LinearLayout.LayoutParams params) {
        LanguageToggle toggle = new LanguageToggle(group, label, description, header);
        toggle.setOnClickListener(view -> {
            preferences.toggleLanguagePairs(group);
            refresh();
        });
        params.setMargins(views.dp(2), views.dp(2), views.dp(2), views.dp(2));
        parent.addView(toggle, params);
        toggles.add(toggle);
    }

    private void refresh() {
        Pairs disabled = preferences.disabledLanguagePairs();
        for (LanguageToggle toggle : toggles) toggle.bind(disabled);
    }

    private static String inputName(Input input) {
        return switch (input) {
            case ENGLISH -> "English";
            case PINYIN -> "Mandarin Pinyin";
            case ROMAJI -> "Japanese Rōmaji";
            case SUMERIAN -> "Sumerian";
            case EGYPTIAN -> "Egyptian";
            case PROTO_SINAITIC -> "Proto-Sinaitic";
            case PALEO_HEBREW -> "Paleo-Hebrew";
            case KOREAN -> "Korean";
            case BOOK_SUMERIAN -> "A Taste of Cun readings";
        };
    }

    private static String outputName(Output output) {
        return switch (output) {
            case CUNEIFORM -> "Cuneiform";
            case EGYPTIAN -> "Egyptian";
            case PROTO_SINAITIC -> "Proto-Sinaitic";
            case PALEO_HEBREW -> "Paleo-Hebrew";
            case HANZI -> "Hanzi";
            case KANJI -> "Kanji";
            case HANGUL -> "Hangul";
            case OTHER -> "Other";
        };
    }

    @SuppressLint("ViewConstructor")
    private final class LanguageToggle extends CheckBox {
        private final Pairs group;
        private final String label;
        private final String description;
        private final boolean header;

        LanguageToggle(Pairs group, String label, String description, boolean header) {
            super(SuggestionSettings.this.context);
            this.group = group;
            this.label = label;
            this.description = description;
            this.header = header;
            setButtonDrawable(null);
            setPadding(views.dp(3), 0, views.dp(3), 0);
            setGravity(Gravity.CENTER);
            setTextSize(label.isEmpty() ? 20 : 12);
            setIncludeFontPadding(false);
            setFocusable(true);
        }

        void bind(Pairs disabled) {
            boolean on = !disabled.intersects(group);
            boolean mixed = !on && !disabled.contains(group);
            String mark = on ? "✓" : mixed ? "−" : "○";
            setChecked(on);
            setText(label.isEmpty() ? mark : header ? label + "\n" + mark : mark + "  " + label);
            setTextColor(on || mixed ? views.accent : views.muted);
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000),
                    views.shape(on || mixed ? views.accentSoft : views.background, 9), null));
            if (Build.VERSION.SDK_INT >= 30) {
                setStateDescription(mixed ? "Partly enabled" : on ? "On" : "Off");
                setContentDescription(description);
            } else {
                setContentDescription(mixed ? description + ", partly enabled" : description);
            }
        }
    }
}
