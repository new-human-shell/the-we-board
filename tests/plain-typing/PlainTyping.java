package org.weboard.typingprobe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.Spanned;
import android.text.style.UnderlineSpan;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import java.util.ArrayDeque;
import java.util.Locale;

/** Tap the installed IME in a separate process and inspect an ordinary Android editor. */
public final class PlainTyping extends Instrumentation {
    public static final class Editor extends Activity {
        EditText field;
        @Override public void onCreate(Bundle state) {
            super.onCreate(state);
            field = new EditText(this);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
            setContentView(field);
            field.requestFocus();
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        @Override public void onWindowFocusChanged(boolean focused) {
            super.onWindowFocusChanged(focused);
            if (focused) field.post(() -> getSystemService(InputMethodManager.class).showSoftInput(field, 0));
        }
    }

    private UiAutomation ui;
    private Editor editor;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            ui = getUiAutomation();
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            ui.setServiceInfo(info);
            editor = (Editor) startActivitySync(new Intent(getTargetContext(), Editor.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            find("t");
            SystemClock.sleep(400);
            press("t", "t");
            press("e", "te");
            press("h", "teh");
            find("the");
            press("space", "the ");
            press("delete", "teh");
            press("delete", "te");
            press("h", "teh");
            press("the", "the ");
            result.putString("result", "PASS plain typing, correction, undo and suggestion");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("error", failure.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private Rect find(String key) {
        StringBuilder seen = new StringBuilder();
        long until = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < until) {
            seen.setLength(0);
            for (AccessibilityWindowInfo window : ui.getWindows()) {
                if (window.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null) continue;
                ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
                queue.add(root);
                while (!queue.isEmpty()) {
                    AccessibilityNodeInfo n = queue.removeFirst();
                    if (n.isVisibleToUser() && "org.weboard.ime.preview".contentEquals(String.valueOf(n.getPackageName()))) {
                        String text = String.valueOf(n.getText()).toLowerCase(Locale.ROOT);
                        String desc = String.valueOf(n.getContentDescription()).toLowerCase(Locale.ROOT);
                        seen.append(' ').append(text).append('/').append(desc);
                        if (key.equals("the") ? desc.equals("the, teh") :
                                desc.equals(key) || desc.startsWith(key + ", hold for ")
                                || (text.equals(key) && desc.equals("null"))
                                || (key.equals("space") && desc.startsWith("space."))) {
                            Rect b = new Rect();
                            n.getBoundsInScreen(b);
                            if (!b.isEmpty()) return b;
                        }
                    }
                    for (int i = 0; i < n.getChildCount(); i++) {
                        AccessibilityNodeInfo child = n.getChild(i);
                        if (child != null) queue.addLast(child);
                    }
                }
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("Missing key " + key + " in " + seen);
    }

    private void press(String key, String wanted) {
        Rect b = find(key);
        long start = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
                    b.centerX(), b.centerY(), 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            if (!ui.injectInputEvent(event, true)) throw new AssertionError("tap failed " + key);
            event.recycle();
        }
        String[] state = new String[2];
        do {
            SystemClock.sleep(100);
            runOnMainSync(() -> {
                Editable e = editor.field.getText();
                state[0] = e.toString();
                for (Object span : e.getSpans(0, e.length(), Object.class)) {
                    if (span instanceof UnderlineSpan || (e.getSpanFlags(span) & Spanned.SPAN_COMPOSING) != 0)
                        state[1] = "unwanted span " + span.getClass().getName();
                }
            });
            if (state[1] != null) throw new AssertionError(key + " " + state[1]);
            if (wanted.equals(state[0])) return;
        } while (SystemClock.uptimeMillis() - start < 4500);
        throw new AssertionError(key + " expected [" + wanted + "] got [" + state[0] + "]");
    }
}
