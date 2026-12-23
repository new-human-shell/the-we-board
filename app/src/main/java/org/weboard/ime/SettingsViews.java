package org.weboard.ime;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.text.TextUtils;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colors and native view defaults shared by the launcher pages. */
final class SettingsViews {
    private final Context context;
    final int background, surface, ink, muted, accent, accentSoft, icon, checkedThumb, inactive;
    private final int border;
    private java.util.Map<String, org.json.JSONObject> labels = java.util.Collections.emptyMap();

    void refreshLabels(java.util.function.BooleanSupplier connected) {
        labels = org.weboard.ime.data.KeyboardTools.labels(context, connected);
    }

    SettingsViews(Context context, boolean dark) {
        this.context = context;
        background = dark ? 0xff2a2a2c : 0xfff3f4f9;
        surface = dark ? 0xff46454a : 0xffffffff;
        ink = dark ? 0xffe4e4e6 : 0xff1b1b1e;
        muted = dark ? 0xffccccce : 0xff4a4950;
        icon = dark ? 0xff939397 : 0xff626269;
        accent = dark ? 0xff93b8ff : 0xff305ca7;
        accentSoft = dark ? 0xff3f4660 : 0xffe1eaff;
        checkedThumb = dark ? 0xff1c3b7b : 0xffffffff;
        inactive = dark ? 0xffaaa9ae : 0xff77767b;
        border = dark ? 0xff79787d : 0xffdadde5;
    }

    View icon(SettingsIcon.Kind kind, int color) {
        SettingsIcon view = new SettingsIcon(context, kind, color);
        if (kind == SettingsIcon.Kind.BACK) {
            GradientDrawable circle = shape(surface, 20);
            android.graphics.drawable.InsetDrawable inset =
                    new android.graphics.drawable.InsetDrawable(circle, dp(4));
            view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), inset, null));
        } else view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    void section(LinearLayout container, String title) {
        TextView section = text(title, 14, accent);
        section.setPaddingRelative(dp(8), dp(18), 0, dp(10));
        container.addView(section);
    }

    // Adjacent preferences share a silhouette, with a narrow gap between touch targets.
    void group(LinearLayout parent, View... rows) {
        LinearLayout group = column();
        int outer = dp(20), inner = dp(4);
        for (int i = 0; i < rows.length; i++) {
            View row = rows[i];
            int top = i == 0 ? outer : inner;
            int bottom = i == rows.length - 1 ? outer : inner;
            GradientDrawable shape = shape(surface, 0);
            shape.setCornerRadii(new float[]{top,top,top,top,bottom,bottom,bottom,bottom});
            row.setBackground(shape);
            row.setClipToOutline(true);
            if (row.isClickable()) row.setForeground(new RippleDrawable(
                    ColorStateList.valueOf((accent & 0x00ffffff) | 0x22000000), null, shape(Color.WHITE, inner)));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i != 0) params.topMargin = dp(2);
            group.addView(row, params);
        }
        LinearLayout.LayoutParams params = cardParams();
        params.bottomMargin = dp(4);
        parent.addView(group, params);
    }

    LinearLayout card() {
        LinearLayout card = column();
        card.setPadding(dp(17), dp(16), dp(17), dp(16));
        card.setBackground(shape(surface, 22));
        return card;
    }

    LinearLayout preferenceRow(String title, String detail, SettingsIcon.Kind kind, Runnable action) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(72));
        line.setPaddingRelative(dp(kind == null ? 16 : 20), dp(14), dp(16), dp(14));
        if (kind != null) {
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(24), dp(24));
            iconParams.setMarginEnd(dp(24));
            line.addView(icon(kind, icon), iconParams);
        }
        LinearLayout words = column();
        words.setPaddingRelative(0, 0, dp(8), 0);
        org.json.JSONObject style = kind == null ? null : labels.get(kind.name().toLowerCase(java.util.Locale.ROOT));
        int size = 16, subSize = 14, color = ink, subColor = muted;
        if (style != null) {
            title = style.optString("title", title);
            detail = style.optString("subtitle", detail);
            size = style.optInt("size", size);
            subSize = style.optInt("subtitleSize", subSize);
            if (style.has("color")) color = Color.parseColor(style.optString("color"));
            if (style.has("subtitleColor")) subColor = Color.parseColor(style.optString("subtitleColor"));
        }
        words.addView(text(title, size, color));
        if (detail != null && !detail.isEmpty()) {
            TextView description = text(detail, subSize, subColor);
            if (kind == SettingsIcon.Kind.GLOBE) {
                description.setMaxLines(2);
                description.setEllipsize(TextUtils.TruncateAt.END);
            }
            words.addView(description);
        }
        line.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (action != null) {
            line.setFocusable(true);
            line.setOnClickListener(view -> action.run());
        }
        return line;
    }

    TextView addParagraph(LinearLayout container, String value) {
        TextView paragraph = text(value, 14, muted);
        paragraph.setLineSpacing(dp(2), 1f);
        paragraph.setPadding(0, dp(8), 0, dp(7));
        container.addView(paragraph);
        return paragraph;
    }

    Button button(String title, Runnable action) {
        Button button = new Button(context);
        button.setText(title);
        button.setTextSize(13);
        button.setTextColor(accent);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(9), dp(6), dp(9), dp(6));
        button.setBackground(shape(accentSoft, 18));
        button.setStateListAnimator(null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        params.setMargins(0, dp(5), 0, dp(5));
        button.setLayoutParams(params);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    EditText editText(String hint) {
        EditText edit = new EditText(context);
        edit.setHint(hint);
        edit.setTextColor(ink);
        edit.setHintTextColor(muted);
        edit.setTextSize(15);
        edit.setPadding(dp(13), dp(10), dp(13), dp(10));
        GradientDrawable field = shape(background, 13);
        field.setStroke(dp(1), border);
        edit.setBackground(field);
        return edit;
    }

    TextView text(String value, int size, int color) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        return new LinearLayout(context);
    }

    GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        return params;
    }

    LinearLayout.LayoutParams fieldParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(5), 0, dp(5));
        return params;
    }

    LinearLayout.LayoutParams weightedButton() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1);
        params.setMargins(dp(3), 0, dp(3), 0);
        return params;
    }
}
