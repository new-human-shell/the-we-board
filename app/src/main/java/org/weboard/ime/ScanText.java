package org.weboard.ime;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** Explicit toolbar actions. Only the private signboard receives selected text. */
final class ScanText {
    private ScanText() {}

    static void open(Context context) {
        Intent lens = context.getPackageManager().getLaunchIntentForPackage("com.google.ar.lens");
        if (lens != null) {
            try {
                context.startActivity(lens.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
                // The app may have been disabled between discovery and launch.
            }
        }
        Toast.makeText(context, "Open Lens in the Google app or install Google Lens to scan text",
                Toast.LENGTH_LONG).show();
    }

    static void sign(Context context, CharSequence selection) {
        if (selection == null || selection.length() == 0) {
            Toast.makeText(context, "Select text to show on the signboard", Toast.LENGTH_SHORT).show();
            return;
        }
        if (selection.length() > 4096) {
            Toast.makeText(context, "Select a shorter message for the signboard", Toast.LENGTH_SHORT).show();
            return;
        }
        context.startActivity(new Intent(context, SignboardActivity.class)
                .putExtra(Intent.EXTRA_TEXT, selection.toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
