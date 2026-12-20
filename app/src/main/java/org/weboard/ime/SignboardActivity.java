package org.weboard.ime;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import org.weboard.ime.ui.FontHelper;

/** A tap closes the full-screen sign. No history, screenshot or clipboard copy. */
public final class SignboardActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN);
        String message = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        if (message == null || message.isEmpty()) {
            finish();
            return;
        }
        TextView sign = new TextView(this);
        sign.setGravity(Gravity.CENTER);
        sign.setTextColor(Color.WHITE);
        sign.setBackgroundColor(Color.BLACK);
        int gap = Math.round(20 * getResources().getDisplayMetrics().density);
        sign.setPadding(gap, gap, gap, gap);
        sign.setText(FontHelper.styled(this, message));
        sign.setAutoSizeTextTypeUniformWithConfiguration(12, 400, 2, TypedValue.COMPLEX_UNIT_SP);
        sign.setMovementMethod(ScrollingMovementMethod.getInstance());
        sign.setOnClickListener(v -> finish());
        setContentView(sign);
    }
}
