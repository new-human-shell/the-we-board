package org.weboard.ime;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.CheckBox;
import android.widget.Switch;

/** A checked state stays distinguishable without color. */
@SuppressLint("ViewConstructor")
final class PreferenceSwitch extends CheckBox {
    private final SettingsViews views;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    PreferenceSwitch(Context context, SettingsViews views) {
        super(context);
        this.views = views;
        setButtonDrawable(null);
        setBackground(null);
        setLayoutParams(new android.widget.LinearLayout.LayoutParams(views.dp(52), views.dp(48)));
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override public void setChecked(boolean checked) {
        super.setChecked(checked);
        // With no native button drawable, a state change needs a fresh canvas.
        invalidate();
    }

    @Override public CharSequence getAccessibilityClassName() { return Switch.class.getName(); }

    @Override protected void onDraw(Canvas c) {
        c.save();
        float scale = getResources().getDisplayMetrics().density;
        c.translate(getWidth() / 2f, getHeight() / 2f);
        c.scale(scale, scale);
        boolean on = isChecked();
        paint.setColor(on ? views.accent : views.inactive);
        paint.setStrokeWidth(2);
        paint.setStyle(on ? Paint.Style.FILL : Paint.Style.STROKE);
        int inset = on ? 0 : 1;
        c.drawRoundRect(-26 + inset, -16 + inset, 26 - inset, 16 - inset, 16, 16, paint);
        boolean right = on != (getLayoutDirection() == LAYOUT_DIRECTION_RTL);
        c.translate(right ? 10 : -10, 0);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(on ? views.checkedThumb : views.inactive);
        c.drawCircle(0, 0, 12, paint);
        paint.setStrokeWidth(1.4f);
        paint.setColor(on ? views.accent : views.surface);
        if (on) {
            c.drawLine(-5, 0, -2, 3, paint);
            c.drawLine(-2, 3, 5, -4, paint);
        } else {
            c.drawLine(-4, -4, 4, 4, paint);
            c.drawLine(-4, 4, 4, -4, paint);
        }
        c.restore();
    }
}
