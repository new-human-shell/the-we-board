package org.weboard.ime.data;

import org.junit.Test;
import org.weboard.core.Candidate;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.*;

public class TypingQualityTest {
    private final TypingModel typing = new TypingModel(
            name -> Files.newInputStream(Paths.get("src/main/assets", name)));

    private List<Candidate> suggest(String token) {
        return typing.suggest("en-US", token, "");
    }

    private void topTwo(String token, String intended) {
        List<Candidate> result = suggest(token);
        assertTrue(token + " → " + result, result.stream().limit(2).anyMatch(c -> c.output.equals(intended)));
    }

    @Test public void commonPrefixesOfferConversationalWordsAndKnownWordsStayVisible() {
        topTwo("hel", "hello");
        topTwo("hel", "help");
        topTwo("keybo", "keyboard");
        topTwo("happ", "happy");
        assertEquals("hello", suggest("hello").get(0).output);
        assertEquals("were", suggest("were").get(0).output);
        topTwo("cant", "cant");
        assertEquals("world", typing.suggest("en-US", "w", "hello").get(0).output);
    }

    @Test public void likelyMistapsCompeteWithSuffixesWithoutRewritingACompleteWord() {
        for (String[] pair : new String[][]{
                {"Cake", "Came"}, {"cake", "came"}, {"sane", "same"},
                {"heat", "hear"}, {"form", "from"}, {"book", "books"}}) {
            List<Candidate> suggestions = suggest(pair[0]);
            assertEquals(pair[0], suggestions.get(0).output);
            assertEquals(pair[0], pair[1], suggestions.get(1).output);
            assertTrue(pair[0], suggestions.stream().noneMatch(c -> c.exact));
        }
    }

    @Test public void recoverTwoEditsAndRankSingleEditsAheadOfDistantWords() {
        topTwo("recievd", "received");
        topTwo("beutifull", "beautiful");
        topTwo("definetly", "definitely");
        topTwo("accomodete", "accommodate");
        topTwo("evrething", "everything");
        topTwo("seperate", "separate");
        topTwo("amazng", "amazing");
        topTwo("keboard", "keyboard");
        assertEquals("weird", suggest("wierd").get(0).output);
        assertTrue(suggest("Beutifull").get(0).exact);
        assertEquals("Beautiful", suggest("Beutifull").get(0).output);
    }

    @Test public void ambiguousAndMixedCaseCorrectionsRequireSelection() {
        for (String typed : List.of("pivting", "thorts", "quaties", "familer", "questionare",
                "iPhone", "TEH", "calender", "a", "I")) {
            assertTrue(typed, suggest(typed).stream().noneMatch(c -> c.exact));
        }
    }

    @Test public void frequentWordsSurviveMultipleThumbErrors() throws Exception {
        int topTwo = 0, wrongAutomatic = 0, total = 0;
        for (String line : Files.readAllLines(Paths.get("../tests/english-thumb-errors.tsv"))) {
            if (line.startsWith("#") || line.isEmpty()) continue;
            String[] pair = line.split("\t");
            List<Candidate> result = suggest(pair[0]);
            if (result.stream().limit(2).anyMatch(c -> c.output.equals(pair[1]))) topTwo++;
            if (result.stream().anyMatch(c -> c.exact && !c.output.equals(pair[1]))) wrongAutomatic++;
            total++;
        }
        assertEquals(542, total);
        assertTrue("Top two: " + topTwo + "/" + total, topTwo >= 410);
        assertTrue("Wrong automatic replacements: " + wrongAutomatic, wrongAutomatic <= 24);
        for (String word : Files.readAllLines(Paths.get("../tests/english-keep-literal.txt"))) {
            if (!word.startsWith("#") && !word.isEmpty())
                assertTrue(word, suggest(word).stream().noneMatch(c -> c.exact));
        }
        topTwo("gppd", "good");
    }
}
