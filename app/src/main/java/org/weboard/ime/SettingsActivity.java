package org.weboard.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.weboard.core.Candidate;
import org.weboard.core.CandidateEngine;
import org.weboard.core.DictionaryParser;
import org.weboard.core.Entry;
import org.weboard.ime.KeyboardSettings.Section;
import org.weboard.ime.data.DictionaryDocuments;
import org.weboard.ime.data.DictionaryRepository;
import org.weboard.ime.data.ImePreferences;
import org.weboard.ime.ui.FontHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The keyboard's launcher, setup, dictionary editor, and local preferences. */
public final class SettingsActivity extends Activity {
    static final String OPEN_SETTINGS = "org.weboard.ime.OPEN_SETTINGS";
    static final String OPEN_THEME = "org.weboard.ime.OPEN_THEME";
    static final String OPEN_LANGUAGES = "org.weboard.ime.OPEN_LANGUAGES";
    static final String OPEN_RESIZE = "org.weboard.ime.OPEN_RESIZE";
    static final String OPEN_TOOLBAR = "org.weboard.ime.OPEN_TOOLBAR";
    private static final int IMPORT_DOCUMENT = 40;
    private static final int EXPORT_DOCUMENT = 41;
    static final int IMPORT_SETTINGS = 42;
    static final int EXPORT_SETTINGS = 43;
    private static final int EXPORT_RECORDING = 44;
    private String pendingRecording;
    private static final int PAGE_SIZE = 80;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private DictionaryRepository repository;
    private ImePreferences preferences;
    private LinearLayout root;
    private TextView settingsTitle;
    private OnBackInvokedCallback settingsBack;
    private FrameLayout pageHost;
    private TextView progress;
    private TextView listCount;
    private View dictionaryActions;
    private boolean keyboardVisible;
    private EntryAdapter entryAdapter;
    private List<Entry> filtered = Collections.emptyList();
    private int visibleCount;
    private long filterRequest;
    private Section settingsSection;
    private String query = "";
    private String trialDraft = "";
    private EditText trialEditor;
    private TextView trialStatus;
    private TextView trialDirections;
    private View enableSuggestions;
    private Uri pendingImport;
    private boolean openingDictionary;
    private boolean destroyed;
    private boolean dark;
    private SettingsViews views;
    private KeyboardImport keyboardImport;

