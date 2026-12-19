package org.weboard.ime.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.util.AtomicFile;

import org.weboard.core.Candidate;
import org.weboard.core.DictionaryParser;
import org.weboard.core.Entry;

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
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Process-wide snapshot with transactional disk replacement. Does not use the network. */
public final class DictionaryRepository {
    public static final int MAX_IMPORT_BYTES = 16 * 1024 * 1024;
    private static final String DICTIONARY = "dictionary.txt";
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
                    saved = readUtf8(input);
                }
                entries = parseEntries(saved, "The saved dictionary contains invalid entries. Import a corrected copy to recover it.");
                if (isPreviousDefault(saved)) {
                    List<Entry> updated = builtInEntries();
                    save(updated);
                    entries = updated;
                }
            } else {
                entries = builtInEntries();
                save(entries);
            }
        } catch (IOException | RuntimeException exception) {
            // Keep the original disk file untouched when reading fails.
            loadError = exception.getMessage() == null ? "Could not load the dictionary." : exception.getMessage();
        }
    }

    public synchronized List<Entry> snapshot() { return entries; }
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
        commit(new ArrayList<>(unique.values()));
    }

    public synchronized void merge(List<Entry> incoming) throws IOException {
        Map<String, Entry> unique = new LinkedHashMap<>();
        for (Entry entry : entries) unique.put(entry.identity(), entry);
        for (Entry entry : incoming) unique.merge(entry.identity(), entry, Entry::withLanguagePairsFrom);
        commit(new ArrayList<>(unique.values()));
    }

    public void addBuiltInEntries() throws IOException {
        merge(builtInEntries());
    }

    private List<Entry> builtInEntries() throws IOException {
        try (InputStream input = assets.open(DICTIONARY)) {
            return parseEntries(readUtf8(input), "The built-in words could not be read.");
        }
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
        changed.removeIf(existing -> existing.identity().equals(entry.identity()));
        commit(changed);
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
        commit(changed);
    }

    private void commit(List<Entry> changed) throws IOException {
        save(changed);
        entries = Collections.unmodifiableList(new ArrayList<>(changed));
        version++;
        loadError = null;
    }

    private void save(List<Entry> changed) throws IOException {
        byte[] bytes = DictionaryParser.export(changed).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_IMPORT_BYTES) throw new IOException("The dictionary exceeds the 16 MiB limit.");
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(bytes);
            file.finishWrite(output);
        } catch (IOException | RuntimeException exception) {
            if (output != null) file.failWrite(output);
            if (exception instanceof IOException) throw (IOException) exception;
            throw new IOException("Could not save the dictionary.", exception);
        }
    }

    /** Strict UTF-8, with a size limit applied before allocating an unbounded string. */
    public static String readUtf8(InputStream input) throws IOException {
        if (input == null) throw new IOException("The selected file could not be opened.");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > MAX_IMPORT_BYTES) throw new IOException("Choose a UTF-8 text file no larger than 16 MiB.");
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
