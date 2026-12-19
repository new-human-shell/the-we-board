package org.weboard.ime;

import android.app.Instrumentation;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Debug;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.weboard.core.Candidate;
import org.weboard.ime.ui.KeyboardPanel;

import java.util.Arrays;
import java.util.Locale;

/** Measure tap dispatch on ART, excluding the editor, motor, drawing and screen refresh. */
public final class TouchBenchmark extends Instrumentation implements KeyboardPanel.Listener {
    private static final String SAMPLE = "weboardwomannanskymunus";
    private static final int WARMUP = 100;
    private static final int ROUNDS = 120;
    private static final int COUNT = ROUNDS * SAMPLE.length();
    private final StringBuilder typed = new StringBuilder();
    private final Rect[] keys = new Rect[SAMPLE.length()];
    private final long[] down = new long[COUNT];
    private final long[] up = new long[COUNT];
    private final long[] total = new long[COUNT];
    private final long[] cpu = new long[COUNT];
    private KeyboardPanel panel;
    private int presses;

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        runOnMainSync(this::layout);
        for (int round = -WARMUP; round < ROUNDS; round++) {
            int index = round;
            runOnMainSync(() -> sample(index));
        }
        Bundle result = new Bundle();
        result.putString("stream", "\n" + COUNT + " taps, " + presses + " press callbacks including warmup\n"
                + report("down", down) + report("up", up) + report("total", total) + report("cpu", cpu));
        finish(-1, result);
    }

    private void layout() {
        panel = new KeyboardPanel(getTargetContext(), this);
        int width = panel.getResources().getDisplayMetrics().widthPixels;
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED);
        panel.layout(0, 0, panel.getMeasuredWidth(), panel.getMeasuredHeight());
        for (int i = 0; i < keys.length; i++) {
            View key = findKey(panel, SAMPLE.substring(i, i + 1));
            if (key == null) throw new AssertionError("Missing " + SAMPLE.charAt(i));
            keys[i] = new Rect(0, 0, key.getWidth(), key.getHeight());
            panel.offsetDescendantRectToMyCoords(key, keys[i]);
        }
    }

    private View findKey(View view, String label) {
        if (view instanceof TextView text && label.contentEquals(text.getText())) return view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findKey(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void sample(int round) {
        typed.setLength(0);
        for (int i = 0; i < keys.length; i++) {
            int x = keys[i].centerX(), y = keys[i].centerY();
            long now = SystemClock.uptimeMillis();
            MotionEvent press = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
            MotionEvent release = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, x, y, 0);
            long initialCpu = Debug.threadCpuTimeNanos();
            long start = System.nanoTime();
            panel.dispatchTouchEvent(press);
            long split = System.nanoTime();
            panel.dispatchTouchEvent(release);
            long end = System.nanoTime();
            long finalCpu = Debug.threadCpuTimeNanos();
            if (round >= 0) {
                int j = round * keys.length + i;
                down[j] = split - start;
                up[j] = end - split;
                total[j] = end - start;
                cpu[j] = finalCpu - initialCpu;
            }
            press.recycle();
            release.recycle();
        }
        if (!SAMPLE.contentEquals(typed)) throw new AssertionError(typed.toString());
    }

    private String report(String label, long[] times) {
        Arrays.sort(times);
        return String.format(Locale.ROOT, "%s p50/p95/p99 us: %.1f/%.1f/%.1f\n", label,
                times[COUNT / 2] / 1000., times[COUNT * 95 / 100] / 1000., times[COUNT * 99 / 100] / 1000.);
    }

    @Override public void onKeyPress(int sound) { presses++; }
    @Override public void onText(String text) { typed.append(text); }
    @Override public void onBackspace() { }
    @Override public void onSpace() { }
    @Override public void onEnter() { }
    @Override public void onShift(boolean lock) { }
    @Override public void onCandidate(Candidate candidate) { }
    @Override public void onRawText() { }
    @Override public void onSettings() { }
    @Override public void onSwitchIme() { }
    @Override public void onModeToggle() { }
    @Override public void onCursorMove(int delta) { }
    @Override public void onToggleIncognito() { }
    @Override public void onPaste() { }
    @Override public void onHideKeyboard() { }
}