    @Override public void onCreate(Bundle state) {
        preferences = new ImePreferences(this);
        dark = preferences.usesDarkTheme(getResources().getConfiguration());
        setTheme(dark ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(state);
        if (state != null) {
            String section = state.getString("settings_section");
            if (section != null) settingsSection = Section.valueOf(section);
            pendingRecording = state.getString("export_recording");
            query = state.getString("query", "");
            trialDraft = state.getString("trial_draft", "");
            String uri = state.getString("pending_import");
            if (uri != null) pendingImport = Uri.parse(uri);
        } else {
            settingsSection = requestedSection(getIntent());
            if (settingsSection == null && !getIntent().getBooleanExtra(OPEN_SETTINGS, false)
                    && !preferences.bool(KeyboardImport.OFFERED, false)) settingsSection = Section.IMPORT;
        }
        views = new SettingsViews(this, dark);
        keyboardImport = new KeyboardImport(this, views, preferences, this::renderPage,
                () -> showSettingsSection(null), state == null ? null : state.getBundle("keyboard_import"));
        buildShell();
        renderPage();
    }

    private static Section requestedSection(Intent intent) {
        if (intent.getBooleanExtra(OPEN_THEME, false)) return Section.THEME;
        if (intent.getBooleanExtra(OPEN_LANGUAGES, false)) return Section.LANGUAGES;
        if (intent.getBooleanExtra(OPEN_RESIZE, false)) return Section.RESIZE;
        if (intent.getBooleanExtra(OPEN_TOOLBAR, false)) return Section.TOOLBAR;
        return null;
    }

    @Override protected void onResume() {
        super.onResume();
        if (preferences.bool(ScreenshotClipboard.ENABLED, false) && !ScreenshotClipboard.granted(this))
            ScreenshotClipboard.setEnabled(this, false);
        if (settingsSection == null || settingsSection == Section.CLIPBOARD) renderPage();
        if (trialEditor != null) {
            updateTrialStatus();
            if (trialEditor.hasFocus()) trialEditor.post(() -> {
                if (trialEditor != null && trialEditor.hasFocus()) showKeyboard(trialEditor);
            });
        }
    }

    private static final int PHOTO_PERMISSION = 4317;

    void setSaveScreenshots(boolean enabled) {
        if (enabled && !ScreenshotClipboard.granted(this)) {
            requestPermissions(ScreenshotClipboard.permissions(), PHOTO_PERMISSION);
        } else {
            ScreenshotClipboard.setEnabled(this, enabled);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PHOTO_PERMISSION) return;
        boolean granted = ScreenshotClipboard.granted(this);
        ScreenshotClipboard.setEnabled(this, granted);
        if (settingsSection == Section.CLIPBOARD) renderPage();
        if (!granted && !isFinishing()) {
            new android.app.AlertDialog.Builder(this).setMessage("Allow access to all photos to save new screenshots automatically.")
                    .setPositiveButton("Photo permissions", (d, w) -> startActivity(new Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Keep off", null).show();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // The keyboard can open its gear over its own test editor. Keep that editor
        // in the back stack so Android preserves the selection and scroll position.
        if (trialEditor != null && intent.getBooleanExtra(OPEN_SETTINGS, false)) {
            Intent settings = new Intent(this, SettingsActivity.class);
            for (String key : new String[]{OPEN_THEME, OPEN_LANGUAGES, OPEN_RESIZE, OPEN_TOOLBAR})
                settings.putExtra(key, intent.getBooleanExtra(key, false));
            startActivity(settings);
            return;
        }
        setIntent(intent);
        showSettingsSection(requestedSection(intent));
    }

    @Override public void onSaveInstanceState(Bundle state) {
        if (settingsSection != null) state.putString("settings_section", settingsSection.name());
        if (settingsSection == Section.IMPORT) state.putBundle("keyboard_import", keyboardImport.save());
        state.putString("query", query);
        state.putString("trial_draft", trialDraft);
        state.putString("export_recording", pendingRecording);
        if (pendingImport != null) state.putString("pending_import", pendingImport.toString());
        super.onSaveInstanceState(state);
    }

    @Override public void onDestroy() {
        destroyed = true;
        clearSettingsBack();
        worker.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (settingsSection != null) navigateUp();
        else super.onBackPressed();
    }

    private void navigateUp() {
        if (settingsSection == null) finish();
        else if (settingsSection == Section.IMPORT) keyboardImport.back();
        else showSettingsSection(settingsSection.parent());
    }

    private void buildShell() {
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        getWindow().setStatusBarColor(views.background);
        getWindow().setNavigationBarColor(Build.VERSION.SDK_INT < 27 && !dark ? 0xff2a2a2c : views.background);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (!dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 27) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
        root = views.column();
        root.setBackgroundColor(views.background);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets system = insets.getInsets(WindowInsets.Type.systemBars());
                android.graphics.Insets keyboard = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(system.left, system.top, system.right, Math.max(system.bottom, keyboard.bottom));
                keyboardVisible = insets.isVisible(WindowInsets.Type.ime());
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                keyboardVisible = insets.getSystemWindowInsetBottom() > views.dp(120);
            }
            updateDictionaryHeader();
            return insets;
        });
        LinearLayout settingsBar = views.row();
        settingsBar.setGravity(Gravity.CENTER_VERTICAL);
        settingsBar.setPaddingRelative(views.dp(12), views.dp(4), views.dp(16), views.dp(4));
        View back = views.icon(SettingsIcon.Kind.BACK, views.ink);
        back.setContentDescription("Back");
        back.setFocusable(true);
        back.setOnClickListener(view -> navigateUp());
        settingsBar.addView(back, new LinearLayout.LayoutParams(views.dp(48), views.dp(48)));
        settingsTitle = views.text("", 22, views.ink);
        settingsTitle.setPaddingRelative(views.dp(24), 0, 0, 0);
        settingsBar.addView(settingsTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(settingsBar);
        progress = views.text("", 12, views.accent);
        progress.setPadding(views.dp(24), 0, views.dp(24), views.dp(6));
        progress.setVisibility(View.GONE);
        root.addView(progress);
        pageHost = new FrameLayout(this);
        root.addView(pageHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        root.requestApplyInsets();
    }

    private void renderNavigation() {
        settingsTitle.setText(settingsSection == null
                ? getString(R.string.settings_title, getString(R.string.keyboard_name)) : settingsSection.title);
        if (settingsSection == null) clearSettingsBack();
        else if (Build.VERSION.SDK_INT >= 33 && settingsBack == null) {
            settingsBack = this::navigateUp;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, settingsBack);
        }
    }

    private void clearSettingsBack() {
        if (Build.VERSION.SDK_INT >= 33 && settingsBack != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(settingsBack);
            settingsBack = null;
        }
    }

    private void showSettingsSection(Section section) {
        View focused = getCurrentFocus();
        if (focused != null) ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(focused.getWindowToken(), 0);
        settingsSection = section;
        renderPage();
    }

    private boolean needsDictionary() {
        return settingsSection == Section.DICTIONARY || settingsSection == Section.FORMAT
                || settingsSection == Section.TRIAL || settingsSection == Section.RANKING;
    }

    private void refreshPage() {
        int scrollY = pageHost.getChildAt(0).getScrollY();
        renderPage();
        View page = pageHost.getChildAt(0);
        if (page != null) page.post(() -> page.scrollTo(0, scrollY));
    }

    private void renderPage() {
        if (destroyed) return;
        renderNavigation();
        pageHost.removeAllViews();
        entryAdapter = null;
        trialEditor = null;
        trialStatus = null;
        trialDirections = null;
        enableSuggestions = null;
        listCount = null;
        dictionaryActions = null;
        if (repository == null && needsDictionary()) {
            if (openingDictionary) return;
            openingDictionary = true;
            runTask("Opening your dictionary…", () -> DictionaryRepository.get(this), value -> {
                openingDictionary = false;
                repository = value;
                if (needsDictionary()) renderPage();
                if (repository.loadError() != null) showError("Dictionary could not be loaded", repository.loadError());
                if (pendingImport != null) readImport(pendingImport);
            });
        } else if (settingsSection == Section.DICTIONARY) dictionaryPage();
        else if (settingsSection == Section.IMPORT) keyboardImport.populate(scrollPage());
        else if (settingsSection == Section.TRIAL) tryPage();
        else if (settingsSection == Section.FORMAT) formatPage();
        else {
            KeyboardSettings settings = new KeyboardSettings(this, views, preferences, this::showSettingsSection,
                    this::refreshPage, () -> {
                        repository.clearUsage();
                        toast("Learned ranking cleared");
                    });
            LinearLayout content = scrollPage();
            if (settingsSection == null) settings.showIndex(content, isEnabled());
            else settings.populate(content, settingsSection);
        }
    }

    private void dictionaryPage() {
        LinearLayout layout = views.column();
        layout.setFocusableInTouchMode(true);
        layout.setPadding(views.dp(18), views.dp(6), views.dp(18), 0);
        LinearLayout actions = views.row();
        dictionaryActions = actions;
        actions.addView(views.button("Import", this::chooseImport), views.weightedButton());
        actions.addView(views.button("Export", this::chooseExport), views.weightedButton());
        actions.addView(views.button("+ Entry", () -> editEntry(null)), views.weightedButton());
        layout.addView(actions);
        EditText search = views.editText("Search triggers, symbols, or notes");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setText(query);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, views.dp(52));
        searchParams.setMargins(0, views.dp(10), 0, views.dp(8));
        layout.addView(search, searchParams);
        listCount = views.text("", 12, views.muted);
        listCount.setPadding(views.dp(4), 0, 0, views.dp(6));
        layout.addView(listCount);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, views.dp(16));
        entryAdapter = new EntryAdapter();
        list.setAdapter(entryAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < visibleCount && position < filtered.size()) editEntry(filtered.get(position));
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) { }
            @Override public void onScroll(AbsListView view, int first, int count, int total) {
                if (count > 0 && first + count >= total - 8 && visibleCount < filtered.size()) {
                    visibleCount = Math.min(filtered.size(), visibleCount + PAGE_SIZE);
                    if (entryAdapter != null) entryAdapter.notifyDataSetChanged();
                    refreshListCount();
                }
            }
        });
        layout.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        pageHost.addView(layout, matchFrame());
        layout.requestFocus();
        updateDictionaryHeader();
        search.addTextChangedListener(watcher(() -> { query = search.getText().toString(); filterEntries(); }));
        filterEntries();
    }

    private void filterEntries() {
        if (repository == null) return;
        final long request = ++filterRequest;
        final String needle = query.toLowerCase(Locale.ROOT);
        final List<Entry> source = repository.snapshot();
        worker.execute(() -> {
            List<Entry> matches = new ArrayList<>();
            for (Entry entry : source) {
                if (needle.isEmpty() || entry.trigger.toLowerCase(Locale.ROOT).contains(needle)
                        || entry.output.toLowerCase(Locale.ROOT).contains(needle)
                        || entry.comment.toLowerCase(Locale.ROOT).contains(needle)) matches.add(entry);
            }
            runOnUiThread(() -> {
                if (destroyed || request != filterRequest || entryAdapter == null) return;
                filtered = matches;
                visibleCount = Math.min(PAGE_SIZE, matches.size());
                entryAdapter.notifyDataSetChanged();
                refreshListCount();
            });
        });
    }

    private String dictionarySummary() {
        int count = repository.snapshot().size();
        return String.format(Locale.getDefault(), "%,d mappings · stored on this device", count);
    }

    private void refreshListCount() {
        if (listCount == null) return;
        if (filtered.isEmpty()) listCount.setText(query.isEmpty() ? "Add an entry or import a text file to get started." : "No entries match your search.");
        else listCount.setText(String.format(Locale.getDefault(), "%,d mappings%s · tap to edit", filtered.size(),
                visibleCount < filtered.size() ? " · scroll for more" : ""));
    }

    private void updateDictionaryHeader() {
        if (dictionaryActions != null) dictionaryActions.setVisibility(keyboardVisible ? View.GONE : View.VISIBLE);
    }

    private final class EntryAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleCount; }
        @Override public Entry getItem(int position) { return filtered.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout holder;
            if (recycled instanceof LinearLayout) holder = (LinearLayout) recycled;
            else {
                holder = views.column();
                holder.setPadding(views.dp(16), views.dp(12), views.dp(16), views.dp(12));
                holder.setBackground(views.shape(views.surface, 16));
                LinearLayout line = views.row();
                line.setGravity(Gravity.CENTER_VERTICAL);
                TextView trigger = views.text("", 15, views.ink);
                trigger.setTypeface(Typeface.MONOSPACE);
                line.addView(trigger, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                TextView output = views.text("", 27, views.accent);
                output.setGravity(Gravity.END);
                output.setMaxLines(2);
                line.addView(output, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f));
                holder.addView(line);
                TextView note = views.text("", 12, views.muted);
                note.setMaxLines(2);
                note.setPadding(0, views.dp(4), 0, 0);
                holder.addView(note);
            }
            Entry entry = getItem(position);
            LinearLayout line = (LinearLayout) holder.getChildAt(0);
            ((TextView) line.getChildAt(0)).setText(preview(entry.trigger, 100));
            FontHelper.apply((TextView) line.getChildAt(1), preview(entry.output, 160));
            TextView note = (TextView) holder.getChildAt(1);
            FontHelper.apply(note, preview(entry.comment, 200));
            note.setVisibility(entry.comment.isEmpty() ? View.GONE : View.VISIBLE);
            holder.setContentDescription(preview(entry.trigger, 100) + ", " + preview(entry.output, 160)
                    + (entry.comment.isEmpty() ? "" : ", " + preview(entry.comment, 200)));
            return holder;
        }
    }

    private void editEntry(Entry original) {
        LinearLayout fields = views.column();
        fields.setPadding(views.dp(22), views.dp(12), views.dp(22), views.dp(4));
        EditText trigger = views.editText("Keyword · e.g. ox head");
        trigger.setSingleLine(true);
        trigger.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText output = views.editText("Output · characters or a phrase");
        output.setSingleLine(true);
        output.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText comment = views.editText("Note · optional");
        comment.setSingleLine(true);
        fields.addView(trigger, views.fieldParams());
        fields.addView(output, views.fieldParams());
        fields.addView(comment, views.fieldParams());
        if (original != null) {
            trigger.setText(original.trigger); output.setText(original.output); comment.setText(original.comment);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(original == null ? "Add dictionary entry" : "Edit dictionary entry")
                .setView(fields).setNegativeButton("Cancel", null).setPositiveButton("Save", null);
        if (original != null) builder.setNeutralButton("Delete", (dialog, which) -> confirmDelete(original));
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String key = trigger.getText().toString().trim();
            String value = output.getText().toString().trim();
            String note = comment.getText().toString().trim();
            if (key.isEmpty()) { trigger.setError("Add a keyword or phrase."); return; }
            if (value.isEmpty()) { output.setError("Add at least one character."); return; }
            Entry replacement;
            try {
                replacement = new Entry(key, value, note);
                var checked = DictionaryParser.parse(DictionaryParser.export(Collections.singletonList(replacement)));
                if (checked.hasErrors() || checked.entries.size() != 1) { trigger.setError("The trigger or output contains an unsupported control character."); return; }
                replacement = checked.entries.get(0);
            } catch (IllegalArgumentException exception) { trigger.setError(exception.getMessage()); return; }
            final Entry saved = replacement;
            dialog.dismiss();
            runTask("Saving entry…", () -> { repository.upsert(original, saved); return true; }, done -> {
                refreshDictionary(); toast("Entry saved");
            });
        }));
        dialog.show();
    }

    private void confirmDelete(Entry entry) {
        new AlertDialog.Builder(this).setTitle("Delete this mapping?")
                .setMessage(entry.trigger + " → " + entry.output)
                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) ->
                        runTask("Deleting entry…", () -> { repository.remove(entry); return true; }, done -> {
                            refreshDictionary(); toast("Entry deleted");
                        })).show();
    }

    private void refreshDictionary() {
        if (entryAdapter != null) filterEntries();
    }

    private void chooseImport() {
        try { startActivityForResult(DictionaryDocuments.open(), IMPORT_DOCUMENT); }
        catch (ActivityNotFoundException exception) { showError("File picker unavailable", "Install or enable your device's Documents app to choose a text file."); }
    }

    private void chooseExport() {
        try { startActivityForResult(DictionaryDocuments.create(), EXPORT_DOCUMENT); }
        catch (ActivityNotFoundException exception) { showError("File picker unavailable", "Install or enable your device's Documents app to save a text file."); }
    }

    void exportRecording(String key) {
        pendingRecording = key;
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("audio/wav")
                    .putExtra(Intent.EXTRA_TITLE, "dictation.wav"), EXPORT_RECORDING);
        } catch (ActivityNotFoundException missing) {
            pendingRecording = null;
            toast("Enable the Android file picker to export audio.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == EXPORT_RECORDING && pendingRecording != null) {
            java.io.File file = new DictationDrafts(this).audio(pendingRecording);
            pendingRecording = null;
            runTask("Saving audio…", () -> {
                DictationRecording.repair(file);
                try (var out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new java.io.IOException("Cannot open destination");
                    java.nio.file.Files.copy(file.toPath(), out);
                }
                return true;
            }, done -> toast("Recording exported"));
        } else if (request == IMPORT_SETTINGS) {
            runTask("Reading keyboard settings…", () -> {
                try (var input = getContentResolver().openInputStream(uri)) {
                    return KeyboardProfile.read(input);
                }
            }, profile -> {
                if (settingsSection == Section.IMPORT) keyboardImport.review(profile);
            });
        } else if (request == EXPORT_SETTINGS) {
            runTask("Exporting keyboard settings…", () -> {
                DictionaryDocuments.write(getContentResolver(), uri, KeyboardProfile.export(preferences));
                return true;
            }, done -> toast("Keyboard settings exported"));
        } else if (request == IMPORT_DOCUMENT) {
            try {
                if ((data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            }
            catch (SecurityException ignored) { /* A temporary read grant is enough for this import. */ }
            pendingImport = uri;
            readImport(uri);
        } else if (request == EXPORT_DOCUMENT) {
            runTask("Exporting dictionary…", () -> {
                DictionaryDocuments.write(getContentResolver(), uri, DictionaryRepository.get(this).text());
                return true;
            }, done -> toast("Dictionary exported"));
        }
    }

    private void readImport(Uri uri) {
        runTask("Checking the text file…", () -> DictionaryDocuments.read(getContentResolver(), uri), parsed -> {
            if (parsed.hasErrors()) {
                StringBuilder errors = new StringBuilder("Fix these lines, then import the file again.\n\n");
                for (int i = 0; i < Math.min(12, parsed.diagnostics.size()); i++) {
                    var diagnostic = parsed.diagnostics.get(i);
                    errors.append("Line ").append(diagnostic.lineNumber).append(": ").append(diagnostic.message).append('\n');
                }
                if (parsed.diagnostics.size() > 12) errors.append("… and ").append(parsed.diagnostics.size() - 12).append(" more.");
                pendingImport = null;
                showError("Import needs corrections", errors.toString());
                return;
            }
            StringBuilder preview = new StringBuilder(parsed.entries.isEmpty()
                    ? "This file has no mappings. Replace will clear the dictionary.\n"
                    : String.format(Locale.getDefault(), "%,d unique mappings found.\n\n", parsed.entries.size()));
            for (int i = 0; i < Math.min(6, parsed.entries.size()); i++) {
                Entry entry = parsed.entries.get(i);
                preview.append(preview(entry.trigger, 40)).append(" → ").append(preview(entry.output, 80)).append('\n');
            }
            if (parsed.entries.size() > 6) preview.append("…\n");
            preview.append("\nMerge keeps existing mappings and adds new pairs. Replace uses only this file.");
            new AlertDialog.Builder(this).setTitle("Import dictionary")
                    .setMessage(FontHelper.styled(this, preview.toString())).setNegativeButton("Cancel", (dialog, which) -> pendingImport = null)
                    .setNeutralButton("Replace", (dialog, which) -> importEntries(parsed.entries, false))
                    .setPositiveButton("Merge", (dialog, which) -> importEntries(parsed.entries, true))
                    .setOnCancelListener(dialog -> pendingImport = null).show();
        });
    }

    private void importEntries(List<Entry> entries, boolean merge) {
        pendingImport = null;
        runTask(merge ? "Merging dictionary…" : "Replacing dictionary…", () -> {
            if (merge) repository.merge(entries); else repository.replace(entries);
            return repository.snapshot().size();
        }, count -> { refreshDictionary(); toast(String.format(Locale.getDefault(), "Dictionary ready · %,d mappings", count)); });
    }

    private void addBuiltInWords() {
        runTask("Adding built-in words…", () -> {
            repository.addBuiltInEntries();
            return repository.snapshot().size();
        }, count -> {
            refreshDictionary();
            renderPage();
            toast(String.format(Locale.getDefault(), "Dictionary ready · %,d mappings", count));
        });
    }

    private void confirmRemoveBuiltInWords() {
        runTask("Checking built-in words…", repository::builtInCount, count -> {
            if (settingsSection != Section.FORMAT) return;
            if (count == 0) {
                toast("No built-in words installed");
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(String.format(Locale.getDefault(), "Uninstall %,d built-in mappings?", count))
                    .setMessage("Your edits and personal mappings stay. In dictionaries from older versions, "
                            + "an exact copy of a built-in mapping counts as built-in. "
                            + "You can add the built-in words again here.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Uninstall", (dialog, which) ->
                            runTask("Removing built-in words…", repository::removeBuiltInEntries, removed -> {
                                if (settingsSection == Section.FORMAT) refreshPage();
                                else refreshDictionary();
                                toast(String.format(Locale.getDefault(), "Removed %,d built-in mappings", removed));
                            })).show();
        });
    }

    private void tryPage() {
        LinearLayout content = scrollPage();
        views.section(content, "Make it your keyboard");
        LinearLayout setup = views.card();
        trialStatus = views.text("", 18, views.ink);
        trialStatus.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        setup.addView(trialStatus);
        views.addParagraph(setup, "Enable We Board in Android settings, then choose it as your current keyboard.");
        setup.addView(views.button("Enable We Board", () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));
        setup.addView(views.button("Choose keyboard", this::chooseKeyboard));
        content.addView(setup, views.cardParams());
        views.section(content, "Type here");
        LinearLayout trial = views.card();
        trialDirections = views.addParagraph(trial, "");
        enableSuggestions = views.button("Enable suggestions in English", this::enableTrialSuggestions);
        trial.addView(enableSuggestions);
        EditText editor = views.editText("Type here");
        trialEditor = editor;
        updateTrialStatus();
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        editor.setImeOptions(editor.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setMinLines(4);
        editor.setTextSize(23);
        editor.setText(trialDraft);
        editor.addTextChangedListener(watcher(() -> trialDraft = editor.getText().toString()));
        trial.addView(editor, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, views.dp(180)));
        trial.addView(views.button("Open keyboard", () -> showKeyboard(editor)));
        content.addView(trial, views.cardParams());
        views.section(content, "Look up a trigger");
        LinearLayout lookup = views.card();
        views.addParagraph(lookup, "Check your dictionary without changing keyboards.");
        EditText spelling = views.editText("Trigger");
        spelling.setSingleLine(true);
        spelling.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        lookup.addView(spelling, views.fieldParams());
        TextView result = views.text("", 22, views.ink);
        result.setTextIsSelectable(true);
        result.setPadding(0, views.dp(12), 0, views.dp(8));
        lookup.addView(views.button("Find candidates", () -> {
            String key = spelling.getText().toString();
            runTask("Looking up candidates…", () -> new CandidateEngine(repository.snapshot()).lookup(key,
                    preferences.prefixMatching(), preferences.caseSensitive(), repository.usageSnapshot(),
                    preferences.disabledLanguagePairs()), candidates -> {
                StringBuilder label = new StringBuilder();
                for (int i = 0; i < Math.min(candidates.size(), 100); i++) {
                    Candidate candidate = candidates.get(i);
                    label.append(preview(candidate.output, 160)).append("   ").append(preview(candidate.trigger, 100));
                    if (!candidate.comment.isEmpty()) label.append(" · ").append(preview(candidate.comment, 200));
                    label.append('\n');
                }
                if (candidates.size() > 100) label.append("Showing 100 of ").append(candidates.size()).append(" matches. The keyboard lets you browse all matches.");
                FontHelper.apply(result, candidates.isEmpty() ? "No dictionary matches." : label.toString().trim());
            });
        }));
        lookup.addView(result);
        content.addView(lookup, views.cardParams());
    }

    private void showKeyboard(EditText editor) {
        editor.requestFocus();
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
    }

    private void updateTrialStatus() {
        String current = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean selected = current != null && current.startsWith(getPackageName() + "/");
        trialStatus.setText(selected ? R.string.trial_selected : isEnabled()
                ? R.string.trial_enabled : R.string.trial_setup);
        boolean ready = preferences.weBoardEnabled() && "en-US".equals(preferences.activeLayout());
        enableSuggestions.setVisibility(ready ? View.GONE : View.VISIBLE);
        trialDirections.setText(ready ? R.string.trial_ready : R.string.trial_enable);
    }

    private void enableTrialSuggestions() {
        List<String> layouts = new ArrayList<>(preferences.enabledLayouts());
        if (!layouts.contains("en-US")) layouts.add("en-US");
        preferences.shared().edit().putString(ImePreferences.ENABLED_LAYOUTS, String.join(",", layouts))
                .putString(ImePreferences.ACTIVE_LAYOUT, "en-US").putBoolean(ImePreferences.WE_BOARD, true).apply();
        updateTrialStatus();
        showKeyboard(trialEditor);
    }

    private boolean isEnabled() {
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        for (InputMethodInfo info : manager.getEnabledInputMethodList()) if (getPackageName().equals(info.getPackageName())) return true;
        return false;
    }

    private void chooseKeyboard() { ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker(); }

    private void formatPage() {
        LinearLayout content = scrollPage();
        views.section(content, "Dictionary format");
        LinearLayout format = views.card();
        views.addParagraph(format, "Start with # weboard dictionary. Use a tab between the keyword and its output. Repeat the keyword for more choices.");
        TextView example = views.text("# weboard dictionary\nwater\t水\nwater\t𒀀\nox head\t𐤀", 15, views.ink);
        example.setTypeface(Typeface.MONOSPACE);
        FontHelper.apply(example, example.getText());
        example.setTextIsSelectable(true);
        example.setPadding(views.dp(12), views.dp(12), views.dp(12), views.dp(12));
        example.setBackground(views.shape(views.background, 12));
        format.addView(example);
        views.addParagraph(format, "A # after whitespace starts a note. Use \\# for a literal hash and \\\\ for a literal backslash. Original one-word files with spaces between fields also import.");
        content.addView(format, views.cardParams());
        views.section(content, "Built-in words");
        LinearLayout defaults = views.card();
        views.addParagraph(defaults, "Cuneiform, Egyptian hieroglyphs, Proto-Sinaitic mnemonics, Paleo-Hebrew letters, Hangul letters and syllables, Hanzi and Kanji components, and other alphabet families.");
        defaults.addView(views.button("Add built-in words", this::addBuiltInWords));
        defaults.addView(views.button("Uninstall built-in words", this::confirmRemoveBuiltInWords));
        views.addParagraph(defaults, dictionarySummary());
        content.addView(defaults, views.cardParams());
    }

    private LinearLayout scrollPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout content = views.column();
        content.setPadding(views.dp(16), views.dp(settingsSection == null ? 24 : 8), views.dp(16), views.dp(24));
        scroll.addView(content);
        pageHost.addView(scroll, matchFrame());
        return content;
    }

    private static String preview(String value, int maximumCodePoints) {
        if (value.codePointCount(0, value.length()) <= maximumCodePoints) return value;
        return value.substring(0, value.offsetByCodePoints(0, maximumCodePoints)) + "…";
    }
    private FrameLayout.LayoutParams matchFrame() { return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); }
    private TextWatcher watcher(Runnable action) { return new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
        @Override public void onTextChanged(CharSequence value, int start, int before, int count) { action.run(); }
        @Override public void afterTextChanged(Editable value) { }
    }; }

    private interface Work<T> { T run() throws Exception; }
    private interface Result<T> { void accept(T value); }

    private <T> void runTask(String message, Work<T> work, Result<T> result) {
        if (destroyed) return;
        progress.setText(message); progress.setVisibility(View.VISIBLE);
        worker.execute(() -> {
            try {
                T value = work.run();
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    progress.setVisibility(View.GONE);
                    result.accept(value);
                });
            } catch (Exception exception) {
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    progress.setVisibility(View.GONE);
                    openingDictionary = false;
                    pendingImport = null;
                    showError("Could not complete the action", exception.getMessage() == null ? "Please try again." : exception.getMessage());
                });
            }
        });
    }

    private void showError(String title, String message) {
        if (!destroyed && !isFinishing()) new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show();
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
