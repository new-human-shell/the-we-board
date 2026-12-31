package org.weboard.core;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Dependency-free executable regression tests; run scripts/test-core.sh. */
public final class CoreTests {
    private static int assertions;
    private static int groups;

    public static void main(String[] args) throws Exception {
        userDictionary();
        commentsAndEscaping();
        unicodeAndWhitespace();
        invalidRows();
        duplicatePairs();
        roundTrip();
        prefixAndCase();
        rankingAndAliases();
        independentLookups();
        languagePairsFilterBeforeRankingAndDeduplication();
        hangulRoutes();
        noCandidateCap();
        immutableSnapshots();
        readerOwnership();
        identities();
        System.out.println("PASS: " + assertions + " assertions in " + groups + " core test groups.");
    }

    private static void userDictionary() {
        groups++;
        String input = "person 人\nperson 𒇽\n\n"
                + "big 大\nbig 𒃲\ngal 𒃲\n\n"
                + "girl 𒊩\nmunus 𒊩\ngirl 女\nnv 女\n\n"
                + "king  𒈗\nlugal 𒈗\n\n"
                + "pussy 𒇽𒊩   # as in the body part\n"
                + "pussy 𒊩𒇽   # as in the male insult\n\n"
                + "woman 女      # zh\nwoman 𒊩       # ΣM二一𒀭\n"
                + "woman 𒃲𒊩 # big girl\ngal 𒃲𒊩         # ibid with a pun\n\n"
                + "an 𒀭\nsky 𒀭\ngod 𒀭\n";
        ParseResult parsed = DictionaryParser.parse(input);
        equal(20, parsed.entries.size(), "all provided mapping rows survive");
        check(!parsed.hasErrors(), "provided format has no errors");
        CandidateEngine engine = new CandidateEngine(parsed.entries);
        outputs(engine.lookup("person", false, false, null), "人", "𒇽");
        outputs(engine.lookup("woman", false, false, null), "女", "𒊩", "𒃲𒊩");
        outputs(engine.lookup("gal", false, false, null), "𒃲", "𒃲𒊩");
        outputs(engine.lookup("girl", false, false, null), "𒊩", "女");
        outputs(engine.lookup("pussy", false, false, null), "𒇽𒊩", "𒊩𒇽");
        equal("as in the body part", engine.lookup("pussy", false, false, null).get(0).comment,
                "annotation preserved, separate from output");
        for (String reading : Arrays.asList("an", "sky", "god")) {
            outputs(engine.lookup(reading, false, false, null), "𒀭");
        }
    }

    private static void commentsAndEscaping() {
        groups++;
        ParseResult result = DictionaryParser.parse("# comment\n  # indented comment\n"
                + "sharp C#\n"
                + "literal \\#\n"
                + "phrase hello \\# world # a # comment\n"
                + "path C:\\tools\\file\n"
                + "slash \\\\ # slash\n"
                + "hash\\# \\#hashtag\n");
        check(!result.hasErrors(), "escaped characters are valid");
        equal(6, result.entries.size(), "comments are omitted");
        equal("C#", result.entries.get(0).output, "attached hash is literal");
        equal("#", result.entries.get(1).output, "escaped leading hash");
        equal("hello # world", result.entries.get(2).output, "escaped spaced hash");
        equal("a # comment", result.entries.get(2).comment, "comment hash retained");
        equal("C:\\tools\\file", result.entries.get(3).output, "unknown escapes preserve backslash");
        equal("\\", result.entries.get(4).output, "double slash decodes once");
        equal("hash#", result.entries.get(5).trigger, "trigger escapes");
        equal("#hashtag", result.entries.get(5).output, "literal hashtag output");
    }

    private static void unicodeAndWhitespace() throws Exception {
        groups++;
        ParseResult result = DictionaryParser.parse(new StringReader("\ufeffa\t𒀭\r\n"
                + "b    𒇽𒊩   # two signs\r\n"
                + " c\u2003女\u00a0\r\n"
                + "phrase  this  keeps\tspacing  \r\n"
                + "emoji 👨‍👩‍👧‍👦\r\n"
                + "variation ❤️\r\n"));
        check(!result.hasErrors(), "BOM CRLF and Unicode separators accepted");
        equal(6, result.entries.size(), "all Unicode rows accepted");
        equal("a", result.entries.get(0).trigger, "BOM stripped only at beginning");
        equal("𒀭", result.entries.get(0).output, "supplementary cuneiform survives");
        equal(2, result.entries.get(1).output.codePointCount(0, result.entries.get(1).output.length()),
                "cuneiform sequence has two code points");
        equal("女", result.entries.get(2).output, "Unicode surrounding space stripped");
        equal("this  keeps\tspacing", result.entries.get(3).output, "internal spacing preserved");
        equal("👨‍👩‍👧‍👦", result.entries.get(4).output, "ZWJ sequence preserved");
        equal("❤️", result.entries.get(5).output, "variation selector preserved");
    }

