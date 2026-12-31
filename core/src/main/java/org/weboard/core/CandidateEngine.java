package org.weboard.core;

import org.weboard.core.SuggestionLanguages.Pairs;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToIntFunction;

/**
 * Immutable prefix index. File order breaks ranking ties. The suggestion strip
 * can show its first few results without limiting the full expansion grid.
 */
public final class CandidateEngine {
    private static final Pairs PROTO_SINAITIC = SuggestionLanguages.column(SuggestionLanguages.Output.PROTO_SINAITIC);
    private final NavigableMap<String, List<IndexedEntry>> sensitive = new TreeMap<>();
    private final NavigableMap<String, List<IndexedEntry>> insensitive;
    private final IndexedEntry[] rows;
    private final int outputs;
    // The IME normally has one lookup worker. Reuse its two bitmaps, keeping
    // concurrent or nested lookups independent and retaining no queries or usage.
    private final AtomicReference<Positions> spare = new AtomicReference<>();

    public CandidateEngine(List<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        rows = new IndexedEntry[entries.size()];
        Map<String, Integer> outputIds = new HashMap<>();
        boolean needsFolding = false;
        int order = 0;
        for (Entry entry : entries) {
            Objects.requireNonNull(entry);
            int outputId = outputIds.computeIfAbsent(entry.output, key -> outputIds.size());
            IndexedEntry row = new IndexedEntry(entry, order, outputId);
            rows[order++] = row;
            String trigger = normalize(entry.trigger, true);
            add(sensitive, trigger, row);
            if (!needsFolding) needsFolding = !trigger.equals(trigger.toLowerCase(Locale.ROOT));
        }
        outputs = outputIds.size();
        // The bundled dictionary is already lowercase. Imported dictionaries need
        // a separate index only when folding changes a reading.
        if (needsFolding) {
            insensitive = new TreeMap<>();
            for (IndexedEntry row : rows) add(insensitive, normalize(row.entry.trigger, false), row);
        } else {
            insensitive = sensitive;
        }
    }

    public boolean hasPrefix(String query, boolean caseSensitive) {
        return hasPrefix(query, caseSensitive, Pairs.NONE);
    }

    public boolean hasPrefix(String query, boolean caseSensitive, Pairs disabledPairs) {
        String needle = normalize(query, caseSensitive);
        NavigableMap<String, List<IndexedEntry>> index = caseSensitive ? sensitive : insensitive;
        if (disabledPairs.empty()) {
            String first = index.ceilingKey(needle);
            return first != null && first.startsWith(needle);
        }
        for (var group : index.tailMap(needle, true).entrySet()) {
            if (!group.getKey().startsWith(needle)) break;
            for (IndexedEntry entry : group.getValue()) {
                if (SuggestionLanguages.offers(entry.entry.languagePairs, disabledPairs)) return true;
            }
        }
        return false;
    }

    /** Returns the first exact match in lookup order, or null if there is none. */
    public Candidate bestExact(String query, boolean caseSensitive, ToIntFunction<String> usage) {
        return bestExact(query, caseSensitive, usage, Pairs.NONE);
    }

    public Candidate bestExact(String query, boolean caseSensitive, ToIntFunction<String> usage, Pairs disabledPairs) {
        if (query == null || query.isEmpty()) return null;
        NavigableMap<String, List<IndexedEntry>> index = caseSensitive ? sensitive : insensitive;
        List<IndexedEntry> matches = index.get(normalize(query, caseSensitive));
        if (matches == null) return null;
        IndexedEntry best = null;
        int bestCount = -1;
        for (IndexedEntry match : matches) {
            if (!SuggestionLanguages.offers(match.entry.languagePairs, disabledPairs)) continue;
            int count = usage == null ? 0 : Math.max(0, usage.applyAsInt(match.identity));
            if (count > bestCount) {
                best = match;
                bestCount = count;
            }
            if (usage == null) break;
        }
        return best == null ? null : candidate(best.entry, true, disabledPairs);
    }

    /**
     * Exact readings precede completions. Within each tier, learned counts rank
     * candidates; ties retain original file order. The same output appears once,
     * with its highest-ranked reading and annotation. Caller inputs are untouched.
     */
    public List<Candidate> lookup(String query, boolean prefixMatching,
                                  boolean caseSensitive, Map<String, Integer> usage) {
        return lookup(query, prefixMatching, caseSensitive, usage, Pairs.NONE);
    }

