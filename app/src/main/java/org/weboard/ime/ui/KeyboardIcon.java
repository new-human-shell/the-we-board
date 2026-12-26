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
    enum Kind { MIC, WRITE, TRANSLATE, UNDO, GIF, SIGN, STICKER, EDIT, RESIZE, SCAN, SHARE, HAND, TOOLS, THEME, CHEVRON, SHIFT, BACKSPACE, GLOBE, SETTINGS, ENTER, SEARCH, SEND, DONE, EMOJI, HIDE, PRIVATE, PASTE, BACK }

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
        int size = Math.round((icon == Kind.BACKSPACE || icon == Kind.SHIFT ? 30 : 24) * getResources().getDisplayMetrics().density);
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(size / 24f, size / 24f);
        paint.setColor(ink);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        path.reset();
        switch (icon) {
            case BACK:
                canvas.drawLine(4, 12, 20, 12, paint);
                path.moveTo(11, 5); path.lineTo(4, 12); path.lineTo(11, 19);
                canvas.drawPath(path, paint);
                break;
            case TOOLS:
                if (expanded) {
                    canvas.drawLine(6, 6, 18, 18, paint);
                    canvas.drawLine(18, 6, 6, 18, paint);
                } else {
                    paint.setStyle(Paint.Style.FILL);
                    for (int i = 3; i <= 13; i += 10) for (int j = 3; j <= 13; j += 10)
                        canvas.drawRoundRect(i,j,i+8,j+8,2,2,paint);
                }
                break;
            case MIC:
                paint.setStyle(Paint.Style.FILL);
                if (expanded) {
                    canvas.drawRoundRect(5,5,19,19,2,2,paint);
                    break;
                }
                canvas.drawRoundRect(9,2,15,14,3,3,paint);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawArc(6,5,18,17,0,180,false,paint);
                canvas.drawLine(12,17,12,21,paint);
                break;
            case WRITE:
                path.moveTo(9,20); path.lineTo(9,17); path.lineTo(18,8);
                path.lineTo(21,11); path.lineTo(12,20); path.close();
                canvas.drawPath(path,paint);
                paint.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 3; i++) {
                    canvas.save();
                    canvas.translate(i==0 ? 6 : i==1 ? 14 : 4, i==0 ? 7 : i==1 ? 4 : 15);
                    if (i>0) canvas.scale(.5f,.5f);
                    path.reset(); path.moveTo(-5,0); path.quadTo(0,0,0,-5);
                    path.quadTo(0,0,5,0); path.quadTo(0,0,0,5); path.quadTo(0,0,-5,0);
                    canvas.drawPath(path,paint);
                    canvas.restore();
                }
                break;
            case TRANSLATE:
                canvas.drawRoundRect(3,4,14,16,1,1,paint);
                canvas.drawRoundRect(11,8,21,20,1,1,paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRect(3,4,14,16,paint);
                paint.setTextSize(10);
                paint.setFakeBoldText(true);
                canvas.drawText("文",12,18,paint);
                paint.setColor(0xff38393a);
                canvas.drawText("G",4,14,paint);
                break;
            case UNDO:
                path.moveTo(8,6); path.lineTo(4,10); path.lineTo(8,14);
                path.moveTo(4,10); path.lineTo(14,10); path.cubicTo(21,10,21,18,14,18);
                path.lineTo(6,18); canvas.drawPath(path,paint);
                break;
            case EDIT:
                canvas.drawLine(12,3,12,21,paint);
                canvas.drawLine(8,3,16,3,paint);
                canvas.drawLine(8,21,16,21,paint);
                canvas.drawLine(4,12,6,10,paint); canvas.drawLine(4,12,6,14,paint);
                canvas.drawLine(20,12,18,10,paint); canvas.drawLine(20,12,18,14,paint);
                break;
            case GIF: case SIGN:
                paint.setStyle(Paint.Style.FILL);
                paint.setTextSize(11);
                paint.setFakeBoldText(true);
                paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(icon == Kind.GIF ? "GIF" : "Aa",12,16,paint);
                break;
            case RESIZE: case SCAN:
                for (int i=0;i<4;i++) {
                    canvas.rotate(90,12,12);
                    canvas.drawLine(3,3,3,8,paint);
                    canvas.drawLine(3,3,8,3,paint);
                    canvas.drawPoint(12,3,paint);
                }
                if (icon == Kind.SCAN) canvas.drawLine(6,12,18,12,paint);
                break;
            case STICKER:
                path.moveTo(3,3); path.lineTo(21,3); path.lineTo(21,15);
                path.lineTo(15,21); path.lineTo(3,21); path.close();
                canvas.drawPath(path,paint);
                canvas.drawPoint(8,9,paint); canvas.drawPoint(15,8,paint);
                canvas.drawArc(7,7,16,14,20,140,false,paint);
                canvas.drawLine(15,15,21,15,paint); canvas.drawLine(15,15,15,21,paint);
                break;
            case SHARE:
                canvas.drawLine(5,12,18,5,paint); canvas.drawLine(5,12,18,19,paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(5,12,3,paint); canvas.drawCircle(18,5,3,paint);
                canvas.drawCircle(18,19,3,paint);
                break;
            case HAND:
                canvas.drawRoundRect(3,6,21,18,2,2,paint);
                canvas.drawLine(9,6,9,18,paint); canvas.drawLine(12,12,18,12,paint);
                break;
            case THEME:
                path.moveTo(13,21); path.cubicTo(1,22,-1,3,12,3);
                path.cubicTo(22,3,25,16,15,15); path.quadTo(11,15,13,21);
                canvas.drawPath(path,paint);
                paint.setStrokeWidth(3);
                canvas.drawPoint(7,11,paint); canvas.drawPoint(10,7,paint);
                canvas.drawPoint(15,8,paint); canvas.drawPoint(18,11,paint);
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
                paint.setStrokeWidth(1.9f);
                canvas.drawCircle(12, 12, 9.6f, paint);
                rectangle.set(7.7f, 2.4f, 16.3f, 21.6f);
                canvas.drawOval(rectangle, paint);
                canvas.drawLine(3.2f, 8.4f, 20.8f, 8.4f, paint);
                canvas.drawLine(3.2f, 15.6f, 20.8f, 15.6f, paint);
                break;
            case SETTINGS:
                paint.setStrokeWidth(4);
                canvas.drawCircle(12, 12, 5.4f, paint);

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
