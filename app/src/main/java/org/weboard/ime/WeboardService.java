package org.weboard.ime;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ClipDescription;
import org.weboard.ime.data.ClipboardHistory;
import org.weboard.ime.data.ClipParts;
import org.weboard.ime.data.ClipboardImages;
import android.content.Intent;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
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
import org.weboard.core.SuggestionLanguages.Pairs;
import org.weboard.ime.data.DictionaryRepository;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.KeyboardTools;
import org.weboard.ime.data.Conversion;
import org.weboard.ime.data.TypingModel;
import org.weboard.ime.data.EmojiSuggestions;
import org.weboard.ime.data.Layouts;
import org.weboard.ime.data.KeyRows;
import android.view.inputmethod.InputMethodSubtype;
import org.weboard.ime.ui.FontHelper;
import org.weboard.ime.ui.KeyboardPanel;

import java.util.Collections;
import java.util.HashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Real system IME: composing readings belong to the current editor connection. */
public class WeboardService extends InputMethodService implements KeyboardPanel.Listener {
    private static final int DOUBLE_SPACE_TIMEOUT_MS = 400;
    private static final int CONTEXT_CHARS = 96;
    private static final Pattern COMPLETED_WORD = Pattern.compile(
            "(?:^|(?<=[\\s(\\[\"“]))([A-Za-z]+(?:['’][A-Za-z]+)*) +\\z");
    private final Handler main = new Handler(Looper.getMainLooper());
    // A slow legacy editor must not block spelling lookup or touch dispatch. Keep only its newest request.
    private final ThreadPoolExecutor contextReader = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.DiscardOldestPolicy());
    private volatile long contextRevision;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final StringBuilder composing = new StringBuilder();
    private final PlainTextEditor editor = new PlainTextEditor();
    // The displayed reading can differ from the keystrokes (e.g. Hangul).
    private String displayed = "";
    private ImePreferences preferences;
    private ClipboardHistory clipHistory;
    private ScreenshotClipboard screenshots;
    private ClipboardManager systemClipboard;
    private boolean inputViewActive, watchingClipboard;
    private long classifiedClipTime;
    private final ThreadPoolExecutor imageCopies = new ThreadPoolExecutor(0, 1, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8));
    private final Map<Long, Boolean> copyingImages = new HashMap<>();
    private long clipboardSession;
    // Completion must survive disposal of this IME's ordinary editor callbacks so that
    // an abandoned import can still remove its private file.
    private final Handler imageResults = new Handler(Looper.getMainLooper());
    private final Runnable expireImages = this::scheduleImageExpiry;

    private void scheduleImageExpiry() {
        main.removeCallbacks(expireImages);
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        for (ClipboardHistory.Clip clip : clipHistory.clips(now)) {
            if (clip.image() && !clip.pinned()) next = Math.min(next, clip.time() + ClipboardHistory.LIFETIME);
        }
        if (next != Long.MAX_VALUE) main.postDelayed(expireImages, Math.max(1, next - now));
    }
    private final ClipboardManager.OnPrimaryClipChangedListener clipListener = this::captureClipboard;
    private KeyHaptics haptics;
    private AudioManager audio;
    private int capsFlags;
    private boolean directLetter;
    private boolean selectionRange;
    private DictionaryRepository repository;
    private CandidateEngine engine = new CandidateEngine(Collections.emptyList());
    private Set<String> bundledHangulReadings = Collections.emptySet();
    private long indexedVersion = -1;
    private long requestId;
    private long sessionId;
    private Future<List<Candidate>> pendingWords;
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
    private String candidatesFor;
    private Pairs candidateLanguageFilter = Pairs.NONE;
    private KeyboardPanel panel;
    private FloatingKeyboard floating;
    private final MediaPicker mediaPicker = new MediaPicker();
    private final DictationSession dictation = new DictationSession(this);
    private final Conversion conversion = new Conversion();
    private TypingModel typing;
    private EmojiSuggestions emojiSuggestions;
    private String layout;
    private String olderWord = "", previousWord = "";
    private String previousGap = " ";
    private boolean dictionaryMode;
    private boolean suppressCorrections;
    private boolean selectWhenReady;
    private boolean reverted;
    // One reversible boundary in this editor. For a tapped completion, Backspace
    // reopens the accepted spelling. After autocorrection it restores the original.
    private record LastCommit(String visible, String reading, String older, String previous, String gap,
                              String correctedTrigger) {}
    private LastCommit lastCommit;
    // One explicitly declined correction, scoped to uninterrupted typing in
    // this field. Never persist it or carry it into a private editor.
    private String declined = "";
    private String automaticSpaceAfter = "";

    private boolean dictionary() {
        return dictionaryMode && "en-US".equals(layout);
    }

    private String preedit(String query) {
        if ("te-IN".equals(layout)) return KeyRows.telugu(query);
        return Conversion.supports(layout) ? Conversion.preedit(layout, query) : query;
    }

    @Override public void onCurrentInputMethodSubtypeChanged(InputMethodSubtype subtype) {
        super.onCurrentInputMethodSubtypeChanged(subtype);
        String id = Layouts.fromSubtype(subtype);
        if (id != null && preferences != null) preferences.setActiveLayout(id);
    }

    private void clearContext() {
        contextRevision++;
        olderWord = previousWord = automaticSpaceAfter = declined = "";
        previousGap = " ";
        lastCommit = null;
        reverted = false;
        selectWhenReady = false;
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (prefs, key) -> {
        if (KeyboardTools.KEY.equals(key) || key == null) preferences = ImePreferences.forTyping(this);
        if (key == null || DictationSession.CLEANUP.equals(key) || "voice_typing".equals(key)
                || "incognito".equals(key) || KeyboardTools.KEY.equals(key)) dictation.preferencesChanged();
        if (ImePreferences.HAPTICS.equals(key) || ImePreferences.HAPTIC_INTENSITY.equals(key)
                || "sound".equals(key) || key == null) {
            configureFeedback();
            if (key != null) return;
        }
        if (ImePreferences.ACTIVE_LAYOUT.equals(key) || ImePreferences.ENABLED_LAYOUTS.equals(key)
                || ImePreferences.WE_BOARD.equals(key) || key == null) {
            commitRaw();
            clearContext();
            layout = preferences.activeLayout();
            dictionaryMode = preferences.weBoardEnabled();
            if (repository == null || repository.version() != indexedVersion) reloadDictionary();
            shiftState = 0;
            updateShift();
        }
        if (key == null || "clipboard_enabled".equals(key) || ClipboardHistory.ENABLED.equals(key)
                || "incognito".equals(key) || ScreenshotClipboard.ENABLED.equals(key) || "clipboard_suggestions".equals(key) || KeyboardTools.KEY.equals(key)) {
            if ("incognito".equals(key) || ClipboardHistory.ENABLED.equals(key) || "clipboard_enabled".equals(key)) {
                clipHistory.ignoreThrough(System.currentTimeMillis());
                ScreenshotClipboard.privacyBoundary(this);
            }
            if (!preferences.clipboardEnabled() || !preferences.bool(ClipboardHistory.ENABLED, false)) {
                clipHistory.clear(false, System.currentTimeMillis());
            }
            updateClipboardSession();
        }
        if ("incognito".equals(key)) {
            clearContext();
        }
        if (!ImePreferences.DISABLED_LANGUAGE_PAIRS.equals(key) && !ImePreferences.EXTRA_PAIRS.equals(key)) {
            if (panel != null) panel.reloadPreferences();
            updateNavigationBar();
        }
        updateCandidates();
    };

    @Override public void onCreate() {
        super.onCreate();
        preferences = ImePreferences.forTyping(this);
        clipHistory = new ClipboardHistory(this);
        screenshots = new ScreenshotClipboard(this, clipHistory, imageResults, imageCopies, () -> {
            scheduleImageExpiry();
            captureClipboard();
            if (panel != null) panel.refreshClipboard();
        });
        imageCopies.execute(() -> ClipboardImages.cleanStale(getApplicationContext()));
        main.post(expireImages);
        systemClipboard = getSystemService(ClipboardManager.class);
        layout = preferences.activeLayout();
        dictionaryMode = preferences.weBoardEnabled();
        typing = new TypingModel(getApplicationContext());
        emojiSuggestions = new EmojiSuggestions(getApplicationContext());
        String initialLayout = layout;
        worker.execute(() -> {
            typing.warmUp(initialLayout);
            if ("en-US".equals(initialLayout) && preferences.bool("emoji_suggestions", true)) emojiSuggestions.warmUp();
        });
        preferences.shared().registerOnSharedPreferenceChangeListener(preferenceListener);
        configureFeedback();
        reloadDictionary();
    }

    private void reloadDictionary() {
        if (destroyed || dictionaryLoading || !dictionary()) return;
        dictionaryLoading = true;
        worker.execute(() -> {
            DictionaryRepository loaded = DictionaryRepository.get(this);
            final List<Entry> entries;
            final Set<String> korean;
            final long version;
            synchronized (loaded) {
                entries = loaded.snapshot();
                korean = loaded.bundledHangulReadings();
                version = loaded.version();
            }
            CandidateEngine next = new CandidateEngine(entries);
            FontHelper.warmUp(getApplicationContext());
            main.post(() -> {
                if (destroyed) return;
                dictionaryLoading = false;
                repository = loaded;
                engine = next;
                bundledHangulReadings = korean;
                indexedVersion = version;
                if (dictionary()) updateCandidates();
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
                // Some IME window decor consumes the navigation bar before children see it.
                WindowInsets root = view.getRootWindowInsets();
                if (root != null) nav = android.graphics.Insets.max(nav,
                        root.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()));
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
        floating = new FloatingKeyboard(panel, () -> haptics.press(panel));
        return floating;
    }

    @Override public void onComputeInsets(Insets insets) {
        super.onComputeInsets(insets);
        if (floating != null) floating.applyInsets(insets);
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        stopClipboardSession();
        selectionRange = info != null && info.initialSelStart != info.initialSelEnd;
        editor.start(info);
        if (restarting && getCurrentInputConnection() != null) {
            getCurrentInputConnection().finishComposingText();
        }
        sessionId++;
        clearContext();
        resetComposition();
        shiftState = 0;
        lastShiftTap = 0;
        selecting = false;
        configureForEditor(info);
        if (sensitive || noLearning || preferences.incognito()) screenshots.markPrivateEditor();
        if (info != null && info.initialSelStart == info.initialSelEnd)
            readEditorContext(info, info.initialSelEnd, true);
        updateShift();
        if (repository == null || repository.version() != indexedVersion) reloadDictionary();
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        inputViewActive = true;
        if (panel != null) {
            updateNavigationBar();
            panel.resetTransientPanels();
            configureForEditor(info);
            if (Build.VERSION.SDK_INT >= 35) panel.requestApplyInsets();
        }
        if (repository == null || repository.version() != indexedVersion) reloadDictionary();
        updateClipboardSession();
        updateShift();
        updateCandidates();
    }

    private boolean canReadEditorContext(EditorInfo info) {
        if (info == null || !"en-US".equals(layout) || rawMode || sensitive || noLearning || suppressCorrections
                || selectionRange || preferences.incognito()
                || (!preferences.showSuggestions() && !preferences.autoCorrect())
                || (info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        return switch (info.inputType & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                    InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT -> true;
            default -> false;
        };
    }

    private void readEditorContext(EditorInfo info, int cursor, boolean initial) {
        if (cursor <= 0 || !canReadEditorContext(info)) return;
        if (initial && Build.VERSION.SDK_INT >= 30) {
            CharSequence before = info.getInitialTextBeforeCursor(CONTEXT_CHARS, 0);
            if (before != null) {
                setEditorContext(before, cursor);
                return;
            }
        }
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        long revision = contextRevision;
        contextReader.execute(() -> {
            if (contextRevision != revision) return;
            CharSequence before = connection.getTextBeforeCursor(CONTEXT_CHARS, 0);
            if (before == null || contextRevision != revision) return;
            main.post(() -> {
                if (destroyed || contextRevision != revision || !canReadEditorContext(getCurrentInputEditorInfo())
                        || getCurrentInputConnection() != connection) return;
                setEditorContext(before, cursor);
                if (!previousWord.isEmpty()) updateCandidates();
            });
        });
    }

    private void setEditorContext(CharSequence before, int cursor) {
        if (before.length() > CONTEXT_CHARS) return;
        Matcher matcher = COMPLETED_WORD.matcher(before);
        if (!matcher.find() || matcher.end(1) - matcher.start(1) > 30
                || matcher.start(1) == 0 && before.length() < cursor) return;
        previousWord = matcher.group(1);
        previousGap = before.subSequence(matcher.end(1), before.length()).toString();
        int end = matcher.start(1);
        matcher.region(0, end);
        if (matcher.find() && matcher.end(1) - matcher.start(1) <= 30
                && (matcher.start(1) > 0 || before.length() == cursor)) olderWord = matcher.group(1);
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
        suppressCorrections = (type & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
                || variation == InputType.TYPE_TEXT_VARIATION_URI
                || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
        noLearning = sensitive || info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        mediaPicker.onEditor(this, !sensitive && !numeric);
        dictation.onEditor(info);
        if (panel != null) {
            panel.setVoiceAllowed(DictationSession.eligible(info));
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

    @Override public void onWindowShown() {
        super.onWindowShown();
        dictation.onEditor(getCurrentInputEditorInfo());
    }

    @Override public void onWindowHidden() {
        stopClipboardSession();
        dictation.onLeavingEditor();
        super.onWindowHidden();
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        stopClipboardSession();
        dictation.onLeavingEditor();
        commitRaw();
        clearContext();
        resetComposition();
        if (panel != null) panel.resetTransientPanels();
        super.onFinishInputView(finishingInput);
    }

    @Override public void onFinishInput() {
        stopClipboardSession();
        dictation.onLeavingEditor();
        // Android may already have switched editors here. Never insert old text into a new one.
        sessionId++;
        clearContext();
        resetComposition();
        super.onFinishInput();
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd,
                                            int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
        selectionRange = newStart != newEnd;
        if (selectionRange && (newStart != oldStart || newEnd != oldEnd)) {
            // A selection made while GPT is working must not be replaced by a late reply.
            dictation.onLeavingEditor();
        }
        boolean typedLetter = directLetter && oldStart == oldEnd && newStart == newEnd
                && newStart == oldStart + 1;
        directLetter = false;
        if (editor.moved(oldStart, newStart, newEnd)) {
            // Text is already in the field. A genuine cursor move starts a new reading.
            clearContext();
            resetComposition();
            if (!selectionRange) readEditorContext(getCurrentInputEditorInfo(), newEnd, false);
        }
        // A normal letter cannot begin a new word or sentence. Cursor jumps,
        // replacements and separators still consult the editor.
        if (!typedLetter) updateShift();
    }

    @Override public void onShortcut(String text) {
        if (sensitive || numeric || text == null || text.isEmpty()) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        feedback(AudioManager.FX_KEYPRESS_STANDARD);
        directLetter = false;
        lastSpaceTap = -1;
        clearContext();
        commitLiteral(connection, text);
        if (shiftState == 1) {
            shiftState = 0;
            lastShiftTap = 0;
            if (panel != null) panel.setShiftState(0);
        }
    }

    @Override public void onText(String text) {
        if (text == null || text.isEmpty()) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        if (text.equals(" ")) { onSpace(); return; }
        if (text.equals("\n")) { onEnter(); return; }
        feedback(AudioManager.FX_KEYPRESS_STANDARD);
        lastSpaceTap = -1;

        lastCommit = null;
        if (selectWhenReady) commitRaw();
        if (rawMode || sensitive || numeric) {
            automaticSpaceAfter = "";
            directLetter = rawMode && text.length() == 1 && Character.isLetterOrDigit(text.charAt(0))
                    && (capsFlags & InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) == 0;
            editor.insert(connection, text);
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
        if (!dictionary()) {
            if (isReadingText(text) && composing.length() < 96 && !layout.startsWith("mul-")) {
                appendReading(connection, text);
            } else {
                finishToken(connection, text);
            }
            return;
        }
        int boundary = composing.lastIndexOf(" ") + 1;
        boolean reading = isReadingText(text);
        boolean matches = (boundary > 0 || !reading)
                && engine.hasPrefix(composing + text, preferences.caseSensitive(), preferences.disabledLanguagePairs());
        if (!reading && !matches) {
            finishToken(connection, text);
            return;
        }
        if (boundary > 0 && !matches) {
            // The phrase no longer matches. Keep its completed words and look up the current word.
            rememberWords(composing.substring(0, boundary - 1));
            composing.delete(0, boundary);
            displayed = displayed.substring(boundary);
            appendReading(connection, text);
        } else {
            appendReading(connection, text);
        }
    }

    private void appendReading(InputConnection connection, String text) {
        reverted = false;
        automaticSpaceAfter = "";
        composing.append(text);
        String query = composing.toString();
        String next = preedit(query);
        if (next.startsWith(displayed)) {
            String extra = next.substring(displayed.length());
            if (!extra.isEmpty() && !editor.insert(connection, extra)) {
                resetComposition();
                return;
            }
        } else if (!editor.replace(connection, displayed, next)) {
            // The app changed the text or declined the rewrite. Keep the new key.
            clearContext();
            resetComposition();
            editor.insert(connection, preedit(text));
            return;
        }
        displayed = next;
        updateCandidates(query);
    }

    private static boolean isReadingText(String text) {
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            int category = Character.getType(codePoint);
            if (!Character.isLetterOrDigit(codePoint) && category != Character.NON_SPACING_MARK
                    && category != Character.COMBINING_SPACING_MARK && codePoint != '_' && codePoint != '\'' && codePoint != '’'
                    && codePoint != '-') return false;
            offset += Character.charCount(codePoint);
        }
        return true;
    }

    @Override public void onBackspace() {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        feedback(AudioManager.FX_KEYPRESS_DELETE);
        automaticSpaceAfter = "";
        if (lastCommit != null && !sensitive && !numeric && !rawMode && !suppressCorrections) {
            LastCommit last = lastCommit;
            lastCommit = null;
            if (editor.replace(connection, last.visible(), last.reading())) {
                olderWord = last.older();
                previousWord = last.previous();
                previousGap = last.gap();
                if (!last.correctedTrigger().isEmpty() && !noLearning && !preferences.incognito()
                        && "en-US".equals(layout)) declined = last.correctedTrigger();
                lastSpaceTap = -1;
                composing.append(last.reading());
                displayed = last.reading();
                reverted = true;
                updateCandidates(displayed);
                return;
            }
        }
        if (composing.length() == 0) clearContext();
        else reverted = selectWhenReady = false;
        directLetter = false;
        lastSpaceTap = -1;
        if (composing.length() > 0) {
            int end = composing.offsetByCodePoints(composing.length(), -1);
            composing.delete(end, composing.length());
            String query = composing.toString();
            String next = preedit(query);
            if (next.equals(displayed) || editor.replace(connection, displayed, next)) {
                displayed = next;
                updateCandidates(query);
                return;
            }
        }
        resetComposition();
        editor.resetCursor(-1);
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
        if (!automaticSpaceAfter.isEmpty() && composing.length() == 0 && !rawMode && !sensitive && !numeric) {
            // A habitual Space after a suggestion accepts its existing space.
            // A second deliberate Space can still make a period.
            String expected = automaticSpaceAfter + " ";
            automaticSpaceAfter = "";
            if (editor.matches(connection, expected)) {
                lastSpaceTap = SystemClock.uptimeMillis();
                return;
            }
            clearContext();
        }
        lastCommit = null;
        if (composing.length() > 0 && !rawMode && !sensitive && !numeric) {
            if (layout.startsWith("zh-")) {
                if (candidatesFor == null || !candidatesFor.contentEquals(composing)) { selectWhenReady = true; return; }
                if (!candidates.isEmpty() && candidates.get(0).exact) commitCandidate(candidates.get(0));
                else commitRaw();
                return;
            }
            if ("ja-JP".equals(layout)) {
                commitRaw();
                return;
            }
            if (dictionary()) {
                boolean caseSensitive = preferences.caseSensitive();
                Pairs disabled = preferences.disabledLanguagePairs();
                if (engine.hasPrefix(composing + " ", caseSensitive, disabled)) {
                    // A phrase can stay open while English next-word suggestions continue.
                    if (!caseSensitive && "i".contentEquals(composing) && canCorrect()) composing.setCharAt(0, 'I');
                    appendReading(connection, " ");
                    return;
                }
                if (preferences.spaceSelectsCandidate()) {
                    // Check the live reading even when the strip is still updating.
                    Candidate exact = engine.bestExact(composing.toString(), caseSensitive,
                            mayRankByUsage() ? repository::usageCount : null, disabled);
                    if (exact != null) {
                        commitCandidate(exact);
                        return;
                    }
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
                && insertDoubleSpacePeriod(connection)) {
            clearContext();
            resetComposition();
            return;
        }
        if (finishWord(connection, " ") && doubleSpace) lastSpaceTap = now;
        if (!previousWord.isEmpty()) updateCandidates();
    }

    private static String lastWord(String text) {
        return text.substring(text.lastIndexOf(' ') + 1);
    }

    // Advance the in-memory context only when a word is committed.
    private void rememberWords(String text) {
        if (text.isEmpty()) return;
        previousGap = " ";
        int last = text.lastIndexOf(' ');
        olderWord = last < 0 ? previousWord : text.substring(text.lastIndexOf(' ', last - 1) + 1, last);
        previousWord = text.substring(last + 1);
    }

    private boolean canCorrect() {
        return !sensitive && !numeric && !rawMode && !suppressCorrections && !reverted
                && !Conversion.supports(layout) && preferences.autoCorrect();
    }

    private Candidate correction() {
        if (!canCorrect() || composing.length() == 0) return null;
        List<Candidate> choices = candidates;
        if (candidatesFor == null || !candidatesFor.contentEquals(composing)) {
            if (pendingWords == null) return null;
            // The next thumb can land before the worker's posted UI callback.
            // Read the same result, with a short deadline so a cold model or a
            // large import cannot stall typing. Never apply an older spelling.
            try {
                choices = pendingWords.get(4, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return null;
            } catch (CancellationException | ExecutionException | TimeoutException unavailable) {
                return null;
            }
        }
        if (choices.isEmpty()) return null;
        Candidate first = choices.get(0);
        if (!first.word || !first.exact || !first.trigger.equals(lastWord(composing.toString()))) return null;
        if (first.trigger.equalsIgnoreCase(declined)) return null;
        // Search boxes often contain partial words on purpose. Keep simple completions
        // available to tap unless the host explicitly requested automatic corrections.
        EditorInfo info = getCurrentInputEditorInfo();
        if ("en-US".equals(layout) && info != null
                && (info.imeOptions & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEARCH
                && (info.inputType & InputType.TYPE_TEXT_FLAG_AUTO_CORRECT) == 0
                && first.output.length() == first.trigger.length() + 1
                && first.output.regionMatches(true, 0, first.trigger, 0, first.trigger.length())
                && Character.isLetter(first.output.charAt(first.trigger.length()))) return null;
        // Exact personal triggers stay literal. Bundled Hangul alone can share a
        // reading with English when restoring punctuation or spaces ("im", "thankyou").
        if (dictionary()) {
            String reading = composing.toString();
            boolean matchCase = preferences.caseSensitive();
            Pairs disabled = preferences.disabledLanguagePairs();
            if (reading.indexOf(' ') >= 0 && engine.bestExact(reading, matchCase, null, disabled) != null) return null;
            if (engine.bestExact(first.trigger, matchCase, null, disabled) != null) {
                if (preferences.spaceSelectsCandidate()
                        || !bundledHangulReadings.contains(first.trigger.toLowerCase(Locale.ROOT))) return null;
                String letters = first.output.replace("'", "").replace(" ", "");
                if (letters.length() == first.output.length() || !first.trigger.equalsIgnoreCase(letters)) return null;
            }
        }
        return first;
    }

    private boolean finishWord(InputConnection connection, String suffix) {
        Candidate replacement = correction();
        String typed = composing.toString();
        if (replacement == null) {
            boolean committed = commitLiteral(connection, suffix);
            if (!suffix.equals(" ")) olderWord = previousWord = "";
            else if (committed) rememberSpacedWord(typed);
            return committed;
        }
        String word = typed.substring(0, typed.lastIndexOf(' ') + 1) + replacement.output;
        String output = word + suffix;
        if (!editor.replace(connection, displayed, output)) {
            olderWord = previousWord = "";
            return commitLiteral(connection, suffix);
        }
        lastCommit = new LastCommit(output, typed, olderWord, previousWord, previousGap, replacement.trigger);
        if (suffix.equals(" ")) rememberWords(word);
        else olderWord = previousWord = "";
        resetComposition();
        return true;
    }

    private void rememberSpacedWord(String word) {
        if ("en-US".equals(layout) && !suppressCorrections && !word.isEmpty() && word.length() <= CONTEXT_CHARS
                && (preferences.showSuggestions() || preferences.autoCorrect() || dictionary())) {
            lastCommit = new LastCommit(word + " ", word, olderWord, previousWord, previousGap, "");
        }
        rememberWords(word);
    }

    private void finishToken(InputConnection connection, String text) {
        boolean punctuation = text.length() == 1 && ".,!?;:".contains(text) && !suppressCorrections
                && !Conversion.supports(layout);
        String after = automaticSpaceAfter;
        automaticSpaceAfter = "";
        if (!punctuation) {
            olderWord = previousWord = "";
            commitLiteral(connection, text);
            return;
        }
        boolean autoSpace = preferences.autoSpace();
        String suffix = autoSpace ? text + " " : text;
        // Join punctuation to a tapped word or punctuation run ("?!") in
        // one verified edit. Never consume a manually inserted space.
        if (!after.isEmpty() && composing.length() == 0
                && editor.replace(connection, after + " ", after + suffix)) {
            olderWord = previousWord = "";
            resetComposition();
        } else if (!finishWord(connection, suffix)) return;
        if (autoSpace) automaticSpaceAfter = text;
    }

    private boolean insertDoubleSpacePeriod(InputConnection connection) {
        CharSequence before = connection.getTextBeforeCursor(3, 0);
        if (before == null || before.length() < 2 || before.charAt(before.length() - 1) != ' ') return false;
        int preceding = Character.codePointBefore(before, before.length() - 1);
        int category = Character.getType(preceding);
        if (!Character.isLetterOrDigit(preceding) && category != Character.NON_SPACING_MARK
                && category != Character.COMBINING_SPACING_MARK) return false;
        return editor.replace(connection, " ", ". ");
    }

    @Override public void onEnter() {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        feedback(AudioManager.FX_KEYPRESS_RETURN);
        lastCommit = null;
        automaticSpaceAfter = "";
        directLetter = false;
        EditorInfo info = getCurrentInputEditorInfo();
        if (info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
            if (info.actionLabel != null && info.actionId != 0) {
                clearContext();
                commitRaw();
                connection.performEditorAction(info.actionId);
                return;
            }
            if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                clearContext();
                commitRaw();
                connection.performEditorAction(action);
                return;
            }
        }
        finishWord(connection, "\n");
    }

    @Override public void onCandidate(Candidate candidate) {
        if (candidate == null || sensitive || numeric || rawMode
                || candidatesFor == null || !candidatesFor.contentEquals(composing)
                || !candidateLanguageFilter.equals(preferences.disabledLanguagePairs())) return;
        boolean offered = false;
        for (Candidate available : candidates) {
            if (available == candidate || available.word == candidate.word && available.emoji == candidate.emoji
                    && available.trigger.equals(candidate.trigger) && available.output.equals(candidate.output)) {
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
        boolean mapping = !candidate.word && !candidate.emoji;
        boolean space = candidate.word || mapping && dictionary() && preferences.appendSpace();
        String prefix = mapping ? "" : composing.substring(0, composing.lastIndexOf(" ") + 1);
        // Empty readings are next-word predictions. Validate their context too,
        // even when an editor hasn't yet reported a new selection.
        String word = prefix + candidate.output;
        String output = word + (space ? " " : "");
        boolean committed = candidate.word && displayed.isEmpty()
                ? !previousWord.isEmpty() && editor.matches(connection, previousWord + previousGap)
                        && editor.insert(connection, output)
                : editor.replace(connection, displayed, output);
        if (!committed) {
            clearContext();
            resetComposition();
            return;
        }
        lastCommit = null;
        if (candidate.word) {
            if (candidate.exact && candidate.trigger.equalsIgnoreCase(declined)) declined = "";
            rememberSpacedWord(word);
        } else olderWord = previousWord = "";
        automaticSpaceAfter = candidate.word ? previousWord : "";
        if (mapping && dictionary() && repository != null && !noLearning && !preferences.incognito()) {
            repository.recordSelection(candidate);
        }
        resetComposition();
        if (panel != null) panel.collapseCandidates();
        if (candidate.word) updateCandidates();
    }

    @Override public void onRawText() { feedback(AudioManager.FX_KEYPRESS_STANDARD); commitRaw(); }

    private void commitRaw() {
        directLetter = false;
        lastSpaceTap = -1;
        lastCommit = null;
        automaticSpaceAfter = "";
        if (composing.length() == 0 && candidates.isEmpty() && pendingLookup == null) return;
        resetComposition();
    }

    private boolean commitLiteral(InputConnection connection, String suffix) {
        if (composing.length() > 0 || !candidates.isEmpty() || pendingLookup != null) resetComposition();
        return editor.insert(connection, suffix);
    }

    private void resetComposition() {
        contextRevision++;
        selectWhenReady = false;
        reverted = false;
        directLetter = false;
        lastSpaceTap = -1;
        composing.setLength(0);
        displayed = "";
        candidates = Collections.emptyList();
        candidatesFor = "";
        requestId++;
        cancelLookup();
        if (panel != null) panel.setCandidates("", candidates);
    }

    private void cancelLookup() {
        if (pendingWords != null) pendingWords.cancel(false);
        if (pendingLookup != null) pendingLookup.cancel(false);
        pendingWords = null;
        pendingLookup = null;
    }

    private boolean mayRankByUsage() {
        return repository != null && !noLearning && preferences.learnUsage() && !preferences.incognito();
    }

    private void updateCandidates() {
        updateCandidates(composing.toString());
    }

    private void updateCandidates(String query) {
        if (preferences == null || destroyed) return;
        if (!query.isEmpty()) contextRevision++;
        final long request = ++requestId;
        final long session = sessionId;
        cancelLookup();
        final String language = layout;
        final int boundary = query.lastIndexOf(' ') + 1;
        final String completed = boundary == 0 ? "" : query.substring(0, boundary - 1);
        int split = completed.lastIndexOf(' ');
        final String context = boundary == 0 ? previousWord : completed.substring(split + 1);
        final String older = boundary == 0 ? olderWord : split < 0 ? previousWord : lastWord(completed.substring(0, split));
        final boolean dictionary = dictionary();
        final boolean convert = Conversion.supports(language);
        final boolean showWords = preferences.showSuggestions();
        final boolean showEmoji = showWords && preferences.bool("emoji_suggestions", true);
        final boolean predict = !convert && !suppressCorrections && !layout.startsWith("mul-")
                && (showWords || preferences.autoCorrect() && !query.isEmpty());
        if (query.isEmpty() && (!predict || context.isEmpty()) || sensitive || rawMode || numeric
                || !predict && !dictionary && !convert) {
            candidates = Collections.emptyList();
            candidatesFor = "";
            if (panel != null) panel.setCandidates("", candidates);
            return;
        }
        // The strip can keep painting its current choices while the next lookup runs.
        // A tap on an old choice cannot commit it against a different reading.
        candidatesFor = null;
        if (panel != null) panel.setReading(preedit(query));
        final CandidateEngine currentEngine = engine;
        final boolean prefixes = preferences.prefixMatching();
        final boolean caseSensitive = preferences.caseSensitive();
        final Pairs disabled = preferences.disabledLanguagePairs();
        final DictionaryRepository ranking = dictionary && mayRankByUsage() ? repository : null;
        // A quick Space only needs the model's leading choice, before script
        // expansion, usage lookup and emoji. Run the spelling task inline on
        // that worker so the grid never waits for another item in its queue.
        String token = query.substring(boundary);
        FutureTask<List<Candidate>> wordsTask = predict ? new FutureTask<>(() ->
                typing.suggest(language, "te-IN".equals(language) ? KeyRows.telugu(token) : token, older, context)) : null;
        pendingWords = wordsTask;
        pendingLookup = worker.submit(() -> {
            if (wordsTask != null) {
                wordsTask.run();
                if (wordsTask.isCancelled()) return Collections.emptyList();
            }
            List<Candidate> words = wordsTask == null ? Collections.emptyList() : wordsTask.get();
            Map<String, Integer> usage = ranking == null ? null : ranking.usageSnapshot();
            List<Candidate> mappings = dictionary
                    ? currentEngine.lookup(query, prefixes, caseSensitive, usage, disabled) : Collections.emptyList();
            List<Candidate> result = convert ? conversion.lookup(getApplicationContext(), language, query)
                    : TypingModel.combine(words, mappings, predict && showEmoji
                            ? emojiSuggestions.suggest(language, token) : Collections.emptyList());
            main.post(() -> {
                if (destroyed || request != requestId || session != sessionId || !query.contentEquals(composing)) return;
                candidates = result;
                candidatesFor = query;
                candidateLanguageFilter = disabled;
                if (selectWhenReady) {
                    if (result.isEmpty() || !result.get(0).exact) commitRaw();
                    else commitCandidate(result.get(0));
                } else if (panel != null) panel.setCandidates(preedit(query), showWords || convert ? result : mappings);
            });
            return result;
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
        if (KeyRows.autoCaps(layout) && capsFlags != 0 && shiftState != 2 && composing.length() == 0
                && !sensitive && !numeric && preferences.autoCaps()) {
            InputConnection connection = getCurrentInputConnection();
            if (connection != null) shiftState = connection.getCursorCapsMode(capsFlags) != 0 ? 1 : 0;
        }
        if (panel != null) panel.setShiftState(shiftState);
    }

    @Override public void onModeToggle() {
        commitRaw();
        clearContext();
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

    @Override public void onDeleteWords(int count) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || sensitive || numeric) return;
        commitRaw();
        clearContext();
        CharSequence before = connection.getTextBeforeCursor(1024, 0);
        if (before == null) return;
        int end = before.length();
        for (int i = 0; i < count && end > 0; i++) {
            while (end > 0 && Character.isWhitespace(before.charAt(end-1))) end--;
            while (end > 0 && !Character.isWhitespace(before.charAt(end-1))) end--;
        }
        if (end == 0 && before.length() > 0 && Character.isLowSurrogate(before.charAt(0))) end++;
        editor.resetCursor(-1);
        connection.deleteSurroundingText(before.length() - end, 0);
    }

    private boolean selecting;
    private void move(int key) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        long now = SystemClock.uptimeMillis();
        int meta = selecting ? KeyEvent.META_SHIFT_ON : 0;
        connection.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0, meta));
        connection.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0, meta));
    }

    private void notifyUser(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    boolean commitDictation(InputConnection connection, String words) {
        // The user may have typed another word while waiting for transcription.
        // Append after the visible reading without repeating it.
        if (connection != getCurrentInputConnection()) return false;
        if (!selectionRange && !suppressCorrections) {
            // Only inspect the adjacent code points locally. Some editors decline context reads.
            try {
                words = DictationSpacing.atCursor(connection.getTextBeforeCursor(2, 0),
                        words, connection.getTextAfterCursor(2, 0));
            } catch (RuntimeException unavailable) { /* Keep the transcript verbatim. */ }
        }
        if (connection != getCurrentInputConnection()) return false;
        clearContext();
        return commitLiteral(connection, words);
    }

    DictationRecording newDictationRecording() { return new DictationRecording(); }

    boolean cleanDictation() {
        return preferences != null && preferences.shared().getBoolean(DictationSession.CLEANUP, true);
    }

    void voiceStatus(String status, boolean recover, boolean listening) {
        if (panel != null && !destroyed) panel.setVoiceStatus(status, recover, listening);
    }

    boolean allowsDictation() {
        return !destroyed && preferences != null && preferences.voiceTyping()
                && !preferences.incognito() && !sensitive && !noLearning && !numeric;
    }

    @Override public void onTool(String id) {
        if ("Pin current clip".equals(id)) {
            if (canUseClipHistory() && systemClipboard != null) {
                ClipData primary = systemClipboard.getPrimaryClip();
                if (captureImage(primary, true)) return;
                if (primary == null || primary.getItemCount() == 0 || ClipboardHistory.sensitive(primary.getDescription())
                        || primary.getItemAt(0).getText() == null || primary.getItemAt(0).getText().length() == 0
                        || primary.getItemAt(0).getText().length() > ClipboardHistory.MAX_TEXT) {
                    notifyUser("Copy text or an image to pin");
                    return;
                }
                clipHistory.capture(primary, System.currentTimeMillis(), true);
                if (panel != null) panel.refreshClipboard();
            }
            return;
        }
        if ("voice".equals(id) && (!allowsDictation()
                || !DictationSession.eligible(getCurrentInputEditorInfo()))) return;
        if (id.equals("languages") || id.equals("keyboard_resize") || id.equals("toolbar")) {
            String page = switch (id) {
                case "languages" -> SettingsActivity.OPEN_LANGUAGES;
                case "keyboard_resize" -> SettingsActivity.OPEN_RESIZE;
                default -> SettingsActivity.OPEN_TOOLBAR;
            };
            commitRaw();
            requestHideSelf(0);
            startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.OPEN_SETTINGS, true)
                    .putExtra(page, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            return;
        }
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || sensitive) return;
        commitRaw();
        clearContext();
        resetComposition();
        switch (id) {
            case "Select" -> selecting = !selecting;
            case "←" -> move(KeyEvent.KEYCODE_DPAD_LEFT);
            case "→" -> move(KeyEvent.KEYCODE_DPAD_RIGHT);
            case "↑" -> move(KeyEvent.KEYCODE_DPAD_UP);
            case "↓" -> move(KeyEvent.KEYCODE_DPAD_DOWN);
            case "Home" -> move(KeyEvent.KEYCODE_MOVE_HOME);
            case "End" -> move(KeyEvent.KEYCODE_MOVE_END);
            case "undo", "Undo" -> connection.performContextMenuAction(android.R.id.undo);
            case "Redo" -> connection.performContextMenuAction(android.R.id.redo);
            case "Select all" -> connection.performContextMenuAction(android.R.id.selectAll);
            case "Copy" -> connection.performContextMenuAction(android.R.id.copy);
            case "Cut" -> connection.performContextMenuAction(android.R.id.cut);
            case "Paste" -> onPaste();
            case "gif_search", "sticker" -> {
                if (!numeric) mediaPicker.open(this, id);
            }
            case "floating_keyboard" -> { if (floating != null) floating.toggle(); }
            case "signboard" -> ScanText.sign(this, connection.getSelectedText(0));
            case "ocr" -> ScanText.open(this);
            case "voice" -> dictation.open();
            case "recover_voice" -> dictation.recover();
            case "share" -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://github.com/new-human-shell/the-we-board"),
                    "Share We Board").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            case "translate" -> {
                // Opening Translate never sends the editor's text. Paste there explicitly.
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://translate.google.com/"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (android.content.ActivityNotFoundException e) { notifyUser("Install a browser or Translate"); }
            }
            case "UPPERCASE", "lowercase", "Title case", "Sentence case", "Trim spaces" -> {
                CharSequence selection = connection.getSelectedText(0);
                if (selection == null || selection.length() == 0) { notifyUser("Select some text first"); return; }
                String text = selection.toString();
                java.util.Locale locale = java.util.Locale.forLanguageTag(layout);
                String result = switch (id) {
                    case "UPPERCASE" -> text.toUpperCase(locale);
                    case "lowercase" -> text.toLowerCase(locale);
                    case "Title case" -> android.icu.lang.UCharacter.toTitleCase(locale, text, null);
                    case "Sentence case" -> android.icu.lang.UCharacter.toTitleCase(locale, text,
                            android.icu.text.BreakIterator.getSentenceInstance(locale));
                    default -> text.trim().replaceAll("[ \\t]+", " ");
                };
                editor.insert(connection, result);
            }
        }
    }

    @Override public void onLayout(String id) {
        preferences.setActiveLayout(id);
    }

    @Override public void onGlide(String trail) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || sensitive || numeric || rawMode || !preferences.glideTyping()) return;
        if (composing.length() > 0) commitLiteral(connection, " ");
        lastCommit = null;
        automaticSpaceAfter = "";
        String language = layout;
        long session = sessionId;
        long request = ++requestId;
        shiftState = shiftState == 2 ? 2 : 0;
        if (panel != null) panel.setShiftState(shiftState);
        worker.execute(() -> {
            List<Candidate> result = typing.glide(language, trail);
            main.post(() -> {
                if (destroyed || request != requestId || session != sessionId || sensitive
                        || connection != getCurrentInputConnection() || result.isEmpty()) return;
                String word = result.get(0).output;
                if (!editor.insert(connection, word)) return;
                composing.append(word);
                displayed = word;
                candidatesFor = word;
                candidateLanguageFilter = preferences.disabledLanguagePairs();
                candidates = result.subList(1, result.size());
                if (panel != null) panel.setCandidates(word, candidates);
                if (dictionary()) updateCandidates();
            });
        });
    }

    @Override public void onPreviousIme() {
        commitRaw();
        if (Build.VERSION.SDK_INT < 28 || !switchToPreviousInputMethod()) onSwitchIme();
    }

    private boolean canUseClipHistory() {
        return inputViewActive && !sensitive && !noLearning && !preferences.incognito() && preferences.clipboardEnabled();
    }

    private void stopClipboardSession() {
        if (inputViewActive && (sensitive || noLearning || preferences.incognito())) clipHistory.ignoreThrough(System.currentTimeMillis());
        if (sensitive || noLearning || preferences != null && preferences.incognito()) ScreenshotClipboard.privacyBoundary(this);
        inputViewActive = false;
        clipboardSession++;
        updateClipboardSession();
    }

    private void updateClipboardSession() {
        if (clipHistory == null) return;
        boolean allowed = canUseClipHistory();
        boolean watch = allowed && systemClipboard != null && preferences.bool(ClipboardHistory.ENABLED, false);
        if (sensitive || noLearning || preferences.incognito()) screenshots.markPrivateEditor();
        screenshots.setActive(watch);
        if (watch != watchingClipboard) {
            watchingClipboard = watch;
            if (watch) systemClipboard.addPrimaryClipChangedListener(clipListener);
            else systemClipboard.removePrimaryClipChangedListener(clipListener);
        }
        if (panel != null) {
            panel.setClipboardAvailable(allowed);
            if (!watch) panel.setQuickClip(null);
        }
        if (watch) captureClipboard();
    }

    private void captureClipboard() {
        if (!watchingClipboard || !canUseClipHistory()) return;
        ClipDescription desc = systemClipboard.getPrimaryClipDescription();
        if (desc != null && ClipboardHistory.sensitive(desc)) {
            if (panel != null) panel.setQuickClip(null);
            return;
        }
        long now = System.currentTimeMillis();
        long timestamp = desc == null ? 0 : desc.getTimestamp();
        boolean fresh = timestamp > now - ClipboardHistory.LIFETIME;
        boolean classified = desc != null && Build.VERSION.SDK_INT >= 31
                && desc.getClassificationStatus() == ClipDescription.CLASSIFICATION_COMPLETE;
        if (fresh && timestamp > clipHistory.lastSeen()) {
            ClipData primary = systemClipboard.getPrimaryClip();
            if (!captureImage(primary, false)) clipHistory.capture(primary, now, false);
            if (classified) classifiedClipTime = timestamp;
        } else if (fresh && classified && timestamp == clipHistory.lastSeen() && timestamp != classifiedClipTime) {
            // Android may publish entities in a later clipboard event with the original timestamp.
            clipHistory.updateClassification(systemClipboard.getPrimaryClip(), now);
            classifiedClipTime = timestamp;
        }
        if (panel == null) return;
        ClipboardHistory.Clip recent = null;
        if (preferences.bool("clipboard_suggestions", true)) {
            recent = screenshots.latest(now);
            if (timestamp > now - 90_000 && (recent == null || recent.time() < timestamp)) {
                ClipboardHistory.Clip image = clipHistory.capturedImage(timestamp, now);
                if (image != null) recent = image;
                else for (ClipboardHistory.Clip c : clipHistory.clips(now)) {
                    if (c.time() == timestamp) { recent = c; break; }
                }
            }
            EditorInfo editor = getCurrentInputEditorInfo();
            if (recent != null && recent.image() && (editor == null ||
                    !MediaPicker.accepts(editor.contentMimeTypes, ClipboardImages.type(recent.id())))) recent = null;
        }
        panel.setQuickClip(recent);
    }

    private boolean captureImage(ClipData primary, boolean pin) {
        if (primary == null || ClipboardHistory.sensitive(primary.getDescription())) return false;
        Uri source = imageUri(primary);
        if (source == null) return false;
        long timestamp = primary.getDescription().getTimestamp();
        if (copyingImages.containsKey(timestamp)) {
            if (pin) copyingImages.put(timestamp, true);
            return true;
        }
        long now = System.currentTimeMillis();
        if (pin) {
            ClipboardHistory.Clip existing = clipHistory.capturedImage(timestamp, now);
            if (existing != null) {
                clipHistory.change(Collections.singleton(existing.id()), true, now);
                if (panel != null) panel.refreshClipboard();
                return true;
            }
        }
        long epoch = clipHistory.imageGeneration(), session = clipboardSession;
        copyingImages.put(timestamp, pin);
        try {
            imageCopies.execute(() -> {
                String file = null;
                try { file = ClipboardImages.copy(getApplicationContext(), source); }
                catch (java.io.IOException | RuntimeException unavailable) { /* Source permission can expire. */ }
                String result = file;
                imageResults.post(() -> {
                    boolean shouldPin = Boolean.TRUE.equals(copyingImages.remove(timestamp));
                    boolean active = !destroyed && clipboardSession == session && canUseClipHistory()
                            && clipHistory.imageGeneration() == epoch && (shouldPin || watchingClipboard);
                    ClipboardHistory.Clip saved = result != null && active
                            ? clipHistory.saveImage(result, timestamp, shouldPin, System.currentTimeMillis(), false) : null;
                    if (saved == null && result != null) ClipboardImages.remove(this, result);
                    if (active && shouldPin && saved == null) notifyUser("Image unavailable or clipboard image storage is full");
                    if (saved != null) {
                        scheduleImageExpiry();
                        if (watchingClipboard) captureClipboard();
                        else if (panel != null) panel.refreshClipboard();
                    } else if (!active && !destroyed && watchingClipboard && canUseClipHistory()
                            && clipHistory.imageGeneration() == epoch) {
                        captureClipboard();
                    }
                });
            });
        } catch (RejectedExecutionException busy) {
            copyingImages.remove(timestamp);
            if (pin) notifyUser("Clipboard images are busy. Try again shortly.");
        }
        return true;
    }

    private Uri imageUri(ClipData clip) {
        for (int i = 0; i < clip.getItemCount(); i++) {
            Uri uri = clip.getItemAt(i).getUri();
            if (uri == null || !"content".equals(uri.getScheme())) continue;
            if (clip.getDescription().hasMimeType("image/*") && clip.getItemCount() == 1) return uri;
            String type = imageType(uri);
            if (type != null && type.startsWith("image/")) return uri;
        }
        return null;
    }

    private String imageType(Uri uri) {
        try { return getContentResolver().getType(uri); }
        catch (RuntimeException unavailable) { return null; }
    }

    @Override public void onPasteClip(String id) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || !canUseClipHistory()) return;
        ClipboardHistory.Clip clip = clipHistory.find(id, System.currentTimeMillis());
        if (clip == null) return;
        if (clip.image()) {
            String type = ClipboardImages.type(clip.id());
            EditorInfo editor = getCurrentInputEditorInfo();
            if (editor == null || !MediaPicker.accepts(editor.contentMimeTypes, type)) {
                notifyUser("This field doesn't accept this image");
                return;
            }
            commitRaw();
            clearContext();
            if (!MediaPicker.insertImage(connection, ClipboardImages.uri(this, clip.id()), type, "Clipboard image"))
                notifyUser("Unable to insert image");
            return;
        }
        commitRaw();
        clearContext();
        editor.insert(connection, clip.text());
    }

    @Override public void onPasteClipPart(ClipboardHistory.Clip displayed, ClipParts.Part part) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null || !canUseClipHistory()) return;
        String output = clipHistory.resolve(displayed, part, System.currentTimeMillis());
        if (output == null) return;
        commitRaw();
        clearContext();
        editor.insert(connection, output);
    }

    @Override public void onPaste() {
        if (sensitive || !preferences.clipboardEnabled()) return;
        // Explicit paste can also use the current system clip without saving it to history.
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        Uri image = imageUri(clip);
        if (image != null) {
            EditorInfo editor = getCurrentInputEditorInfo();
            String type = imageType(image);
            for (int i = 0; editor != null && !MediaPicker.accepts(editor.contentMimeTypes, type)
                    && i < clip.getDescription().getMimeTypeCount(); i++) {
                type = clip.getDescription().getMimeType(i);
            }
            commitRaw();
            clearContext();
            if (editor != null && MediaPicker.accepts(editor.contentMimeTypes, type)
                    && MediaPicker.insertImage(connection, image, type, "Clipboard image")) return;
            if (!connection.performContextMenuAction(android.R.id.paste)) notifyUser("This field cannot paste this image");
            return;
        }
        CharSequence text = clip.getItemAt(0).getText();
        if (text == null) {
            notifyUser("This field cannot paste this type of clip");
            return;
        }
        commitRaw();
        clearContext();
        editor.insert(connection, text);
    }

    @Override public void onHideKeyboard() { commitRaw(); requestHideSelf(0); }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && panel != null && panel.closeTransientPanels()) {
            return true;
        }
        // Hardware input participates while this IME is active. Leave shortcut chords alone.
        if (!event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()
                && event.getDeviceId() != KeyCharacterMap.VIRTUAL_KEYBOARD && !sensitive && !rawMode && !numeric) {
            if (keyCode == KeyEvent.KEYCODE_DEL && (composing.length() > 0 || lastCommit != null)) { onBackspace(); return true; }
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
        if (haptics != null) haptics.close();
        haptics = new KeyHaptics(this, preferences);
    }

    @Override public void onKeyPress(int sound) {
        if (audio != null && sound >= 0) audio.playSoundEffect(sound, preferences.keyVolume());
        haptics.press(panel);
    }

    @Override public void onKeyRelease() { haptics.release(panel); }
    @Override public void onKeyHold() { haptics.hold(panel); }
    @Override public void onSelectionStep() { haptics.step(panel); }

    private void feedback(int sound) {
        if (panel == null || !panel.isCompletingPress()) onKeyPress(sound);
    }

    @Override public void onDestroy() {
        stopClipboardSession();
        destroyed = true;
        if (haptics != null) haptics.close();
        dictation.close();
        mediaPicker.close();
        sessionId++;
        if (preferences != null) preferences.shared().unregisterOnSharedPreferenceChangeListener(preferenceListener);
        cancelLookup();
        contextRevision++;
        contextReader.shutdownNow();
        imageCopies.shutdownNow();
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
