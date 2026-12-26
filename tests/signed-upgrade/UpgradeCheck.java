package org.weboard.upgradecheck;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** External UI test. The helper has its own package, process, storage and signing key. */
public final class UpgradeCheck extends Instrumentation {
    private static final String BOARD = "org.weboard.ime.preview";
    private static final String PROBE = "org.weboard.upgradecheck";
    private static final String TRIGGER = "zqwx";
    private static final String OUTPUT = "Luna 𒀭 signed upgrade";
    private static final int APP = AccessibilityWindowInfo.TYPE_APPLICATION;
    private static final int IME = AccessibilityWindowInfo.TYPE_INPUT_METHOD;
    private static final long WAIT = 45000;
    private UiAutomation device;
    private String phase;
    private String step = "start";

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        phase = args.getString("phase", "verify");
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            device = getUiAutomation();
            AccessibilityServiceInfo info = device.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            device.setServiceInfo(info);
            settingsHome();
            clickLabel("Preferences");
            boolean seed = phase.equals("seed");
            for (String label : new String[]{"Number row", "Comma key"}) {
                step = "toggle " + label;
                Predicate<AccessibilityNodeInfo> toggle = n -> n.isCheckable() && label.contentEquals(str(n.getContentDescription()));
                AccessibilityNodeInfo control = find(APP, BOARD, toggle, false);
                if (seed) {
                    check(control.isChecked(), label + " should start enabled");
                    tap(control);
                }
                find(APP, BOARD, n -> toggle.test(n) && !n.isChecked(), false);
                report(label + " = false");
            }
            settingsHome();
            clickLabel("We Board");
            Predicate<AccessibilityNodeInfo> weBoard = n -> n.isCheckable() && str(n.getContentDescription()).equals("Use We Board suggestions");
            AccessibilityNodeInfo enabled = find(APP, BOARD, weBoard, false);
            if (!enabled.isChecked() && seed) tap(enabled);
            find(APP, BOARD, n -> weBoard.test(n) && n.isChecked(), false);
            clickLabel("Dictionary");
            if (seed) {
                clickLabel("+ Entry");
                setField("Keyword", TRIGGER);
                setField("Output", OUTPUT);
                clickLabel("Save");
            }
            setField("Search triggers", TRIGGER);
            step = "confirm saved mapping in dictionary";
            find(APP, BOARD, n -> str(n.getContentDescription()).startsWith(TRIGGER + ", " + OUTPUT)
                    || OUTPUT.equals(str(n.getText())), false);
            report("dictionary " + TRIGGER + " → " + OUTPUT);
            step = "select keyboard";
            shell("ime enable " + BOARD + "/org.weboard.ime.WeboardService");
            shell("ime set " + BOARD + "/org.weboard.ime.WeboardService");
            shell("am start -W -n " + PROBE + "/.Editor");
            AccessibilityNodeInfo field = find(APP, PROBE, n -> n.isEditable(), false);
            tap(field);
            for (char letter : TRIGGER.toCharArray()) {
                step = "type " + letter;
                String key = String.valueOf(letter);
                tap(find(IME, BOARD, n -> (str(n.getText()).equalsIgnoreCase(key)
                        || str(n.getContentDescription()).toLowerCase(java.util.Locale.ROOT).startsWith(key + ", hold for")), false));
            }
            step = "expand suggestions";
            tap(find(IME, BOARD, n -> str(n.getContentDescription()).startsWith("Expand all ")
                    && n.isEnabled(), false));
            step = "tap custom candidate";
            tap(find(IME, BOARD, n -> str(n.getContentDescription()).startsWith(OUTPUT + ",")
                    || str(n.getText()).equals(OUTPUT), false));
            step = "read inserted text in host editor";
            find(APP, PROBE, n -> n.isEditable() && OUTPUT.equals(str(n.getText())), false);
            report("live keyboard inserted " + OUTPUT);
            result.putString("result", "PASS " + phase);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable e) {
            result.putString("error", step + ": " + e);
            result.putString("result", "FAIL " + phase);
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void settingsHome() throws Exception {
        step = "open settings index";
        shell("am force-stop " + BOARD);
        shell("am start -W -n " + BOARD + "/org.weboard.ime.SettingsActivity --ez org.weboard.ime.OPEN_SETTINGS true");
    }

    private static String str(CharSequence text) { return text == null ? "" : text.toString(); }

    private void clickLabel(String label) {
        step = "open " + label;
        tap(find(APP, BOARD, n -> label.equalsIgnoreCase(str(n.getText())), true));
    }

    private void setField(String hint, String text) {
        step = "enter " + hint;
        AccessibilityNodeInfo field = find(APP, BOARD, n -> n.isEditable()
            && (str(n.getHintText()).startsWith(hint) || str(n.getText()).startsWith(hint)), false);
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "set text " + hint);
    }

    private AccessibilityNodeInfo find(int type, String pkg, Predicate<AccessibilityNodeInfo> matches, boolean scroll) {
        long deadline = SystemClock.uptimeMillis() + WAIT;
        long nextScroll = SystemClock.uptimeMillis() + 700;
        List<String> labels = new ArrayList<>();
        while (SystemClock.uptimeMillis() < deadline) {
            List<AccessibilityNodeInfo> scrollers = new ArrayList<>();
            labels.clear();
            for (AccessibilityWindowInfo window : device.getWindows()) {
                AccessibilityNodeInfo root = window.getRoot();
                if (window.getType() != type || root == null || !pkg.equals(str(root.getPackageName()))) continue;
                ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
                queue.add(root);
                while (!queue.isEmpty()) {
                    AccessibilityNodeInfo node = queue.removeFirst();
                    if (node.isVisibleToUser()) {
                        if (matches.test(node)) return node;
                        if (node.isScrollable()) scrollers.add(node);
                        String label = str(node.getText()) + str(node.getContentDescription());
                        if (!label.isEmpty() && labels.size() < 90) labels.add(label);
                    }
                    for (int i = 0; i < node.getChildCount(); i++) {
                        AccessibilityNodeInfo child = node.getChild(i);
                        if (child != null) queue.addLast(child);
                    }
                }
            }
            if (scroll && SystemClock.uptimeMillis() > nextScroll && !scrollers.isEmpty()) {
                scrollers.get(0).performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                nextScroll = SystemClock.uptimeMillis() + 650;
            }
            SystemClock.sleep(120);
        }
        throw new AssertionError("missing " + step + " in " + pkg + ", visible " + labels);
    }

    private void tap(AccessibilityNodeInfo node) {
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        check(!bounds.isEmpty(), "empty touch bounds");
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, bounds.centerX(), bounds.centerY(), 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            check(device.injectInputEvent(event, true), "touch failed");
            event.recycle();
        }
        SystemClock.sleep(120);
    }

    private void shell(String command) throws Exception {
        try (ParcelFileDescriptor fd = device.executeShellCommand(command);
                BufferedReader r = new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(fd)))) {
            while (r.readLine() != null) { }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private void report(String message) {
        Bundle b = new Bundle();
        b.putString("verified", message);
        sendStatus(0, b);
    }
}
