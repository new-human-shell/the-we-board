package org.weboard.ime.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.util.AtomicFile;

import org.weboard.core.Candidate;
import org.weboard.core.DictionaryParser;
import org.weboard.core.Entry;
import org.weboard.core.SuggestionLanguages;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Process-wide snapshot with transactional disk replacement. Does not use the network. */
public final class DictionaryRepository {
    public static final int MAX_IMPORT_BYTES = 16 * 1024 * 1024;
    private static final String DICTIONARY = "dictionary.txt";
    // Private trailer, written in the same atomic transaction as its rows. Never
    // included in exports or interpreted as ownership when importing user files.
    private static final String HANGUL_INSTALLED = "# weboard hangul v1\n";
    private static final String BUILT_IN_ROWS = "# weboard built-in rows ";
    // One bit per row (at least four UTF-8 bytes each), encoded as Base64.
    private static final int MAX_SAVED_BYTES = MAX_IMPORT_BYTES + 1024 * 1024;
    // Fingerprints of the dictionaries as serialized by the previous releases.
    private static final String DEFAULTS_1_1 = "7b35317d8fe5457e99c26166ec110eed398eab62c9932a11cfe3f146a2bba044";
    private static final String DEFAULTS_1_2 = "6787fe0afb83938c225fa0ca5d355ce5d56d3c5028cca91df5e83e51d6cfcd47";
    private static volatile DictionaryRepository instance;
    private final AtomicFile file;
    private final AssetManager assets;
    private final SharedPreferences usage;
    private Map<String, Integer> usageCache;
    private final ImePreferences preferences;
    private List<Entry> entries = Collections.emptyList();
    private BitSet builtInRows;
    private long version = 1;
    private String loadError;

    public static DictionaryRepository get(Context context) {
        DictionaryRepository current = instance;
        if (current == null) {
            synchronized (DictionaryRepository.class) {
                current = instance;
                if (current == null) instance = current = new DictionaryRepository(context.getApplicationContext());
            }
        }
        return current;
    }

    private DictionaryRepository(Context context) {
        file = new AtomicFile(new File(context.getFilesDir(), DICTIONARY));
        assets = context.getAssets();
        usage = context.getSharedPreferences("weboard_usage", Context.MODE_PRIVATE);
        preferences = new ImePreferences(context);
        boolean existing = file.getBaseFile().exists()
                || new File(file.getBaseFile().getPath() + ".bak").exists();
        try {
            if (existing) {
                String saved;
                try (InputStream input = file.openRead()) {
                    saved = readUtf8(input, MAX_SAVED_BYTES);
                }
                entries = parseEntries(saved, "The saved dictionary contains invalid entries. Import a corrected copy to recover it.");
                int trailer = saved.lastIndexOf("\n" + BUILT_IN_ROWS);
                if (trailer >= 0) {
                    String data = saved.substring(trailer + 1 + BUILT_IN_ROWS.length()).trim();
                    builtInRows = BitSet.valueOf(Base64.getDecoder().decode(data));
                    if (builtInRows.length() > entries.size()) throw new IOException("Invalid built-in word index.");
                } else if (isPreviousDefault(saved)) {
                    seedBuiltIns();
                    return;
                }
                // Add just the supplement once to active installations. Removed built-ins,
                // user replacements and personal copies of individual rows stay untouched.
                if (trailer >= 0 && !builtInRows.isEmpty() && !saved.contains("\n" + HANGUL_INSTALLED)) {
                    List<Entry> updated = new ArrayList<>(entries);
                    BitSet rows = (BitSet) builtInRows.clone();
                    insertHangul(updated, rows);
                    commit(updated, rows);
                }
            } else {
                seedBuiltIns();
            }
        } catch (IOException | RuntimeException exception) {
            // Keep the original disk file untouched when reading fails.
            loadError = exception.getMessage() == null ? "Could not load the dictionary." : exception.getMessage();
        }
    }

    public synchronized List<Entry> snapshot() { return entries; }

