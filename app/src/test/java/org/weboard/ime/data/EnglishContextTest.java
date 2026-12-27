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
