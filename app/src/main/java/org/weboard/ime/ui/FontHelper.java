package org.weboard.ime.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.text.style.ReplacementSpan;
import android.widget.TextView;

import org.weboard.core.Candidate;

import java.io.IOException;
import java.io.InputStream;

/** Supplies ancient-script fonts and early letter previews in the keyboard. */
public final class FontHelper {
    // The tiles follow the same 22-letter order as the dictionary's Unicode mnemonics.
    private static final String MNEMONICS = "𓃾𓉐𓌙𓉿𓀠𓌉𓏭𓉗𓄤𓂝𓂧𓍢𓈖𓆓𓊽𓁹𓂋𓇉𓎗𓁶𓌔𓏴";
    private static final int TILES_PER_ROW = 6;
    private static Bitmap earlyLetters;
    private static boolean triedEarlyLetters;

    private FontHelper() { }

    /** Decode once on the dictionary worker, before publishing the first suggestions. */
    public static void warmUp(Context context) {
        for (ScriptFont font : ScriptFont.values()) font.get(context);
        earlyLetters(context);
    }

    private enum ScriptFont {
        CUNEIFORM("NotoSansCuneiform-Regular.ttf"),
        EGYPTIAN("NotoSansEgyptianHieroglyphs-Regular.otf"),
        PHOENICIAN("NotoSansPhoenician-Regular.otf");

        private final String filename;
        private Typeface typeface;
        private boolean tried;

        ScriptFont(String filename) { this.filename = filename; }

        synchronized Typeface get(Context context) {
            if (!tried) {
                tried = true;
                try {
                    typeface = Typeface.createFromAsset(context.getAssets(), "fonts/" + filename);
                } catch (RuntimeException ignored) {
                    // Source builds can rely on system fallback if they omit the font assets.
                }
            }
            return typeface;
        }

        static ScriptFont forCodePoint(int cp) {
            if (cp >= 0x12000 && cp <= 0x1254f) return CUNEIFORM;
            if (cp >= 0x13000 && cp <= 0x1342f) return EGYPTIAN;
            if (cp >= 0x10900 && cp <= 0x1091f) return PHOENICIAN;
            return null;
        }
    }

    private static synchronized Bitmap earlyLetters(Context context) {
        if (!triedEarlyLetters) {
            triedEarlyLetters = true;
            try (InputStream stream = context.getAssets().open("proto-sinaitic-preview.png")) {
                earlyLetters = BitmapFactory.decodeStream(stream);
            } catch (IOException ignored) { }
        }
        return earlyLetters;
    }

    public static CharSequence styled(Context context, CharSequence value) {
        return styled(context, value, false);
    }

    private static CharSequence styled(Context context, CharSequence value, boolean protoSinaitic) {
        if (value == null) return "";
        SpannableString result = null;
        Bitmap tiles = protoSinaitic ? earlyLetters(context) : null;
        for (int i = 0; i < value.length();) {
            int cp = Character.codePointAt(value, i);
            int end = i + Character.charCount(cp);
            int mnemonic = tiles == null ? -1 : MNEMONICS.indexOf(cp);
            if (mnemonic >= 0) {
                if (result == null) result = new SpannableString(value);
                result.setSpan(new EarlyLetterSpan(tiles, MNEMONICS.codePointCount(0, mnemonic)),
                        i, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                ScriptFont script = ScriptFont.forCodePoint(cp);
                if (script != null) {
                    while (end < value.length() && ScriptFont.forCodePoint(Character.codePointAt(value, end)) == script
                            && (tiles == null || MNEMONICS.indexOf(Character.codePointAt(value, end)) < 0)) {
                        end += Character.charCount(Character.codePointAt(value, end));
                    }
                    Typeface font = script.get(context);
                    if (font != null) {
                        if (result == null) result = new SpannableString(value);
                        result.setSpan(new FontSpan(font), i, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
            }
            i = end;
        }
        return result == null ? value : result;
    }

    public static void apply(TextView view, CharSequence value) {
        view.setText(styled(view.getContext(), value));
    }

    static void apply(TextView view, Candidate candidate) {
        view.setText(styled(view.getContext(), candidate.output, candidate.protoSinaitic));
    }

    private static final class FontSpan extends MetricAffectingSpan {
        private final Typeface font;
        FontSpan(Typeface font) { this.font = font; }
        @Override public void updateDrawState(TextPaint paint) { paint.setTypeface(font); }
        @Override public void updateMeasureState(TextPaint paint) { paint.setTypeface(font); }
    }

    private static final class EarlyLetterSpan extends ReplacementSpan {
        private final Bitmap tiles;
        private final Rect tile;
        private final RectF bounds = new RectF();
        private final Paint ink = new Paint(Paint.FILTER_BITMAP_FLAG);

        EarlyLetterSpan(Bitmap tiles, int index) {
            this.tiles = tiles;
            int size = tiles.getWidth() / TILES_PER_ROW;
            int x = index % TILES_PER_ROW * size;
            int y = index / TILES_PER_ROW * size;
            tile = new Rect(x, y, x + size, y + size);
        }

        @Override public int getSize(Paint paint, CharSequence text, int start, int end,
                                     Paint.FontMetricsInt metrics) {
            return (int) Math.ceil(paint.getTextSize());
        }

        @Override public void draw(Canvas canvas, CharSequence text, int start, int end,
                                   float x, int top, int baseline, int bottom, Paint paint) {
            float size = paint.getTextSize();
            float y = baseline + (paint.ascent() + paint.descent() - size) / 2;
            bounds.set(x, y, x + size, y + size);
            ink.setColorFilter(new PorterDuffColorFilter(paint.getColor(), PorterDuff.Mode.SRC_IN));
            canvas.drawBitmap(tiles, tile, bounds, ink);
        }
    }
}
