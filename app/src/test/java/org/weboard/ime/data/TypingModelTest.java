package org.weboard.ime.data;

import org.junit.Test;
import org.weboard.core.Candidate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class TypingModelTest {
    private final TypingModel typing = new TypingModel(
            name -> Files.newInputStream(Paths.get("src/main/assets", name)));

    private static void offers(List<Candidate> choices, String expected) {
        assertTrue(choices.toString(), choices.stream().anyMatch(c -> c.output.equals(expected)));
    }

    private void corrects(String query, String replacement) {
        Candidate first = typing.suggest("en-US", query, "").get(0);
        assertEquals(replacement, first.output);
        assertTrue(first.exact);
    }

    @Test public void autocorrectIsConservativeAndRetainsCapitalization() {
        corrects("Teh", "The");
        corrects("recieve", "receive");
        corrects("hrllo", "hello");
        corrects("tomorow", "tomorrow");
        corrects("dont", "don't");
        corrects("weve", "we've");
        corrects("cant", "can't");
        corrects("wont", "won't");
        corrects("youre", "you're");
        corrects("youd", "you'd");
        for (String typed : Arrays.asList("h", "hell", "hello", "HELLO", "TEH", "xyz123", "iM", "ds", "well", "were", "shell", "ill", "its", "se7en")) {
            for (Candidate candidate : typing.suggest("en-US", typed, "")) {
                assertNotEquals(typed, candidate.output);
                assertFalse(candidate.exact);
            }
        }
    }

    @Test public void normalSuggestionsAndEveryMappingShareAnImmutableList() {
        List<Candidate> words = typing.suggest("en-US", "teh", "");
        List<Candidate> mappings = List.of(new Candidate("teh", "𒀭", "", true),
                new Candidate("tehn", "ten", "duplicate spelling", false),
                new Candidate("tehu", "一", "", false));
        List<Candidate> all = TypingModel.combine(words, mappings);
        assertEquals(mappings, all.subList(0, 3));
        assertEquals("the", all.get(3).output);
        assertEquals(1, all.stream().filter(c -> c.output.equals("ten")).count());
        assertEquals(mappings, all.stream().filter(c -> !c.word).toList());
        assertThrows(UnsupportedOperationException.class, all::clear);
        List<Candidate> prefixes = TypingModel.combine(words, mappings.subList(1, 3));
        assertSame(mappings.get(1), prefixes.get(0));
        assertSame(mappings.get(2), prefixes.get(1));
        assertEquals("the", prefixes.get(2).output);
    }

    @Test public void predictsByContextAndSpelling() {
        offers(typing.suggest("en-US", "", "thank"), "you");
        offers(typing.suggest("en-US", "w", "hello"), "world");
        offers(typing.suggest("iw-IL", "שלו", ""), "שלום");
        offers(typing.suggest("iw-IL", "", "תודה"), "רבה");
        offers(typing.suggest("el-GR", "καλημερα", ""), "καλημέρα");
        offers(typing.suggest("ru-RU", "Приве", ""), "Привет");
        offers(typing.suggest("te-IN", "తెలు", ""), "తెలుగు");
        assertTrue(typing.suggest("mul-qwerty", "hello", "").isEmpty());
        assertTrue(typing.suggest("en-US", "", "").isEmpty());
    }

    @Test public void glidesUseTheWholePathIncludingCrossedKeys() {
        assertEquals("Hello", typing.glide("en-US", "Hgfdereghjklo").get(0).output);
        assertEquals("world", typing.glide("en-US", "world").get(0).output);
        assertEquals("hello", typing.glide("en-US", "helo").get(0).output);
        assertEquals("שלום", typing.glide("iw-IL", "שלום").get(0).output);
        assertEquals("καλημέρα", typing.glide("el-GR", "καλημερα").get(0).output);
        assertEquals("привет", typing.glide("ru-RU", "привет").get(0).output);
        assertTrue(typing.glide("mul-chart", "abc").isEmpty());
    }

    @Test public void missingListsLeaveLiteralTypingAvailable() {
        TypingModel missing = new TypingModel(name -> { throw new IOException(); });
        assertTrue(missing.suggest("en-US", "teh", "hello").isEmpty());
        assertTrue(missing.glide("en-US", "helo").isEmpty());
    }

    @Test public void categoriesKeepJoinedEmojiAndFlagsIntact() {
        assertEquals(Emoji.LABELS.length, Emoji.CATEGORIES.length);
        assertEquals(Emoji.VALUES.length, Emoji.CATEGORIES.length);
        Set<String> emoji = new HashSet<>();
        for (String[] category : Emoji.VALUES) {
            assertTrue(category.length > 0);
            for (String value : category) {
                assertFalse(value.isEmpty());
                assertTrue(emoji.add(value));
                String variants = Emoji.variants(value);
                if (!variants.isEmpty()) {
                    for (String variant : variants.split(" ")) assertTrue(emoji.add(variant));
                }
            }
        }
        assertTrue(emoji.contains("👨‍👩‍👧‍👦"));
        assertTrue(emoji.contains("🇮🇳"));
        assertTrue(Emoji.variants("👍").contains("👍🏾"));
        assertTrue(Emoji.variants("🤝").contains("🫱🏻‍🫲🏿"));
    }
}
