package org.weboard.ime;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.optagent.DictationPlan;

import java.util.ArrayList;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A private, single-use editor. Only the Android speech service receives audio. */
public final class DictationActivity extends Activity {
    public static final String EXTRA_SESSION = "org.weboard.ime.DICTATION_SESSION";
    private static final int SPEECH = 51;

    private String session;
    private String original;
    private boolean listening, submitted, speechHelp;
    private DictationPlan request;
    private EditText draft;
    private TextView status;
    private Button speak, speechSettings, polish, undo, insert;
    private int ink, muted, accent, soft, surface, background, onAccent;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        session = getIntent().getStringExtra(EXTRA_SESSION);
        if (session == null || !DictationSession.valid(session)) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        makeEditor();
        Draft prior = (Draft) getLastNonConfigurationInstance();
        if (prior != null) {
            replace(prior.text);
            original = prior.original;
            listening = prior.listening;
            speechHelp = prior.speechHelp;
            status.setText(prior.status);
            update();
        } else if (state == null) {
            listen();
        } else {
            status.setText("Start again or type here. Drafts stay in memory only.");
            update();
        }
    }

    // Keep a draft across a rotation without writing it to a saved-state Bundle.
    private static final class Draft {
        final String text, original, status;
        final boolean listening, speechHelp;
        Draft(DictationActivity editor) {
            text = editor.draft.getText().toString();
            original = editor.original;
            listening = editor.listening;
            speechHelp = editor.speechHelp;
            status = editor.request == null ? editor.status.getText().toString()
                    : "Cleanup stopped. Your draft is unchanged.";
        }
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return draft == null ? null : new Draft(this);
    }

    @Override protected void onDestroy() {
        stopCleanup();
        if (!submitted && session != null && !isChangingConfigurations()) {
            DictationSession.cancel(session);
        }
        super.onDestroy();
    }

    private void listen() {
        if (listening || request != null) return;
        listening = true;
        speechHelp = false;
        status.setText("Waiting for Android speech input…");
        update();
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a phrase")
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        try {
            startActivityForResult(intent, SPEECH);
        } catch (SecurityException blocked) {
            speechProblem("Android blocked speech input. Check the speech app’s microphone permission, then try again.");
        } catch (RuntimeException unavailable) {
            speechProblem("Speech input is unavailable. Check the speech app in Settings or type here.");
        }
    }

    private void speechProblem(String message) {
        listening = false;
        speechHelp = true;
        status.setText(message);
        update();
    }

    // Recognition runs in another app. Only that app can request microphone access.
    // Never open Settings automatically or restart recognition on return.
    private void openSpeechSettings() {
        try {
            ComponentName provider = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .resolveActivity(getPackageManager());
            if (provider != null && !"android".equals(provider.getPackageName())
                    && !getPackageName().equals(provider.getPackageName())) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", provider.getPackageName(), null)));
                return;
            }
        } catch (ActivityNotFoundException | SecurityException ignored) {
            // A device may not expose per-app settings or a single default provider.
        }
        try {
            startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            status.setText("Open Android Settings, then Apps. Check the speech app and its microphone permission.");
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != SPEECH || !listening || isFinishing()) return;
        listening = false;
        String phrase = "";
        if (result == RESULT_OK && data != null) {
            try {
                ArrayList<String> matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                if (matches != null && !matches.isEmpty() && matches.get(0) != null) {
                    phrase = matches.get(0).trim();
                }
            } catch (RuntimeException malformed) {
                // A third-party speech activity may return an invalid result.
            }
        }
        if (!phrase.isEmpty()) {
            Editable text = draft.getText();
            if (text.length() > 0 && !Character.isWhitespace(text.charAt(text.length() - 1))) {
                text.append(' ');
            }
            text.append(phrase);
            draft.setSelection(text.length());
            status.setText("Review your words before inserting.");
        } else {
            // A canceled result does not tell us whether permission was declined.
            speechProblem("No speech added. Try again or type here. If the microphone is blocked, check the speech app’s permissions.");
            return;
        }
        update();
    }

    private void cleanUp() {
        if (request != null) {
            stopCleanup();
            status.setText("Cleanup stopped. Your draft is unchanged.");
            update();
            return;
        }
        String text = draft.getText().toString();
        if (text.trim().isEmpty() || listening) return;
        try {
            DictationPlan active = new DictationPlan(getApplicationContext());
            request = active;
            status.setText("Cleaning up with ChatGPT…");
            update();
            active.polish(text, (reply, error) -> {
                if (request != active || isFinishing() || isDestroyed()) return;
                request = null;
                if (error != null || reply == null || reply.trim().isEmpty()) {
                    status.setText(error == null || error.trim().isEmpty()
                            ? "Cleanup unavailable. You can still insert your draft." : error);
                } else if (text.contentEquals(draft.getText())) {
                    replace(reply);
                    original = text;
                    status.setText("Review the changes before inserting.");
                }
                update();
            });
        } catch (RuntimeException unavailable) {
            stopCleanup();
            status.setText("Cleanup unavailable. You can still insert your draft.");
            update();
        }
    }

    private void stopCleanup() {
        DictationPlan active = request;
        request = null;
        if (active != null) active.cancel();
    }

    private void replace(String words) {
        draft.setText(words);
        draft.setSelection(draft.length());
    }

    private void submit() {
        String words = draft.getText().toString();
        if (submitted || words.trim().isEmpty() || request != null || listening) return;
        if (DictationSession.complete(session, words)) {
            submitted = true;
            finish();
        } else {
            status.setText("The original field is no longer available. Copy your words before closing.");
            insert.setEnabled(false);
        }
    }

    private void update() {
        boolean hasText = !draft.getText().toString().trim().isEmpty();
        boolean busy = request != null;
        speak.setText(hasText ? "Add another phrase" : "Speak");
        speak.setEnabled(!busy && !listening);
        speechSettings.setVisibility(speechHelp && !busy && !listening ? View.VISIBLE : View.GONE);
        polish.setText(busy ? "Stop cleanup" : "Clean up with ChatGPT");
        polish.setEnabled(hasText && !listening);
        undo.setVisibility(original != null && !busy ? View.VISIBLE : View.GONE);
        insert.setEnabled(hasText && !busy && !listening && !submitted);
    }

    private void makeEditor() {
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? 0xff222328 : 0xfff3f4f9;
        surface = dark ? 0xff35363c : 0xffffffff;
        ink = dark ? 0xfff5f5fa : 0xff1b1b1e;
        muted = dark ? 0xffc2c6d0 : 0xff50545e;
        accent = dark ? 0xffabc9ff : 0xff305ca7;
        soft = dark ? 0xff354562 : 0xffe1eaff;
        onAccent = dark ? 0xff14284d : 0xffffffff;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(background);
        root.setFitsSystemWindows(true);
        root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        }
        ScrollView scroll = new ScrollView(this);
        int width = getResources().getConfiguration().screenWidthDp > 620 ? dp(620) : MATCH_PARENT;
        root.addView(scroll, new FrameLayout.LayoutParams(width, MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(22), dp(20), dp(24));
        scroll.addView(page, MATCH_PARENT, WRAP_CONTENT);
        TextView heading = label("Dictation", 28, ink);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(heading);
        status = label("", 14, muted);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(page, status, 6);

        draft = new EditText(this);
        draft.setSaveEnabled(false);
        draft.setFreezesText(false);
        draft.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        draft.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        draft.setPrivateImeOptions("org.weboard.ime.dictation");
        draft.setMinLines(5);
        draft.setGravity(Gravity.TOP | Gravity.START);
        draft.setHint("Speak or type your message");
        draft.setHintTextColor(muted);
        draft.setTextSize(19);
        draft.setTextColor(ink);
        draft.setBackground(tile(surface));
        draft.setPadding(dp(16), dp(14), dp(16), dp(14));
        add(page, draft, 16);

        speak = button("Speak", soft, accent, this::listen);
        add(page, speak, 10);
        speechSettings = button("Speech settings", background, accent, this::openSpeechSettings);
        speechSettings.setVisibility(View.GONE);
        add(page, speechSettings, 4);
        add(page, label("Android handles speech. We request offline recognition, but your speech service may use the internet.", 13, muted), 7);
        polish = button("Clean up with ChatGPT", soft, accent, this::cleanUp);
        add(page, polish, 18);
        add(page, label("Optional cleanup sends only the text above to ChatGPT using the account selected in We Board. It may use plan allowance or credits. You can insert without signing in.", 13, muted), 7);
        undo = button("Restore original", background, accent, () -> {
            if (original != null) {
                replace(original);
                status.setText("Original wording restored.");
            }
        });
        add(page, undo, 4);
        LinearLayout actions = new LinearLayout(this);
        Button cancel = button("Cancel", surface, ink, this::finish);
        insert = button("Return to insert", accent, onAccent, this::submit);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        half.setMarginEnd(dp(12));
        actions.addView(cancel, half);
        actions.addView(insert, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        add(page, label("After returning, confirm Insert on the keyboard in your original field.", 13, muted), 16);
        add(page, actions, 10);

        draft.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                original = null;
                if (request != null) {
                    stopCleanup();
                    status.setText("Cleanup stopped because you edited the draft.");
                }
                update();
            }
        });
        setContentView(root);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable tile(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setCornerRadius(dp(18));
        drawable.setColor(color);
        return drawable;
    }

    private TextView label(String words, int size, int color) {
        TextView label = new TextView(this);
        label.setText(words);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setLineSpacing(dp(2), 1);
        return label;
    }

    private Button button(String name, int fill, int color, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(name);
        button.setTextSize(16);
        button.setTextColor(new ColorStateList(
                new int[][] {new int[] {-android.R.attr.state_enabled}, new int[0]},
                new int[] {(color & 0x00ffffff) | 0x80000000, color}));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2295baff), tile(fill), null));
        button.setPadding(dp(12), dp(10), dp(12), dp(10));
        button.setMinHeight(dp(50));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(margin);
        parent.addView(child, params);
    }
}
