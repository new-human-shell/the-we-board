package org.weboard.ime.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import org.weboard.core.Candidate;
import org.weboard.ime.R;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.ui.KeyboardIcon.Kind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Native, accessible IME surface. Editing and ranking belong to the service/core;
 * this class owns only layout, touch interactions, and candidate presentation.
 */
@SuppressLint("ViewConstructor") // Programmatic IME surface; its required Listener cannot be XML-inflated.
public final class KeyboardPanel extends LinearLayout {
    public interface Listener {
        default void onKeyPress(int sound) { }
        void onText(String text);
        void onBackspace();
        void onSpace();
        void onEnter();
        void onShift(boolean lock);
        void onCandidate(Candidate candidate);
        void onRawText();
        void onSettings();
        default void onThemeSettings() { onSettings(); }
        void onSwitchIme();
        default void onPreviousIme() { onSwitchIme(); }
        void onModeToggle();
        void onCursorMove(int delta);
        void onToggleIncognito();
        void onPaste();
        void onHideKeyboard();
    }

    private static final int READING_WIDTH = 82;
    private static final int TOOL_WIDTH = 42;
    private static final String DIGITS = "1234567890";
    private static final String TOP_ROW = "qwertyuiop";
    private static final String HOME_ROW = "asdfghjkl";
    private static final String LOWER_ROW = "zxcvbnm";
    private static final String TOP_SYMBOLS = "%\\|=[]<>{}";
    private static final String HOME_SYMBOLS = "@#$_&-+()";
    private static final String LOWER_SYMBOLS = "*\"':;!?";
    private static final String[][] EMOJI = {
            {"😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "🥰", "😍", "😘", "😎", "🤓", "🤔", "🙃", "😭", "🥲", "😤", "🤯", "😴", "🤗", "🫠", "🥳"},
            {"👍", "👎", "👋", "✋", "🤚", "🖖", "👌", "✌️", "🤞", "🤟", "🤘", "👏", "🙌", "🫶", "🤝", "🙏", "💪", "👀", "🧠", "👣", "🫵", "☝️", "👈", "👉"},
            {"🌍", "🌙", "⭐", "☀️", "🌈", "🔥", "💧", "🌱", "🌳", "🌸", "🍄", "🐈", "🐕", "🦊", "🐸", "🐦", "🍎", "🍕", "☕", "🎉", "🎵", "📚", "✍️", "💻"},
            {"❤️", "🖤", "💙", "💚", "💛", "💜", "🤍", "💔", "✨", "💯", "✅", "❌", "⚠️", "❓", "❗", "♾️", "↔️", "⬆️", "⬇️", "➡️", "⬅️", "☯️", "⚛️", "🏳️‍🌈"}
    };
    private static final String[] EMOJI_CATEGORIES = {"Faces", "Hands", "Things", "Symbols"};

    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<KeyTextView> letterKeys = new ArrayList<>();
    private final List<Runnable> pendingTouchCallbacks = new ArrayList<>();
    private final TextView[] candidateLabels = new TextView[6];
    private final Rect previewBounds = new Rect();
    private final int[] popupPosition = new int[2];
    private ImePreferences preferences;
    private LinearLayout surface;
    private LinearLayout toolbar;
    private LinearLayout suggestionBar;
    private HorizontalScrollView candidateScroll;
    private TextView keepText;
    private TextView modeKey;
    private TextView spaceKey;
    private KeyboardIcon toolsKey;
    private KeyboardIcon expandKey;
    private KeyboardIcon pasteKey;
    private KeyboardIcon emojiKey;
    private FrameLayout body;
    private LinearLayout keys;
    private KeyboardIcon shiftKey;
    private PopupWindow popup;
    private final Paint previewPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private TextView previewAnchor;
    private boolean previewsEnabled;
    private int holdDelay;
    private int suggestionCount;
    private View pendingTap;
    private Runnable pendingHold;
    private boolean completingPress;
    private LinearLayout alternateOptions;
    private View alternateAnchor;
    private int defaultAlternateIndex;
    private int alternateIndex = -1;
    private List<Candidate> candidates = Collections.emptyList();
    private String query = "";
    private String displayedQuery = "";
    private String enterLabel = "↵";
    private int shiftState;
    private int inputKind;
    private int symbolsPage;
    private int emojiCategory;
    private boolean toolsVisible;
    private boolean emojiVisible;
    private boolean expanded;
    private boolean rawMode;
    private boolean sensitive;
    private boolean dark;
    private boolean borders;
    private int backgroundColor;
    private int keyColor;
    private int functionColor;
    private int foregroundColor;
    private int mutedColor;
    private int accentColor;
    private int accentForeground;
    private int dividerColor;
    private int keyHeight;

    public KeyboardPanel(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        reloadPreferences();
    }

    public void reloadPreferences() {
        closePopup();
        cancelTouches();
        preferences = new ImePreferences(getContext());
        dark = preferences.usesDarkTheme(getResources().getConfiguration());
        boolean slate = ImePreferences.DEFAULT_THEME.equals(preferences.theme());
        backgroundColor = panelBackground(dark, slate);
        keyColor = slate ? 0xff2c3b40 : dark ? 0xff373a41 : 0xfffafafc;
        functionColor = slate ? 0xff3c5055 : dark ? 0xff494d57 : 0xffd1d4dc;
        foregroundColor = slate ? 0xffedf7f5 : dark ? 0xffedf0f5 : 0xff24262d;
        mutedColor = slate ? 0xffb4cbc7 : dark ? 0xffc0c4cf : 0xff545965;
        accentColor = slate ? getContext().getColor(R.color.weboard_slate_accent)
                : dark ? 0xffaebfe5 : 0xffc7d5f4;
        accentForeground = slate ? getContext().getColor(R.color.weboard_slate_accent_ink) : 0xff24365c;
        dividerColor = slate ? 0xff31434a : dark ? 0xff3e414b : 0xffcfd2d9;
        borders = preferences.keyBorders();
        holdDelay = preferences.longPressDelay();
        previewsEnabled = preferences.keyPreview();
        suggestionCount = Math.max(3, Math.min(candidateLabels.length, preferences.stripCount()));
        previewPaint.setTextAlign(Paint.Align.CENTER);
        previewPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 28,
                getResources().getDisplayMetrics()));
        keyHeight = Math.max(36, Math.min(72, preferences.keyHeight()));
        if (isLandscape()) keyHeight = Math.min(keyHeight, 37);
        setBackgroundColor(backgroundColor);
        removeAllViews();
        LinearLayout wrapper = new LinearLayout(getContext());
        wrapper.setOrientation(HORIZONTAL);
        wrapper.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        surface = new LinearLayout(getContext());
        surface.setOrientation(VERTICAL);
        surface.setPadding(dp(2), 0, dp(2), dp(6));
        String oneHanded = isLandscape() ? "off" : preferences.oneHanded();
        boolean narrow = "left".equals(oneHanded) || "right".equals(oneHanded);
        if ("right".equals(oneHanded)) wrapper.addView(oneHandRail(), weighted(.15f));
        wrapper.addView(surface, weighted(narrow ? .85f : 1f));
        if ("left".equals(oneHanded)) wrapper.addView(oneHandRail(), weighted(.15f));
        addView(wrapper, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        surface.addView(buildTop(), new LayoutParams(LayoutParams.MATCH_PARENT, dp(51)));
        View divider = new View(getContext());
        divider.setBackgroundColor(dividerColor);
        surface.addView(divider, new LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));
        body = new FrameLayout(getContext());
        surface.addView(body, new LayoutParams(LayoutParams.MATCH_PARENT, bodyHeight()));
        refreshTop();
        bindSuggestions();
        refreshBody();
    }

    public static int panelBackground(boolean dark, boolean slate) {
        return slate ? 0xff182429 : dark ? 0xff23252a : 0xffe5e7eb;
    }

    public void setReading(String reading) {
        if (query.equals(reading)) return;
        query = reading;
        refreshTop();
    }

    /** The engine supplies an immutable snapshot, shared with the strip and grid. */
    public void setCandidates(String query, List<Candidate> candidates) {
        String next = query == null ? "" : query;
        if (next.isEmpty() && this.query.isEmpty() && this.candidates.isEmpty()
                && (candidates == null || candidates.isEmpty())) return;
        this.query = next;
        if (!displayedQuery.equals(next)) {
            candidateScroll.scrollTo(0, 0);
        }
        displayedQuery = next;
        this.candidates = candidates == null ? Collections.emptyList()
                : candidates;
        boolean wasExpanded = expanded;
        if (this.candidates.isEmpty() || next.isEmpty() || sensitive) expanded = false;
        refreshTop();
        bindSuggestions();
        if (expanded) showExpanded();
        else if (wasExpanded) refreshBody();
    }

    public void setShiftState(int state) {
        int next = Math.max(0, Math.min(2, state));
        if (shiftState == next) return;
        if ((shiftState == 0) != (next == 0)) {
            for (KeyTextView key : letterKeys) {
                String letter = (String) key.getTag();
                key.setKeyLabel(next == 0 ? letter : letter.toUpperCase(Locale.ROOT));
            }
        }
        shiftState = next;
        refreshShiftKey();
    }

    private void refreshShiftKey() {
        if (shiftKey != null) {
            shiftKey.setContentDescription(shiftState == 2 ? "Caps lock on. Tap to turn off"
                    : shiftState == 1 ? "Shift on" : "Shift");
            shiftKey.setShiftState(shiftState);
        }
    }

    public void setEnterLabel(String label) {
        String next = label == null || label.isEmpty() ? "Enter" : label;
        if (!next.equals(enterLabel)) {
            enterLabel = next;
            if (!expanded && !emojiVisible && !toolsVisible) refreshBody();
        }
    }

    /** 0 = text, 1 = number, 2 = phone. */
    public void setInputKind(int kind) {
        kind = Math.max(0, Math.min(2, kind));
        if (kind == inputKind) return;
        inputKind = kind;
        symbolsPage = 0;
        toolsVisible = false;
        emojiVisible = false;
        expanded = false;
        refreshTop();
        refreshBody();
    }

    public void setRawMode(boolean value) {
        if (rawMode == value) return;
        rawMode = value;
        refreshTop();
        if (spaceKey != null) spaceKey.setText(spaceLabel());
    }

    public void setSensitive(boolean value) {
        if (sensitive == value) return;
        sensitive = value;
        if (value) {
            expanded = false;
            toolsVisible = false;
            emojiVisible = false;
        }
        refreshTop();
        refreshBody();
    }

    public boolean isExpanded() { return expanded; }

    public void collapseCandidates() {
        if (!expanded) return;
        expanded = false;
        refreshTop();
        refreshBody();
    }

    /** Returns true if an open panel consumed Back. */
    public boolean closeTransientPanels() {
        if (popup != null && popup.isShowing()) {
            closePopup();
            return true;
        }
        if (expanded) {
            collapseCandidates();
            return true;
        }
        if (toolsVisible || emojiVisible) {
            toolsVisible = false;
            emojiVisible = false;
            refreshTop();
            refreshBody();
            return true;
        }
        if (symbolsPage != 0) {
            symbolsPage = 0;
            refreshBody();
            return true;
        }
        return false;
    }

    public void resetTransientPanels() {
        cancelTouches();
        closePopup();
        boolean rebuild = expanded || toolsVisible || emojiVisible || symbolsPage != 0;
        expanded = false;
        toolsVisible = false;
        emojiVisible = false;
        symbolsPage = 0;
        if (rebuild) {
            refreshTop();
            refreshBody();
        }
    }

    private LinearLayout buildTop() {
        LinearLayout topBar = new LinearLayout(getContext());
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        toolsKey = icon(Kind.TOOLS, "Keyboard tools", this::toggleTools);
        toolsKey.setInk(accentColor);
        toolsKey.setBackground(toolsKeyBackground(false));
        topBar.addView(toolsKey, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
        FrameLayout bar = new FrameLayout(getContext());
        topBar.addView(bar, new LayoutParams(0, LayoutParams.MATCH_PARENT, 6));
        toolbar = new LinearLayout(getContext());
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(toolbar, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        modeKey = function("Convert", "Dictionary mode. Tap for direct typing", listener::onModeToggle);
        LayoutParams modeParams = new LayoutParams(0, dp(32), 2);
        modeParams.setMargins(dp(3), 0, dp(3), 0);
        toolbar.addView(modeKey, modeParams);
        pasteKey = icon(Kind.PASTE, "Paste clipboard", this::paste);
        toolbar.addView(pasteKey, new LayoutParams(0, dp(44), 1));
        toolbar.addView(icon(Kind.SETTINGS, "Keyboard settings", listener::onSettings),
                new LayoutParams(0, dp(44), 1));
        emojiKey = icon(Kind.EMOJI, "Emoji", this::toggleEmoji);
        toolbar.addView(emojiKey, new LayoutParams(0, dp(44), 1));
        toolbar.addView(icon(Kind.HIDE, "Hide keyboard", listener::onHideKeyboard),
                new LayoutParams(0, dp(44), 1));

        suggestionBar = new LinearLayout(getContext());
        suggestionBar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(suggestionBar, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        keepText = stripLabel(14);
        keepText.setTextColor(mutedColor);
        keepText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        keepText.setBackground(background(functionColor, 8));
        clickable(keepText, listener::onRawText);
        LayoutParams keepParams = new LayoutParams(dp(READING_WIDTH), dp(36));
        keepParams.setMarginEnd(dp(4));
        suggestionBar.addView(keepText, keepParams);

        candidateScroll = new HorizontalScrollView(getContext());
        candidateScroll.setHorizontalScrollBarEnabled(false);
        candidateScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < candidateLabels.length; i++) {
            final int position = i;
            TextView label = stripLabel(preferences.candidateSize());
            clickable(label, () -> {
                Candidate candidate = displayedCandidate(position);
                if (candidate != null) listener.onCandidate(candidate);
            });
            label.setOnLongClickListener(view -> {
                Candidate candidate = displayedCandidate(position);
                if (candidate == null) return false;
                showCandidateInfo(view, candidate);
                return true;
            });
            candidateLabels[i] = label;
            row.addView(label, new LayoutParams(dp(64), dp(44)));
        }
        candidateScroll.addView(row, new ViewGroup.LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.MATCH_PARENT));
        candidateScroll.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) sizeSuggestions(right - left);
        });
        suggestionBar.addView(candidateScroll, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        expandKey = icon(Kind.CHEVRON, "Expand all 0 suggestions", this::toggleExpanded);
        suggestionBar.addView(expandKey, new LayoutParams(dp(TOOL_WIDTH), dp(44)));
        return topBar;
    }

    private TextView stripLabel(int size) {
        TextView label = text("", size, foregroundColor);
        label.setSingleLine(true);
        label.setHorizontallyScrolling(false);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(dp(5), 0, dp(5), 0);
        label.setBackground(background(backgroundColor, 8));
        return label;
    }

    private Candidate displayedCandidate(int position) {
        return !sensitive && query.equals(displayedQuery) && position < candidates.size()
                ? candidates.get(position) : null;
    }

    private void refreshTop() {
        if (toolbar == null) return;
        boolean composing = !toolsVisible && !query.isEmpty() && !sensitive && !rawMode && inputKind == 0;
        toolbar.setVisibility(composing ? GONE : VISIBLE);
        suggestionBar.setVisibility(composing ? VISIBLE : GONE);
        if (toolsKey.isSelected() != toolsVisible) {
            toolsKey.setSelected(toolsVisible);
            toolsKey.setExpanded(toolsVisible);
            toolsKey.setInk(toolsVisible ? accentForeground : accentColor);
            toolsKey.setContentDescription(toolsVisible ? "Close keyboard tools" : "Keyboard tools");
            toolsKey.setBackground(toolsKeyBackground(toolsVisible));
        }
        if (composing) {
            if (!query.contentEquals(keepText.getText())) {
                keepText.setText(query);
                keepText.setContentDescription("Keep typed text " + query);
            }
            boolean ready = expanded || (!candidates.isEmpty() && query.equals(displayedQuery));
            expandKey.setEnabled(ready);
            expandKey.setAlpha(ready ? 1f : .35f);
            expandKey.setExpanded(expanded);
            expandKey.setContentDescription(expanded ? "Collapse suggestions"
                    : "Expand all " + candidates.size() + " suggestions");
        } else {
            String mode = sensitive ? "Private field" : rawMode ? "ABC" : "Convert";
            if (!mode.contentEquals(modeKey.getText())) modeKey.setText(mode);
            modeKey.setEnabled(!sensitive && inputKind == 0);
            modeKey.setVisibility(sensitive || inputKind == 0 ? VISIBLE : INVISIBLE);
            modeKey.setContentDescription(sensitive ? "Dictionary disabled in this private field"
                    : rawMode ? "Direct typing. Tap for dictionary mode" : "Dictionary mode. Tap for direct typing");
            emojiKey.setVisibility(!sensitive && inputKind == 0 ? VISIBLE : INVISIBLE);
            pasteKey.setVisibility(sensitive ? INVISIBLE : VISIBLE);
        }
    }

    private InsetDrawable toolsKeyBackground(boolean active) {
        return new InsetDrawable(background(active ? accentColor : keyColor, 8), dp(4), dp(7), dp(4), dp(7));
    }

    private void bindSuggestions() {
        int count = Math.min(candidates.size(), suggestionCount);
        for (int i = 0; i < candidateLabels.length; i++) {
            TextView label = candidateLabels[i];
            if (i >= count && label.getVisibility() == GONE) continue;
            label.setVisibility(i < count ? VISIBLE : GONE);
            if (i >= count) {
                if (label.length() > 0) label.setText("");
                label.setContentDescription(null);
                continue;
            }
            Candidate candidate = candidates.get(i);
            if (!candidate.output.contentEquals(label.getText())
                    || !Boolean.valueOf(candidate.protoSinaitic).equals(label.getTag())) {
                FontHelper.apply(label, candidate);
                label.setTag(candidate.protoSinaitic);
            }
            label.setContentDescription(candidateDescription(candidate));
            int ink = candidate.exact ? foregroundColor : mutedColor;
            if (label.getCurrentTextColor() != ink) label.setTextColor(ink);
        }
        if (count == 0) return;
        int viewport = candidateScroll.getWidth();
        if (viewport == 0) {
            int topWidth = availableWidth() - surface.getPaddingLeft() - surface.getPaddingRight();
            viewport = topWidth * 6 / 7 - dp(READING_WIDTH) - dp(4) - dp(TOOL_WIDTH);
        }
        sizeSuggestions(viewport);
    }

    private void sizeSuggestions(int width) {
        int visible = Math.max(1, Math.min(3, candidates.size()));
        int cellWidth = Math.max(dp(52), width / visible);
        for (TextView label : candidateLabels) {
            if (label.getVisibility() == GONE) continue;
            ViewGroup.LayoutParams params = label.getLayoutParams();
            if (params.width != cellWidth) {
                params.width = cellWidth;
                label.setLayoutParams(params);
            }
        }
    }

    private void toggleExpanded() {
        if (sensitive || !expanded && (candidates.isEmpty() || !query.equals(displayedQuery))) return;
        expanded = !expanded;
        emojiVisible = false;
        refreshTop();
        refreshBody();
        announceForAccessibility(expanded ? candidates.size() + " suggestions expanded"
                : "Keyboard shown");
    }

    private void toggleTools() {
        toolsVisible = !toolsVisible;
        expanded = false;
        emojiVisible = false;
        refreshTop();
        refreshBody();
    }

    private void toggleEmoji() {
        toolsVisible = false;
        expanded = false;
        emojiVisible = !emojiVisible;
        refreshTop();
        refreshBody();
    }

    private void paste() {
        if (toolsVisible) toggleTools();
        listener.onPaste();
    }

    private void refreshBody() {
        if (body == null) return;
        closePopup();
        cancelTouches();
        body.getLayoutParams().height = bodyHeight();
        body.removeAllViews();
        letterKeys.clear();
        shiftKey = null;
        spaceKey = null;
        if (toolsVisible) { showTools(); return; }
        if (expanded) { showExpanded(); return; }
        if (emojiVisible) { showEmoji(); return; }
        keys = new LinearLayout(getContext());
        keys.setOrientation(VERTICAL);
        keys.setPadding(0, dp(3), 0, 0);
        if (inputKind != 0) buildNumbers();
        else if (symbolsPage != 0) buildSymbols();
        else buildAlphabet();
        body.addView(keys, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        refreshShiftKey();
    }

    private void buildAlphabet() {
        boolean hasNumberRow = preferences.numberRow();
        if (hasNumberRow) digitRow(keys, .94f);
        alphabetRow(TOP_ROW, hasNumberRow ? TOP_SYMBOLS : DIGITS, false);
        alphabetRow(HOME_ROW, HOME_SYMBOLS, true);
        LinearLayout bottom = row(keys);
        shiftKey = icon(Kind.SHIFT, "Shift", () -> listener.onShift(false));
        shiftKey.setBackground(keyBackground(functionColor, 7));
        bindTouch(shiftKey, () -> listener.onShift(true), AudioManager.FX_KEYPRESS_STANDARD, false);
        addKey(bottom, shiftKey, 1.5f);
        for (int i = 0; i < LOWER_ROW.length(); i++) {
            addKey(bottom, letter(LOWER_ROW.charAt(i), LOWER_SYMBOLS.charAt(i)), 1);
        }
        addKey(bottom, backspace(), 1.5f);
        buildActionRow(true);
    }

    private void buildSymbols() {
        if (preferences.numberRow() && symbolsPage == 2) digitRow(keys, .94f);
        if (symbolsPage == 1) {
            digitRow(keys, preferences.numberRow() ? .94f : 1);
            if (preferences.numberRow()) {
                stringRow(keys, new String[]{"~", "€", "£", "¥", "¢", "°", "±", "×", "÷", "="});
            }
            stringRow(keys, new String[]{"@", "#", "$", "_", "&", "-", "+", "(", ")", "/"});
        } else {
            stringRow(keys, new String[]{"~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆"});
            stringRow(keys, new String[]{"£", "€", "¥", "¢", "^", "°", "=", "{", "}", "\\"});
        }
        LinearLayout bottom = row(keys);
        addKey(bottom, function(symbolsPage == 1 ? "=\\<" : "?123", "More symbols", () -> {
            symbolsPage = symbolsPage == 1 ? 2 : 1; refreshBody();
        }), 1.5f);
        String[] punctuation = symbolsPage == 1
                ? new String[]{"*", "\"", "'", ":", ";", "!", "?"}
                : new String[]{"%", "©", "®", "[", "]", "<", ">"};
        for (String value : punctuation) addKey(bottom, insertion(value, value, ""), 1);
        addKey(bottom, backspace(), 1.5f);
        buildActionRow(false);
    }

    private void buildActionRow(boolean alphabet) {
        LinearLayout actions = row(keys, 1.08f);
        addKey(actions, function(alphabet ? "?123" : "ABC", alphabet ? "Numbers and symbols" : "Letters", () -> {
            symbolsPage = alphabet ? 1 : 0;
            refreshBody();
        }), 1.5f);
        addKey(actions, alphabet && !sensitive ? emojiComma()
                : insertion(",", ",", alphabet ? "; : ' \"" : ""), 1);
        addKey(actions, globe(), 1);
        addKey(actions, space(), 4);
        addKey(actions, insertion(".", ".", alphabet ? "… ! ? @ # ; : ' \"" : "…"), 1);
        addKey(actions, enter(), 1.5f);
    }

    private void buildNumbers() {
        String[][] rows = inputKind == 2
                ? new String[][]{{"1", "2", "3", "+"}, {"4", "5", "6", "*"}, {"7", "8", "9", "#"}}
                : new String[][]{{"1", "2", "3", "+"}, {"4", "5", "6", "−"}, {"7", "8", "9", ","}};
        for (String[] values : rows) {
            LinearLayout row = row(keys);
            for (String value : values) addKey(row,
                    insertion(value, "−".equals(value) ? "-" : value, ""), 1);
        }
        LinearLayout bottom = row(keys);
        addKey(bottom, insertion(".", ".", ""), 1);
        addKey(bottom, insertion("0", "0", inputKind == 2 ? "+" : ""), 1);
        addKey(bottom, backspace(), 1);
        addKey(bottom, enter(), 1);
    }

    private void showExpanded() {
        if (body == null) return;
        body.removeAllViews();
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(VERTICAL);
        ListView list = new ListView(getContext());
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setPadding(dp(3), dp(4), dp(3), dp(4));
        list.setClipToPadding(false);
        list.setItemsCanFocus(true);
        int width = surface.getWidth() == 0 ? availableWidth() : surface.getWidth();
        int columns = Math.max(3, Math.min(6, width / dp(89)));
        list.setAdapter(new ExpandedCandidates(candidates, columns));
        panel.addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout actions = new LinearLayout(getContext());
        actions.setPadding(0, dp(3), 0, 0);
        panel.addView(actions, new LayoutParams(LayoutParams.MATCH_PARENT, dp(45)));
        addKey(actions, function("ABC", "Return to keyboard", this::collapseCandidates), 1.2f);
        addKey(actions, function("Keep text", "Insert typed text without conversion", listener::onRawText), 2);
        addKey(actions, space(), 2);
        addKey(actions, backspace(), 1.2f);
        body.addView(panel, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private final class ExpandedCandidates extends BaseAdapter {
        private final List<List<Candidate>> rows = new ArrayList<>();
        private final int columns;

        ExpandedCandidates(List<Candidate> candidates, int columns) {
            this.columns = columns;
            int start = 0;
            for (int i = 0; i < candidates.size(); i++) {
                if (wide(candidates.get(i))) {
                    if (start < i) rows.add(candidates.subList(start, i));
                    rows.add(candidates.subList(i, i + 1));
                    start = i + 1;
                } else if (i - start + 1 == columns) {
                    rows.add(candidates.subList(start, i + 1));
                    start = i + 1;
                }
            }
            if (start < candidates.size()) rows.add(candidates.subList(start, candidates.size()));
        }

        @Override public int getCount() { return rows.size(); }
        @Override public List<Candidate> getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row = (LinearLayout) convertView;
            if (row == null) {
                row = new LinearLayout(getContext());
                for (int i = 0; i < columns; i++) {
                    LayoutParams params = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
                    params.setMargins(dp(2), dp(2), dp(2), dp(2));
                    row.addView(new CandidateCard(), params);
                }
            }
            List<Candidate> group = getItem(position);
            boolean wide = wide(group.get(0));
            for (int i = 0; i < columns; i++) {
                CandidateCard card = (CandidateCard) row.getChildAt(i);
                if (i < group.size()) {
                    card.setVisibility(VISIBLE);
                    card.bind(group.get(i), wide);
                } else {
                    card.setVisibility(wide ? GONE : INVISIBLE);
                }
            }
            return row;
        }

        private boolean wide(Candidate candidate) {
            return candidate.output.codePointCount(0, candidate.output.length()) > 4;
        }
    }

    private final class CandidateCard extends LinearLayout {
        private final TextView output;
        private final TextView note;
        private Candidate candidate;

        CandidateCard() {
            super(KeyboardPanel.this.getContext());
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(dp(4), dp(4), dp(4), dp(4));
            setMinimumHeight(dp(48));
            setBackground(background(keyColor, 9));
            output = text("", preferences.candidateSize(), foregroundColor);
            output.setIncludeFontPadding(false);
            output.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(output, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            note = text("", 11, mutedColor);
            note.setSingleLine(true);
            note.setEllipsize(TextUtils.TruncateAt.END);
            note.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(note, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            clickable(this, () -> {
                if (query.equals(displayedQuery)) listener.onCandidate(candidate);
            });
            setOnLongClickListener(v -> {
                if (!query.equals(displayedQuery)) return false;
                showCandidateInfo(this, candidate);
                return true;
            });
        }

        void bind(Candidate candidate, boolean wide) {
            this.candidate = candidate;
            setContentDescription(candidateDescription(candidate));
            output.setMaxLines(wide ? Integer.MAX_VALUE : 1);
            FontHelper.apply(output, candidate);
            String annotation = preferences.showComments() ? candidate.comment : "";
            if (!candidate.exact) annotation = candidate.trigger + (annotation.isEmpty() ? "" : " · " + annotation);
            note.setText(annotation);
            note.setVisibility(annotation.isEmpty() ? GONE : VISIBLE);
        }
    }

    private void showTools() {
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(VERTICAL);
        panel.setPadding(dp(8), dp(6), dp(8), dp(4));
        if (!sensitive) {
            LinearLayout shortcuts = row(panel);
            if (inputKind == 0) addTool(shortcuts, Kind.EMOJI, "Emoji", false, this::toggleEmoji);
            addTool(shortcuts, Kind.PASTE, "Paste", false, this::paste);
            addTool(shortcuts, Kind.PRIVATE, "Incognito", preferences.incognito(), listener::onToggleIncognito);
        }
        LinearLayout settings = row(panel);
        addTool(settings, Kind.THEME, "Theme & layout", false, listener::onThemeSettings);
        addTool(settings, Kind.SETTINGS, "Settings", false, listener::onSettings);
        addTool(settings, Kind.HIDE, "Hide keyboard", false, listener::onHideKeyboard);
        body.addView(panel, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private void addTool(LinearLayout row, Kind kind, String label, boolean selected, Runnable action) {
        LinearLayout tile = new LinearLayout(getContext());
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setSelected(selected);
        tile.setContentDescription(label);
        tile.setBackground(background(selected ? accentColor : keyColor, 8));
        clickable(tile, action);
        KeyboardIcon symbol = new KeyboardIcon(getContext(), kind, selected ? accentForeground : accentColor);
        symbol.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(symbol, new LayoutParams(dp(34), dp(34)));
        TextView title = text(label, 13, selected ? accentForeground : foregroundColor);
        title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(title, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addKey(row, tile, 1);
    }

    private void showEmoji() {
        body.removeAllViews();
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(VERTICAL);
        LinearLayout tabs = new LinearLayout(getContext());
        for (int i = 0; i < EMOJI_CATEGORIES.length; i++) {
            final int selected = i;
            TextView tab = text(EMOJI_CATEGORIES[i], 12, i == emojiCategory ? foregroundColor : mutedColor);
            if (i == emojiCategory) tab.setBackground(background(functionColor, 12));
            clickable(tab, () -> { emojiCategory = selected; showEmoji(); });
            tabs.addView(tab, new LayoutParams(0, dp(34), 1));
        }
        panel.addView(tabs);
        ScrollView scroll = new ScrollView(getContext());
        LinearLayout grid = new LinearLayout(getContext());
        grid.setOrientation(VERTICAL);
        String[] values = EMOJI[emojiCategory];
        int columns = isLandscape() ? 12 : 8;
        for (int start = 0; start < values.length; start += columns) {
            LinearLayout row = new LinearLayout(getContext());
            for (int i = start; i < Math.min(start + columns, values.length); i++) {
                String value = values[i];
                TextView emoji = text(value, 25, foregroundColor);
                emoji.setContentDescription(value);
                clickable(emoji, () -> listener.onText(value));
                row.addView(emoji, new LayoutParams(0, dp(49), 1));
            }
            grid.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        scroll.addView(grid);
        panel.addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout actions = new LinearLayout(getContext());
        addKey(actions, function("ABC", "Return to keyboard", this::toggleEmoji), 1.4f);
        addKey(actions, space(), 4);
        addKey(actions, backspace(), 1.4f);
        panel.addView(actions, new LayoutParams(LayoutParams.MATCH_PARENT, dp(44)));
        body.addView(panel, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private LinearLayout oneHandRail() {
        LinearLayout rail = new LinearLayout(getContext());
        rail.setOrientation(VERTICAL);
        rail.setGravity(Gravity.CENTER);
        TextView full = text("↔", 23, mutedColor);
        full.setContentDescription("Full width keyboard");
        clickable(full, () -> {
            preferences.shared().edit().putString("one_handed", "off").apply();
            reloadPreferences();
        });
        rail.addView(full, new LayoutParams(LayoutParams.MATCH_PARENT, dp(52)));
        TextView flip = text("⇄", 22, mutedColor);
        flip.setContentDescription("Move keyboard to the other side");
        clickable(flip, () -> {
            preferences.shared().edit().putString("one_handed",
                    "left".equals(preferences.oneHanded()) ? "right" : "left").apply();
            reloadPreferences();
        });
        rail.addView(flip, new LayoutParams(LayoutParams.MATCH_PARENT, dp(52)));
        return rail;
    }

    private void alphabetRow(String letters, String hints, boolean stagger) {
        LinearLayout row = row(keys);
        if (stagger) row.addView(new View(getContext()), new LayoutParams(0, 1, .5f));
        for (int i = 0; i < letters.length(); i++) {
            addKey(row, letter(letters.charAt(i), hints.charAt(i)), 1);
        }
        if (stagger) row.addView(new View(getContext()), new LayoutParams(0, 1, .5f));
    }

    private void digitRow(LinearLayout parent, float weight) {
        LinearLayout row = row(parent, weight);
        for (char digit : DIGITS.toCharArray()) {
            String value = String.valueOf(digit);
            addKey(row, insertion(value, value, ""), 1);
        }
    }

    private void stringRow(LinearLayout parent, String[] values) {
        LinearLayout row = row(parent);
        for (String value : values) addKey(row, insertion(value, value, ""), 1);
    }

    private LinearLayout row(LinearLayout parent) {
        return row(parent, 1);
    }

    private LinearLayout row(LinearLayout parent, float weight) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, 0, weight));
        return row;
    }

    private TextView letter(char value, char shortcut) {
        String base = String.valueOf(value);
        KeyTextView key = keyText(shiftState == 0 ? base : base.toUpperCase(Locale.ROOT), 24, false);
        key.setTag(base);
        letterKeys.add(key);
        clickable(key, () -> listener.onText(shiftState == 0 ? base : base.toUpperCase(Locale.ROOT)));
        String alternates = accents(value);
        if (preferences.symbolHints()) {
            key.setCornerHint(String.valueOf(shortcut), mutedColor);
            key.setKeyLabel(key.getText());
            alternates = shortcut + (alternates.isEmpty() ? "" : " " + alternates);
        }
        touchCharacter(key, alternates, true);
        return key;
    }

    private KeyTextView insertionKey(String label, String value) {
        KeyTextView key = keyText(label, 23, false);
        key.setContentDescription(value);
        clickable(key, () -> insertText(value));
        return key;
    }

    private KeyTextView insertion(String label, String value, String alternates) {
        KeyTextView key = insertionKey(label, value);
        touchCharacter(key, alternates, false);
        return key;
    }

    private KeyTextView emojiComma() {
        KeyTextView key = insertionKey(",", ",");
        key.setCornerHint("☺︎", mutedColor);
        key.setContentDescription("Comma. Hold for emoji");
        bindTouch(key, this::toggleEmoji, AudioManager.FX_KEYPRESS_STANDARD, true);
        return key;
    }

    private void insertText(String value) {
        listener.onText(value);
        if (symbolsPage != 0 && "'".equals(value) && preferences.apostropheReturnsToLetters()) {
            symbolsPage = 0;
            refreshBody();
        }
    }

    private TextView function(String label, String description, Runnable action) {
        TextView key = keyText(label, 14, true);
        key.setContentDescription(description);
        clickable(key, action);
        touch(key, null);
        return key;
    }

    private View enter() {
        View key;
        Kind action = switch (enterLabel) {
            case "↵", "Enter", "Return" -> Kind.ENTER;
            case "Search" -> Kind.SEARCH;
            case "Send", "Go" -> Kind.SEND;
            case "Done" -> Kind.DONE;
            default -> null;
        };
        if (action != null) {
            key = icon(action, "↵".equals(enterLabel) ? "Enter" : enterLabel, listener::onEnter);
            ((KeyboardIcon) key).setInk(accentForeground);
        } else {
            TextView label = text(enterLabel, enterLabel.length() > 6 ? 11 : 13, accentForeground);
            label.setSingleLine(true);
            label.setHorizontallyScrolling(false);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(dp(4), 0, dp(4), 0);
            clickable(label, listener::onEnter);
            key = label;
        }
        key.setBackground(keyBackground(accentColor, 9));
        bindTouch(key, null, AudioManager.FX_KEYPRESS_RETURN, false);
        return key;
    }

    @SuppressLint("ClickableViewAccessibility") // finishTap delegates to View.performClick.
    private View space() {
        KeyTextView space = keyText(spaceLabel(), 14, true);
        spaceKey = space;
        space.setContentDescription("Space. Swipe left or right to move the cursor. Hold to switch keyboard.");
        space.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        space.setBackground(keyBackground(borders ? keyColor : functionColor, 7));
        clickable(space, listener::onSpace);
        space.setHapticFeedbackEnabled(false);
        space.setOnLongClickListener(v -> { listener.onSwitchIme(); return true; });
        space.setOnTouchListener(new OnTouchListener() {
            float initialX, initialY, lastX;
            boolean dragging, held;
            final Runnable hold = () -> {
                held = true;
                cancelTap(space);
                space.performLongClick();
            };
            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = lastX = event.getX();
                        initialY = event.getY();
                        dragging = held = false;
                        pressKey(view, hold, AudioManager.FX_KEYPRESS_SPACEBAR);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (held || (!dragging && pendingTap != view)) return true;
                        if (!dragging && Math.abs(event.getY() - initialY) > dp(22)) {
                            cancelTap(view);
                            held = true;
                            return true;
                        }
                        if (!dragging && Math.abs(event.getX() - initialX) >= dp(9)) {
                            dragging = true;
                            cancelTap(view);
                        }
                        if (dragging) {
                            int delta = (int) ((event.getX() - lastX) / dp(9));
                            if (delta != 0) {
                                listener.onCursorMove(delta);
                                lastX += delta * dp(9);
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (pendingTap == view) finishTap();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        cancelTap(view);
                        return true;
                    default: return true;
                }
            }
        });
        return space;
    }

    private String spaceLabel() {
        if (inputKind != 0 || sensitive) return "Space";
        return rawMode ? "ABC" : getContext().getString(R.string.keyboard_name);
    }

    private View globe() {
        KeyboardIcon globe = iconKey(Kind.GLOBE, "Switch keyboard. Hold to choose a keyboard", listener::onPreviousIme);
        touch(globe, listener::onSwitchIme);
        return globe;
    }

    private View backspace() {
        KeyboardIcon delete = iconKey(Kind.BACKSPACE, "Delete", listener::onBackspace);
        delete.setOnTouchListener(new OnTouchListener() {
            boolean pressed;
            int repeats;
            final Runnable repeat = new Runnable() {
                @Override public void run() {
                    if (!pressed || !delete.isAttachedToWindow()) return;
                    delete.performClick();
                    schedule(this, repeats++ < 5 ? 62 : 40);
                }
            };
            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        finishTap();
                        pressed = true;
                        repeats = 0;
                        view.setPressed(true);
                        view.performClick();
                        schedule(repeat, holdDelay);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!inside(view, event, 0)) {
                            pressed = false;
                            view.setPressed(false);
                            cancel(repeat);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        pressed = false;
                        view.setPressed(false);
                        cancel(repeat);
                        return true;
                    default: return true;
                }
            }
        });
        return delete;
    }

    private void touch(View view, Runnable longPress) {
        bindTouch(view, longPress, -1, false);
    }

    private void touchCharacter(TextView key, String alternates, boolean letter) {
        bindTouch(key, alternates.isEmpty() ? null
                : () -> showAlternates(key, alternates, letter && shiftState != 0), AudioManager.FX_KEYPRESS_STANDARD, true);
    }

    // Android splits touches between child views. Roll the first tap into the
    // editor when the next thumb lands, even if the fingers lift in reverse order.
    private void pressKey(View key, Runnable hold, int sound) {
        if (sound >= 0) listener.onKeyPress(sound);
        finishTap();
        pendingTap = key;
        pendingHold = hold;
        key.setPressed(true);
        if (hold != null) schedule(hold, holdDelay);
    }

    private void cancelTap(View key) {
        if (pendingTap != key) return;
        if (pendingHold != null) cancel(pendingHold);
        pendingHold = null;
        pendingTap = null;
        key.setPressed(false);
        hideKeyPreview(key);
    }

    private void finishTap() {
        View key = pendingTap;
        if (key == null) return;
        cancelTap(key);
        clickAfterPress(key, false);
    }

    /** Accessibility and hardware clicks have no preceding touch feedback. */
    public boolean isCompletingPress() { return completingPress; }

    private void clickAfterPress(View key, boolean longClick) {
        completingPress = true;
        try {
            if (longClick) key.performLongClick();
            else key.performClick();
        } finally {
            completingPress = false;
        }
    }

    @SuppressLint("ClickableViewAccessibility") // Taps and alternates share clickAfterPress.
    private void bindTouch(View view, Runnable longPress, int sound, boolean character) {
        if (longPress != null) {
            // We give feedback on contact, including for keys with alternates.
            if (sound >= 0) view.setHapticFeedbackEnabled(false);
            view.setOnLongClickListener(v -> { longPress.run(); return true; });
        }
        view.setOnTouchListener(new OnTouchListener() {
            int pointer;
            float downX;
            final Runnable hold = () -> {
                if (pendingTap == view && view.isAttachedToWindow()) {
                    cancelTap(view);
                    clickAfterPress(view, true);
                }
            };
            @Override public boolean onTouch(View target, MotionEvent event) {
                int index = event.getActionIndex();
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                    case MotionEvent.ACTION_POINTER_DOWN:
                        if (alternateAnchor != null) closePopup();
                        pointer = event.getPointerId(index);
                        downX = event.getX(index);
                        pressKey(target, longPress == null ? null : hold, sound);
                        if (character) showKeyPreview((TextView) target);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        index = event.findPointerIndex(pointer);
                        if (index < 0) return true;
                        if (alternateAnchor == target) updateAlternate(event, downX, index);
                        else if (pendingTap == target && !inside(target, event, index)) cancelTap(target);
                        return true;
                    case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP:
                        if (event.getPointerId(index) != pointer) return true;
                        if (alternateAnchor == target) {
                            updateAlternate(event, downX, index);
                            if (event.getY(index) > target.getHeight() + dp(22)) closePopup();
                            else clickAfterPress(alternateOptions.getChildAt(alternateIndex), false);
                        } else if (pendingTap == target) {
                            if (inside(target, event, index)) finishTap();
                            else cancelTap(target);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        cancelTap(target);
                        if (alternateAnchor == target) closePopup();
                        return true;
                    default: return true;
                }
            }
        });
    }

    private boolean inside(View view, MotionEvent event, int index) {
        int slop = dp(7);
        float x = event.getX(index), y = event.getY(index);
        return x >= -slop && x <= view.getWidth() + slop && y >= -slop && y <= view.getHeight() + slop;
    }

    private void showKeyPreview(TextView key) {
        if (sensitive || !previewsEnabled || getWidth() == 0) return;
        previewAnchor = key;
        previewBounds.set(0, 0, key.getWidth(), key.getHeight());
        offsetDescendantRectToMyCoords(key, previewBounds);
        int width = Math.max(dp(42), key.getWidth() + dp(8));
        int height = dp(41);
        int x = Math.max(0, Math.min(getWidth() - width, previewBounds.centerX() - width / 2));
        int y = Math.max(0, previewBounds.top - height);
        previewBounds.set(x, y, x + width, y + height);
        invalidate();
    }

    private void hideKeyPreview(View key) {
        if (previewAnchor == null || (key != null && previewAnchor != key)) return;
        previewAnchor = null;
        invalidate();
    }

    // A preview is just paint. No overlay attachment, text layout or measurement on down.
    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (previewAnchor == null) return;
        Rect box = previewBounds;
        previewPaint.setColor(accentColor);
        canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, dp(9), dp(9), previewPaint);
        previewPaint.setColor(accentForeground);
        float baseline = box.exactCenterY() - (previewPaint.ascent() + previewPaint.descent()) / 2;
        CharSequence label = previewAnchor.getText();
        canvas.drawText(label, 0, label.length(), box.exactCenterX(), baseline, previewPaint);
    }

    private void showAlternates(View anchor, String alternatives, boolean upper) {
        closePopup();
        hideKeyPreview(null);
        String[] values = alternatives.trim().split(" +");
        int optionWidth = Math.min(dp(43), (availableWidth() - dp(20)) / values.length);
        int width = values.length * optionWidth + dp(12);
        getLocationOnScreen(popupPosition);
        int leftEdge = popupPosition[0] + dp(4);
        int rightEdge = popupPosition[0] + getWidth() - dp(4);
        anchor.getLocationOnScreen(popupPosition);
        int keyLeft = popupPosition[0];
        int keyCenter = keyLeft + anchor.getWidth() / 2;
        boolean openToLeft = rightEdge - keyCenter < keyCenter - leftEdge;
        defaultAlternateIndex = openToLeft ? values.length - 1 : 0;
        LinearLayout row = new LinearLayout(getContext());
        row.setPadding(dp(6), dp(7), dp(6), dp(7));
        row.setBackground(background(functionColor, 14));
        row.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        for (int i = 0; i < values.length; i++) {
            String value = values[openToLeft ? values.length - 1 - i : i];
            String insertion = upper ? value.toUpperCase(Locale.ROOT) : value;
            TextView option = text(insertion, 24, foregroundColor);
            option.setContentDescription(insertion);
            clickable(option, () -> { closePopup(); insertText(insertion); });
            row.addView(option, new LayoutParams(optionWidth, dp(44)));
        }
        alternateAnchor = anchor;
        alternateOptions = row;
        selectAlternate(defaultAlternateIndex);
        popup = new PopupWindow(row, width, dp(58), false);
        popup.setBackgroundDrawable(background(functionColor, 14));
        popup.setElevation(dp(10));
        popup.setOutsideTouchable(true);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        int preferred = keyCenter - optionWidth / 2 - defaultAlternateIndex * optionWidth - dp(6);
        int left = Math.max(leftEdge, Math.min(rightEdge - width, preferred));
        showPopupAbove(anchor, popup, left - keyLeft);
    }

    private void updateAlternate(MotionEvent event, float downX, int index) {
        if (Math.abs(event.getX(index) - downX) < dp(8) && event.getY(index) >= 0) {
            selectAlternate(defaultAlternateIndex);
            return;
        }
        alternateOptions.getLocationOnScreen(popupPosition);
        int offset = (int) (event.getRawX() + event.getX(index) - event.getX()) - popupPosition[0] - dp(6);
        int width = alternateOptions.getChildAt(0).getWidth();
        if (width > 0) selectAlternate(Math.max(0, Math.min(alternateOptions.getChildCount() - 1,
                offset / width)));
    }

    private void selectAlternate(int index) {
        if (alternateIndex == index) return;
        if (alternateIndex >= 0) {
            TextView previous = (TextView) alternateOptions.getChildAt(alternateIndex);
            previous.setTextColor(foregroundColor);
            previous.setBackground(null);
        }
        alternateIndex = index;
        TextView selected = (TextView) alternateOptions.getChildAt(index);
        selected.setTextColor(accentForeground);
        selected.setBackground(background(accentColor, 8));
    }

    private void showCandidateInfo(View anchor, Candidate candidate) {
        closePopup();
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        card.setBackground(background(functionColor, 16));
        TextView output = text("", Math.max(24, preferences.candidateSize()), foregroundColor);
        FontHelper.apply(output, candidate);
        output.setGravity(Gravity.CENTER);
        card.addView(output, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        String details = candidate.trigger + (candidate.comment.isEmpty() ? "" : "\n" + candidate.comment);
        if (candidate.protoSinaitic) details += "\nInserts " + candidate.output;
        TextView note = text(details, 13, mutedColor);
        note.setPadding(0, dp(6), 0, dp(10));
        card.addView(note, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        TextView insert = function("Insert", "Insert " + candidate.output,
                () -> { closePopup(); listener.onCandidate(candidate); });
        card.addView(insert, new LayoutParams(LayoutParams.MATCH_PARENT, dp(42)));
        ScrollView scroll = new ScrollView(getContext());
        scroll.addView(card);
        popup = new PopupWindow(scroll, Math.min(availableWidth() - dp(24), dp(320)),
                Math.min(bodyHeight(), dp(230)), true);
        popup.setBackgroundDrawable(background(functionColor, 16));
        popup.setElevation(dp(10));
        popup.setOutsideTouchable(true);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        showPopupAbove(anchor, popup);
    }

    private void showPopupAbove(View anchor, PopupWindow window) {
        showPopupAbove(anchor, window, (anchor.getWidth() - window.getWidth()) / 2);
    }

    private void showPopupAbove(View anchor, PopupWindow window, int x) {
        if (!isAttachedToWindow() || anchor.getWindowToken() == null) {
            closePopup();
            return;
        }
        window.setOnDismissListener(() -> {
            if (popup == window) {
                popup = null;
                clearAlternates();
            }
        });
        try {
            window.showAsDropDown(anchor, x, -anchor.getHeight() - window.getHeight(), Gravity.START);
        } catch (android.view.WindowManager.BadTokenException ignored) {
            closePopup();
        }
    }

    private String accents(char key) {
        return switch (key) {
            case 'a' -> "á à â ä ã å æ ā";
            case 'c' -> "ç č ć";
            case 'e' -> "é è ê ë ē ě";
            case 'i' -> "í ì î ï ī ı";
            case 'n' -> "ñ ń ň";
            case 'o' -> "ó ò ô ö õ ø œ ō";
            case 's' -> "ß š ś";
            case 'u' -> "ú ù û ü ū ǔ";
            case 'v' -> "ü";
            case 'y' -> "ý ÿ";
            case 'z' -> "ž ź ż";
            default -> "";
        };
    }

    private void closePopup() {
        if (popup != null) {
            popup.dismiss();
            popup = null;
        }
        clearAlternates();
    }

    private void clearAlternates() {
        alternateAnchor = null;
        alternateOptions = null;
        alternateIndex = -1;
    }

    private void schedule(Runnable action, long delay) {
        if (!pendingTouchCallbacks.contains(action)) pendingTouchCallbacks.add(action);
        else handler.removeCallbacks(action);
        handler.postDelayed(action, delay);
    }

    private void cancel(Runnable action) {
        handler.removeCallbacks(action);
        pendingTouchCallbacks.remove(action);
    }

    private void cancelTouches() {
        if (pendingTap != null) cancelTap(pendingTap);
        for (Runnable action : pendingTouchCallbacks) handler.removeCallbacks(action);
        pendingTouchCallbacks.clear();
        hideKeyPreview(null);
    }

    @Override protected void onDetachedFromWindow() {
        cancelTouches();
        closePopup();
        super.onDetachedFromWindow();
    }

    private int bodyHeight() {
        boolean extraRow = inputKind == 0 && preferences.numberRow();
        return dp(keyHeight * (extraRow ? 5 : 4) + 4);
    }

    private int availableWidth() {
        if (surface != null && surface.getWidth() > 0) return surface.getWidth();
        int width = getResources().getDisplayMetrics().widthPixels;
        if (!isLandscape() && !"off".equals(preferences.oneHanded())) width = (int) (width * .85f);
        return width;
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private void addKey(LinearLayout row, View key, float weight) {
        LayoutParams p = new LayoutParams(0, LayoutParams.MATCH_PARENT, weight);
        if (key.getBackground() != null) {
            // Keep the painted gutters inside the tap targets.
            key.setBackground(new InsetDrawable(key.getBackground(), dp(2.5f), dp(3), dp(2.5f), dp(4)));
        }
        row.addView(key, p);
    }

    private KeyTextView keyText(String label, int size, boolean function) {
        KeyTextView key = text(label, size, foregroundColor);
        key.setGravity(Gravity.CENTER);
        key.setSingleLine(true);
        // These are labels, not editors. A horizontally-scrolling single line uses a
        // million-pixel layout; centered labels must instead center within their key.
        key.setHorizontallyScrolling(false);
        key.setIncludeFontPadding(true);
        key.setMinWidth(0);
        key.setMinimumWidth(0);
        key.setAutoSizeTextTypeUniformWithConfiguration(Math.min(12, size), size, 1,
                TypedValue.COMPLEX_UNIT_SP);
        key.setPadding(dp(1), 0, dp(1), 0);
        key.setBackground(keyBackground(function ? functionColor : borders ? keyColor : backgroundColor, 6));
        if (borders && !function) key.setElevation(dp(1));
        return key;
    }

    private KeyTextView text(String label, float size, int color) {
        KeyTextView view = new KeyTextView(getContext());
        FontHelper.apply(view, label);
        view.setGravity(Gravity.CENTER);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(color);
        view.setFontFeatureSettings("kern");
        return view;
    }

    private void clickable(View view, Runnable action) {
        view.setClickable(true);
        view.setFocusable(true);
        view.setSoundEffectsEnabled(false);
        view.setOnClickListener(v -> action.run());
        view.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
    }

    private String candidateDescription(Candidate candidate) {
        return candidate.output + ", " + candidate.trigger
                + (candidate.comment.isEmpty() ? "" : ", " + candidate.comment);
    }

    private KeyboardIcon icon(Kind icon, String description, Runnable action) {
        KeyboardIcon key = new KeyboardIcon(getContext(), icon, foregroundColor);
        key.setContentDescription(description);
        key.setBackground(background(backgroundColor, 22));
        clickable(key, action);
        return key;
    }

    private KeyboardIcon iconKey(Kind icon, String description, Runnable action) {
        KeyboardIcon key = icon(icon, description, action);
        key.setBackground(keyBackground(functionColor, 7));
        touch(key, null);
        return key;
    }

    // Pressed keys change color immediately, without a ripple animating after release.
    private GradientDrawable keyBackground(int color, int radius) {
        int ink = dark ? Color.WHITE : 0xff242436;
        int pressed = Color.rgb((4 * Color.red(color) + Color.red(ink)) / 5,
                (4 * Color.green(color) + Color.green(ink)) / 5,
                (4 * Color.blue(color) + Color.blue(ink)) / 5);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(radius));
        shape.setColor(new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {}},
                new int[]{pressed, color}));
        return shape;
    }

    private RippleDrawable background(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xffffffff);
        mask.setCornerRadius(dp(radius));
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x30ffffff : 0x2224365c), shape, mask);
    }

    private LayoutParams weighted(float weight) {
        return new LayoutParams(0, LayoutParams.WRAP_CONTENT, weight);
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    /** Touch gestures always invoke the same performClick path as accessibility actions. */
    private static final class KeyTextView extends TextView {
        private Paint hintPaint;
        private String cornerHint;

        KeyTextView(Context context) { super(context); }

        void setCornerHint(String hint, int color) {
            cornerHint = hint;
            hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            hintPaint.setColor(color);
            hintPaint.setTextAlign(Paint.Align.RIGHT);
            hintPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10,
                    getResources().getDisplayMetrics()));
        }

        void setKeyLabel(CharSequence label) {
            setText(label);
            if (cornerHint != null) setContentDescription(label + ", hold for " + cornerHint);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (hintPaint != null) {
                float density = getResources().getDisplayMetrics().density;
                canvas.drawText(cornerHint, getWidth() - 6 * density,
                        5 * density - hintPaint.ascent(), hintPaint);
            }
        }

        @Override public boolean performClick() { return super.performClick(); }
    }

}
