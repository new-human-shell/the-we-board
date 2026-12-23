package org.weboard.ime;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** A 24 dp outline icon. The navigation control has a 48 dp touch target. */
@SuppressLint("ViewConstructor")
final class SettingsIcon extends View {
    enum Kind { BACK, GLOBE, PREFERENCES, THEME, CORRECTIONS, GLIDE, VOICE, EMOJI, CLIPBOARD, KEYBOARD,
        DICTIONARY, PRIVACY, SHARE, ABOUT, HELP, AGENT }

    private final Kind kind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    SettingsIcon(Context context, Kind kind, int color) {
        super(context);
        this.kind = kind;
        paint.setColor(color);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
    }

    private void dot(Canvas c, float x, float y) {
        c.drawPoint(x, y, paint);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float density = getResources().getDisplayMetrics().density;
        c.save();
        c.translate(getWidth() / 2f, getHeight() / 2f);
        c.scale(density, density);
        c.translate(-12, -12);
        path.reset();
        switch (kind) {
            case AGENT -> {
                c.drawRoundRect(4, 6, 20, 20, 4, 4, paint);
                c.drawLine(12, 3, 12, 6, paint);
                c.drawLine(2, 11, 2, 15, paint);
                c.drawLine(22, 11, 22, 15, paint);
                c.drawLine(9, 11, 9, 13, paint);
                c.drawLine(15, 11, 15, 13, paint);
                c.drawLine(10, 16, 14, 16, paint);
            }
            case BACK -> {
                if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) c.scale(-1, 1, 12, 12);
                c.drawLine(5, 12, 19, 12, paint);
                path.moveTo(12, 5); path.lineTo(5, 12); path.lineTo(12, 19);
            }
            case GLOBE -> {
                c.drawCircle(12, 12, 9, paint);
                c.drawOval(8, 3, 16, 21, paint);
                c.drawLine(4, 9, 20, 9, paint);
                c.drawLine(4, 15, 20, 15, paint);
            }
            case PREFERENCES -> {
                for (int y = 6; y <= 18; y += 6) {
                    int x = y == 6 ? 15 : y == 12 ? 8 : 12;
                    c.drawLine(4, y, x - 3, y, paint);
                    c.drawLine(x + 3, y, 20, y, paint);
                    c.drawLine(x, y - 2, x, y + 2, paint);
                }
            }
            case THEME -> {
                path.moveTo(12, 21); path.cubicTo(0, 21, 0, 3, 12, 3);
                path.cubicTo(22, 3, 23, 15, 17, 15);
                path.cubicTo(10, 15, 18, 21, 12, 21);
                dot(c, 7, 12); dot(c, 9, 8); dot(c, 14, 7); dot(c, 17, 10);
            }
            case CORRECTIONS -> {
                path.moveTo(4, 16); path.lineTo(9, 4); path.lineTo(13, 14);
                c.drawLine(6, 12, 12, 12, paint);
                path.moveTo(12, 18); path.lineTo(15, 21); path.lineTo(21, 15);
            }
            case GLIDE -> {
                path.moveTo(3, 8); path.cubicTo(9, -2, 15, 3, 9, 10);
                path.cubicTo(0, 20, 7, 20, 11, 15);
                path.cubicTo(22, 3, 23, 16, 14, 16);
                path.cubicTo(9, 16, 14, 25, 21, 18);
            }
            case VOICE -> {
                c.drawRoundRect(9, 3, 15, 13, 3, 3, paint);
                c.drawArc(5, 3, 19, 17, 0, 180, false, paint);
                c.drawLine(12, 17, 12, 21, paint);
            }
            case EMOJI -> {
                c.drawCircle(12, 12, 9, paint);
                dot(c, 9, 10); dot(c, 15, 10);
                c.drawArc(7, 7, 17, 17, 38, 104, false, paint);
            }
            case CLIPBOARD -> {
                c.drawRoundRect(5, 5, 19, 21, 1, 1, paint);
                c.drawRoundRect(9, 3, 15, 7, 1, 1, paint);
                c.drawLine(8, 12, 16, 12, paint);
                c.drawLine(8, 16, 14, 16, paint);
            }
            case KEYBOARD -> {
                c.drawRoundRect(2, 5, 22, 19, 2, 2, paint);
                for (int i = 6; i <= 18; i += 4) { dot(c, i, 9); dot(c, i, 12); }
                c.drawLine(8, 15, 16, 15, paint);
            }
            case DICTIONARY -> {
                path.moveTo(12, 6); path.quadTo(7, 3, 2, 5); path.lineTo(2, 18);
                path.quadTo(7, 16, 12, 19); path.quadTo(17, 16, 22, 18);
                path.lineTo(22, 5); path.quadTo(17, 3, 12, 6); path.lineTo(12, 19);
                c.drawLine(15, 9, 19, 9, paint); c.drawLine(15, 13, 19, 13, paint);
            }
            case PRIVACY -> {
                path.moveTo(12, 3); path.lineTo(4, 6);
                path.quadTo(4, 18, 12, 21); path.quadTo(20, 18, 20, 6); path.close();
                c.drawCircle(12, 10, 1.5f, paint); c.drawLine(12, 12, 12, 15, paint);
            }
            case SHARE -> {
                c.drawCircle(6, 12, 2.5f, paint); c.drawCircle(18, 5, 2.5f, paint);
                c.drawCircle(18, 19, 2.5f, paint);
                c.drawLine(8, 11, 16, 6, paint); c.drawLine(8, 13, 16, 18, paint);
            }
            case ABOUT, HELP -> {
                c.drawCircle(12, 12, 9, paint);
                if (kind == Kind.ABOUT) {
                    dot(c, 12, 8); c.drawLine(12, 11, 12, 16, paint);
                } else {
                    path.moveTo(9, 10); path.cubicTo(9, 5, 18, 7, 14, 11);
                    path.lineTo(12, 13); path.lineTo(12, 14); dot(c, 12, 17);
                }
            }
        }
        c.drawPath(path, paint);
        c.restore();
    }
}
