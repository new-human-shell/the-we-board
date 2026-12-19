package org.weboard.ime;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.InputType;
import android.view.HapticFeedbackConstants;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import org.weboard.core.Candidate;
import org.weboard.core.CandidateEngine;
import org.weboard.core.Entry;
import org.weboard.ime.data.DictionaryRepository;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.ui.FontHelper;
import org.weboard.ime.ui.KeyboardPanel;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Real system IME: composing readings belong to the current editor connection. */
public class WeboardService extends InputMethodService implements KeyboardPanel.Listener {
    private static final int KEY_VIBRATION_MS = 16;
    private static final int DOUBLE_SPACE_TIMEOUT_MS = 400;
    private static final AudioAttributes TOUCH_AUDIO_ATTRIBUTES = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final StringBuilder composing = new StringBuilder();
    private ImePreferences preferences;
    private Vibrator vibrator;
    private AudioManager audio;
    private VibrationEffect customPulse;
    private int pulseIntensity;
    private int capsFlags;
    private boolean directLetter;
    private DictionaryRepository repository;
    private CandidateEngine engine = new CandidateEngine(Collections.emptyList());
    private long indexedVersion = -1;
    private long requestId;
    private long sessionId;
    private Future<?> pendingLookup;
    private boolean destroyed;
    private boolean dictionaryLoading;
    private boolean sensitive;
    private boolean noLearning;
    private boolean rawMode;
    private boolean numeric;
    private int shiftState;
    private long lastShiftTap;
    private long lastSpaceTap = -1;
    private List<Candidate> candidates = Collections.emptyList();
    private String candidatesFor = "";
    private long candidateLanguageFilter;
    private KeyboardPanel panel;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (prefs, key) -> {
        if (ImePreferences.HAPTICS.equals(key) || ImePreferences.HAPTIC_INTENSITY.equals(key)
                || "sound".equals(key) || key == null) {
            configureFeedback();
            if (key != null) return;
        }
        if (!ImePreferences.DISABLED_LANGUAGE_PAIRS.equals(key)) {
            if (panel != null) panel.reloadPreferences();
            updateNavigationBar();
        }
        updateCandidates();
    };

    @Override public void onCreate() {
        super.onCreate();
        preferences = new ImePreferences(this);
        preferences.shared().registerOnSharedPreferenceChangeListener(preferenceListener);
        configureFeedback();
        reloadDictionary();
    }

    private void reloadDictionary() {
        if (destroyed || dictionaryLoading) return;
        dictionaryLoading = true;
        worker.execute(() -> {
            DictionaryRepository loaded = DictionaryRepository.get(this);
            final List<Entry> entries;
            final long version;
            synchronized (loaded) {
                entries = loaded.snapshot();
                version = loaded.version();
            }
            CandidateEngine next = new CandidateEngine(entries);
            FontHelper.warmUp(getApplicationContext());
            main.post(() -> {
                if (destroyed) return;
                dictionaryLoading = false;
                repository = loaded;
                engine = next;
                indexedVersion = version;
                updateCandidates();
                if (loaded.version() != version) reloadDictionary();
            });
        });
    }

