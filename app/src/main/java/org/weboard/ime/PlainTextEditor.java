package org.weboard.ime;

import android.os.Build;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;

import java.util.ArrayDeque;

/** Write ordinary text. Only the keyboard knows which keystrokes are still editable. */
final class PlainTextEditor {
    private int cursor = -1, reported = -1;
    private final ArrayDeque<Integer> pending = new ArrayDeque<>();

    void start(EditorInfo info) {
        resetCursor(info == null ? -1 : Math.min(info.initialSelStart, info.initialSelEnd));
    }

    void resetCursor(int position) {
        pending.clear();
        cursor = reported = position;
    }

    // Selection callbacks can lag several key presses or combine them into one.
    // There is no editor composing range whose end we can use as the cursor.
    boolean moved(int oldStart, int start, int end) {
        if (start == end) {
            // After a quick delete and retype the same position can occur twice.
            // Consume only the first matching report, even at the predicted end.
            if (oldStart == reported || oldStart < 0) {
                while (!pending.isEmpty()) {
                    if (pending.removeFirst() == start) {
                        reported = start;
                        return false;
                    }
                }
            }
            if (start == cursor || cursor < 0 && start >= oldStart) {
                resetCursor(start);
                return false;
            }
        }
        resetCursor(Math.min(start, end));
        return true;
    }

    private void advance(int delta) {
        if (cursor < 0 || delta == 0) return;
        cursor += delta;
        if (pending.size() == 32) pending.removeFirst();
        pending.addLast(cursor);
    }

    boolean insert(InputConnection connection, CharSequence text) {
        if (!connection.commitText(text, 1)) return false;
        advance(text.length());
        return true;
    }

    // Only rewrite the word we actually put immediately before this cursor.
    // Ordinary letter taps never need a synchronous read from the host app.
    private boolean matches(InputConnection connection, String expected) {
        if (Build.VERSION.SDK_INT >= 31) {
            SurroundingText context = connection.getSurroundingText(expected.length(), 0, 0);
            if (context != null) {
                int end = context.getSelectionEnd();
                if (context.getSelectionStart() != end || end < expected.length()
                        || end > context.getText().length()) return false;
                if (context.getOffset() >= 0 && cursor >= 0 && context.getOffset() + end != cursor) return false;
                return expected.contentEquals(context.getText().subSequence(end - expected.length(), end));
            }
        }
        CharSequence before = connection.getTextBeforeCursor(expected.length(), 0);
        if (before == null || !expected.contentEquals(before)) return false;
        CharSequence selection = connection.getSelectedText(0);
        return selection == null || selection.length() == 0;
    }

    boolean replace(InputConnection connection, String expected, String next) {
        if (expected.isEmpty()) return insert(connection, next);
        if (!matches(connection, expected)) return false;

        // Retain the unchanged prefix, including earlier words in a phrase.
        int prefix = 0;
        while (prefix < expected.length() && prefix < next.length()
                && expected.codePointAt(prefix) == next.codePointAt(prefix)) {
            prefix += Character.charCount(expected.codePointAt(prefix));
        }
        int remove = expected.length() - prefix;
        String add = next.substring(prefix);
        if (remove == 0) return add.isEmpty() || insert(connection, add);
        connection.beginBatchEdit();
        try {
            if (!connection.deleteSurroundingText(remove, 0)) return false;
            if (!add.isEmpty() && !connection.commitText(add, 1)) {
                connection.commitText(expected.substring(prefix), 1);
                return false;
            }
            advance(add.length() - remove);
            return true;
        } finally {
            connection.endBatchEdit();
        }
    }
}
