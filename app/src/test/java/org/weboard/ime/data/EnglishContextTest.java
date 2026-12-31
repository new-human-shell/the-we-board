package org.weboard.ime.data;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.*;

public class EnglishContextTest {
    @Test public void twoWordsBackOffToOneAndAcceptKeyboardPunctuation() {
        String rows = "can't\tgo:17 wait:13\n"
                + "i can't\twait:29 go:8\n";
        EnglishContext context = EnglishContext.load(name ->
                new ByteArrayInputStream(rows.getBytes(StandardCharsets.US_ASCII)));
        EnglishContext.Predictions precise = context.after("I", "can’t");
        assertEquals("wait", precise.word(0));
        assertEquals(29, precise.strength(0));
        assertEquals(29, precise.bonus("WAIT"));
        assertEquals(0, precise.bonus("want"));
        assertEquals("go", context.after("unknown", "can't").word(0));
        assertEquals("go", context.after("", "can't").word(0));
        assertEquals(0, context.after("", "i can't").size());
        assertEquals(0, context.after("I", "unknown").size());
        assertEquals(0, context.after("I", null).size());
    }

    @Test public void missingTableLeavesPredictionsEmpty() {
        EnglishContext context = EnglishContext.load(name -> { throw new FileNotFoundException(name); });
        assertEquals(0, context.after("i", "would").size());
        assertEquals(0, context.after("i", "would").bonus("like"));
    }

    @Test public void wordPairHintsRequireTheMatchingWordList() throws Exception {
        TypingModel.Assets assets = name -> Files.newInputStream(Paths.get("src/main/assets", name));
        byte[] raw;
        try (var source = new java.util.zip.GZIPInputStream(assets.open("typing/en-US.tsv.gzip"))) {
            raw = source.readAllBytes();
        }
        var checksum = new java.util.zip.CRC32();
        checksum.update(raw);
        var lines = new String(raw, StandardCharsets.UTF_8).lines().toList();
        int thank = -1, you = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith("thank\t")) thank = i;
            if (lines.get(i).startsWith("you\t")) you = i;
        }
        assertTrue(thank >= 0 && you >= 0);
        EnglishPairs pairs = EnglishPairs.load(assets, lines.size(), checksum.getValue());
        assertTrue(pairs.bonus(thank, you) > 0);
        assertEquals(0, pairs.bonus(-1, you));
        assertEquals(0, EnglishPairs.load(assets, lines.size(), checksum.getValue() ^ 1).bonus(thank, you));
        assertEquals(0, EnglishPairs.load(name -> new ByteArrayInputStream(new byte[0]),
                lines.size(), checksum.getValue()).bonus(thank, you));
    }

    @Test public void bundledModelUsesConversationalContextAndGradedEvidence() {
        EnglishContext context = EnglishContext.load(name ->
                Files.newInputStream(Paths.get("src/main/assets", name)));
        EnglishContext.Predictions question = context.after("how", "are");
        assertEquals("you", question.word(0));
        assertTrue(question.bonus("you") > question.strength(question.size() - 1));
        assertTrue(context.after("I", "don’t").bonus("know") >= 20);
        assertTrue(context.after("hope", "you").bonus("have") > 0);
        assertEquals("to", context.after("looking", "forward").word(0));
    }
}
