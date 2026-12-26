package org.weboard.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.inputmethodservice.InputMethodService.Insets;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.weboard.ime.ui.KeyboardPanel;

/** The same keyboard in both modes. Only the movable tray receives touches when floating. */
final class FloatingKeyboard extends FrameLayout {
    private final SharedPreferences position;
    private final LinearLayout tray;
    private final KeyboardPanel panel;
    private final Handle handle;
    private final Runnable handleFeedback;
    private final int[] location = new int[2];
    private boolean floating;
    private float horizontal, vertical;
    private int left, top, travelX, travelY;
    private int systemLeft, systemRight, systemTop, systemBottom;

    FloatingKeyboard(KeyboardPanel panel, Runnable handleFeedback) {
        super(panel.getContext());
        this.panel = panel;
        this.handleFeedback = handleFeedback;
        position = getContext().getSharedPreferences("floating_keyboard", Context.MODE_PRIVATE);
        horizontal = position.getFloat("x", .5f);
        vertical = position.getFloat("y", .72f);
        tray = new LinearLayout(getContext());
        tray.setOrientation(LinearLayout.VERTICAL);
        tray.setPivotX(0);
        tray.setPivotY(0);
        tray.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(18));
            }
        });
        tray.addView(panel, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        handle = new Handle(getContext());
        tray.addView(handle, LayoutParams.MATCH_PARENT, dp(30));
        addView(tray, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        setOnApplyWindowInsetsListener((view, insets) -> {
            if (floating && Build.VERSION.SDK_INT >= 35) {
                android.graphics.Insets bars = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                if (systemLeft != bars.left || systemRight != bars.right
                        || systemTop != bars.top || systemBottom != bars.bottom) {
                    systemLeft = bars.left;
                    systemRight = bars.right;
                    systemTop = bars.top;
                    systemBottom = bars.bottom;
                    requestLayout();
                }
                return WindowInsets.CONSUMED;
            }
            return insets;
        });
        setFloating(position.getBoolean("floating", false));
    }

    boolean isFloating() { return floating; }

    void toggle() {
        setFloating(!floating);
        position.edit().putBoolean("floating", floating).apply();
    }

    private void setFloating(boolean enabled) {
        floating = enabled;
        handle.setVisibility(enabled ? VISIBLE : GONE);
        tray.setClipToOutline(enabled);
        tray.setElevation(enabled ? dp(9) : 0);
        if (enabled) panel.setPadding(0, 0, 0, 0);
        requestApplyInsets();
        requestLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (!floating) {
            tray.setScaleX(1);
            tray.setScaleY(1);
            super.onMeasure(widthSpec, heightSpec);
            return;
        }
        int width = MeasureSpec.getSize(widthSpec);
        int height = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED
                ? getResources().getDisplayMetrics().heightPixels : MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, height);
        int availableWidth = Math.max(1, width - systemLeft - systemRight);
        int availableHeight = Math.max(1, height - systemTop - systemBottom);
        int keyboardWidth = Math.min(dp(340), Math.round(availableWidth * .82f));
        tray.measure(MeasureSpec.makeMeasureSpec(keyboardWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        float scale = Math.min(1, (float) availableHeight / tray.getMeasuredHeight());
        tray.setScaleX(scale);
        tray.setScaleY(scale);
        travelX = availableWidth - Math.round(scale * keyboardWidth);
        travelY = availableHeight - Math.round(scale * tray.getMeasuredHeight());
        left = systemLeft;
        top = systemTop;
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (!floating) {
            super.onLayout(changed, l, t, r, b);
            return;
        }
        int x = left + Math.round(horizontal * travelX);
        int y = top + Math.round(vertical * travelY);
        tray.layout(x, y, x + tray.getMeasuredWidth(), y + tray.getMeasuredHeight());
    }

    /** Leave the editor full-size and let taps outside the tray reach the app. */
    void applyInsets(Insets insets) {
        if (!floating || !isShown()) return;
        tray.getLocationInWindow(location);
        insets.contentTopInsets = insets.visibleTopInsets = getRootView().getHeight();
        insets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
        insets.touchableRegion.set(location[0], location[1],
                location[0] + Math.round(tray.getWidth() * tray.getScaleX()),
                location[1] + Math.round(tray.getHeight() * tray.getScaleY()));
    }

    private int dp(int size) { return Math.round(getResources().getDisplayMetrics().density * size); }

    private final class Handle extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int slop;
        private float downX, downY, startX, startY;
        private boolean moving;

        Handle(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
            setContentDescription("Move keyboard. Tap to dock.");
            setSoundEffectsEnabled(false);
            setOnClickListener(v -> { handleFeedback.run(); toggle(); });
        }

        @Override protected void onDraw(Canvas canvas) {
            int color = ((ColorDrawable) panel.getBackground()).getColor();
            canvas.drawColor(color);
            paint.setColor(android.graphics.Color.luminance(color) < .5f ? 0xffc4c7c5 : 0xff545965);
            float x = getWidth() / 2f, y = getHeight() / 2f;
            canvas.drawRoundRect(x - dp(31), y - dp(2), x + dp(31), y + dp(2), dp(2), dp(2), paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = horizontal;
                    startY = vertical;
                    moving = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (!moving && Math.hypot(dx, dy) > slop) {
                        moving = true;
                        handleFeedback.run();
                    }
                    if (moving) {
                        if (travelX > 0) horizontal = Math.max(0, Math.min(1, startX + dx / travelX));
                        if (travelY > 0) vertical = Math.max(0, Math.min(1, startY + dy / travelY));
                        requestLayout();
                    }
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        if (!moving) performClick();
                        else if (vertical == 1 && dy > slop) toggle();
                        else position.edit().putFloat("x", horizontal).putFloat("y", vertical).apply();
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    horizontal = startX;
                    vertical = startY;
                    requestLayout();
                    break;
                default:
                    break;
            }
            return true;
        }

        @Override public boolean performClick() {
            return super.performClick();
        }
    }
}