    public List<Candidate> lookup(String query, boolean prefixMatching,
                                  boolean caseSensitive, Map<String, Integer> usage, Pairs disabledPairs) {
        if (query == null || query.isEmpty()) return Collections.emptyList();
        String needle = normalize(query, caseSensitive);
        NavigableMap<String, List<IndexedEntry>> index = caseSensitive ? sensitive : insensitive;
        Results result = new Results(usage, disabledPairs);
        if (prefixMatching) {
            for (var group : index.tailMap(needle, true).entrySet()) {
                if (!group.getKey().startsWith(needle)) break;
                result.collect(group.getValue());
                if (group.getKey().equals(needle)) result.emit(true);
            }
            result.emit(false);
        } else {
            List<IndexedEntry> exact = index.get(needle);
            if (exact != null) {
                result.collect(exact);
                result.emit(true);
            }
        }
        result.positions.seen.clear();
        spare.set(result.positions);
        return Collections.unmodifiableList(result.candidates);
    }

    private final class Positions {
        final BitSet seen = new BitSet(outputs);
        final BitSet ordinary = new BitSet(rows.length);
    }

    // A row's bit position is its file order. Only rows with positive learned
    // counts need a comparison sort. An output keeps its first eligible reading
    // across both tiers, even if an alias has a higher learned count.
    private final class Results {
        final ArrayList<Candidate> candidates = new ArrayList<>();
        final Positions positions;
        final List<RankedEntry> learned = new ArrayList<>();
        final Map<String, Integer> usage;
        final Pairs disabled;

        Results(Map<String, Integer> usage, Pairs disabled) {
            this.usage = usage == null || usage.isEmpty() ? null : usage;
            this.disabled = disabled;
            Positions available = spare.getAndSet(null);
            positions = available == null ? new Positions() : available;
        }

        void collect(List<IndexedEntry> group) {
            for (int i = 0; i < group.size(); i++) {
                IndexedEntry row = group.get(i);
                if (!SuggestionLanguages.offers(row.entry.languagePairs, disabled)) continue;
                Integer count = usage == null ? null : usage.get(row.identity);
                if (count != null && count > 0) learned.add(new RankedEntry(row, count));
                else positions.ordinary.set(row.order);
            }
        }

        void emit(boolean exact) {
            BitSet ordinary = positions.ordinary;
            candidates.ensureCapacity(candidates.size() + ordinary.cardinality() + learned.size());
            if (!learned.isEmpty()) {
                learned.sort(RankedEntry.ORDER);
                for (RankedEntry ranked : learned) offer(ranked.indexed, exact);
                learned.clear();
            }
            for (int i = ordinary.nextSetBit(0); i >= 0; i = ordinary.nextSetBit(i + 1)) {
                offer(rows[i], exact);
            }
            ordinary.clear();
        }

        void offer(IndexedEntry row, boolean exact) {
            if (positions.seen.get(row.outputId)) return;
            positions.seen.set(row.outputId);
            if (exact || row.entry.languagePairs.intersects(PROTO_SINAITIC) && disabled.intersects(PROTO_SINAITIC)) {
                candidates.add(candidate(row.entry, exact, disabled));
            } else {
                candidates.add(row.completion);
            }
        }
    }

    private static Candidate candidate(Entry entry, boolean exact, Pairs disabledPairs) {
        boolean protoSinaitic = entry.languagePairs.intersects(PROTO_SINAITIC)
                && entry.languagePairs.minus(disabledPairs).intersects(PROTO_SINAITIC);
        return new Candidate(entry.trigger, entry.output, entry.comment, exact, protoSinaitic);
    }

    private static void add(NavigableMap<String, List<IndexedEntry>> index, String key, IndexedEntry entry) {
        List<IndexedEntry> group = index.get(key);
        if (group == null) {
            group = new ArrayList<>();
            index.put(key, group);
        }
        group.add(entry);
    }

    private static String normalize(String value, boolean caseSensitive) {
        // ASCII remains in NFC after case folding.
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 127) {
                String normalized = Normalizer.normalize(value, Normalizer.Form.NFC);
                return caseSensitive ? normalized
                        : Normalizer.normalize(normalized.toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
            }
        }
        return caseSensitive ? value : value.toLowerCase(Locale.ROOT);
    }

    private static final class IndexedEntry {
        final Entry entry;
        final int order;
        final String identity;
        final int outputId;
        final Candidate completion;

        IndexedEntry(Entry entry, int order, int outputId) {
            this.entry = entry;
            this.order = order;
            this.outputId = outputId;
            identity = entry.identity();
            completion = candidate(entry, false, Pairs.NONE);
        }
    }

    private static final class RankedEntry {
        static final Comparator<RankedEntry> ORDER = Comparator
                .comparingInt((RankedEntry row) -> row.count).reversed()
                .thenComparingInt(row -> row.indexed.order);

        final IndexedEntry indexed;
        final int count;
        RankedEntry(IndexedEntry indexed, int count) {
            this.indexed = indexed;
            this.count = count;
        }
    }
}
