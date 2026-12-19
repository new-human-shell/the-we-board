package org.weboard.ime.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Draws the symbols used on function keys without relying on font glyphs. */
@SuppressLint("ViewConstructor") // The keyboard creates every icon with an explicit kind and color.
final class KeyboardIcon extends View {
    enum Kind { TOOLS, THEME, CHEVRON, SHIFT, BACKSPACE, GLOBE, SETTINGS, ENTER, SEARCH, SEND, DONE, EMOJI, HIDE, PRIVATE, PASTE }

    private final Kind icon;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rectangle = new RectF();
    private int ink;
    private boolean expanded;
    private int shiftState;

    KeyboardIcon(Context context, Kind icon, int ink) {
        super(context);
        this.icon = icon;
        this.ink = ink;
    }

    void setInk(int ink) {
        this.ink = ink;
        invalidate();
    }

    void setExpanded(boolean expanded) {
        if (this.expanded == expanded) return;
        this.expanded = expanded;
        invalidate();
    }

    void setShiftState(int shiftState) {
        this.shiftState = shiftState;
        invalidate();
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        int size = Math.round(24 * getResources().getDisplayMetrics().density);
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(size / 24f, size / 24f);
        paint.setColor(ink);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        path.reset();
        switch (icon) {
            case TOOLS:
                if (expanded) {
                    canvas.drawLine(6, 6, 18, 18, paint);
                    canvas.drawLine(18, 6, 6, 18, paint);
                } else {
                    rectangle.set(2, 5, 22, 19);
                    canvas.drawRoundRect(rectangle, 2, 2, paint);
                    for (int x = 6; x <= 18; x += 4) {
                        canvas.drawPoint(x, 9, paint);
                        canvas.drawPoint(x, 12, paint);
                    }
                    canvas.drawLine(8, 16, 16, 16, paint);
                }
                break;
            case THEME:
                canvas.drawCircle(12, 12, 8, paint);
                rectangle.set(4, 4, 20, 20);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawArc(rectangle, 90, 180, true, paint);
                break;
            case CHEVRON:
                path.moveTo(6, expanded ? 15 : 9);
                path.lineTo(12, expanded ? 9 : 15);
                path.lineTo(18, expanded ? 15 : 9);
                canvas.drawPath(path, paint);
                break;
            case BACKSPACE:
                path.moveTo(8, 5); path.lineTo(21, 5); path.lineTo(21, 19);
                path.lineTo(8, 19); path.lineTo(2, 12); path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(11, 9, 17, 15, paint); canvas.drawLine(17, 9, 11, 15, paint);
                break;
            case SHIFT:
                path.moveTo(12, 3); path.lineTo(21, 12); path.lineTo(16, 12);
                path.lineTo(16, 20); path.lineTo(8, 20); path.lineTo(8, 12);
                path.lineTo(3, 12); path.close();
                if (shiftState > 0) paint.setStyle(Paint.Style.FILL);
                canvas.drawPath(path, paint);
                if (shiftState == 2) {
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawLine(8, 23, 16, 23, paint);
                }
                break;
            case GLOBE:
                canvas.drawCircle(12, 12, 9, paint);
                rectangle.set(8, 3, 16, 21);
                canvas.drawOval(rectangle, paint);
                canvas.drawLine(3, 12, 21, 12, paint);
                rectangle.set(3, 3, 21, 16);
                canvas.drawArc(rectangle, 20, 140, false, paint);
                break;
            case SETTINGS:
                canvas.drawCircle(12, 12, 6, paint);
                canvas.drawCircle(12, 12, 2.1f, paint);
                for (int i = 0; i < 8; i++) {
                    canvas.save(); canvas.rotate(i * 45, 12, 12);
                    canvas.drawLine(12, 3, 12, 5, paint); canvas.restore();
                }
                break;
            case ENTER:
                path.moveTo(20, 5); path.lineTo(20, 14); path.lineTo(4, 14);
                path.moveTo(9, 9); path.lineTo(4, 14); path.lineTo(9, 19);
                canvas.drawPath(path, paint);
                break;
            case SEARCH:
                canvas.drawCircle(10, 10, 5.5f, paint);
                canvas.drawLine(14, 14, 20, 20, paint);
                break;
            case SEND:
                path.moveTo(3, 4); path.lineTo(21, 12); path.lineTo(3, 20);
                path.lineTo(7, 12); path.close();
                canvas.drawPath(path, paint);
                canvas.drawLine(7, 12, 15, 12, paint);
                break;
            case DONE:
                path.moveTo(5, 12); path.lineTo(10, 17); path.lineTo(19, 7);
                canvas.drawPath(path, paint);
                break;
            case EMOJI:
                canvas.drawCircle(12, 12, 8.5f, paint);
                rectangle.set(8, 9, 16, 16);
                canvas.drawArc(rectangle, 30, 120, false, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(9, 9.5f, 1, paint);
                canvas.drawCircle(15, 9.5f, 1, paint);
                break;
            case HIDE:
                rectangle.set(2, 3, 22, 15);
                canvas.drawRoundRect(rectangle, 2, 2, paint);
                for (int y = 6; y <= 9; y += 3) for (int x = 6; x <= 18; x += 4)
                    canvas.drawPoint(x, y, paint);
                canvas.drawLine(8, 12, 16, 12, paint);
                path.moveTo(8, 19); path.lineTo(12, 22); path.lineTo(16, 19);
                canvas.drawPath(path, paint);
                break;
            case PRIVATE:
                path.moveTo(5, 10); path.lineTo(8, 3); path.lineTo(16, 3); path.lineTo(19, 10);
                canvas.drawPath(path, paint); canvas.drawLine(2, 10, 22, 10, paint);
                canvas.drawCircle(7, 17, 4, paint); canvas.drawCircle(17, 17, 4, paint);
                canvas.drawLine(11, 16, 13, 16, paint);
                break;
            case PASTE:
                rectangle.set(5, 4, 20, 22);
                canvas.drawRoundRect(rectangle, 2, 2, paint);
                rectangle.set(9, 2, 16, 7);
                canvas.drawRoundRect(rectangle, 1, 1, paint);
                canvas.drawLine(9, 12, 16, 12, paint); canvas.drawLine(9, 16, 16, 16, paint);
                break;
        }
        canvas.restore();
    }
}
