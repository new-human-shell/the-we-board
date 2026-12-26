package org.weboard.upgradecheck;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.io.OutputStream;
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
            if (phase.equals("typing") || phase.equals("clipboard") || phase.equals("gear") || phase.equals("ranking") || phase.equals("images") || phase.equals("image-history") || phase.equals("globe") || phase.equals("screenshot")) {
                if (phase.equals("typing")) verifyCorrectionAndUndo();
                else if (phase.equals("clipboard")) verifyClipboard();
                else if (phase.equals("gear")) verifyGear();
                else if (phase.equals("ranking")) verifyRanking();
                else if (phase.equals("globe")) verifyGlobe();
                else if (phase.equals("screenshot")) verifyScreenshot();
                else verifyImages(phase.equals("images"));
                result.putString("result", "PASS " + phase);
                finish(Activity.RESULT_OK, result);
                return;
            }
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
            openEditor();
            typeLetters(TRIGGER);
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

    private void openEditor() throws Exception {
        step = "select keyboard and open host editor";
        shell("ime enable " + BOARD + "/org.weboard.ime.WeboardService");
        shell("ime set " + BOARD + "/org.weboard.ime.WeboardService");
        shell("am start -W -n " + PROBE + "/.Editor");
        tap(find(APP, PROBE, n -> n.isEditable(), false));
    }

    private void fillEditor(String value) {
        AccessibilityNodeInfo field = find(APP, PROBE, n -> n.isEditable(), false);
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "set host editor text");
        if (!value.isEmpty()) {
            Bundle selection = new Bundle();
            selection.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, value.length());
            selection.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, value.length());
            field.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection);
        }
    }

    private void verifyGear() throws Exception {
        openEditor();
        fillEditor("");
        step = "find settings gear on the keyboard";
        AccessibilityNodeInfo gear = find(IME, BOARD, n -> "Settings".equals(str(n.getContentDescription())), false);
        // Android 11 reports vibrator history with one-second time resolution.
        SystemClock.sleep(1200);
        saveVibrationHistory("gear", "before");
        step = "tap settings gear";
        tap(gear);
        find(APP, BOARD, n -> "Preferences".equals(str(n.getText())), false);
        saveVibrationHistory("gear", "after");
        report("isolated keyboard gear tap opened WeBoard settings");
    }

    private void verifyGlobe() throws Exception {
        openEditor();
        step = "find the language globe";
        AccessibilityNodeInfo globe = find(IME, BOARD,
                n -> str(n.getContentDescription()).startsWith("Switch keyboard."), false);
        takeScreenshot("globe-key.png");
        hold(globe);
        step = "verify modal keyboard language chooser";
        find(-1, BOARD, n -> "Keyboard languages".equals(str(n.getText())), false);
        find(-1, BOARD, n -> "Language settings".equals(str(n.getText())), false);
        find(-1, BOARD, n -> "System keyboards".equals(str(n.getText())), false);
        AccessibilityNodeInfo current = find(-1, BOARD, n -> n.isSelected()
                && str(n.getContentDescription()).startsWith("English"), false);
        takeScreenshot("language-chooser.png");
        tap(current);
        step = "read keyboard after selecting English";
        globe = find(IME, BOARD, n -> str(n.getContentDescription()).startsWith("Switch keyboard."), false);
        report("holding the globe opened the language chooser; selecting English dismissed it");
        SystemClock.sleep(1200);
        saveVibrationHistory("globe", "before");
        tap(globe);
        saveVibrationHistory("globe", "after");
        step = "verify the globe switched to another layout";
        find(IME, BOARD, n -> str(n.getContentDescription()).startsWith("Space.")
                && !str(n.getText()).isEmpty() && !"English".equals(str(n.getText())), false);
        report("isolated tap on the language globe switched keyboard layouts");
        globe = find(IME, BOARD, n -> str(n.getContentDescription()).startsWith("Switch keyboard."), false);
        hold(globe);
        tap(find(-1, BOARD, n -> n.isClickable() && str(n.getContentDescription()).startsWith("English"), false));
        step = "restore English after testing the globe";
        find(IME, BOARD, n -> "English".equals(str(n.getText())) && str(n.getContentDescription()).startsWith("Space."), false);
    }

    private void saveVibrationHistory(String control, String when) throws Exception {
        File path = new File(getContext().getFilesDir(), control + "-" + when + ".log");
        try (ParcelFileDescriptor fd = device.executeShellCommand("dumpsys vibrator");
                ParcelFileDescriptor.AutoCloseInputStream input = new ParcelFileDescriptor.AutoCloseInputStream(fd);
                FileOutputStream out = new FileOutputStream(path)) {
            byte[] buffer = new byte[8192];
            for (int read; (read = input.read(buffer)) >= 0;) out.write(buffer, 0, read);
        }
    }

    private void enterCake() {
        step = "type Cake at sentence start";
        fillEditor("");
        AccessibilityNodeInfo c = find(IME, BOARD, n -> "c".equalsIgnoreCase(str(n.getText())), false);
        if ("c".equals(str(c.getText()))) {
            tap(find(IME, BOARD, n -> "Shift".equals(str(n.getContentDescription())), false));
        }
        typeLetters("cake");
        step = "read the literal Cake before choosing a suggestion";
        find(APP, PROBE, n -> n.isEditable() && "Cake".equals(str(n.getText())), false);
    }

    private void verifyRanking() throws Exception {
        openEditor();
        enterCake();
        String[] expected = {"Cake", "Came", "🍰", "🎂"};
        step = "find the four inline suggestions";
        List<Rect> locations = new ArrayList<>();
        for (String label : expected) {
            AccessibilityNodeInfo suggestion = find(IME, BOARD, n -> label.equals(str(n.getText())), false);
            Rect bounds = new Rect();
            suggestion.getBoundsInScreen(bounds);
            check(!bounds.isEmpty(), "empty inline bounds for " + label);
            if (!locations.isEmpty()) {
                Rect previous = locations.get(locations.size() - 1);
                check(previous.right <= bounds.left && previous.top < bounds.bottom && bounds.top < previous.bottom,
                        "unexpected order/row: " + label + " at " + bounds + " after " + previous);
            }
            locations.add(bounds);
        }
        AccessibilityNodeInfo row = find(IME, BOARD, n -> "Cake".equals(str(n.getText())), false).getParent();
        List<String> inline = new ArrayList<>();
        for (int i = 0; row != null && i < row.getChildCount(); i++) {
            AccessibilityNodeInfo child = row.getChild(i);
            if (child != null && child.isVisibleToUser() && !str(child.getText()).isEmpty()) inline.add(str(child.getText()));
        }
        check(inline.size() >= expected.length
                && inline.subList(0, expected.length).equals(java.util.Arrays.asList(expected)), "actual inline order " + inline);
        report("first four inline choices without scrolling or opening the menu: Cake, Came, 🍰, 🎂");
        takeScreenshot("cake-inline.png");
        step = "tap slice of cake";
        tap(find(IME, BOARD, n -> "🍰".equals(str(n.getText())), false));
        find(APP, PROBE, n -> n.isEditable() && "🍰".equals(str(n.getText())), false);
        report("choosing 🍰 replaced the entire Cake token");
        enterCake();
        step = "commit Cake with space";
        find(IME, BOARD, n -> "Came".equals(str(n.getText())), false);
        tap(find(IME, BOARD, n -> str(n.getContentDescription()).startsWith("Space."), false));
        find(APP, PROBE, n -> n.isEditable() && "Cake ".equals(str(n.getText())), false);
        report("Space preserved Cake literally");
    }

    private void verifyScreenshot() throws Exception {
        settingsHome();
        clickLabel("Clipboard");
        step = "enable screenshot clipboard through normal settings";
        Predicate<AccessibilityNodeInfo> screenshotOption = n -> n.isCheckable()
                && "Save recent screenshots".equals(str(n.getContentDescription()));
        AccessibilityNodeInfo option = find(APP, BOARD, screenshotOption, false);
        if (!option.isChecked()) {
            boolean needsAccess = getContext().getPackageManager().checkPermission(
                    "android.permission.READ_EXTERNAL_STORAGE", BOARD) != PackageManager.PERMISSION_GRANTED;
            tap(option);
            if (needsAccess) {
                step = "grant the keyboard's requested photo access";
                tap(find(-1, null, n -> str(n.getPackageName()).contains("permissioncontroller")
                        && "allow".equalsIgnoreCase(str(n.getText())), false));
            }
        }
        find(APP, BOARD, n -> screenshotOption.test(n) && n.isChecked(), false);
        openEditor();
        fillEditor("A fresh screenshot");
        Uri old = latestScreenshot();
        SystemClock.sleep(1200);
        step = "take a new screenshot using Android";
        shell("input keyevent KEYCODE_SYSRQ");
        Uri fresh = null;
        long deadline = SystemClock.uptimeMillis() + 8000;
        while (SystemClock.uptimeMillis() < deadline) {
            Uri latest = latestScreenshot();
            if (latest != null && !latest.equals(old)) { fresh = latest; break; }
            SystemClock.sleep(180);
        }
        if (fresh == null) {
            // Some emulator SystemUI builds don't bind SysRq to a screenshot.
            // Publish a real capture to the same scoped MediaStore folder in that case.
            fresh = publishScreenshot();
            report("system key unavailable; captured the actual screen and published it in Pictures/Screenshots");
        } else report("Android's system Screenshot key saved a fresh MediaStore image");
        ContentResolver resolver = getContext().getContentResolver();
        try (InputStream input = resolver.openInputStream(fresh);
                FileOutputStream expected = new FileOutputStream(new File(getContext().getFilesDir(), "expected-screenshot"))) {
            check(input != null, "read newly saved screenshot");
            byte[] block = new byte[8192];
            for (int n; (n = input.read(block)) != -1;) expected.write(block, 0, n);
        }
        getContext().getSharedPreferences("fixture", 0).edit().putBoolean("screenshot", true).commit();
        // Clear the source sentence so its current-word strip yields to the fresh screenshot.
        fillEditor("");
        step = "find fresh screenshot at the top of the keyboard";
        AccessibilityNodeInfo chip = find(IME, BOARD, n -> "Paste screenshot".equals(str(n.getContentDescription())), false);
        takeScreenshot("screenshot-chip.png");
        tap(chip);
        step = "verify screenshot bytes in external rich editor";
        find(APP, PROBE, n -> "Fresh screenshot received 1 with matching bytes and grant".equals(str(n.getText())), false);
        report("fresh screenshot chip pasted the exact saved image into the external editor through a granted URI");
        step = "find screenshot in stored clipboard history";
        tap(find(IME, BOARD, n -> "Keyboard tools".equals(str(n.getContentDescription())), false));
        tap(find(IME, BOARD, n -> "Clipboard".equals(str(n.getContentDescription())), false));
        AccessibilityNodeInfo card = find(IME, BOARD, n -> "Screenshot".equals(str(n.getContentDescription())), true);
        card.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
        SystemClock.sleep(250);
        card.refresh();
        takeScreenshot("screenshot-history.png");
        tap(card);
        find(APP, PROBE, n -> "Fresh screenshot received 2 with matching bytes and grant".equals(str(n.getText())), false);
        report("stored Screenshot card inserted the same original bytes again");
        getContext().getSharedPreferences("fixture", 0).edit().remove("screenshot").commit();
    }

    private Uri latestScreenshot() {
        Uri images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        try (Cursor rows = getContext().getContentResolver().query(images, new String[]{"_id"},
                "bucket_display_name LIKE ?", new String[]{"Screenshots"}, "_id DESC")) {
            return rows != null && rows.moveToFirst() ? ContentUris.withAppendedId(images, rows.getLong(0)) : null;
        }
    }

    private Uri publishScreenshot() throws Exception {
        ContentResolver resolver = getContext().getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "Screenshot_WeBoard_" + System.currentTimeMillis() + ".png");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Screenshots");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        check(uri != null, "create screenshot MediaStore record");
        Bitmap capture = device.takeScreenshot();
        try (OutputStream out = resolver.openOutputStream(uri)) {
            check(capture != null && out != null && capture.compress(Bitmap.CompressFormat.PNG, 100, out),
                    "write the actual screenshot");
        } finally {
            if (capture != null) capture.recycle();
        }
        values.clear();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(uri, values, null, null);
        return uri;
    }

    private void verifyImages(boolean quickSupported) throws Exception {
        getContext().getSharedPreferences("fixture", 0).edit().remove("screenshot").commit();
        openEditor();
        fillEditor("");
        step = "copy a private PNG URI from the external app";
        tap(find(APP, PROBE, n -> "Copy test PNG".equalsIgnoreCase(str(n.getText())), false));
        find(APP, PROBE, n -> "External app copied image/png".equals(str(n.getText())), false);
        if (quickSupported) {
            step = "find quick image paste";
            AccessibilityNodeInfo quick = find(IME, BOARD, n -> "Paste copied image".equals(str(n.getContentDescription())), false);
            verifyThumbnail(quick);
            takeScreenshot("image-quick.png");
            tap(quick);
            expectImage(1);
        }
        step = "open image history";
        tap(find(IME, BOARD, n -> "Keyboard tools".equals(str(n.getContentDescription())), false));
        tap(find(IME, BOARD, n -> "Clipboard".equals(str(n.getContentDescription())), false));
        step = "find saved image";
        AccessibilityNodeInfo card = find(IME, BOARD, n -> "Clipboard image".equals(str(n.getText()))
                || "Clipboard image".equals(str(n.getContentDescription())), true);
        card.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
        SystemClock.sleep(250);
        card.refresh();
        verifyThumbnail(card);
        takeScreenshot("image-history.png");
        tap(card);
        expectImage(quickSupported ? 2 : 1);
        report("saved thumbnail showed the copied PNG pixels; selection granted the rich editor access to identical PNG bytes");
    }

    private void expectImage(int number) {
        step = "verify granted PNG bytes in external rich editor";
        String expected = "WeBoard PNG received " + number + " with matching bytes and grant";
        find(APP, PROBE, n -> expected.equals(str(n.getText())), false);
    }

    private void verifyThumbnail(AccessibilityNodeInfo image) {
        Rect bounds = new Rect();
        image.getBoundsInScreen(bounds);
        long deadline = SystemClock.uptimeMillis() + 8000;
        while (SystemClock.uptimeMillis() < deadline) {
            Bitmap screenshot = device.takeScreenshot();
            if (screenshot != null) {
                boolean pink = false, green = false;
                for (int y = Math.max(0, bounds.top); y < Math.min(bounds.bottom, screenshot.getHeight()); y += 2) {
                    for (int x = Math.max(0, bounds.left); x < Math.min(bounds.right, screenshot.getWidth()); x += 2) {
                        int color = screenshot.getPixel(x, y);
                        int r = (color >>> 16) & 255, g = (color >>> 8) & 255, b = color & 255;
                        pink |= r > 235 && g < 30 && Math.abs(b - 184) < 22;
                        green |= r < 20 && Math.abs(g - 219) < 22 && Math.abs(b - 131) < 22;
                        if (pink && green) {
                            screenshot.recycle();
                            return;
                        }
                    }
                }
                screenshot.recycle();
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("source image pixels missing from rendered thumbnail " + bounds);
    }

    private void verifyClipboard() throws Exception {
        final String address = "Me@Example.com";
        final String source = "Reach " + address + " for details.";
        settingsHome();
        clickLabel("Clipboard");
        step = "enable clipboard history";
        Predicate<AccessibilityNodeInfo> history = n -> n.isCheckable()
                && "Clipboard history".equals(str(n.getContentDescription()));
        AccessibilityNodeInfo toggle = find(APP, BOARD, history, false);
        if (!toggle.isChecked()) tap(toggle);
        find(APP, BOARD, n -> history.test(n) && n.isChecked(), false);
        openEditor();
        step = "copy a sentence from the external editor";
        fillEditor(source);
        tap(find(APP, PROBE, n -> str(n.getText()).equalsIgnoreCase("Copy editor text"), false));
        fillEditor("");
        step = "paste the email from the quick suggestions";
        tap(find(IME, BOARD, n -> ("Paste Email: " + address).equals(str(n.getContentDescription())), true));
        find(APP, PROBE, n -> n.isEditable() && address.equals(str(n.getText())), false);
        report("real clipboard quick chip inserted only the exact email");
        fillEditor("");
        step = "open keyboard tools";
        tap(find(IME, BOARD, n -> "Keyboard tools".equals(str(n.getContentDescription())), false));
        step = "open keyboard clipboard";
        tap(find(IME, BOARD, n -> "Clipboard".equals(str(n.getContentDescription())), false));
        imeLabel("Select");
        imeLabel(source);
        imeLabel("Pin");
        step = "read Pinned section";
        find(IME, BOARD, n -> "Pinned".equals(str(n.getText())), false);
        takeScreenshot("pinned-clipboard.png");
        imeLabel(source);
        step = "read pinned text pasted into external editor";
        find(APP, PROBE, n -> n.isEditable() && source.equals(str(n.getText())), false);
        report("actual keyboard pinned and pasted the full original clipboard text");
    }

    private void takeScreenshot(String filename) throws Exception {
        Bitmap screenshot = device.takeScreenshot();
        check(screenshot != null, "capture device screenshot");
        try (FileOutputStream image = new FileOutputStream(new File(getContext().getFilesDir(), filename))) {
            check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, image), "write device screenshot");
        } finally {
            screenshot.recycle();
        }
    }

    private void imeLabel(String label) {
        step = "tap keyboard item " + label;
        tap(find(IME, BOARD, n -> label.equals(str(n.getText())), true));
    }

    private void typeLetters(String letters) {
        for (char letter : letters.toCharArray()) {
            step = "type " + letter;
            String key = String.valueOf(letter);
            tap(find(IME, BOARD, n -> (str(n.getText()).equalsIgnoreCase(key)
                    || str(n.getContentDescription()).toLowerCase(java.util.Locale.ROOT).startsWith(key + ", hold for")), false));
        }
    }

    private void verifyCorrectionAndUndo() throws Exception {
        openEditor();
        step = "prepare typing context";
        fillEditor("try ");
        typeLetters("teh");
        step = "wait for the correction";
        find(IME, BOARD, n -> "the".equalsIgnoreCase(str(n.getText())), false);
        tap(find(IME, BOARD, n -> str(n.getContentDescription()).startsWith("Space."), false));
        step = "read corrected word";
        find(APP, PROBE, n -> n.isEditable() && str(n.getText()).equals("try the "), false);
        tap(find(IME, BOARD, n -> str(n.getContentDescription()).equals("Delete"), false));
        step = "read restored spelling";
        find(APP, PROBE, n -> n.isEditable() && str(n.getText()).equals("try teh"), false);
        report("real keys corrected teh on Space, then Backspace restored teh");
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
                if (type >= 0 && window.getType() != type || root == null || pkg != null && !pkg.equals(str(root.getPackageName()))) continue;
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

    private void hold(AccessibilityNodeInfo node) {
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent touch = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, bounds.centerX(), bounds.centerY(), 0);
            touch.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            check(device.injectInputEvent(touch, true), "hold on globe");
            touch.recycle();
            if (action == MotionEvent.ACTION_DOWN) SystemClock.sleep(1000);
        }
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