    private static void invalidRows() {
        groups++;
        ParseResult result = DictionaryParser.parse("\nmissing\nword # only a comment\n"
                + "high \ud800\nlow \udc00\nzero x\u0000y\n"
                + "good 女\n");
        check(result.hasErrors(), "malformed rows reported");
        equal(5, result.diagnostics.size(), "every bad row diagnosed");
        equal(2, result.diagnostics.get(0).lineNumber, "one-based source line");
        equal(6, result.diagnostics.get(4).lineNumber, "line number survives blank lines");
        equal(1, result.entries.size(), "valid rows available for preview");
        equal("good", result.entries.get(0).trigger, "bad rows never become entries");
        throwsType(IllegalArgumentException.class, () -> new Entry("two\twords", "女", ""),
                "an embedded tab would be read as a column separator");
        throwsType(IllegalArgumentException.class, () -> new Entry("", "女", ""), "empty reading rejected");
        throwsType(IllegalArgumentException.class, () -> new Entry("x", "", ""), "empty output rejected");
        throwsType(IllegalArgumentException.class, () -> new Entry("x", "y\n", ""), "newline output rejected");
        throwsType(IllegalArgumentException.class, () -> new Entry("x", "y", "bad\rcomment"),
                "multiline annotation rejected");
        throwsType(IllegalArgumentException.class, () -> new Entry("x", "y\u2028z", ""),
                "Unicode line separator rejected");
        equal("", new Entry("x", "y", null).comment, "null comment becomes empty");
    }

    private static void duplicatePairs() {
        groups++;
        ParseResult result = DictionaryParser.parse("x 女 # first\nx 女 # second\nx 𒊩\nx 女\ny 女\n");
        equal(3, result.entries.size(), "pair duplicates coalesce; aliases retained");
        equal("first", result.entries.get(0).comment, "first annotation wins");
        outputs(new CandidateEngine(result.entries).lookup("x", false, false, null), "女", "𒊩");
    }

    private static void roundTrip() {
        groups++;
        List<Entry> original = Arrays.asList(
                new Entry("woman", "𒃲𒊩", "big girl # note"),
                new Entry("hash#", "# a # b", "literal hashes"),
                new Entry("path", "C:\\a\\b", "\\ # untouched comment"),
                new Entry("phrase", "two  spaces\tand a tab", ""),
                new Entry("ox head", "𐤀", "Paleo-Hebrew"),
                new Entry("ox head", "א", "Hebrew"),
                new Entry("emoji", "👨‍👩‍👧‍👦", "Unicode"));
        String serialized = DictionaryParser.export(original);
        ParseResult parsed = DictionaryParser.parse(serialized);
        check(!parsed.hasErrors(), "export parses without errors");
        equal(original, parsed.entries, "entries survive export/import exactly");
        equal(serialized, DictionaryParser.export(parsed.entries), "export is stable");
        check(DictionaryParser.parse(DictionaryParser.export(Collections.emptyList())).entries.isEmpty(),
                "empty dictionary exports and imports");
        ParseResult missingTab = DictionaryParser.parse("# weboard dictionary\nox head 𐤀\n");
        check(missingTab.hasErrors(), "a missing tab is diagnosed in the new format");
        check(DictionaryParser.parse("").entries.isEmpty(), "empty parse");
    }