    /** Only bundled Hangul readings with no competing personal or other-script trigger. */
    public synchronized Set<String> bundledHangulReadings() {
        if (builtInRows == null) return Collections.emptySet();
        var hangul = SuggestionLanguages.column(SuggestionLanguages.Output.HANGUL);
        Set<String> readings = new HashSet<>();
        for (int i = builtInRows.nextSetBit(0); i >= 0; i = builtInRows.nextSetBit(i + 1)) {
            Entry entry = entries.get(i);
            if (entry.languagePairs.intersects(hangul)) readings.add(entry.trigger.toLowerCase(Locale.ROOT));
        }
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (!builtInRows.get(i) || entry.languagePairs.empty() || !hangul.contains(entry.languagePairs))
                readings.remove(entry.trigger.toLowerCase(Locale.ROOT));
        }
        return Collections.unmodifiableSet(readings);
    }

    public synchronized long version() { return version; }
    public synchronized String loadError() { return loadError; }
    public synchronized String text() { return DictionaryParser.export(entries); }

    public synchronized Map<String, Integer> usageSnapshot() {
        if (!preferences.learnUsage() || preferences.incognito()) return Collections.emptyMap();
        if (usageCache != null) return usageCache;
        Map<String, Integer> result = new HashMap<>();
        for (Map.Entry<String, ?> item : usage.getAll().entrySet()) {
            if (item.getValue() instanceof Integer count && count > 0) result.put(item.getKey(), count);
        }
        usageCache = Collections.unmodifiableMap(result);
        return usageCache;
    }

    public int usageCount(String identity) {
        try {
            return usage.getInt(identity, 0);
        } catch (ClassCastException ignored) {
            return 0;
        }
    }

    public synchronized void recordSelection(Candidate candidate) {
        if (candidate == null || !preferences.learnUsage() || preferences.incognito()) return;
        String key = candidate.identity();
        int previous = usageCount(key);
        usageCache = null;
        usage.edit().putInt(key, previous >= 1_000_000 ? previous : previous + 1).apply();
    }

    public synchronized void clearUsage() {
        usageCache = Collections.emptyMap();
        usage.edit().clear().apply();
    }

    public synchronized void replace(List<Entry> incoming) throws IOException {
        Map<String, Entry> unique = new LinkedHashMap<>();
        for (Entry entry : incoming) unique.merge(entry.identity(), entry, Entry::withLanguagePairsFrom);
        commit(new ArrayList<>(unique.values()), new BitSet());
    }

    public synchronized void merge(List<Entry> incoming) throws IOException {
        BitSet rows = (BitSet) installedRows().clone();
        List<Entry> changed = new ArrayList<>(entries);
        Map<String, Integer> positions = new HashMap<>();
        for (int i = 0; i < entries.size(); i++) positions.put(entries.get(i).identity(), i);
        for (Entry entry : incoming) {
            Integer at = positions.putIfAbsent(entry.identity(), changed.size());
            if (at == null) changed.add(entry);
            else if (rows.get(at)) {
                // A personal import owns this mapping, even if identical to the bundle.
                changed.set(at, entry);
                rows.clear(at);
            } else changed.set(at, changed.get(at).withLanguagePairsFrom(entry));
        }
        commit(changed, rows);
    }

    private void seedBuiltIns() throws IOException {
        List<Entry> bundled = builtInEntries();
        BitSet rows = new BitSet();
        rows.set(0, bundled.size());
        commit(bundled, rows);
    }

    private BitSet installedRows() throws IOException {
        if (loadError != null) throw new IOException(loadError);
        if (builtInRows == null) {
            // Legacy dictionaries have no origin information. Match every field,
            // including the note and language pairs, to preserve edited mappings.
            Set<Entry> bundled = new HashSet<>(builtInEntries());
            builtInRows = new BitSet();
            for (int i = 0; i < entries.size(); i++) {
                if (bundled.contains(entries.get(i))) builtInRows.set(i);
            }
        }
        return builtInRows;
    }

    public synchronized void addBuiltInEntries() throws IOException {
        BitSet rows = (BitSet) installedRows().clone();
        List<Entry> changed = new ArrayList<>(entries);
        Set<String> keys = new HashSet<>();
        for (Entry entry : entries) keys.add(entry.identity());
        for (Entry entry : builtInEntries()) {
            if (keys.add(entry.identity())) {
                rows.set(changed.size());
                changed.add(entry);
            }
        }
        if (changed.size() != entries.size()) commit(changed, rows);
    }

    public synchronized int builtInCount() throws IOException {
        return installedRows().cardinality();
    }

    public synchronized int removeBuiltInEntries() throws IOException {
        BitSet rows = installedRows();
        if (rows.isEmpty()) return 0;
        List<Entry> kept = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) if (!rows.get(i)) kept.add(entries.get(i));
        commit(kept, new BitSet());
        return rows.cardinality();
    }

    private List<Entry> builtInEntries() throws IOException {
        try (InputStream input = assets.open(DICTIONARY)) {
            List<Entry> bundled = new ArrayList<>(parseEntries(readUtf8(input), "The built-in words could not be read."));
            BitSet rows = new BitSet();
            rows.set(0, bundled.size());
            insertHangul(bundled, rows);
            return bundled;
        }
    }

    private void insertHangul(List<Entry> target, BitSet rows) throws IOException {
        List<Entry> supplement;
        try (InputStream input = assets.open("hangul.txt")) {
            supplement = parseEntries(readUtf8(input), "The Hangul suggestions could not be read.");
        }
        Set<String> keys = new HashSet<>();
        var romaji = SuggestionLanguages.pair(SuggestionLanguages.Input.ROMAJI, SuggestionLanguages.Output.KANJI);
        int at = target.size();
        for (int i = 0; i < target.size(); i++) {
            Entry entry = target.get(i);
            keys.add(entry.identity());
            // Retain the letter-family order, before the long Pinyin and Rōmaji lists.
            if (at == target.size() && rows.get(i) && entry.languagePairs.intersects(romaji)) at = i;
        }
        List<Entry> additions = new ArrayList<>();
        for (Entry entry : supplement) if (keys.add(entry.identity())) additions.add(entry);
        int count = additions.size();
        for (int i = target.size() - 1; i >= at; i--) rows.set(i + count, rows.get(i));
        rows.set(at, at + count);
        target.addAll(at, additions);
    }

    private static boolean isPreviousDefault(String saved) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(saved.getBytes(StandardCharsets.UTF_8));
            String fingerprint = new BigInteger(1, hash).toString(16);
            return DEFAULTS_1_1.equals(fingerprint) || DEFAULTS_1_2.equals(fingerprint);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static List<Entry> parseEntries(String source, String error) throws IOException {
        var parsed = DictionaryParser.parse(source);
        if (parsed.hasErrors()) throw new IOException(error);
        return parsed.entries;
    }

    public synchronized void remove(Entry entry) throws IOException {
        List<Entry> changed = new ArrayList<>(entries);
        BitSet rows = (BitSet) installedRows().clone();
        for (int i = 0; i < changed.size(); i++) {
            if (changed.get(i).identity().equals(entry.identity())) {
                changed.remove(i);
                for (int j = i; j < entries.size(); j++) rows.set(j, rows.get(j + 1));
                commit(changed, rows);
                return;
            }
        }
    }

    public synchronized void upsert(Entry original, Entry replacement) throws IOException {
        List<Entry> changed = new ArrayList<>(entries);
        int position = changed.size();
        if (original != null) {
            for (int i = 0; i < changed.size(); i++) {
                if (changed.get(i).identity().equals(original.identity())) { position = i; break; }
            }
            changed.removeIf(existing -> existing.identity().equals(original.identity()));
            if (original.identity().equals(replacement.identity())) {
                replacement = new Entry(replacement.trigger, replacement.output, replacement.comment, original.languagePairs);
            }
        }
        for (Entry current : changed) {
            if (current.identity().equals(replacement.identity())) throw new IOException("That trigger and output pair already exists.");
        }
        changed.add(Math.min(position, changed.size()), replacement);
        BitSet rows = (BitSet) installedRows().clone();
        rows.clear(position);
        commit(changed, rows);
    }

    private void commit(List<Entry> changed, BitSet rows) throws IOException {
        save(changed, rows);
        entries = Collections.unmodifiableList(new ArrayList<>(changed));
        builtInRows = rows;
        version++;
        loadError = null;
    }

    private void save(List<Entry> changed, BitSet rows) throws IOException {
        byte[] bytes = DictionaryParser.export(changed).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_IMPORT_BYTES) throw new IOException("The dictionary exceeds the 16 MiB limit.");
        String trailer = HANGUL_INSTALLED + BUILT_IN_ROWS + Base64.getEncoder().encodeToString(rows.toByteArray()) + "\n";
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(bytes);
            output.write(trailer.getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException | RuntimeException exception) {
            if (output != null) file.failWrite(output);
            if (exception instanceof IOException) throw (IOException) exception;
            throw new IOException("Could not save the dictionary.", exception);
        }
    }

    /** Strict UTF-8, with a size limit applied before allocating an unbounded string. */
    public static String readUtf8(InputStream input) throws IOException {
        return readUtf8(input, MAX_IMPORT_BYTES);
    }

    private static String readUtf8(InputStream input, int limit) throws IOException {
        if (input == null) throw new IOException("The selected file could not be opened.");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > limit) throw new IOException("Choose a UTF-8 text file no larger than 16 MiB.");
            bytes.write(buffer, 0, count);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString();
        } catch (java.nio.charset.CharacterCodingException exception) {
            throw new IOException("This file is not valid UTF-8. Save it as UTF-8 plain text and import it again.", exception);
        }
    }
}
