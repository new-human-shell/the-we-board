package org.weboard.ime.data;

import static org.junit.Assert.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.weboard.core.Candidate;

import java.util.List;
import java.util.stream.Collectors;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class EmojiSuggestionsTest {
    private final EmojiSuggestions suggestions = new EmojiSuggestions(RuntimeEnvironment.getApplication());

    private List<String> outputs(String language, String token) {
        return suggestions.suggest(language, token).stream().map(candidate -> candidate.output)
                .collect(Collectors.toList());
    }

    @Test public void cakeOffersBothFullyQualifiedImagesWithTheOriginalTriggerAndNames() {
        List<Candidate> cake = suggestions.suggest("en-US", "Cake");
        assertEquals(List.of("🍰", "🎂"), outputs("en-US", "Cake"));
        assertEquals("Cake", cake.get(0).trigger);
        assertEquals("shortcake", cake.get(0).comment);
        assertEquals("birthday cake", cake.get(1).comment);
    }

    @Test public void commonNounsAndConversationalSynonymsGiveSpecificResults() {
        assertEquals(List.of("🍕"), outputs("en-GB", "PIZZA"));
        assertEquals(List.of("🐕", "🐶"), outputs("en", "dog"));
        assertEquals(List.of("☕"), outputs("en-US", "coffee"));
        assertEquals(List.of("❤️", "🥰"), outputs("en-US", "love"));
        assertEquals(List.of("😂", "🤣"), outputs("en-US", "lol"));
        assertEquals("☀️", outputs("en-US", "sun").get(0));
        assertEquals("🪼", outputs("en-US", "jellyfish").get(0));
    }

    @Test public void partialNoisyAndOtherLanguageTokensOfferNoEmoji() {
        for (String token : List.of("", "c", "cak", "cake!", "teh", "the", "have", "typical", "expert")) {
            assertTrue(token, outputs("en-US", token).isEmpty());
        }
        assertTrue(outputs("de-DE", "Cake").isEmpty());
        assertTrue(outputs("enochian", "cake").isEmpty());
        assertTrue(outputs(null, "cake").isEmpty());
    }
}