    @Override public View onCreateInputView() {
        panel = new KeyboardPanel(this, this);
        if (Build.VERSION.SDK_INT >= 35) {
            panel.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH);
            // An edge-to-edge IME must leave the system buttons outside its tap targets.
            panel.setOnApplyWindowInsetsListener((view, insets) -> {
                // Navigation may be temporarily hidden while changing input methods.
                android.graphics.Insets nav = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars());
                view.setPadding(nav.left, 0, nav.right, nav.bottom);
                return insets;
            });
        }
        panel.setRawMode(rawMode);
        panel.setSensitive(sensitive);
        panel.setShiftState(shiftState);
        updateNavigationBar();
        configureForEditor(getCurrentInputEditorInfo());
        updateCandidates();
        return panel;
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        if (restarting && getCurrentInputConnection() != null) {
            getCurrentInputConnection().finishComposingText();
        }
        sessionId++;
        resetComposition();
        shiftState = 0;
        lastShiftTap = 0;
        configureForEditor(info);
        updateShift();
        if (repository == null || repository.version() != indexedVersion) reloadDictionary();
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (panel != null) {
            updateNavigationBar();
            panel.resetTransientPanels();
            configureForEditor(info);
            if (Build.VERSION.SDK_INT >= 35) panel.requestApplyInsets();
        }
        if (repository == null || repository.version() != indexedVersion) reloadDictionary();
        updateShift();
        updateCandidates();
    }

    private void configureForEditor(EditorInfo info) {
        int type = info == null ? InputType.TYPE_CLASS_TEXT : info.inputType;
        int inputClass = type & InputType.TYPE_MASK_CLASS;
        capsFlags = type & (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        int variation = type & InputType.TYPE_MASK_VARIATION;
        sensitive = inputClass == InputType.TYPE_CLASS_TEXT
                && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
                || inputClass == InputType.TYPE_CLASS_NUMBER
                && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        numeric = inputClass == InputType.TYPE_CLASS_NUMBER || inputClass == InputType.TYPE_CLASS_PHONE
                || inputClass == InputType.TYPE_CLASS_DATETIME;
        noLearning = sensitive || info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        if (panel != null) {
            panel.setSensitive(sensitive);
            panel.setRawMode(rawMode);
            panel.setInputKind(inputClass == InputType.TYPE_CLASS_PHONE ? 2 : numeric ? 1 : 0);
            panel.setEnterLabel(enterLabel(info));
        }
    }

    private static String enterLabel(EditorInfo info) {
        if (info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return "↵";
        if (info.actionLabel != null) return info.actionLabel.toString();
        return switch (info.imeOptions & EditorInfo.IME_MASK_ACTION) {
            case EditorInfo.IME_ACTION_GO -> "Go";
            case EditorInfo.IME_ACTION_SEARCH -> "Search";
            case EditorInfo.IME_ACTION_SEND -> "Send";
            case EditorInfo.IME_ACTION_NEXT -> "Next";
            case EditorInfo.IME_ACTION_DONE -> "Done";
            case EditorInfo.IME_ACTION_PREVIOUS -> "Prev";
            default -> "↵";
        };
    }

    private void updateNavigationBar() {
        if (preferences == null || getWindow() == null || getWindow().getWindow() == null) return;
        boolean dark = preferences.usesDarkTheme(getResources().getConfiguration());
        boolean slate = ImePreferences.DEFAULT_THEME.equals(preferences.theme());
        android.view.Window window = getWindow().getWindow();
        window.setNavigationBarColor(KeyboardPanel.panelBackground(dark || Build.VERSION.SDK_INT < 27, slate));
        if (Build.VERSION.SDK_INT >= 27) {
            View decor = window.getDecorView();
            int flags = decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(dark ? flags & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    : flags | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        commitRaw();
        if (panel != null) panel.resetTransientPanels();
        super.onFinishInputView(finishingInput);
    }

    @Override public void onFinishInput() {
        // Android may already have switched editors here. Never insert old text into a new one.
        sessionId++;
        resetComposition();
        super.onFinishInput();
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd,
                                            int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
        boolean typedLetter = directLetter && oldStart == oldEnd && newStart == newEnd
                && newStart == oldStart + 1;
        directLetter = false;
        if (newStart != newEnd || newStart < oldStart || newStart > oldStart + 1) lastSpaceTap = -1;
        if (composing.length() > 0 && (newStart != candidatesEnd || newEnd != candidatesEnd)) {
            // Cursor/selection moved: keep the literal text already in the field, end conversion.
            composing.setLength(0);
            InputConnection connection = getCurrentInputConnection();
            if (connection != null) connection.finishComposingText();
            updateCandidates();
        }
        // A normal letter cannot begin a new word or sentence. Cursor jumps,
        // replacements and separators still consult the editor.
        if (!typedLetter) updateShift();
    }

    @Override public void onText(String text) {
        if (text == null || text.isEmpty()) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        if (text.equals(" ")) { onSpace(); return; }
        if (text.equals("\n")) { onEnter(); return; }
        feedback(AudioManager.FX_KEYPRESS_STANDARD);
        lastSpaceTap = -1;

        if (rawMode || sensitive || numeric) {
            directLetter = rawMode && text.length() == 1 && Character.isLetterOrDigit(text.charAt(0))
                    && (capsFlags & InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) == 0;
            connection.commitText(text, 1);
        } else {
            typeReading(connection, text);
        }
        if (shiftState == 1) {
            shiftState = 0;
            lastShiftTap = 0;
        }
        // The editor will report the new cursor through onUpdateSelection.
        // Avoid a synchronous round trip to it in the key handler.
        if (panel != null) panel.setShiftState(shiftState);
    }

    private void typeReading(InputConnection connection, String text) {
        int boundary = composing.lastIndexOf(" ") + 1;
        boolean reading = isReadingText(text);
        boolean matches = (boundary > 0 || !reading)
                && engine.hasPrefix(composing + text, preferences.caseSensitive(), preferences.disabledLanguagePairs());
        if (!reading && !matches) {
            commitLiteral(connection, text);
            return;
        }
        if (boundary > 0 && !matches) {
            // The phrase no longer matches. Keep its completed words and look up the current word.
            connection.beginBatchEdit();
            try {
                connection.commitText(composing.substring(0, boundary), 1);
                composing.delete(0, boundary);
                appendReading(connection, text);
            } finally {
                connection.endBatchEdit();
            }
        } else {
            appendReading(connection, text);
        }
    }

    private void appendReading(InputConnection connection, String text) {
        composing.append(text);
        String query = composing.toString();
        connection.setComposingText(query, 1);
        updateCandidates(query);
    }

    private static boolean isReadingText(String text) {
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            int category = Character.getType(codePoint);
            if (!Character.isLetterOrDigit(codePoint) && category != Character.NON_SPACING_MARK
                    && category != Character.COMBINING_SPACING_MARK && codePoint != '_' && codePoint != '\''
                    && codePoint != '-') return false;
            offset += Character.charCount(codePoint);
        }
        return true;
    }

    @Override public void onBackspace() {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        feedback(AudioManager.FX_KEYPRESS_DELETE);
        directLetter = false;
        lastSpaceTap = -1;
        if (composing.length() > 0) {
            int end = composing.offsetByCodePoints(composing.length(), -1);
            composing.delete(end, composing.length());
            String query = composing.toString();
            connection.setComposingText(query, 1);
            if (query.isEmpty()) connection.finishComposingText();
            updateCandidates(query);
        } else {
            CharSequence selected = connection.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
                connection.commitText("", 1);
            } else if (!connection.deleteSurroundingTextInCodePoints(1, 0)) {
                // Legacy editors sometimes implement only the UTF-16 method.
                CharSequence before = connection.getTextBeforeCursor(2, 0);
                int units = before != null && before.length() >= 2
                        && Character.isSurrogatePair(before.charAt(before.length() - 2), before.charAt(before.length() - 1)) ? 2 : 1;
                connection.deleteSurroundingText(units, 0);
            }
        }
    }

    @Override public void onSpace() {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        feedback(AudioManager.FX_KEYPRESS_SPACEBAR);
        space(connection);
    }

    private void space(InputConnection connection) {
        directLetter = false;
        long previousTap = lastSpaceTap;
        lastSpaceTap = -1;
        if (composing.length() > 0 && !rawMode && !sensitive && !numeric) {
            boolean caseSensitive = preferences.caseSensitive();
            long disabled = preferences.disabledLanguagePairs();
            if (engine.hasPrefix(composing + " ", caseSensitive, disabled)) {
                appendReading(connection, " ");
                return;
            }
            if (preferences.spaceSelectsCandidate()) {
                // Check the live reading even when the suggestion strip is still updating.
                Candidate exact = engine.bestExact(composing.toString(), caseSensitive,
                        mayRankByUsage() ? repository::usageCount : null, disabled);
                if (exact != null) {
                    commitCandidate(exact);
                    return;
                }
            }
        }
        long now = SystemClock.uptimeMillis();
        EditorInfo editor = getCurrentInputEditorInfo();
        int variation = editor == null ? 0 : editor.inputType & InputType.TYPE_MASK_VARIATION;
        boolean doubleSpace = preferences.doubleSpacePeriod() && !sensitive && !numeric
                && variation != InputType.TYPE_TEXT_VARIATION_URI
                && variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                && variation != InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
        if (doubleSpace && previousTap >= 0 && now - previousTap < DOUBLE_SPACE_TIMEOUT_MS
                && insertDoubleSpacePeriod(connection)) return;
        if (commitLiteral(connection, " ") && doubleSpace) lastSpaceTap = now;
    }

    private boolean insertDoubleSpacePeriod(InputConnection connection) {
        CharSequence before = connection.getTextBeforeCursor(3, 0);
        if (before == null || before.length() < 2 || before.charAt(before.length() - 1) != ' ') return false;
        int preceding = Character.codePointBefore(before, before.length() - 1);
        int category = Character.getType(preceding);
        if (!Character.isLetterOrDigit(preceding) && category != Character.NON_SPACING_MARK
                && category != Character.COMBINING_SPACING_MARK) return false;
        CharSequence selected = connection.getSelectedText(0);
        if (selected != null && selected.length() > 0) return false;
        connection.beginBatchEdit();
        try {
            if (!connection.deleteSurroundingText(1, 0)) return false;
            if (connection.commitText(". ", 1)) return true;
            connection.commitText(" ", 1);
            return false;
        } finally {
            connection.endBatchEdit();
        }
    }

    @Override public void onEnter() {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        feedback(AudioManager.FX_KEYPRESS_RETURN);
        directLetter = false;
        EditorInfo info = getCurrentInputEditorInfo();
        if (info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
            if (info.actionLabel != null && info.actionId != 0) {
                commitRaw();
                connection.performEditorAction(info.actionId);
                return;
            }
            if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                commitRaw();
                connection.performEditorAction(action);
                return;
            }
        }
        commitLiteral(connection, "\n");
    }

    @Override public void onCandidate(Candidate candidate) {
        if (candidate == null || sensitive || composing.length() == 0
                || !candidatesFor.contentEquals(composing)
                || candidateLanguageFilter != preferences.disabledLanguagePairs()) return;
        boolean offered = false;
        for (Candidate available : candidates) {
            if (available == candidate || available.trigger.equals(candidate.trigger)
                    && available.output.equals(candidate.output)) {
                offered = true;
                break;
            }
        }
        if (offered) {
            feedback(AudioManager.FX_KEYPRESS_STANDARD);
            commitCandidate(candidate);
        }
    }

    private void commitCandidate(Candidate candidate) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        connection.commitText(preferences.appendSpace() ? candidate.output + " " : candidate.output, 1);
        if (repository != null && !noLearning && !preferences.incognito()) repository.recordSelection(candidate);
        resetComposition();
        if (panel != null) panel.collapseCandidates();
    }

    @Override public void onRawText() { feedback(AudioManager.FX_KEYPRESS_STANDARD); commitRaw(); }

    private void commitRaw() {
        directLetter = false;
        lastSpaceTap = -1;
        if (composing.length() == 0) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection != null) connection.commitText(composing.toString(), 1);
        resetComposition();
    }

    // commitText replaces the whole composing span and finishes it in one editor operation.
    private boolean commitLiteral(InputConnection connection, String suffix) {
        if (composing.length() == 0) return connection.commitText(suffix, 1);
        boolean committed = connection.commitText(composing + suffix, 1);
        resetComposition();
        return committed;
    }

    private void resetComposition() {
        directLetter = false;
        lastSpaceTap = -1;
        composing.setLength(0);
        candidates = Collections.emptyList();
        candidatesFor = "";
        requestId++;
        if (pendingLookup != null) pendingLookup.cancel(false);
        if (panel != null) panel.setCandidates("", candidates);
    }

    private boolean mayRankByUsage() {
        return repository != null && !noLearning && preferences.learnUsage() && !preferences.incognito();
    }

    private void updateCandidates() {
        updateCandidates(composing.toString());
    }

    private void updateCandidates(String query) {
        if (preferences == null || destroyed) return;
        final long request = ++requestId;
        final long session = sessionId;
        if (pendingLookup != null) pendingLookup.cancel(false);
        if (query.isEmpty() || sensitive || rawMode || numeric) {
            candidates = Collections.emptyList();
            candidatesFor = "";
            if (panel != null) panel.setCandidates("", candidates);
            return;
        }
        // The strip can keep painting its current choices while the next lookup runs.
        // A tap on an old choice cannot commit it against a different reading.
        candidatesFor = "";
        if (panel != null) panel.setReading(query);
        final CandidateEngine currentEngine = engine;
        final boolean prefixes = preferences.prefixMatching();
        final boolean caseSensitive = preferences.caseSensitive();
        final long disabled = preferences.disabledLanguagePairs();
        final DictionaryRepository ranking = mayRankByUsage() ? repository : null;
        pendingLookup = worker.submit(() -> {
            Map<String, Integer> usage = ranking == null ? null : ranking.usageSnapshot();
            List<Candidate> result = currentEngine.lookup(query, prefixes, caseSensitive, usage, disabled);
            main.post(() -> {
                if (destroyed || request != requestId || session != sessionId || !query.contentEquals(composing)) return;
                candidates = result;
                candidatesFor = query;
                candidateLanguageFilter = disabled;
                if (panel != null) panel.setCandidates(query, result);
            });
        });
    }

    @Override public void onShift(boolean lock) {
        long now = SystemClock.uptimeMillis();
        if (lock || shiftState == 1 && lastShiftTap != 0 && now - lastShiftTap < 350) shiftState = 2;
        else shiftState = shiftState == 0 ? 1 : 0;
        lastShiftTap = now;
        if (panel != null) panel.setShiftState(shiftState);
        feedback(AudioManager.FX_KEYPRESS_STANDARD);
    }

    private void updateShift() {
        if (preferences == null) return;
        if (capsFlags != 0 && shiftState != 2 && composing.length() == 0
                && !sensitive && !numeric && preferences.autoCaps()) {
            InputConnection connection = getCurrentInputConnection();
            if (connection != null) shiftState = connection.getCursorCapsMode(capsFlags) != 0 ? 1 : 0;
        }
        if (panel != null) panel.setShiftState(shiftState);
    }

    @Override public void onModeToggle() {
        commitRaw();
        rawMode = !rawMode;
        if (panel != null) { panel.setRawMode(rawMode); panel.collapseCandidates(); }
        updateCandidates();
    }

    @Override public void onToggleIncognito() {
        boolean enabled = !preferences.incognito();
        preferences.shared().edit().putBoolean("incognito", enabled).apply();
        Toast.makeText(this, enabled ? "Incognito: choices are not learned" : "Incognito off", Toast.LENGTH_SHORT).show();
    }

    @Override public void onCursorMove(int delta) {
        commitRaw();
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        int code = delta < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        for (int i = 0; i < Math.min(Math.abs(delta), 32); i++) {
            connection.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            connection.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        }
    }

    @Override public void onSettings() {
        openSettings(false);
    }

    @Override public void onThemeSettings() {
        openSettings(true);
    }

    private void openSettings(boolean theme) {
        commitRaw();
        requestHideSelf(0);
        startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.OPEN_SETTINGS, true)
                .putExtra(SettingsActivity.OPEN_THEME, theme)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    @Override public void onSwitchIme() {
        commitRaw();
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (manager != null) manager.showInputMethodPicker();
    }

    @Override public void onPreviousIme() {
        commitRaw();
        if (Build.VERSION.SDK_INT < 28 || !switchToPreviousInputMethod()) onSwitchIme();
    }

    @Override public void onPaste() {
        // Clipboard is read only in response to an explicit user tap, never polled or retained.
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence text = clip.getItemAt(0).getText();
        if (text == null) {
            Toast.makeText(this, "Copy text to paste it here", Toast.LENGTH_SHORT).show();
            return;
        }
        commitRaw();
        connection.commitText(text, 1);
    }

    @Override public void onHideKeyboard() { commitRaw(); requestHideSelf(0); }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && panel != null && panel.closeTransientPanels()) {
            return true;
        }
        // Hardware input participates while this IME is active. Leave shortcut chords alone.
        if (!event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()
                && event.getDeviceId() != KeyCharacterMap.VIRTUAL_KEYBOARD && !sensitive && !rawMode && !numeric) {
            if (keyCode == KeyEvent.KEYCODE_DEL && composing.length() > 0) { onBackspace(); return true; }
            if (keyCode == KeyEvent.KEYCODE_SPACE && composing.length() > 0) { onSpace(); return true; }
            if (keyCode == KeyEvent.KEYCODE_ENTER && composing.length() > 0) { onEnter(); return true; }
            int codePoint = event.getUnicodeChar();
            if (codePoint > 0 && Character.isValidCodePoint(codePoint) && !Character.isISOControl(codePoint)) {
                onText(new String(Character.toChars(codePoint)));
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private void configureFeedback() {
        audio = preferences.sound() ? getSystemService(AudioManager.class) : null;
        pulseIntensity = preferences.haptics() ? preferences.hapticIntensity() : 0;
        vibrator = getSystemService(Vibrator.class);
        customPulse = null;
    }

    @Override public void onKeyPress(int sound) {
        vibrateOnKeyPress();
        if (audio != null) audio.playSoundEffect(sound, 0.35f);
    }

    private void feedback(int sound) {
        if (panel == null || !panel.isCompletingPress()) onKeyPress(sound);
    }

    private void vibrateOnKeyPress() {
        if (panel == null || !panel.isHapticFeedbackEnabled() || pulseIntensity == 0) return;
        if (Build.VERSION.SDK_INT >= 27 && pulseIntensity == ImePreferences.DEFAULT_HAPTIC_INTENSITY
                && panel.isAttachedToWindow()) {
            // Let the device choose its tuned keyboard tick and honor system settings.
            panel.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_PRESS);
            return;
        }
        if (vibrator == null || Settings.System.getInt(getContentResolver(),
                Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return;
        if (customPulse == null) {
            if (!vibrator.hasVibrator()) return;
            customPulse = vibrator.hasAmplitudeControl()
                    ? VibrationEffect.createOneShot(KEY_VIBRATION_MS, Math.round(255 * pulseIntensity / 100f))
                    : VibrationEffect.createOneShot(Math.max(1, Math.round(KEY_VIBRATION_MS * pulseIntensity / 100f)),
                            VibrationEffect.DEFAULT_AMPLITUDE);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(customPulse, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH));
        } else {
            vibrator.vibrate(customPulse, TOUCH_AUDIO_ATTRIBUTES);
        }
    }

    @Override public void onDestroy() {
        destroyed = true;
        sessionId++;
        if (preferences != null) preferences.shared().unregisterOnSharedPreferenceChangeListener(preferenceListener);
        if (pendingLookup != null) pendingLookup.cancel(true);
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