    private static void prefixAndCase() {
        groups++;
        CandidateEngine engine = new CandidateEngine(DictionaryParser.parse(
                "woman 女\nwomen 𒊩\nword 字\nw 𒀭\nWoman 𒃲\nÉ é\nI i\n").entries);
        outputs(engine.lookup("w", true, false, null), "𒀭", "女", "𒊩", "字", "𒃲");
        outputs(engine.lookup("wo", false, false, null));
        outputs(engine.lookup("wo", true, false, null), "女", "𒊩", "字", "𒃲");
        outputs(engine.lookup("WOMAN", false, false, null), "女", "𒃲");
        outputs(engine.lookup("Woman", false, true, null), "𒃲");
        outputs(engine.lookup("WOMAN", false, true, null));
        outputs(engine.lookup("E\u0301", false, true, null), "é");
        outputs(engine.lookup("e\u0301", false, false, null), "é");
        outputs(engine.lookup("", true, false, null));
        outputs(engine.lookup(null, true, false, null));
        outputs(engine.lookup("absent", true, false, null));
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            outputs(engine.lookup("i", false, false, null), "i");
        } finally {
            Locale.setDefault(previous);
        }
        check(engine.lookup("wo", true, false, null).stream().noneMatch(candidate -> candidate.exact),
                "prefix candidates marked non-exact");
        check(engine.lookup("woman", false, false, null).stream().allMatch(candidate -> candidate.exact),
                "case-folded exact candidates marked exact");
        CandidateEngine phrases = new CandidateEngine(Arrays.asList(new Entry("Ox Head", "𐤀", ""),
                new Entry("ox", "牛", "")));
        check(phrases.hasPrefix("ox ", false), "space can start a phrase in case-insensitive mode");
        check(!phrases.hasPrefix("ox ", true), "phrase checks respect case sensitivity");
        check(!phrases.hasPrefix("ox hound", false), "a different word ends phrase matching");
        outputs(phrases.lookup("ox head", false, false, null), "𐤀");
    }

    private static void rankingAndAliases() {
        groups++;
        List<Entry> entries = Arrays.asList(new Entry("w", "A", "exact first"),
                new Entry("w", "B", "exact second"), new Entry("word", "C", "prefix"),
                new Entry("woman", "A", "alias"), new Entry("world", "D", "last"));
        CandidateEngine engine = new CandidateEngine(entries);
        Map<String, Integer> usage = new HashMap<>();
        usage.put(entries.get(1).identity(), 10);
        usage.put(entries.get(2).identity(), Integer.MAX_VALUE);
        usage.put(entries.get(3).identity(), 100);
        outputs(engine.lookup("w", true, false, usage), "B", "A", "C", "D");
        equal("B", engine.bestExact("W", false, key -> usage.getOrDefault(key, 0)).output,
                "space acceptance follows the learned order of exact matches");
        equal("A", engine.bestExact("w", true, null).output, "unlearned exact matches keep file order");
        equal(null, engine.bestExact("wo", false, null), "space does not accept a prefix");
        equal("w", engine.lookup("w", true, false, usage).get(1).trigger,
                "exact alias outranks higher-frequency prefix alias");
        outputs(engine.lookup("wo", true, false, usage), "C", "A", "D");
        equal("woman", engine.lookup("wo", true, false, usage).get(1).trigger,
                "matching alias identity returned for learning");
        usage.put(entries.get(0).identity(), 10);
        outputs(engine.lookup("w", false, false, usage), "A", "B");
        usage.put(entries.get(0).identity(), -99);
        usage.put(entries.get(1).identity(), 0);
        outputs(engine.lookup("w", false, false, usage), "A", "B");
        equal(4, usage.size(), "lookup does not mutate usage");
    }

    private static void independentLookups() {
        groups++;
        List<Entry> rows = Arrays.asList(
                new Entry("xz", "A", "first"),
                new Entry("x", "B", "exact"),
                new Entry("xy", "B", "alias"),
                new Entry("xa", "C", "last"));
        CandidateEngine engine = new CandidateEngine(rows);
        Map<String, Integer> usage = new HashMap<>() {
            @Override public Integer get(Object key) {
                if (key.equals(rows.get(3).identity())) {
                    // A nested lookup must leave both the outer exact and prefix state intact.
                    outputs(engine.lookup("X", true, false, null), "B", "A", "C");
                }
                return super.get(key);
            }
        };
        usage.put(rows.get(2).identity(), Integer.MAX_VALUE);
        usage.put(rows.get(3).identity(), 1);
        List<Candidate> ranked = engine.lookup("x", true, true, usage);
        outputs(ranked, "B", "C", "A");
        check(ranked.get(0).exact, "the exact tier wins over a learned completion");
        outputs(engine.lookup("X", true, true, usage));
        outputs(engine.lookup("x", false, true, null), "B");
        outputs(engine.lookup("x", true, false, null), "B", "A", "C");
        outputs(ranked, "B", "C", "A");
    }

    private static void noCandidateCap() {
        groups++;
        StringBuilder source = new StringBuilder();
        for (int i = 0; i < 350; i++) source.append("many 𒀭").append(i).append('\n');
        CandidateEngine engine = new CandidateEngine(DictionaryParser.parse(source.toString()).entries);
        List<Candidate> result = engine.lookup("many", false, false, null);
        equal(350, result.size(), "all candidates available for expansion");
        equal("𒀭0", result.get(0).output, "first candidate order");
        equal("𒀭349", result.get(349).output, "last candidate order");
        equal(350, engine.lookup("m", true, false, null).size(), "prefix matches also uncapped");
    }

    private static void languagePairsFilterBeforeRankingAndDeduplication() {
        groups++;
        String source = "# weboard dictionary v2\n"
                + "ren\t人\t#@pinyin>hanzi Pinyin person\n"
                + "ren\t𒈗\t#@pinyin>cuneiform Project shortcut\n"
                + "rent\t人\t#@english>kanji Another route to the same glyph\n"
                + "house plan\t𓉐\t#@english>egyptian Egyptian house plan\n"
                + "house plan\t𓉐\t#@english>proto_sinaitic Proto-Sinaitic mnemonic\n"
                + "sky\t𒀭\t# ordinary note\n"
                + "hi\tHello\t# @this is a note\n";
        ParseResult parsed = DictionaryParser.parse(source);
        check(!parsed.hasErrors(), "language pairs parse in v2 files");
        equal(6, parsed.entries.size(), "duplicate pairs keep the language routes in one entry");
        equal(parsed.entries, DictionaryParser.parse(DictionaryParser.export(parsed.entries)).entries,
                "routes and reserved-looking notes survive export");
        check(DictionaryParser.parse("# weboard dictionary v2\nx\t字\t#@latin>unknown\n").hasErrors(),
                "malformed language pair reported");
        equal("@an old note", DictionaryParser.parse("# weboard dictionary\nx\t字\t#@an old note\n")
                .entries.get(0).comment, "v1 notes retain their meaning");

        CandidateEngine engine = new CandidateEngine(parsed.entries);
        var pinyinHanzi = SuggestionLanguages.pair(SuggestionLanguages.Input.PINYIN, SuggestionLanguages.Output.HANZI);
        var pinyin = SuggestionLanguages.row(SuggestionLanguages.Input.PINYIN);
        var proto = SuggestionLanguages.column(SuggestionLanguages.Output.PROTO_SINAITIC);
        var egyptian = SuggestionLanguages.column(SuggestionLanguages.Output.EGYPTIAN);
        outputs(engine.lookup("ren", false, false, null), "人", "𒈗");
        outputs(engine.lookup("ren", false, false, null, pinyinHanzi), "𒈗");
        outputs(engine.lookup("ren", true, false, null, pinyinHanzi), "𒈗", "人");
        outputs(engine.lookup("ren", false, false, null, pinyin));
        equal("𒈗", engine.bestExact("ren", false, id -> 7, pinyinHanzi).output, "space acceptance honors cell toggles");
        check(engine.hasPrefix("house ", false, egyptian), "the second route can keep a phrase active");
        check(!engine.hasPrefix("house ", false, egyptian.or(proto)), "disabled routes cannot extend a phrase");
        check(engine.lookup("house plan", false, false, null, egyptian).get(0).protoSinaitic,
                "enabled Proto-Sinaitic route uses the letter preview");
        check(!engine.lookup("house plan", false, false, null, proto).get(0).protoSinaitic,
                "Egyptian route uses the Unicode sign");
        Candidate preview = engine.lookup("house", true, false, null, egyptian).get(0);
        check(!engine.lookup("house", true, false, null, proto).get(0).protoSinaitic,
                "a completion respects a changed language filter");
        check(preview.protoSinaitic, "a later filter change leaves the prior completion intact");
        outputs(engine.lookup("sky", false, false, null, SuggestionLanguages.column(SuggestionLanguages.Output.CUNEIFORM)));
        outputs(engine.lookup("hi", false, false, null, SuggestionLanguages.row(SuggestionLanguages.Input.ENGLISH)), "Hello");
        CandidateEngine legacy = new CandidateEngine(DictionaryParser.parse("name 名前\nnameless 名前ない\n").entries);
        var kanji = SuggestionLanguages.column(SuggestionLanguages.Output.KANJI);
        outputs(legacy.lookup("name", true, false, null, kanji), "名前");
    }

    static void hangulRoutes() {
        groups++;
        var used = SuggestionLanguages.Pairs.NONE;
        int count = 0;
        for (var input : SuggestionLanguages.Input.values()) {
            for (var output : SuggestionLanguages.Output.values()) {
                if (input == SuggestionLanguages.Input.BOOK_SUMERIAN && output != SuggestionLanguages.Output.CUNEIFORM) continue;
                var bit = SuggestionLanguages.pair(input, output);
                check(!used.intersects(bit), "independent bit for " + input + " to " + output);
                check(SuggestionLanguages.column(output).contains(bit) && SuggestionLanguages.row(input).contains(bit),
                        "cell included in row and column");
                if (input.ordinal() < 8 && output.ordinal() < 7) {
                    equal(1L << (7 * input.ordinal() + output.ordinal()), bit.legacy(), "legacy grid bit preserved");
                }
                used = used.or(bit);
                count++;
            }
        }
        equal(65, count, "8 by 8 grid and book readings");
        ParseResult result = DictionaryParser.parse("# weboard dictionary v2\ng\tㄱ\t#@korean>hangul\n"
                + "ga\t가\t#@korean>hangul\nwater\t물\n"
                + "mul\t水\t#@korean>hanzi,korean>kanji\nb\t𓉐\t#@proto_sinaitic>proto_sinaitic\n");
        equal(result.entries, DictionaryParser.parse(DictionaryParser.export(result.entries)).entries, "Hangul export");
        CandidateEngine engine = new CandidateEngine(result.entries);
        var korean = SuggestionLanguages.row(SuggestionLanguages.Input.KOREAN);
        var hangul = SuggestionLanguages.column(SuggestionLanguages.Output.HANGUL);
        outputs(engine.lookup("G", true, false, null), "ㄱ", "가");
        outputs(engine.lookup("g", true, false, null, korean));
        outputs(engine.lookup("water", false, false, null, korean), "물");
        outputs(engine.lookup("water", false, false, null, hangul));
        outputs(engine.lookup("mul", false, false, null, hangul), "水");
        outputs(engine.lookup("mul", false, false, null, korean));
        check(engine.bestExact("g", false, null, hangul) == null, "disabled Hangul cannot commit on Space");
        check(engine.bestExact("b", false, null, hangul).protoSinaitic, "Proto preview survives Hangul toggle");
    }

    private static void immutableSnapshots() {
        groups++;
        List<Entry> entries = new ArrayList<>();
        entries.add(new Entry("a", "A", ""));
        CandidateEngine engine = new CandidateEngine(entries);
        entries.clear();
        outputs(engine.lookup("a", false, false, null), "A");
        throwsType(UnsupportedOperationException.class,
                () -> engine.lookup("a", false, false, null).clear(), "returned candidates immutable");
        ParseResult result = DictionaryParser.parse("a A\n");
        throwsType(UnsupportedOperationException.class, () -> result.entries.clear(), "parsed entries immutable");
        throwsType(UnsupportedOperationException.class, () -> result.diagnostics.clear(), "diagnostics immutable");
    }

    private static void readerOwnership() throws Exception {
        groups++;
        boolean[] closed = {false};
        StringReader reader = new StringReader("a A") {
            @Override public void close() { closed[0] = true; super.close(); }
        };
        equal(1, DictionaryParser.parse(reader).entries.size(), "Reader parses without final newline");
        check(!closed[0], "parser does not close caller reader");
        Reader broken = new Reader() {
            @Override public int read(char[] buffer, int offset, int length) throws IOException {
                throw new IOException("unreadable");
            }
            @Override public void close() { }
        };
        throwsType(IOException.class, () -> DictionaryParser.parse(broken), "I/O errors propagate");
    }

    private static void identities() {
        groups++;
        Entry first = new Entry("a", "bc", "first");
        Entry same = new Entry("a", "bc", "different annotation");
        Entry collisionAttempt = new Entry("ab", "c", "");
        equal(first.identity(), same.identity(), "identity ignores annotation");
        check(!first.identity().equals(collisionAttempt.identity()), "length prefix prevents ambiguity");
        check(first.identity().indexOf('\0') < 0, "identity contains no NUL");
        Candidate candidate = new Candidate(first.trigger, first.output, first.comment, true);
        equal(first.identity(), candidate.identity(), "candidate and entry share history key");
        equal(first, new Entry("a", "bc", "first"), "entry equality");
        equal(first.hashCode(), new Entry("a", "bc", "first").hashCode(), "entry hash equality");
    }

    private static void outputs(List<Candidate> actual, String... expected) {
        List<String> outputs = new ArrayList<>();
        for (Candidate candidate : actual) outputs.add(candidate.output);
        equal(Arrays.asList(expected), outputs, "candidate output order");
    }

    private static void equal(Object expected, Object actual, String label) {
        assertions++;
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(label + ": expected <" + expected + "> but got <" + actual + ">");
        }
    }

    private static void check(boolean condition, String label) {
        assertions++;
        if (!condition) throw new AssertionError(label);
    }

    private static void throwsType(Class<? extends Throwable> type, Throwing action, String label) {
        assertions++;
        try {
            action.run();
        } catch (Throwable thrown) {
            if (type.isInstance(thrown)) return;
            throw new AssertionError(label + ": unexpected " + thrown, thrown);
        }
        throw new AssertionError(label + ": no exception");
    }

    private interface Throwing { void run() throws Exception; }
}
