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
}
