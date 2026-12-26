package org.weboard.ime.data;

import android.content.ClipData;
import android.content.Context;
import android.view.textclassifier.TextLinks;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ClipPartsTest {
    @Test public void usesExactSourceTextAndOmitsDuplicateOrFullClip() {
        String text = "🙂 mail Fox@Example.com, see https://example.org/a?q=42, tel +1 (512) 555-0142. Visit 140 Pine St, Austin, TX 78701.";
        List<String> values = new ArrayList<>();
        for (ClipParts.Part part : ClipParts.extract(text, null)) values.add(part.text(text));
        assertEquals(List.of("Fox@Example.com", "https://example.org/a?q=42", "+1 (512) 555-0142",
                "140 Pine St, Austin, TX 78701"), values);
        assertTrue(ClipParts.extract("Fox@Example.com", null).isEmpty());
        String repeated = "Eat. https://example.org/ and https://example.org/";
        List<ClipParts.Part> unique = ClipParts.extract(repeated, null);
        assertEquals(1, unique.size());
        assertEquals("https://example.org/", unique.get(0).text(repeated));
    }

    @Test public void platformClassificationHandlesOtherScriptsAndIsBoundToOriginalText() {
        String text = "Meet in 東京都渋谷区 tomorrow";
        int start = text.indexOf("東京");
        TextLinks links = new TextLinks.Builder(text)
                .addLink(start, start + "東京都渋谷区".length(), Map.of("address", .92f)).build();
        ClipData.Item item = new ClipData.Item(text) {
            @Override public TextLinks getTextLinks() { return links; }
        };
        assertEquals("東京都渋谷区", ClipParts.extract(text, item).get(0).text(text));
        assertTrue(ClipParts.extract("wrong text", item).isEmpty());
    }

    @Test public void persistedRangesRefuseEditedRemovedOrStaleClips() {
        Context context = RuntimeEnvironment.getApplication();
        ClipboardHistory history = new ClipboardHistory(context);
        long now = System.currentTimeMillis();
        String text = "Email me at Me@Example.com";
        history.capture(ClipData.newPlainText("test", text), now, true);
        ClipboardHistory.Clip saved = new ClipboardHistory(context).clips(now).get(0);
        ClipParts.Part mail = saved.parts().get(0);
        assertEquals("Me@Example.com", history.resolve(saved, mail, now));
        assertNull(history.resolve(saved, new ClipParts.Part(0, 5, "Email"), now));
        assertTrue(history.edit(saved.id(), "See https://example.org", now));
        assertNull(history.resolve(saved, mail, now));
        assertNull(history.resolve(saved, null, now));
        ClipboardHistory.Clip edited = history.find(saved.id(), now);
        assertEquals("https://example.org", history.resolve(edited, edited.parts().get(0), now));
        history.clear(true, now);
        assertNull(history.resolve(edited, edited.parts().get(0), now));
    }
}
