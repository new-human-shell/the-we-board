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

    @Test public void mistypedPrefixesOfferUnfinishedWordsForManualSelection() {
        for (String[] pair : new String[][]{{"mesag", "message"}, {"tomort", "tomorrow"}}) {
            List<Candidate> result = suggest(pair[0]);
            assertTrue(result.stream().limit(2).anyMatch(c -> c.output.equals(pair[1]) && !c.exact));
        }
    }

    @Test public void normalFrequencyRulesIncludeProfanityAndRegionalSpellings() {
        for (String word : List.of("fuck", "shit", "asshole", "theatre", "colour")) {
            assertEquals(word, suggest(word).get(0).output);
            assertFalse(suggest(word).get(0).exact);
        }
        topTwo("fucki", "fucking");
        topTwo("fcuk", "fuck");
    }

    @Test public void conversationalHistoryRanksContinuationsAndRecognizesMissedSpaces() {
        List<Candidate> next = typing.suggest("en-US", "", "how", "are");
        assertEquals("you", next.get(0).output);
        assertTrue(typing.suggest("en-US", "o", "on", "my").stream().limit(2)
                .anyMatch(c -> c.output.equals("own")));
        topTwo("thankyou", "thank you");
        assertTrue(suggest("thankyou").get(0).exact);
    }

    @Test public void ambiguousAndMixedCaseCorrectionsRequireSelection() {
        for (String typed : List.of("pivting", "thorts", "quaties", "familer", "questionare",
                "iPhone", "TEH", "calender", "a", "I")) {
            assertTrue(typed, suggest(typed).stream().noneMatch(c -> c.exact));
        }
    }

    @Test public void completedSpellingsCompeteOnSpaceIndependentlyOfFutureCompletions() {
        for (String[] pair : new String[][]{{"advie", "advice"}, {"crtain", "certain"},
                {"memhis", "Memphis"}, {"turnig", "turning"}, {"cheerleadig", "cheerleading"}}) {
            Candidate first = suggest(pair[0]).get(0);
            assertEquals(pair[0], pair[1], first.output);
            assertTrue(pair[0], first.exact);
        }
        for (String literal : List.of("hous", "therr", "hmmm", "busywork", "TEH")) {
            assertTrue(literal, suggest(literal).stream().noneMatch(c -> c.exact));
        }
    }

    @Test public void spaceCanRestoreAMissingKeyAtEitherEndOrInsideAWord() {
        for (String[] row : new String[][]{
                {"the", "new", "raffiti", "graffiti"}, {"wait", "a", "secon", "second"},
                {"time", "of", "yer", "year"}, {"in", "glass", "cabints", "cabinets"},
                {"", "", "litte", "little"}}) {
            Candidate first = typing.suggest("en-US", row[2], row[0], row[1]).get(0);
            assertEquals(row[2], row[3], first.output);
            assertTrue(row[2], first.exact);
        }
        for (String prefix : List.of("comput", "replac", "hous")) {
            assertTrue(prefix, suggest(prefix).stream().noneMatch(c -> c.exact));
        }
    }

    @Test public void aLowercaseAcronymNeedsPhraseEvidenceToBecomeAnOrdinaryWord() {
        Candidate first = typing.suggest("en-US", "lng", "for", "a").get(0);
        assertEquals("long", first.output);
        assertTrue(first.exact);
        assertTrue(suggest("lng").stream().noneMatch(c -> c.exact));
        assertTrue(typing.suggest("en-US", "LNG", "for", "a").stream().noneMatch(c -> c.exact));
        assertTrue(typing.suggest("en-US", "chance", "improve", "their").stream().noneMatch(c -> c.exact));
    }

    @Test public void expandingTheLexiconKeepsEstablishedSpellingAndApostropheCorrections() {
        for (String[] pair : new String[][]{{"begining", "beginning"}, {"commited", "committed"},
                {"occured", "occurred"}, {"theres", "there's"}}) {
            Candidate first = suggest(pair[0]).get(0);
            assertEquals(pair[0], pair[1], first.output);
            assertTrue(pair[0], first.exact);
        }
    }

    @Test public void strongPhraseEvidenceCanResolveAnOmissionInARareRealWord() {
        Candidate afterFive = typing.suggest("en-US", "yeas", "past", "five").get(0);
        assertEquals("years", afterFive.output);
        assertTrue(afterFive.exact);
        assertTrue(typing.suggest("en-US", "yeas", "count", "the").stream().noneMatch(c -> c.exact));
        assertTrue(typing.suggest("en-US", "form", "away", "from").stream().noneMatch(c -> c.exact));
    }

    @Test public void everydayMessagesUseThePreviousTwoWordsEvenWithAnEarlyMistap() {
        for (String[] row : new String[][]{
                {"I'm", "almost", "", "there"}, {"I'm", "running", "", "late"},
                {"a", "few", "", "minutes"}, {"can", "you", "se", "send"},
                {"how", "are", "yu", "you"}, {"see", "you", "tomm", "tomorrow"},
                {"I", "was", "thik", "thinking"}, {"do", "you", "wa", "want"}}) {
            Candidate first = typing.suggest("en-US", row[2], row[0], row[1]).get(0);
            assertEquals(String.join(" ", row), row[3], first.output);
            assertFalse(first.exact);
        }
    }

    @Test public void repairsRunOnMessagesAndSpacebarSlipsWithoutForcingAmbiguousSplits() {
        for (String[] pair : new String[][]{
                {"imhere", "I'm here"}, {"dontknow", "don't know"}, {"cantwait", "can't wait"},
                {"thankbyou", "thank you"}, {"iloveyou", "I love you"}, {"Howareyou", "How are you"}}) {
            Candidate first = suggest(pair[0]).get(0);
            assertEquals(pair[0], pair[1], first.output);
            assertTrue(pair[0], first.exact);
        }
        for (String literal : List.of("bycycle", "into", "somebody", "THANkYOU", "questionare"))
            assertTrue(literal, suggest(literal).stream().noneMatch(c -> c.exact));
        assertTrue(typing.suggest("en-US", "Pancras", "London", "St").stream().noneMatch(c -> c.exact));
    }

    @Test public void shortFormsCanBeExpandedByTapButStayLiteralOnSpace() {
        for (String[] pair : new String[][]{{"omw", "on my way"}, {"pls", "please"}, {"idk", "I don't know"}}) {
            List<Candidate> choices = suggest(pair[0]);
            assertEquals(pair[0], choices.get(0).output);
            assertEquals(pair[1], choices.get(1).output);
            assertTrue(choices.stream().noneMatch(c -> c.exact));
        }
    }

    @Test public void frequentWordsSurviveMultipleThumbErrors() throws Exception {
        int topTwo = 0, correctAutomatic = 0, wrongAutomatic = 0, total = 0;
        for (String line : Files.readAllLines(Paths.get("../tests/english-thumb-errors.tsv"))) {
            if (line.startsWith("#") || line.isEmpty()) continue;
            String[] pair = line.split("\t");
            List<Candidate> result = suggest(pair[0]);
            if (result.stream().limit(2).anyMatch(c -> c.output.equals(pair[1]))) topTwo++;
            if (result.stream().anyMatch(c -> c.exact && c.output.equals(pair[1]))) correctAutomatic++;
            if (result.stream().anyMatch(c -> c.exact && !c.output.equals(pair[1]))) wrongAutomatic++;
            total++;
        }
        assertEquals(542, total);
        assertTrue("Top two: " + topTwo + "/" + total, topTwo >= 435);
        assertTrue("Correct automatic replacements: " + correctAutomatic, correctAutomatic >= 155);
        assertTrue("Wrong automatic replacements: " + wrongAutomatic, wrongAutomatic <= 24);
        for (String word : Files.readAllLines(Paths.get("../tests/english-keep-literal.txt"))) {
            if (!word.startsWith("#") && !word.isEmpty())
                assertTrue(word, suggest(word).stream().noneMatch(c -> c.exact));
        }
        topTwo("gppd", "good");
    }
}
