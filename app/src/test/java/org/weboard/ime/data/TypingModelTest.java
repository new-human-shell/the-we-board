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
                assertFalse(candidate.exact);
            }
        }
    }

    @Test public void normalSuggestionsAndEveryMappingShareAnImmutableList() {
        List<Candidate> words = List.of(Candidate.word("teh", "the", true),
                Candidate.word("teh", "ten", false), Candidate.word("teh", "tech", false));
        List<Candidate> mappings = List.of(new Candidate("teh", "𒀭", "", true),
                new Candidate("tehn", "tech", "custom completion", false),
                new Candidate("tehu", "一", "", false));
        List<Candidate> all = TypingModel.combine(words, mappings);
        assertEquals(words.subList(0, 2), all.subList(0, 2));
        assertEquals(mappings, all.subList(2, all.size()));
        assertThrows(UnsupportedOperationException.class, all::clear);
        assertEquals(List.of(words.get(0), mappings.get(0)),
                TypingModel.combine(words.subList(0, 1), mappings.subList(0, 1)));
        Candidate sameLabel = new Candidate("teh", "the", "my mapping", true);
        List<Candidate> collision = TypingModel.combine(words, List.of(sameLabel));
        assertSame(words.get(0), collision.get(0));
        assertSame(sameLabel, collision.get(2));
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
