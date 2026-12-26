package org.weboard.ime.ui;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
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
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import org.weboard.core.Candidate;
import org.weboard.ime.R;
import org.weboard.ime.EditClipActivity;
import org.weboard.ime.data.ClipboardHistory;
import org.weboard.ime.data.ClipboardImages;
import org.weboard.ime.data.ClipboardHistory.Clip;
import org.weboard.ime.data.ClipParts;
import android.content.Intent;
import java.util.HashSet;
import java.util.Set;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.data.KeyRows;
import org.weboard.ime.data.Layouts;
import org.weboard.ime.data.Toolbar;
import org.weboard.ime.data.Emoji;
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
        default void onKeyRelease() { }
        default void onKeyHold() { }
        default void onSelectionStep() { }
        default void onLayout(String id) {}
        default void onTool(String id) {}
        default void onGlide(String trail) {}
        default void onDeleteWords(int count) {}
        void onText(String text);
        default void onShortcut(String text) { onText(text); }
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
        default void onPasteClip(String id) {}
        default void onPasteClipPart(Clip displayed, ClipParts.Part part) {
            if (part == null) onPasteClip(displayed.id());
        }
        void onHideKeyboard();
    }

    private static final int SILENT_CONTROL = -1;
    private static final int TOOL_WIDTH = 42;
    private static final String DIGITS = "1234567890";
    private static final String TOP_SYMBOLS = "%\\|=[]<>{}";
    private static final String HOME_SYMBOLS = "@#$_&-+()";
    private static final String LOWER_SYMBOLS = "*\"':;!?";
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
    private String layout;
    private int chartPage;
    private int toolPage;
    private String toolPanel = "";
    private final ClipboardHistory clips;
    private boolean clipboardAvailable, selectingClips;
    private final Set<String> selectedClips = new HashSet<>();
    private Clip quickClip;
    private Clip displayedQuickClip;
    private HorizontalScrollView quickClipScroll;
    private final Runnable expireClipboard = this::refreshClipboard;
    private KeyboardIcon microphone;
    private TextView privateLabel, speechLabel;
    private String speechStatus;
    private boolean recoverSpeech, listening;
    private boolean dictionary;
    private LinearLayout top;
    private TextView spaceKey;
    private KeyboardIcon toolsKey;
    private TextView clipboardHeading;
    private KeyboardIcon clipboardBack;
    private LinearLayout clipboardActions;
    private KeyboardIcon expandKey;

    private FrameLayout body;
    private LinearLayout keys;
    private KeyboardIcon shiftKey;
    private PopupWindow popup;
    private Dialog languageDialog;
    private final Paint previewPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private TextView previewAnchor;
    private boolean previewsEnabled;
    private int holdDelay;
    private int suggestionCount;
    private View pendingTap;
    private boolean allowRollover;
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
    private boolean voiceAllowed = true;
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
        clips = new ClipboardHistory(context);
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        reloadPreferences();
    }

    public void reloadPreferences() {
        closePopup();
        cancelTouches();
        preferences = ImePreferences.forTyping(getContext());
        layout = preferences.activeLayout();
        dictionary = preferences.weBoardEnabled() && "en-US".equals(layout);
        dark = preferences.usesDarkTheme(getResources().getConfiguration());
        boolean slate = ImePreferences.DEFAULT_THEME.equals(preferences.theme());
        backgroundColor = panelBackground(dark, slate);
        keyColor = slate ? 0xff38393a : dark ? 0xff373a41 : 0xfffafafc;
        functionColor = slate ? 0xff444746 : dark ? 0xff494d57 : 0xffd1d4dc;
        foregroundColor = slate ? 0xffe3e3e3 : dark ? 0xffedf0f5 : 0xff24262d;
        mutedColor = slate ? 0xffc4c7c5 : dark ? 0xffc0c4cf : 0xff545965;
        accentColor = slate ? getContext().getColor(R.color.weboard_slate_accent)
                : dark ? 0xffaebfe5 : 0xffc7d5f4;
        accentForeground = slate ? getContext().getColor(R.color.weboard_slate_accent_ink) : 0xff24365c;
        if (!preferences.toolAccent().isEmpty()) {
            accentColor = Color.parseColor(preferences.toolAccent());
            accentForeground = Color.luminance(accentColor) > .18f ? Color.BLACK : Color.WHITE;
        }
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
        top = buildTop();
        surface.addView(top, new LayoutParams(LayoutParams.MATCH_PARENT, dp(47)));
        body = new FrameLayout(getContext());
        surface.addView(body, new LayoutParams(LayoutParams.MATCH_PARENT, bodyHeight()));
        refreshTop();
        bindSuggestions();
        refreshBody();
    }

    public static int panelBackground(boolean dark, boolean slate) {
        return slate ? 0xff1f1f1f : dark ? 0xff23252a : 0xffe5e7eb;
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
        if (this.candidates.isEmpty() || sensitive) expanded = false;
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
                key.setKeyLabel(next == 0 ? letter : KeyRows.shift(layout, letter));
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

    public void setVoiceStatus(String status, boolean recover, boolean listening) {
        speechStatus = status;
        recoverSpeech = recover;
        this.listening = listening;
        refreshTop();
    }

    public void setVoiceAllowed(boolean value) {
        if (voiceAllowed == value) return;
        voiceAllowed = value;
        refreshTop();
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
        if (languageDialog != null || popup != null && popup.isShowing()) {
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
        toolPanel = "";
        clearClipSelection();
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
        toolsKey.setInk(foregroundColor);
        toolsKey.setBackground(toolsKeyBackground(false));
        topBar.addView(toolsKey, new LayoutParams(dp(42), LayoutParams.MATCH_PARENT));
        clipboardBack = icon(Kind.BACK, "Back to keyboard", this::toggleTools);
        topBar.addView(clipboardBack, new LayoutParams(dp(44), -1));
        FrameLayout bar = new FrameLayout(getContext());
        topBar.addView(bar, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
        clipboardHeading = text("Clipboard", 18, foregroundColor);
        clipboardHeading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        clipboardHeading.setPadding(dp(8), 0, 0, 0);
        bar.addView(clipboardHeading, new FrameLayout.LayoutParams(-1, -1));
        clipboardActions = new LinearLayout(getContext());
        clipboardActions.setGravity(Gravity.CENTER_VERTICAL);
        topBar.addView(clipboardActions, new LayoutParams(-2, -1));
        microphone = icon(Kind.MIC, "Voice typing", () -> listener.onTool("voice"));
        microphone.setInk(accentForeground);
        microphone.setBackground(new InsetDrawable(background(accentColor, 24), dp(4), dp(4), dp(4), dp(4)));
        topBar.addView(microphone, new LayoutParams(dp(48), LayoutParams.MATCH_PARENT));
        privateLabel = stripLabel(14);
        privateLabel.setText(R.string.private_field);
        privateLabel.setContentDescription("Dictionary disabled in this private field");
        bar.addView(privateLabel, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        toolbar = new LinearLayout(getContext());
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(7), 0, dp(5), 0);
        bar.addView(toolbar, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        for (String id : preferences.toolbarOrder().subList(0, Toolbar.VISIBLE)) {
            KeyboardIcon key = icon(toolIcon(id), Toolbar.label(id), () -> runTool(id));
            toolbar.addView(key, new LayoutParams(0, dp(44), 1));
        }

        quickClipScroll = clipScroll();
        displayedQuickClip = null;
        bar.addView(quickClipScroll, new FrameLayout.LayoutParams(-1, dp(40), Gravity.CENTER));
        suggestionBar = new LinearLayout(getContext());
        suggestionBar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(suggestionBar, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        candidateScroll = new HorizontalScrollView(getContext());
        candidateScroll.setHorizontalScrollBarEnabled(false);
        candidateScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < candidateLabels.length; i++) {
            final int position = i;
            TextView label = stripLabel(dictionary || !KeyRows.autoCaps(layout) ? preferences.candidateSize() : 16);
            clickable(label, AudioManager.FX_KEYPRESS_STANDARD, () -> {
                Candidate candidate = displayedCandidate(position);
                if (candidate != null) listener.onCandidate(candidate);
            });
            longClickable(label, view -> {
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
        speechLabel = stripLabel(14);
        speechLabel.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        clickable(speechLabel, () -> listener.onTool("recover_voice"));

        bar.addView(speechLabel, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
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
        boolean composing = !toolsVisible && (!query.isEmpty() || !candidates.isEmpty())
                && !sensitive && !rawMode && inputKind == 0;
        boolean inClipboard = toolsVisible && "clipboard".equals(toolPanel) && !sensitive;
        boolean voice = !inClipboard && voiceAllowed && preferences.voiceTyping() && !preferences.incognito()
                && !sensitive && inputKind == 0 && !expanded;
        top.setVisibility(voice || preferences.showSuggestions() || toolsVisible || dictionary
                || layout.startsWith("zh-") || "ja-JP".equals(layout) ? VISIBLE : GONE);
        clipboardHeading.setVisibility(inClipboard ? VISIBLE : GONE);
        clipboardBack.setVisibility(inClipboard ? VISIBLE : GONE);
        clipboardActions.setVisibility(inClipboard ? VISIBLE : GONE);
        if (inClipboard) {
            clipboardHeading.setText(selectingClips ? selectedClips.size() + " selected" : "Clipboard");
        }
        boolean typing = composing && !query.isEmpty();
        toolsKey.setVisibility(typing || inClipboard ? GONE : VISIBLE);
        boolean activeSpeech = voice && speechStatus != null && (!recoverSpeech || !typing);
        boolean showMic = voice && (activeSpeech || !typing || !preferences.hideMicWhileTyping());
        microphone.setVisibility(showMic ? VISIBLE : GONE);
        boolean finish = activeSpeech && listening;
        boolean busy = activeSpeech && !finish && !recoverSpeech;
        microphone.setEnabled(!busy);
        microphone.setAlpha(busy ? .55f : 1f);
        microphone.setExpanded(finish);
        microphone.setContentDescription(finish ? "Finish dictation" : busy ? speechStatus
                : "Voice typing");
        speechLabel.setVisibility(activeSpeech ? VISIBLE : GONE);
        speechLabel.setEllipsize(finish ? TextUtils.TruncateAt.START : TextUtils.TruncateAt.END);
        speechLabel.setText(activeSpeech ? speechStatus : "");
        speechLabel.setClickable(activeSpeech && recoverSpeech);
        speechLabel.setEnabled(activeSpeech && recoverSpeech);
        speechLabel.setFocusable(activeSpeech && recoverSpeech);
        privateLabel.setVisibility(sensitive ? VISIBLE : GONE);
        boolean grid = dictionary && typing || layout.startsWith("zh-") || "ja-JP".equals(layout);
        expandKey.setVisibility(grid && !candidates.isEmpty() || expanded ? VISIBLE : GONE);
        boolean showClip = quickClip != null && (quickClip.image() || !quickClip.text().isEmpty()) && clipboardAvailable && !sensitive && !toolsVisible
                && !typing && !activeSpeech && !emojiVisible;
        Clip displayed = showClip ? quickClip : null;
        if (displayed != displayedQuickClip) {
            displayedQuickClip = displayed;
            quickClipScroll.removeAllViews();
            if (displayed != null) fillClipScroll(quickClipScroll, displayed, true);
            quickClipScroll.scrollTo(0, 0);
        }
        quickClipScroll.setVisibility(showClip ? VISIBLE : GONE);
        toolbar.setVisibility(inClipboard || composing || sensitive || activeSpeech || showClip ? GONE : VISIBLE);
        suggestionBar.setVisibility(composing && !activeSpeech && !showClip ? VISIBLE : GONE);
        if (toolsKey.isSelected() != toolsVisible) {
            toolsKey.setSelected(toolsVisible);
            toolsKey.setExpanded(toolsVisible);
            toolsKey.setInk(toolsVisible ? accentColor : foregroundColor);
            toolsKey.setBackground(toolsKeyBackground(toolsVisible));
        }
        String toolDescription = inClipboard ? "Back to keyboard" : toolsVisible ? "Close keyboard tools" : "Keyboard tools";
        if (!toolDescription.contentEquals(toolsKey.getContentDescription())) toolsKey.setContentDescription(toolDescription);
        if (composing) {
            boolean ready = expanded || (!candidates.isEmpty() && query.equals(displayedQuery));
            expandKey.setEnabled(ready);
            expandKey.setAlpha(ready ? 1f : .35f);
            expandKey.setExpanded(expanded);
            expandKey.setContentDescription(expanded ? "Collapse suggestions"
                    : "Expand all " + candidates.size() + " suggestions");
        }
    }

    private InsetDrawable toolsKeyBackground(boolean active) {
        return new InsetDrawable(background(active ? accentForeground : backgroundColor, 24),
                dp(4), dp(6), dp(4), dp(6));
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
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, candidate.emoji ? 22 : candidate.word ? 16 : preferences.candidateSize());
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
            viewport = topWidth - (toolsKey.getVisibility() == VISIBLE ? dp(42) : 0)
                    - (microphone.getVisibility() == VISIBLE ? dp(48) : 0)
                    - (expandKey.getVisibility() == VISIBLE ? dp(TOOL_WIDTH) : 0);
        }
        sizeSuggestions(viewport);
    }

    private void sizeSuggestions(int width) {
        int visible = Math.max(1, Math.min(3, candidates.size()));
        int wordSlots = 0, emojiSlots = 0;
        int count = Math.min(candidates.size(), suggestionCount);
        while (wordSlots < Math.min(2, count) && candidates.get(wordSlots).word) wordSlots++;
        while (wordSlots + emojiSlots < count && candidates.get(wordSlots + emojiSlots).emoji) emojiSlots++;
        int emojiWidth = dp(44);
        int textWidth = emojiSlots == 0 ? width / visible :
                (width - emojiSlots * emojiWidth) / Math.max(1, wordSlots);
        textWidth = Math.max(dp(52), textWidth);
        for (int i = 0; i < count; i++) {
            TextView label = candidateLabels[i];
            if (label.getVisibility() == GONE) continue;
            int cellWidth = candidates.get(i).emoji ? emojiWidth : textWidth;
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

    private float pageX;

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (toolsVisible && toolPanel.isEmpty() && !sensitive) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) pageX = event.getX();
            if (event.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(event.getX() - pageX) > dp(45)) {
                event.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(event);
                event.setAction(MotionEvent.ACTION_UP);
                int last = (preferences.toolbarOrder().size() - Toolbar.VISIBLE - 1) / 6;
                toolPage = Math.max(0, Math.min(last, toolPage + (event.getX() < pageX ? 1 : -1)));
                refreshBody();
                return true;
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void toggleTools() {
        if (toolsVisible && "clipboard".equals(toolPanel)) {
            resetTransientPanels();
            return;
        }
        if (toolsVisible && !toolPanel.isEmpty()) {
            toolPanel = "";
            refreshBody();
            return;
        }
        toolPage = 0;
        toolPanel = "";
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
        keys.setPadding(0, dp(3.4f), 0, 0);
        if (extraRowCount() > 0) {
            if (!preferences.toolSymbols().isEmpty()) addSymbols();
            for (var row : preferences.toolRows()) {
                LinearLayout strip = row(keys, .94f);
                for (var item : row) {
                    KeyTextView key = keyText(item.label(), 21, false);
                    key.setContentDescription(item.text());
                    if (item.color() != null) key.setTextColor(Color.parseColor(item.color()));
                    if (item.background() != null) key.setBackground(keyBackground(Color.parseColor(item.background()), 6));
                    clickable(key, AudioManager.FX_KEYPRESS_STANDARD, () -> {
                        if (!sensitive && inputKind == 0) listener.onShortcut(item.text());
                    });
                    touchCharacter(key, "", false);
                    addKey(strip, key, item.width());
                }
            }
        }
        if (inputKind != 0) buildNumbers();
        else if (symbolsPage != 0) buildSymbols();
        else buildAlphabet();
        body.addView(keys, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        refreshShiftKey();
    }

    private void addSymbols() {
        String symbols = preferences.toolSymbols();
        LinearLayout shortcuts = row(keys, .94f);
        for (int i = 0; i < symbols.length();) {
            int next = symbols.offsetByCodePoints(i, 1);
            String glyph = symbols.substring(i, next);
            // Each visible label is exactly what that button types.
            addKey(shortcuts, insertion(glyph, glyph, ""), 1);
            i = next;
        }
    }

    private boolean numberRow() {
        return sensitive ? preferences.passwordNumberRow() : preferences.numberRow();
    }

    private void buildAlphabet() {
        String id = sensitive ? "en-US" : layout;
        String[] rows = KeyRows.rows(id);
        boolean chart = id.equals("mul-chart");
        boolean ipa = id.startsWith("mul-");
        boolean number = numberRow() && rows.length == 3;
        if (number) digitRow(keys, .94f);
        if (chart && chartPage != 0) {
            String[] page = switch (chartPage) {
                case 1 -> new String[]{"i y ɨ ʉ ɯ u", "ɪ ʏ ɪ̈ ʊ̈ ɯ̽ ʊ", "e ø ɘ ɵ ə ɤ o", "ɛ œ ɜ ɞ ɐ ʌ ɔ", "æ a ɶ ä ɒ̈ ɑ ɒ"};
                case 2 -> new String[]{"ɓ̥ ɓ ɗ̥ ɗ ᶑ̥ ᶑ ʄ̊ ʄ ɠ̊ ɠ ʛ̥ ʛ", "pʼ tʼ tsʼ t̠ʃʼ ʈʂʼ ʈʼ ɬʼ tɬʼ cʼ kʼ qʼ ʡʼ",
                    "ɸʼ fʼ θʼ sʼ ʃʼ ʂʼ ɕʼ cʎ̝̊ʼ xʼ kʟ̝̊ʼ χʼ", "ʘ ʘ̬ ǀ ǀ̬ ǀ̃ ǃ ǃ̬ ǃ˞ ǂ ǂ̬ ˀ ̃ˀ", "ʘ̃ ǁ ǁ̬ ǁ̃ ǃ̃ ǃ̃˞ ǃ̬˞ ǂ̃ ̥ ʼ"};
                default -> new String[]{"ˈ ˌ ː ˑ ̆ . | ‖ ‿ ͡", "̥ ̬ ʰ ̹ ̜ ̟ ̠ ̈ ̽ ̩ ̯", "˞ ̤ ̰ ̼ ʷ ʲ ˠ ˤ ̴ ̝ ̞", "̘ ̙ ̪ ̺ ̻ ̃ ⁿ ˡ ̚", "˥ ˦ ˧ ˨ ˩ ↗ ↘ ꜛ ꜜ"};
            };
            for (int i = 0; i < page.length; i++) {
                LinearLayout line = row(keys);
                if (i == page.length - 1) chartSwitch(line);
                for (String value : page[i].split(" ")) {
                    String label = Character.getType(value.charAt(0)) == Character.NON_SPACING_MARK ? "◌" + value : value;
                    addKey(line, insertion(label, value, ""), 1);
                }
                if (i == page.length - 1) addKey(line, backspace(), 1.5f);
            }
        } else {
            int width = Math.max(rows[0].length(), rows[1].length());
            String[] symbols = {number ? TOP_SYMBOLS : DIGITS, HOME_SYMBOLS, LOWER_SYMBOLS};
            for (int i = 0; i < rows.length; i++) {
                String letters = rows[i];
                LinearLayout line = row(keys);
                boolean bottom = i == rows.length - 1;
                boolean shift = bottom && !id.equals("iw-IL") && !id.equals("te-IN");
                float gap = (width - letters.length()) / 2f;
                if (shift) {
                    if (chart) chartSwitch(line);
                    else {
                        shiftKey = icon(Kind.SHIFT, "Shift", () -> listener.onShift(false));
                        shiftKey.setBackground(keyBackground(functionColor, 6));
                        bindTouch(shiftKey, () -> listener.onShift(true), AudioManager.FX_KEYPRESS_STANDARD, false);
                        addKey(line, shiftKey, Math.max(1, gap));
                    }
                } else if (!bottom && gap > 0) line.addView(new View(getContext()), new LayoutParams(0, 1, gap));
                String hints = rows.length != 3 || ipa ? "" : symbols[i];
                for (int col = 0; col < letters.length(); col++) {
                    char value = letters.charAt(col);
                    String shortcut = col < hints.length() ? hints.substring(col, col + 1) : "";
                    addKey(line, letter(value, shortcut), 1);
                }
                if (bottom) addKey(line, backspace(), shift ? Math.max(1, gap) : 1.3f);
                else if (gap > 0) line.addView(new View(getContext()), new LayoutParams(0, 1, gap));
            }
        }
        buildActionRow(true);
    }

    private void chartSwitch(LinearLayout line) {
        String[] next = {"i ə", "ɓ ǀ", "ˈ ː", "p b"};
        addKey(line, function(next[chartPage], "Next IPA chart", () -> {
            chartPage = (chartPage + 1) % next.length;
            refreshBody();
        }), 1.5f);
    }

    private void buildSymbols() {
        if (numberRow() && symbolsPage == 2) digitRow(keys, .94f);
        if (symbolsPage == 1) {
            digitRow(keys, numberRow() ? .94f : 1);
            if (numberRow()) {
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
        float spaceWidth = 4;
        boolean chinese = layout.startsWith("zh-") && alphabet && !sensitive;
        boolean japanese = layout.equals("ja-JP") && alphabet && !sensitive;
        if (preferences.commaKey()) {
            String comma = chinese ? "，" : japanese ? "、" : ",";
            addKey(actions, alphabet && !sensitive ? emojiComma(comma) : insertion(",", ",", ""), 1);
        } else spaceWidth++;
        if (preferences.languageSwitchKey()) addKey(actions, globe(), 1);
        else if (preferences.emojiKey() && !sensitive) addKey(actions, iconKey(Kind.EMOJI, "Emoji", this::toggleEmoji), 1);
        else spaceWidth++;
        if (!preferences.periodKey()) spaceWidth++;
        addKey(actions, space(), spaceWidth);
        if (preferences.periodKey()) {
            String period = chinese || japanese ? "。" : ".";
            addKey(actions, insertion(period, period, alphabet ? "… ! ? @ # ; : ' \"" : "…"), 1);
        }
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
            clickable(this, AudioManager.FX_KEYPRESS_STANDARD, () -> {
                if (query.equals(displayedQuery)) listener.onCandidate(candidate);
            });
            longClickable(this, v -> {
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

    private void chooseLayout() {
        if (getWindowToken() == null || languageDialog != null) return;
        resetTransientPanels();
        List<String> enabled = preferences.enabledLayouts();
        Dialog dialog = new Dialog(getContext(), android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        dialog.setTitle("Keyboard languages");
        dialog.setCanceledOnTouchOutside(true);
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(VERTICAL);
        card.setPadding(dp(12), dp(8), dp(12), dp(8));
        card.setBackground(background(functionColor, 22));
        TextView heading = text("Keyboard languages", 20, foregroundColor);
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.setPaddingRelative(dp(12), 0, dp(12), 0);
        card.addView(heading, new LayoutParams(-1, dp(48)));

        ScrollView scroll = new ScrollView(getContext());
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout list = new LinearLayout(getContext());
        list.setOrientation(VERTICAL);
        View active = null;
        for (String id : enabled) {
            boolean current = id.equals(layout);
            LinearLayout row = new LinearLayout(getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPaddingRelative(dp(12), dp(6), dp(12), dp(6));
            row.setMinimumHeight(dp(58));
            row.setBackground(background(current ? keyColor : functionColor, 12));
            row.setContentDescription(Layouts.language(id) + ", " + Layouts.keyboard(id));
            row.setSelected(current);
            LinearLayout labels = new LinearLayout(getContext());
            labels.setOrientation(VERTICAL);
            labels.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            for (TextView field : new TextView[]{text(Layouts.language(id), 17, foregroundColor),
                    text(Layouts.keyboard(id), 13, mutedColor)}) {
                field.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                labels.addView(field, new LayoutParams(-1, -2));
            }
            row.addView(labels, new LayoutParams(0, -2, 1));
            if (current) {
                TextView check = text("✓", 21, accentColor);
                check.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                row.addView(check, new LayoutParams(dp(32), -2));
                active = row;
            }
            clickable(row, () -> { dialog.dismiss(); listener.onLayout(id); });
            list.addView(row, new LayoutParams(-1, -2));
        }
        scroll.addView(list);
        card.addView(scroll, new LayoutParams(-1, 0, 1));
        LinearLayout footer = new LinearLayout(getContext());
        card.addView(footer, new LayoutParams(-1, -2));
        TextView settings = text("Language settings", 14, accentColor);
        TextView keyboards = text("System keyboards", 14, accentColor);
        for (TextView action : new TextView[]{settings, keyboards}) {
            action.setMinHeight(dp(48));
            action.setBackground(background(functionColor, 12));
            footer.addView(action, new LayoutParams(0, -2, 1));
        }
        clickable(settings, () -> { dialog.dismiss(); listener.onTool("languages"); });
        clickable(keyboards, () -> { dialog.dismiss(); listener.onSwitchIme(); });
        dialog.setContentView(card);
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setElevation(dp(12));
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams params = window.getAttributes();
        params.token = getWindowToken();
        params.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
        params.dimAmount = .25f;
        Rect bounds = new Rect();
        getWindowVisibleDisplayFrame(bounds);
        if (bounds.isEmpty()) bounds.set(0, 0, getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        int[] location = new int[2];
        getLocationOnScreen(location);
        int roomAbove = Math.min(bounds.bottom, location[1]) - bounds.top;
        boolean fitsAbove = roomAbove >= dp(210);
        int available = Math.max(1, (fitsAbove ? roomAbove : bounds.height()) - dp(16));
        params.width = Math.max(1, Math.min(dp(420), bounds.width() - dp(16)));
        params.height = Math.min(available, dp(112 + 58 * enabled.size()));
        params.gravity = (fitsAbove ? Gravity.TOP : Gravity.CENTER_VERTICAL) | Gravity.CENTER_HORIZONTAL;
        params.y = fitsAbove ? Math.max(0, roomAbove - params.height - dp(8)) : 0;
        window.setAttributes(params);
        languageDialog = dialog;
        dialog.setOnDismissListener(d -> { if (languageDialog == dialog) languageDialog = null; });
        try {
            dialog.show();
            View selected = active;
            if (selected != null) scroll.post(() -> scroll.scrollTo(0,
                    Math.max(0, selected.getTop() - (scroll.getHeight() - selected.getHeight()) / 2)));
        } catch (WindowManager.BadTokenException expired) {
            languageDialog = null;
        }
    }

    private Kind toolIcon(String id) {
        return switch (id) {
            case "jarvis" -> Kind.WRITE;
            case "translate" -> Kind.TRANSLATE;
            case "clipboard" -> Kind.PASTE;
            case "settings" -> Kind.SETTINGS;
            case "undo" -> Kind.UNDO;
            case "smiley" -> Kind.EMOJI;
            case "theme_setting" -> Kind.THEME;
            case "textediting" -> Kind.EDIT;
            case "gif_search" -> Kind.GIF;
            case "sticker" -> Kind.STICKER;
            case "keyboard_resize", "floating_keyboard" -> Kind.RESIZE;
            case "language_switcher" -> Kind.GLOBE;
            case "one_handed" -> Kind.HAND;
            case "share" -> Kind.SHARE;
            case "ocr" -> Kind.SCAN;
            default -> Kind.SIGN;
        };
    }

    private void runTool(String id) {
        if (sensitive) return;
        switch (id) {
            case "settings" -> listener.onSettings();
            case "theme_setting" -> listener.onThemeSettings();
            case "smiley" -> toggleEmoji();
            case "one_handed" -> {
                resetTransientPanels();
                preferences.shared().edit().putString("one_handed", "off".equals(preferences.oneHanded()) ? "right" : "off").apply();
            }
            case "language_switcher" -> chooseLayout();
            case "textediting", "jarvis", "clipboard" -> {
                clearClipSelection();
                toolPanel = id;
                toolsVisible = true;
                emojiVisible = expanded = false;
                refreshTop();
                refreshBody();
            }
            default -> {
                resetTransientPanels();
                listener.onTool(id);
            }
        }
    }

    private void showTools() {
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(VERTICAL);
        panel.setPadding(dp(20), dp(14), dp(20), 0);
        body.addView(panel, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (sensitive) {
            LinearLayout line = row(panel);
            addKey(line, function("Settings", "Keyboard settings", listener::onSettings), 1);
            addKey(line, function("Languages", "Languages", this::chooseLayout), 1);
            return;
        }
        switch (toolPanel) {
            case "textediting" -> {
                actions(panel, "Select all", "↑", "Copy");
                actions(panel, "←", "Select", "→");
                actions(panel, "Cut", "↓", "Paste");
                actions(panel, "Home", "Undo", "Redo", "End");
                return;
            }
            case "jarvis" -> {
                panel.addView(text("Change selected text", 17, foregroundColor), new LayoutParams(-1, dp(42)));
                actions(panel, "UPPERCASE", "lowercase");
                actions(panel, "Title case", "Sentence case");
                actions(panel, "Trim spaces", "Undo");
                return;
            }
            case "clipboard" -> {
                showClipboard(panel);
                return;
            }
        }
        List<String> order = preferences.toolbarOrder();
        int pages = (order.size() - Toolbar.VISIBLE + 5) / 6;
        int index = Toolbar.VISIBLE + toolPage * 6;
        for (int r = 0; r < 3; r++) {
            LinearLayout line = row(panel);
            for (int col = 0; col < 2; col++, index++) {
                if (index >= order.size()) {
                    addKey(line, new View(getContext()), 1);
                    continue;
                }
                String id = order.get(index);
                String label = Toolbar.label(id);
                LinearLayout tile = new LinearLayout(getContext());
                tile.setGravity(Gravity.CENTER_VERTICAL);
                tile.setPadding(dp(17), 0, dp(20), 0);
                tile.setContentDescription(label);
                tile.setBackground(background(keyColor, 32));
                clickable(tile, () -> runTool(id));
                KeyboardIcon symbol = new KeyboardIcon(getContext(), toolIcon(id), foregroundColor);
                tile.addView(symbol, new LayoutParams(dp(34), dp(32)));
                TextView title = text(label, 14, foregroundColor);
                title.setPadding(dp(6), 0, 0, 0);
                title.setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP);
                title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                title.setSingleLine();
                title.setEllipsize(TextUtils.TruncateAt.END);
                tile.addView(title, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
                tile.addView(text("›", 24, foregroundColor), new LayoutParams(dp(21), LayoutParams.MATCH_PARENT));
                addKey(line, tile, 1);
            }
        }
        LinearLayout footer = row(panel, .93f);
        addKey(footer, new View(getContext()), 1);
        LinearLayout dots = new LinearLayout(getContext());
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < pages; i++) {
            final int page = i;
            TextView dot = text("●", 10, i == toolPage ? foregroundColor : mutedColor);
            dot.setAlpha(i == toolPage ? .85f : .4f);
            dot.setContentDescription("Tools page " + (i+1));
            clickable(dot, () -> { toolPage = page; refreshBody(); });
            dots.addView(dot, new LayoutParams(dp(17), LayoutParams.MATCH_PARENT));
        }
        addKey(footer, dots, 1);
        LinearLayout edit = new LinearLayout(getContext());
        edit.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView pencil = text("✎", 22, mutedColor);
        pencil.setContentDescription("Edit toolbar");
        GradientDrawable outline = new GradientDrawable();
        outline.setCornerRadius(dp(24));
        outline.setStroke(dp(1), mutedColor);
        pencil.setBackground(outline);
        clickable(pencil, () -> listener.onTool("toolbar"));
        edit.addView(pencil, new LayoutParams(dp(72), dp(32)));
        addKey(footer, edit, 1);
    }

    public void setClipboardAvailable(boolean allowed) {
        if (clipboardAvailable == allowed) return;
        clipboardAvailable = allowed;
        clearClipSelection();
        if (!allowed) quickClip = null;
        refreshClipboard();
    }

    public void setQuickClip(Clip clip) {
        quickClip = clip;
        refreshClipboard();
    }

    public void refreshClipboard() {
        handler.removeCallbacks(expireClipboard);
        long now = System.currentTimeMillis();
        if (quickClip != null) {
            long remaining = quickClip.time() + 90_000L - now;
            if (remaining <= 0 || !clipboardAvailable) quickClip = null;
            else handler.postDelayed(expireClipboard, remaining);
        }
        refreshTop();
        if (toolsVisible && "clipboard".equals(toolPanel)) refreshBody();
    }

    private void clearClipSelection() {
        selectedClips.clear();
        selectingClips = false;
    }

    private HorizontalScrollView clipScroll() {
        HorizontalScrollView scroll = new HorizontalScrollView(getContext());
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        return scroll;
    }

    private void fillClipScroll(HorizontalScrollView scroll, Clip clip, boolean quick) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(clip.image() ? Gravity.CENTER : Gravity.CENTER_VERTICAL | Gravity.START);
        if (quick) addClipButton(row, clip, null, true);
        for (ClipParts.Part part : clip.parts()) addClipButton(row, clip, part, quick);
        scroll.addView(row);
    }

    private void addClipButton(LinearLayout row, Clip clip, ClipParts.Part part, boolean quick) {
        String value = part == null ? clip.text() : part.text(clip.text());
        TextView button = text(clip.screenshot() ? "Screenshot" : clip.image() ? "Image" : value, 15, foregroundColor);
        button.setSingleLine();
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setMaxWidth(dp(part == null && !clip.parts().isEmpty() ? 148 : 220));
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setBackground(background(functionColor, 20));
        if (clip.image()) {
            button.setContentDescription(clip.screenshot() ? "Paste screenshot" : "Paste copied image");
            button.setCompoundDrawablePadding(dp(6));
            ClipboardImages.thumbnail(button, clip.id(), dp(32));
        } else {
            button.setContentDescription((part == null ? "Paste copied text" : "Paste " + part.kind()) + ": " + value);
        }
        clickable(button, () -> {
            if (!clipboardAvailable || sensitive) return;
            if (quick && (displayedQuickClip != clip || clip.time() <= System.currentTimeMillis() - 90_000)) return;
            if (!quick && (selectingClips || !toolsVisible || !"clipboard".equals(toolPanel))) return;
            if (clip.image()) listener.onPasteClip(clip.id());
            else listener.onPasteClipPart(clip, part);
            setQuickClip(null);
        });
        LayoutParams params = new LayoutParams(-2, dp(38));
        params.setMarginEnd(dp(4));
        row.addView(button, params);
    }

    private void showClipboard(LinearLayout panel) {
        clipboardActions.removeAllViews();
        panel.setPadding(dp(8), dp(2), dp(8), 0);
        if (!preferences.clipboardEnabled()) {
            clipButton(panel, "Enable clipboard", () ->
                    preferences.shared().edit().putBoolean("clipboard_enabled", true).apply());
            return;
        }
        if (!clipboardAvailable) {
            if (!sensitive) clipButton(panel, "Paste current", listener::onPaste);
            return;
        }
        long now = System.currentTimeMillis();
        List<Clip> items = clips.clips(now);
        selectedClips.removeIf(id -> items.stream().noneMatch(c -> c.id().equals(id)));
        boolean history = preferences.bool(ClipboardHistory.ENABLED, false);
        LinearLayout bar = new LinearLayout(getContext());
        if (!selectingClips) {
            Switch toggle = new Switch(getContext());
            toggle.setContentDescription("Clipboard history");
            toggle.setChecked(history);
            toggle.setSoundEffectsEnabled(false);
            toggle.setOnCheckedChangeListener((button, checked) -> {
                listener.onKeyPress(SILENT_CONTROL);
                if (!checked) clips.clear(false, System.currentTimeMillis());
                preferences.shared().edit().putBoolean(ClipboardHistory.ENABLED, checked).apply();
                refreshClipboard();
            });
            clipboardActions.addView(toggle, new LayoutParams(-2, dp(44)));
            if (!items.isEmpty()) {
                TextView select = text("Select", 14, accentColor);
                select.setPadding(dp(12), 0, dp(12), 0);
                clickable(select, () -> { selectingClips = true; refreshClipboard(); });
                clipboardActions.addView(select, new LayoutParams(-2, dp(44)));
            }
        }
        if (selectingClips) {
            clipButton(bar, "Done", () -> { clearClipSelection(); refreshClipboard(); });
            if (!selectedClips.isEmpty()) {
                if (items.stream().anyMatch(c -> !c.pinned() && selectedClips.contains(c.id())))
                    clipButton(bar, "Pin", () -> changeClips(true));
                if (items.stream().anyMatch(c -> c.pinned() && selectedClips.contains(c.id())))
                    clipButton(bar, "Unpin", () -> changeClips(false));
                if (selectedClips.size() == 1 && items.stream().anyMatch(c -> !c.image()
                        && selectedClips.contains(c.id()))) clipButton(bar, "Edit", () -> {
                    if (!clipboardAvailable || selectedClips.size() != 1) return;
                    String id = selectedClips.iterator().next();
                    clearClipSelection();
                    getContext().startActivity(new Intent(getContext(), EditClipActivity.class)
                            .putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                });
                clipButton(bar, "Delete", () -> changeClips(null));
            }
        } else if (!history || items.isEmpty()) {
            clipButton(bar, "Paste current", listener::onPaste);
            if (!history) clipButton(bar, "Pin current", () -> listener.onTool("Pin current clip"));
        }
        if (bar.getChildCount() > 0) panel.addView(bar, new LayoutParams(-1, dp(44)));
        ScrollView scroll = new ScrollView(getContext());
        LinearLayout list = new LinearLayout(getContext());
        list.setOrientation(VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LayoutParams(-1, 0, 1));
        if (items.isEmpty()) {
            list.addView(text(history ? "Copied text and images appear here for one hour." : "Turn on history to keep copied text and images for one hour.", 14, mutedColor));
        }
        long nextExpiry = Long.MAX_VALUE;
        int columns = availableWidth() >= dp(264) ? 2 : 1;
        for (boolean pinned : new boolean[]{false, true}) {
            LinearLayout clipRow = null;
            boolean heading = false;
            for (Clip item : items) {
                if (item.pinned() != pinned) continue;
                if (!pinned) nextExpiry = Math.min(nextExpiry, item.time() + ClipboardHistory.LIFETIME);
                if (!heading) {
                    TextView title = text(pinned ? "Pinned" : "Recent", 13, accentColor);
                    title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    list.addView(title, new LayoutParams(-1, dp(28)));
                    heading = true;
                }
                View card;
                boolean selected = selectedClips.contains(item.id());
                if (item.image()) {
                    ImageView image = new ImageView(getContext());
                    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    image.setContentDescription(item.screenshot() ? "Screenshot" : "Clipboard image");
                    image.setClipToOutline(true);
                    if (selected) {
                        GradientDrawable border = new GradientDrawable();
                        border.setColor(Color.TRANSPARENT);
                        border.setCornerRadius(dp(10));
                        border.setStroke(dp(3), accentColor);
                        image.setForeground(border);
                    }
                    ClipboardImages.thumbnail(image, item.id(), Math.min(availableWidth() / columns, dp(300)));
                    card = image;
                } else {
                    TextView label = text(item.text(), 16, selected ? accentForeground : foregroundColor);
                    label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    label.setPadding(dp(12), dp(6), dp(12), dp(6));
                    label.setMinHeight(dp(44));
                    label.setMaxLines(3);
                    label.setEllipsize(TextUtils.TruncateAt.END);
                    card = label;
                }
                card.setSelected(selected);
                card.setBackground(background(selected ? accentColor : keyColor, 10));
                clickable(card, () -> {
                    if (!clipboardAvailable) return;
                    if (selectingClips) {
                        if (!selectedClips.add(item.id())) selectedClips.remove(item.id());
                        refreshClipboard();
                    } else {
                        if (item.text().isEmpty()) listener.onPasteClip(item.id());
                        else listener.onPasteClipPart(item, null);
                        setQuickClip(null);
                    }
                });
                longClickable(card, view -> {
                    if (!clipboardAvailable) return false;
                    selectingClips = true;
                    selectedClips.add(item.id());
                    refreshClipboard();
                    return true;
                });
                if (clipRow == null || clipRow.getChildCount() == columns) {
                    clipRow = new LinearLayout(getContext());
                    clipRow.setWeightSum(columns);
                    list.addView(clipRow, new LayoutParams(-1, -2));
                }
                LinearLayout cell = new LinearLayout(getContext());
                cell.setOrientation(VERTICAL);
                LayoutParams cellSize = new LayoutParams(0, -2, 1);
                cellSize.setMargins(dp(2), 0, dp(2), dp(4));
                clipRow.addView(cell, cellSize);
                cell.addView(card, new LayoutParams(-1, item.image() ? dp(112) : -2));
                if (!selectingClips && !item.parts().isEmpty()) {
                    HorizontalScrollView detail = clipScroll();
                    fillClipScroll(detail, item, false);
                    cell.addView(detail, new LayoutParams(-1, dp(42)));
                }
            }
        }
        if (nextExpiry != Long.MAX_VALUE) handler.postDelayed(expireClipboard, Math.max(1, nextExpiry - now));
    }

    private void changeClips(Boolean pinned) {
        if (!clipboardAvailable) return;
        // With recording off, an unpinned clip has no place in recent history.
        if (Boolean.FALSE.equals(pinned) && !preferences.bool(ClipboardHistory.ENABLED, false)) pinned = null;
        clips.change(selectedClips, pinned, System.currentTimeMillis());
        if (quickClip != null && selectedClips.contains(quickClip.id())) quickClip = null;
        clearClipSelection();
        refreshClipboard();
    }

    private void clipButton(LinearLayout parent, String label, Runnable action) {
        TextView button = text(label, 14, accentColor);
        clickable(button, action);
        parent.addView(button, parent.getOrientation() == HORIZONTAL
                ? new LayoutParams(0, -1, 1) : new LayoutParams(-1, dp(44)));
    }

    private void actions(LinearLayout panel, String... titles) {
        LinearLayout line = row(panel);
        for (String title : titles) {
            TextView button = function(title, title, () -> listener.onTool(title));
            if ("Select".equals(title)) clickable(button, () -> {
                button.setSelected(!button.isSelected());
                button.setTextColor(button.isSelected() ? accentColor : foregroundColor);
                listener.onTool(title);
            });
            addKey(line, button, 1);
        }
    }

    private void showEmoji() {
        body.removeAllViews();
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(VERTICAL);
        LinearLayout tabs = new LinearLayout(getContext());
        for (int i = 0; i < Emoji.CATEGORIES.length; i++) {
            final int selected = i;
            TextView tab = text(Emoji.CATEGORIES[i], 18, i == emojiCategory ? foregroundColor : mutedColor);
            tab.setContentDescription(Emoji.LABELS[i]);
            if (i == emojiCategory) tab.setBackground(background(functionColor, 12));
            clickable(tab, () -> { emojiCategory = selected; showEmoji(); });
            tabs.addView(tab, new LayoutParams(0, dp(34), 1));
        }
        panel.addView(tabs);
        ListView grid = new ListView(getContext());
        grid.setDivider(null);
        String[] values = Emoji.VALUES[emojiCategory];
        int columns = Math.max(4, availableWidth() / dp(preferences.emojiSize() + 20));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return (values.length + columns - 1) / columns; }
            @Override public Object getItem(int index) { return values[index * columns]; }
            @Override public long getItemId(int index) { return index; }
            @Override public View getView(int index, View recycled, ViewGroup parent) {
                LinearLayout line = (LinearLayout) recycled;
                if (line == null) {
                    line = new LinearLayout(getContext());
                    for (int i = 0; i < columns; i++) {
                        TextView key = text("", preferences.emojiSize(), foregroundColor);
                        clickable(key, AudioManager.FX_KEYPRESS_STANDARD, () -> listener.onText(key.getText().toString()));
                        longClickable(key, v -> {
                            String variants = Emoji.variants(key.getText().toString());
                            if (variants.isEmpty()) return false;
                            showAlternates(key, variants, false);
                            return true;
                        });
                        line.addView(key, new LayoutParams(0, dp(preferences.emojiSize()+24), 1));
                    }
                }
                for (int i = 0; i < columns; i++) {
                    int pos = index * columns + i;
                    TextView key = (TextView) line.getChildAt(i);
                    key.setVisibility(pos >= values.length ? INVISIBLE : VISIBLE);
                    if (pos < values.length) key.setText(values[pos]);
                }
                return line;
            }
        });
        panel.addView(grid, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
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

    private TextView letter(char value, String shortcut) {
        String base = String.valueOf(value);
        KeyTextView key = keyText(shiftState == 0 ? base : KeyRows.shift(layout, base), 23, false);
        key.setTag(base);
        letterKeys.add(key);
        clickable(key, AudioManager.FX_KEYPRESS_STANDARD, () -> listener.onText(key.getText().toString()));
        String alternates = KeyRows.alternates(layout, value);
        if (!shortcut.isEmpty() && preferences.symbolHints()) {
            key.setCornerHint(shortcut, mutedColor);
            alternates = shortcut + (alternates.isEmpty() ? "" : " " + alternates);
        } else if (!alternates.isEmpty()) {
            key.setCornerHint(alternates.split(" ")[0], mutedColor);
        }
        key.setKeyLabel(key.getText());
        touchCharacter(key, alternates, true);
        return key;
    }

    private KeyTextView insertionKey(String label, String value) {
        KeyTextView key = keyText(label, 23, false);
        key.setContentDescription(value);
        clickable(key, AudioManager.FX_KEYPRESS_STANDARD, () -> insertText(value));
        return key;
    }

    private KeyTextView insertion(String label, String value, String alternates) {
        KeyTextView key = insertionKey(label, value);
        touchCharacter(key, alternates, false);
        return key;
    }

    private KeyTextView emojiComma(String comma) {
        KeyTextView key = insertionKey(comma, comma);
        key.setCornerHint("☺︎", foregroundColor);
        key.setPadding(0, dp(13), 0, 0);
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
        key.setBackground(keyBackground(functionColor, 32));
        key.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
            clickable(label, AudioManager.FX_KEYPRESS_RETURN, listener::onEnter);
            key = label;
        }
        key.setBackground(keyBackground(accentColor, 32));
        bindTouch(key, null, AudioManager.FX_KEYPRESS_RETURN, false);
        return key;
    }

    @SuppressLint("ClickableViewAccessibility") // finishTap delegates to View.performClick.
    private View space() {
        KeyTextView space = keyText(spaceLabel(), 14, true);
        spaceKey = space;
        space.setContentDescription("Space. Swipe left or right to move the cursor. Hold to switch keyboard.");
        space.setTypeface(Typeface.DEFAULT);
        space.setBackground(keyBackground(borders ? keyColor : functionColor, 7));
        clickable(space, AudioManager.FX_KEYPRESS_SPACEBAR, listener::onSpace);
        longClickable(space, v -> { chooseLayout(); return true; });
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
                        if (preferences.spaceSwipe() && !dragging && Math.abs(event.getX() - initialX) >= dp(9)) {
                            dragging = true;
                            cancelTap(view);
                        }
                        if (dragging) {
                            int delta = (int) ((event.getX() - lastX) / dp(9));
                            if (delta != 0) {
                                listener.onCursorMove(delta);
                                listener.onSelectionStep();
                                lastX += delta * dp(9);
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!held && !dragging && pendingTap == view) listener.onKeyRelease();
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
        return rawMode ? "ABC" : Layouts.label(layout);
    }

    private View globe() {
        KeyboardIcon globe = iconKey(Kind.GLOBE, "Switch keyboard. Hold to choose a keyboard", () -> {
            List<String> enabled = preferences.enabledLayouts();
            if (enabled.size() == 1) listener.onPreviousIme();
            else listener.onLayout(enabled.get((enabled.indexOf(layout) + 1) % enabled.size()));
        });
        globe.setBackground(keyBackground(keyColor, 6));
        touch(globe, this::chooseLayout);
        return globe;
    }

    private View backspace() {
        KeyboardIcon delete = iconKey(Kind.BACKSPACE, "Delete", listener::onBackspace);
        delete.setOnTouchListener(new OnTouchListener() {
            boolean pressed;
            int repeats, words;
            float startX;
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
                        finishPreviousTap();
                        pressed = true;
                        repeats = words = 0;
                        startX = event.getX();
                        view.setPressed(true);
                        view.performClick();
                        schedule(repeat, holdDelay);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!sensitive && preferences.swipeDelete()) {
                            int next = Math.max(0, (int) ((startX - event.getX()) / dp(30)));
                            if (next != words) listener.onSelectionStep();
                            words = next;
                            view.setContentDescription(words > 0 ? "Delete " + words + " words" : "Delete");
                        }
                        if (!inside(view, event, 0)) {
                            pressed = false;
                            view.setPressed(false);
                            cancel(repeat);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (pressed && event.getActionMasked() == MotionEvent.ACTION_UP) listener.onKeyRelease();
                        if (words > 0 && event.getActionMasked() == MotionEvent.ACTION_UP) listener.onDeleteWords(words);
                        view.setContentDescription("Delete");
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

    private final android.graphics.Path trailPath = new android.graphics.Path();
    private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final StringBuilder trail = new StringBuilder();
    private final Rect hit = new Rect();
    private View glideAnchor;

    private void trace(View anchor, float x, float y) {
        hit.set(0, 0, anchor.getWidth(), anchor.getHeight());
        offsetDescendantRectToMyCoords(anchor, hit);
        float px = x + hit.left;
        float py = y + hit.top;
        if (trail.length() == 0) trailPath.moveTo(px, py);
        else trailPath.lineTo(px, py);
        for (KeyTextView key : letterKeys) {
            hit.set(0, 0, key.getWidth(), key.getHeight());
            offsetDescendantRectToMyCoords(key, hit);
            if (!hit.contains((int) px, (int) py)) continue;
            char c = key.getText().charAt(0);
            if (shiftState == 1 && trail.length() > 0) c = Character.toLowerCase(c);
            if (trail.length() == 0 || trail.charAt(trail.length()-1) != c) trail.append(c);
            break;
        }
        invalidate();
    }

    private void endGlide(boolean accept) {
        if (glideAnchor == null) return;
        glideAnchor = null;
        trailPath.reset();
        if (accept && trail.length() > 1) listener.onGlide(trail.toString());
        trail.setLength(0);
        invalidate();
    }

    private void touch(View view, Runnable longPress) {
        bindTouch(view, longPress, SILENT_CONTROL, false);
    }

    private void touchCharacter(TextView key, String alternates, boolean letter) {
        bindTouch(key, alternates.isEmpty() ? null
                : () -> showAlternates(key, alternates, letter && shiftState != 0), AudioManager.FX_KEYPRESS_STANDARD, true);
    }

    // Android splits touches between child views. Roll the first tap into the
    // editor when the next thumb lands, even if the fingers lift in reverse order.
    private void pressKey(View key, Runnable hold, int sound) {
        listener.onKeyPress(sound);
        finishPreviousTap();
        pendingTap = key;
        allowRollover = sound != SILENT_CONTROL;
        pendingHold = hold;
        key.setPressed(true);
        if (hold != null) schedule(hold, holdDelay);
    }

    private void finishPreviousTap() {
        if (allowRollover) finishTap();
        else if (pendingTap != null) cancelTap(pendingTap);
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
            longClickable(view, v -> { longPress.run(); return true; });
        }
        view.setOnTouchListener(new OnTouchListener() {
            int pointer;
            float downX, downY;
            String flick;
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
                        downY = event.getY(index);
                        flick = null;
                        pressKey(target, longPress == null ? null : hold, sound);
                        if (character) showKeyPreview((TextView) target);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        index = event.findPointerIndex(pointer);
                        if (index < 0) return true;
                        if (alternateAnchor == target) updateAlternate(event, downX, index);
                        else if (target == glideAnchor) trace(target, event.getX(index), event.getY(index));
                        else if (pendingTap == target) {
                            float dx = event.getX(index) - downX, dy = event.getY(index) - downY;
                            if (target.getTag() instanceof String && preferences.flickSymbols()
                                    && dy > dp(preferences.flickDistance()) && Math.abs(dx) < dp(12)
                                    && ((KeyTextView) target).cornerHint != null) {
                                flick = ((KeyTextView) target).cornerHint;
                                listener.onSelectionStep();
                                cancelTap(target);
                            } else if (!inside(target, event, index)) {
                                cancelTap(target);
                                if (target.getTag() instanceof String && !sensitive && !rawMode
                                        && (KeyRows.autoCaps(layout) || layout.equals("iw-IL"))
                                        && preferences.glideTyping()) {
                                    glideAnchor = target;
                                    trace(target, downX, downY);
                                    trace(target, event.getX(index), event.getY(index));
                                }
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP:
                        if (event.getPointerId(index) != pointer) return true;
                        if (pendingTap == target) listener.onKeyRelease();
                        if (target == glideAnchor) {
                            trace(target, event.getX(index), event.getY(index));
                            endGlide(event.getY(index) > -getHeight() && trail.length() <= 128);
                        } else if (flick != null) {
                            completingPress = true;
                            try { insertText(flick); }
                            finally { completingPress = false; }
                            flick = null;
                        } else if (alternateAnchor == target) {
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
                        if (target == glideAnchor) endGlide(false);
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
        if (glideAnchor != null) {
            trailPaint.setColor(accentColor);
            trailPaint.setAlpha(160);
            trailPaint.setStrokeCap(Paint.Cap.ROUND);
            trailPaint.setStrokeJoin(Paint.Join.ROUND);
            trailPaint.setStyle(Paint.Style.STROKE);
            trailPaint.setStrokeWidth(dp(6));
            canvas.drawPath(trailPath, trailPaint);
        }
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
            clickable(option, AudioManager.FX_KEYPRESS_STANDARD, () -> { closePopup(); insertText(insertion); });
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
            listener.onSelectionStep();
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

    private void closePopup() {
        if (languageDialog != null) {
            languageDialog.dismiss();
            languageDialog = null;
        }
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
        endGlide(false);
        if (pendingTap != null) cancelTap(pendingTap);
        for (Runnable action : pendingTouchCallbacks) handler.removeCallbacks(action);
        pendingTouchCallbacks.clear();
        hideKeyPreview(null);
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacks(expireClipboard);
        cancelTouches();
        closePopup();
        super.onDetachedFromWindow();
    }

    private int extraRowCount() {
        if (sensitive || inputKind != 0) return 0;
        return preferences.toolRows().size() + (preferences.toolSymbols().isEmpty() ? 0 : 1);
    }

    private int bodyHeight() {
        boolean extraRow = inputKind == 0 && numberRow();
        boolean tall = inputKind == 0 && !sensitive && (layout.equals("mul-chart") || layout.equals("te-IN"));
        int rows = (tall ? 6 : extraRow ? 5 : 4) + extraRowCount();
        return dp((keyHeight - 3) * rows + 2);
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
        size = Math.max(10, Math.round(size * preferences.fontScale()));
        KeyTextView key = text(label, size, foregroundColor);
        key.setGravity(Gravity.CENTER);
        key.setTypeface(Typeface.create(preferences.fontFamily(), Typeface.NORMAL));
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
        clickable(view, SILENT_CONTROL, action);
    }

    private void clickable(View view, int sound, Runnable action) {
        view.setClickable(true);
        view.setFocusable(true);
        view.setSoundEffectsEnabled(false);
        view.setOnClickListener(v -> {
            if (completingPress) {
                action.run();
                return;
            }
            // Native lists deliver clicks after scroll arbitration. Accessibility also enters here.
            listener.onKeyPress(sound);
            completingPress = true;
            try { action.run(); }
            finally { completingPress = false; }
        });
        view.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
    }

    private void longClickable(View view, View.OnLongClickListener action) {
        // Route the hold through the keyboard preference, including when vibration is off.
        view.setHapticFeedbackEnabled(false);
        view.setOnLongClickListener(v -> {
            boolean previous = completingPress;
            completingPress = true;
            try {
                boolean handled = action.onLongClick(v);
                if (handled) listener.onKeyHold();
                return handled;
            } finally {
                completingPress = previous;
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
        int sound = switch (icon) {
            case SHIFT -> AudioManager.FX_KEYPRESS_STANDARD;
            case BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE;
            case ENTER, SEARCH, SEND, DONE -> AudioManager.FX_KEYPRESS_RETURN;
            default -> SILENT_CONTROL;
        };
        clickable(key, sound, action);
        bindTouch(key, null, sound, false);
        return key;
    }

    private KeyboardIcon iconKey(Kind icon, String description, Runnable action) {
        KeyboardIcon key = icon(icon, description, action);
        key.setBackground(keyBackground(functionColor, 6));
        return key;
    }

    // Pressed keys change color immediately, without a ripple animating after release.
    private GradientDrawable keyBackground(int color, int radius) {
        int ink = dark ? Color.WHITE : 0xff242436;
        int pressed = Color.rgb((4 * Color.red(color) + Color.red(ink)) / 5,
                (4 * Color.green(color) + Color.green(ink)) / 5,
                (4 * Color.blue(color) + Color.blue(ink)) / 5);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(radius == 6 ? preferences.toolRadius() : radius));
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
            hintPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
                if ("☺︎".equals(cornerHint)) {
                    hintPaint.setTextAlign(Paint.Align.CENTER);
                    hintPaint.setTextSize(14 * density);
                    canvas.drawText(cornerHint, getWidth() / 2f, 18 * density, hintPaint);
                    return;
                }
                canvas.drawText(cornerHint, getWidth() - 5 * density,
                        5 * density - hintPaint.ascent(), hintPaint);
            }
        }

        @Override public boolean performClick() { return super.performClick(); }
    }

}
