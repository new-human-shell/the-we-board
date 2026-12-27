package org.weboard.workshoptest;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Tests both native settings and packaged WebView using real accessibility windows and touches. */
public final class WorkshopThemeCheck extends Instrumentation {
    private static final String BOARD = "org.weboard.ime.preview";
    private static final String SETTINGS = BOARD + "/org.weboard.ime.SettingsActivity";
    private static final Set<String> THEMES = new HashSet<>(Arrays.asList("Default dark", "Follow system", "Light gray", "Dark gray"));
    private UiAutomation ui;
    private String mode, phase, step = "initialize";

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        mode = args.getString("mode", "dark");
        phase = args.getString("phase", "flow");
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            ui = getUiAutomation();
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            ui.setServiceInfo(info);
            if (phase.equals("setup")) setup();
            else if (phase.equals("flow")) flow();
            else throw new AssertionError("unknown phase " + phase);
            result.putString("result", "PASS " + phase + " " + mode);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("error", step + ": " + failure);
            try { screenshot("failure-" + phase); } catch (Throwable ignored) {}
            result.putString("result", "FAIL " + phase + " " + mode);
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void setup() throws Exception {
        String choice = mode.equals("dark") ? "Dark gray" : "Light gray";
        shell("am force-stop " + BOARD);
        shell("am start -W -n " + SETTINGS + " --ez org.weboard.ime.OPEN_THEME true");
        step = "open theme choice";
        AccessibilityNodeInfo current = find(n -> THEMES.contains(value(n)), false);
        if (!choice.equals(value(current))) {
            tap(current);
            step = "choose explicit " + choice;
            tap(find(n -> choice.equals(value(n)), false));
            find(n -> choice.equals(value(n)), false);
        }
        shell("am force-stop " + BOARD);
        shell("am start -W -n " + SETTINGS + " --ez org.weboard.ime.OPEN_SETTINGS true");
        step = "open native Settings";
        find(n -> "Connect agent".equals(value(n)), true);
        screenshot("settings");
    }

    private void flow() throws Exception {
        step = "tap native Connect agent";
        tap(find(n -> "Connect agent".equals(value(n)), true));
        step = "read Agent workshop";
        find(n -> "Agent workshop".equalsIgnoreCase(value(n)), false);
        // The DOM can enter the accessibility tree before the cold WebView
        // presents it and before the local account status finishes its first layout.
        find(n -> "Connect ChatGPT".equalsIgnoreCase(value(n)), false);
        SystemClock.sleep(1400);
        screenshot("workshop");
        step = "expand signed-out account disclosure";
        webClick("Connect ChatGPT");
        step = "verify expanded browser sign-in controls";
        find(n -> "Continue with ChatGPT".equalsIgnoreCase(value(n)), false);
        screenshot("account");
        step = "dismiss workshop into My tools";
        webClick("Done");
        find(n -> "My tools".equalsIgnoreCase(value(n)), false);
        AccessibilityNodeInfo open = find(n -> "Connect agent".equalsIgnoreCase(value(n)), true);
        screenshot("my-tools");
        step = "reopen workshop from My tools";
        webClick("Connect agent");
        find(n -> "Agent workshop".equalsIgnoreCase(value(n)), false);
        SystemClock.sleep(750);
        screenshot("reopened");
    }

    private void webClick(String label) {
        AccessibilityNodeInfo leaf = find(n -> label.equalsIgnoreCase(value(n)), false);
        for (AccessibilityNodeInfo node = leaf; node != null; node = node.getParent()) {
            if (node.isClickable()) {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
                SystemClock.sleep(200);
                if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    SystemClock.sleep(350);
                    return;
                }
                break;
            }
        }
        tap(leaf);
    }

    private String value(AccessibilityNodeInfo n) {
        String text = n.getText() == null ? "" : n.getText().toString().trim();
        return text.isEmpty() && n.getContentDescription() != null ? n.getContentDescription().toString().trim() : text;
    }

    private AccessibilityNodeInfo find(Predicate<AccessibilityNodeInfo> matches, boolean scroll) {
        long until = SystemClock.uptimeMillis() + 22000, nextScroll = SystemClock.uptimeMillis() + 900;
        List<String> labels = new ArrayList<>();
        while (SystemClock.uptimeMillis() < until) {
            labels.clear();
            List<AccessibilityNodeInfo> scrollers = new ArrayList<>();
            for (AccessibilityWindowInfo w : ui.getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || !BOARD.contentEquals(root.getPackageName())) continue;
                ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
                queue.add(root);
                while (!queue.isEmpty()) {
                    AccessibilityNodeInfo n = queue.removeFirst();
                    if (n.isVisibleToUser()) {
                        if (matches.test(n)) return n;
                        if (n.isScrollable()) scrollers.add(n);
                        if (!value(n).isEmpty() && labels.size() < 80) labels.add(value(n));
                    }
                    for (int i = 0; i < n.getChildCount(); i++) {
                        AccessibilityNodeInfo child = n.getChild(i);
                        if (child != null) queue.addLast(child);
                    }
                }
            }
            if (scroll && SystemClock.uptimeMillis() > nextScroll && !scrollers.isEmpty()) {
                scrollers.get(0).performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                nextScroll = SystemClock.uptimeMillis() + 600;
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("missing control; visible " + labels);
    }

    private void tap(AccessibilityNodeInfo n) {
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        if (b.isEmpty()) throw new AssertionError("touch target empty");
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, b.centerX(), b.centerY(), 0);
            e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            if (!ui.injectInputEvent(e, true)) throw new AssertionError("touch failed");
            e.recycle();
        }
        SystemClock.sleep(150);
    }

    private void screenshot(String label) throws Exception {
        SystemClock.sleep(300);
        Bitmap bitmap = ui.takeScreenshot();
        if (bitmap == null) throw new AssertionError("screenshot unavailable");
        try (FileOutputStream out = new FileOutputStream(new File(getContext().getFilesDir(), mode + "-" + label + ".png"))) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("screenshot write failed");
        } finally { bitmap.recycle(); }
        Bundle status = new Bundle();
        status.putString("verified", mode + " " + label);
        sendStatus(0, status);
    }

    private void shell(String command) throws Exception {
        try (ParcelFileDescriptor fd = ui.executeShellCommand(command);
                ParcelFileDescriptor.AutoCloseInputStream input = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
            byte[] buffer = new byte[1024];
            while (input.read(buffer) != -1) {}
        }
    }
}
