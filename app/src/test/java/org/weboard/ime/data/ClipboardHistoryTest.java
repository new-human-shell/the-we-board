package org.weboard.ime.data;

import android.content.ClipData;
import android.content.Context;
import android.os.PersistableBundle;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Set;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ClipboardHistoryTest {
    private final long start = 10 * ClipboardHistory.LIFETIME;
    private Context context;
    private ClipboardHistory history;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        new ImePreferences(context).shared().edit().clear().commit();
        context.getSharedPreferences("weboard_clipboard", Context.MODE_PRIVATE).edit().clear().commit();
        history = new ClipboardHistory(context);
    }

    private static ClipData copied(String text, long at) {
        ClipData clip = ClipData.newPlainText("clip", text);
        ReflectionHelpers.setField(clip.getDescription(), "mTimeStamp", at);
        return clip;
    }

    @Test public void legacyPinMigratesOnceAndRemainsEditableBeyondExpiry() {
        var settings = new ImePreferences(context).shared();
        settings.edit().putString("pinned_clip", "old pin").commit();
        ClipboardHistory.Clip pin = history.clips(start).get(0);
        assertTrue(pin.pinned());
        assertFalse(settings.contains("pinned_clip"));
        history = new ClipboardHistory(context);
        assertEquals(1, history.clips(start + ClipboardHistory.LIFETIME).size());
        assertTrue(history.edit(pin.id(), "edited", start));
        assertEquals("edited", history.find(pin.id(), start + ClipboardHistory.LIFETIME).text());
    }

    @Test public void bulkActionsAndDeletionWatermarkSurviveReopening() {
        history.capture(copied("one", start), start, false);
        ClipData latest = copied("two", start + 1);
        history.capture(latest, start + 1, false);
        var clips = history.clips(start + 1);
        Set<String> both = Set.of(clips.get(0).id(), clips.get(1).id());
        history.change(both, true, start + 2);
        assertTrue(history.clips(start + 2).stream().allMatch(ClipboardHistory.Clip::pinned));
        history.change(both, false, start + 3);
        assertTrue(history.clips(start + 3).stream().noneMatch(ClipboardHistory.Clip::pinned));
        history.change(both, null, start + 4);
        history = new ClipboardHistory(context);
        history.capture(latest, start + 5, false);
        assertTrue(history.clips(start + 5).isEmpty());
    }

    @Test public void recordingIgnoresSensitiveExpiredOversizedAndPreviouslyClearedText() {
        ClipData secret = copied("secret", start);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        secret.getDescription().setExtras(extras);
        history.capture(secret, start, false);
        history.capture(secret, start, true);
        history.capture(copied("long ago", start - ClipboardHistory.LIFETIME), start, false);
        history.capture(copied("x".repeat(ClipboardHistory.MAX_TEXT + 1), start), start, false);
        assertTrue(history.clips(start).isEmpty());
        history.capture(copied("pin", start), start, true);
        ClipData recent = copied("recent", start + 1);
        history.capture(recent, start + 1, false);
        history.clear(false, start + 3);
        history.capture(recent, start + 4, false);
        assertEquals(1, history.clips(start + 4).size());
        assertEquals("pin", history.clips(start + 4).get(0).text());
    }

    @Test public void editingAndDeletingAPinDoesNotReplayItsOriginalSystemClip() {
        ClipData original = copied("original", start);
        history.capture(original, start, true);
        String id = history.clips(start).get(0).id();
        assertTrue(history.edit(id, "changed", start + 1));
        history.capture(original, start + 2, false);
        assertEquals(1, history.clips(start + 2).size());
        assertEquals("changed", history.find(id, start + 2).text());
        history.change(Set.of(id), null, start + 3);
        history.capture(original, start + 4, false);
        assertTrue(history.clips(start + 4).isEmpty());
    }

    @Test public void skipsBadRowsWithoutLosingLaterPinsAndPreservesUnreadableStoreOnRead() {
        var storage = context.getSharedPreferences("weboard_clipboard", Context.MODE_PRIVATE);
        storage.edit().putString("entries", "[[],[\"id1\",\"text\",12,true],false]").commit();
        assertEquals("text", history.find("id1", start).text());
        storage.edit().putString("entries", "{bad").commit();
        assertTrue(history.clips(start).isEmpty());
        assertEquals("{bad", storage.getString("entries", ""));
    }

    @Test public void expiresAtOneHourAndCapsFortyDistinctRecentClips() {
        for (int i = 0; i <= 40; i++) history.capture(copied("item" + i, start + i), start + i, false);
        history.capture(copied("item40", start + 41), start + 41, false);
        assertEquals(40, history.clips(start + 41).size());
        assertEquals("item40", history.clips(start + 41).get(0).text());
        assertEquals(1, history.clips(start + 40 + ClipboardHistory.LIFETIME).size());
        assertTrue(history.clips(start + 41 + ClipboardHistory.LIFETIME).isEmpty());
    }
}
