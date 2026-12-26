package org.weboard.ime.data;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Private to the keyboard. All access takes place on the app's main thread. */
public final class ClipboardHistory {
    public static final String ENABLED = "clipboard_history_enabled";
    public static final int MAX_TEXT = 8192;
    public static final long LIFETIME = 60 * 60 * 1000L;
    private static final int MAX_RECENT = 40;
    private static final int MAX_IMAGES = 12;
    public record Clip(String id, String text, long time, boolean pinned, List<ClipParts.Part> parts, boolean screenshot, boolean screenshotOnly) {
        public Clip(String id, String text, long time, boolean pinned, List<ClipParts.Part> parts) {
            this(id, text, time, pinned, parts, false, false);
        }
        public Clip(String id, String text, long time, boolean pinned) {
            this(id, text, time, pinned, ClipParts.extract(text, null));
        }
        public boolean image() { return text.isEmpty() && ClipboardImages.type(id) != null; }
    }
    private final Context context;
    private final SharedPreferences data, settings;

    public ClipboardHistory(Context context) {
        this.context = context.getApplicationContext();
        data = context.getSharedPreferences("weboard_clipboard", Context.MODE_PRIVATE);
        settings = new ImePreferences(context).shared();
    }

    public List<Clip> clips(long now) {
        List<Clip> clips = new ArrayList<>();
        String legacy = settings.getString("pinned_clip", "");
        boolean changed = false;
        JSONArray rows;
        try {
            rows = new JSONArray(data.getString("entries", "[]"));
        } catch (JSONException | ClassCastException invalidStore) {
            // Reading the keyboard must not overwrite an unreadable store.
            return clips;
        }
        for (int i = 0; i < rows.length(); i++) {
            try {
                JSONArray row = rows.getJSONArray(i);
                String text = row.getString(1);
                JSONArray ranges = row.optJSONArray(4);
                List<ClipParts.Part> parts;
                if (ranges == null) {
                    parts = ClipParts.extract(text, null);
                    changed = true;
                } else {
                    parts = new ArrayList<>();
                    for (int j = 0; j < Math.min(ranges.length(), ClipParts.LIMIT); j++) {
                        JSONArray range = ranges.optJSONArray(j);
                        if (range == null) continue;
                        ClipParts.Part part = new ClipParts.Part(range.optInt(0, -1), range.optInt(1, -1), range.optString(2));
                        if (part.valid(text)) parts.add(part);
                    }
                }
                Clip clip = new Clip(row.getString(0), text, row.getLong(2), row.getBoolean(3), parts, row.optBoolean(5), row.optBoolean(6));
                if (clip.pinned || clip.time > now - LIFETIME) clips.add(clip);
                else {
                    if (clip.image()) ClipboardImages.remove(context, clip.id);
                    changed = true;
                }
            } catch (JSONException invalidRow) {
                changed = true;
            }
        }
        if (!legacy.isEmpty() && !data.getBoolean("legacy_migrated", false)) {
            clips.add(0, new Clip(UUID.randomUUID().toString(), legacy, now, true));
            // Commit the copy before removing the only older copy.
            if (write(clips).putBoolean("legacy_migrated", true).commit()) {
                settings.edit().remove("pinned_clip").apply();
            }
        } else if (changed) write(clips).apply();
        return clips;
    }

    private SharedPreferences.Editor write(List<Clip> clips) {
        JSONArray rows = new JSONArray();
        for (Clip clip : clips) {
            JSONArray ranges = new JSONArray();
            for (ClipParts.Part part : clip.parts) ranges.put(new JSONArray().put(part.start()).put(part.end()).put(part.kind()));
            rows.put(new JSONArray().put(clip.id).put(clip.text).put(clip.time).put(clip.pinned).put(ranges).put(clip.screenshot).put(clip.screenshotOnly));
        }
        return data.edit().putString("entries", rows.toString());
    }

    public static boolean sensitive(ClipDescription description) {
        return description == null || description.getExtras() != null &&
                description.getExtras().getBoolean("android.content.extra.IS_SENSITIVE");
    }

    public long imageGeneration() { return data.getLong("image_generation", 0); }

    public Clip capturedImage(long timestamp, long now) {
        if (data.getLong("last_image_time", -1) != timestamp) return null;
        return find(data.getString("last_image_id", ""), now);
    }

    public long lastSeen() { return data.getLong("seen", 0); }

    public void ignoreThrough(long time) {
        if (time > lastSeen()) data.edit().putLong("seen", time).apply();
    }

    public void capture(ClipData clip, long now, boolean pin) {
        if (clip == null || clip.getItemCount() == 0 || sensitive(clip.getDescription())) return;
        long timestamp = clip.getDescription().getTimestamp();
        if (!pin && (timestamp <= lastSeen() || timestamp <= now - LIFETIME)) return;
        CharSequence raw = clip.getItemAt(0).getText();
        if (raw == null || raw.length() == 0 || raw.length() > MAX_TEXT) return;
        String text = raw.toString();
        List<Clip> items = clips(now);
        Clip found = null;
        for (Clip item : items) if (item.text.equals(text)) { found = item; break; }
        if (found != null) items.remove(found);
        items.add(0, new Clip(found == null ? UUID.randomUUID().toString() : found.id, text,
                pin ? now : timestamp, pin || found != null && found.pinned, ClipParts.extract(text, clip.getItemAt(0))));
        trimRecent(items);
        write(items).putLong("seen", Math.max(lastSeen(), timestamp)).apply();
    }

    private void trimRecent(List<Clip> items) {
        int recent = 0;
        for (var it = items.iterator(); it.hasNext();) {
            Clip c = it.next();
            if (!c.pinned && ++recent > MAX_RECENT) {
                it.remove();
                if (c.image()) ClipboardImages.remove(context, c.id);
            }
        }
    }

    public boolean addImage(String id, long copiedAt, boolean pinned, long now) {
        return saveImage(id, copiedAt, pinned, now, false) != null;
    }

    public Clip saveImage(String id, long copiedAt, boolean pinned, long now, boolean screenshot) {
        if (ClipboardImages.type(id) == null || !ClipboardImages.file(context, id).isFile()
                || !pinned && copiedAt <= now - LIFETIME) return null;
        List<Clip> items = clips(now);
        String hash = ClipboardImages.digest(id);
        Clip saved = new Clip(id, "", copiedAt, pinned, java.util.Collections.emptyList(), screenshot, screenshot);
        if (!hash.isEmpty()) {
            for (var it = items.iterator(); it.hasNext();) {
                Clip existing = it.next();
                if (!existing.image() || !hash.equals(ClipboardImages.digest(existing.id))) continue;
                it.remove();
                if (!existing.id.equals(id)) ClipboardImages.remove(context, id);
                saved = new Clip(existing.id, "", Math.max(copiedAt, existing.time), pinned || existing.pinned,
                        existing.parts, screenshot || existing.screenshot, screenshot && existing.screenshotOnly);
                break;
            }
        }
        int images = 0;
        Clip oldest = null;
        for (Clip c : items) {
            if (!c.image()) continue;
            images++;
            if (!c.pinned && (oldest == null || c.time < oldest.time)) oldest = c;
        }
        if (images >= MAX_IMAGES) {
            if (oldest == null) return null;
            items.remove(oldest);
            ClipboardImages.remove(context, oldest.id);
        }
        int position = 0;
        while (position < items.size() && items.get(position).time > saved.time) position++;
        items.add(position, saved);
        trimRecent(items);
        SharedPreferences.Editor editor = write(items);
        if (!screenshot) editor.putLong("seen", Math.max(lastSeen(), copiedAt))
                .putLong("last_image_time", copiedAt).putString("last_image_id", saved.id);
        editor.apply();
        return saved;
    }

    public void clearRecentScreenshots(long now) {
        List<Clip> items = clips(now);
        if (items.removeIf(c -> {
            if (!c.screenshotOnly || c.pinned) return false;
            ClipboardImages.remove(context, c.id);
            return true;
        })) write(items).apply();
    }

    // Provider reads must never mutate history from a Binder thread.
    boolean readableImage(String id, long now) {
        try {
            JSONArray rows = new JSONArray(data.getString("entries", "[]"));
            for (int i = 0; i < rows.length(); i++) {
                JSONArray row = rows.optJSONArray(i);
                if (row != null && id.equals(row.optString(0)) && row.optString(1).isEmpty())
                    return row.optBoolean(3) || row.optLong(2) > now - LIFETIME;
            }
        } catch (JSONException | ClassCastException invalid) { /* No readable clip. */ }
        return false;
    }

    public Clip find(String id, long now) {
        for (Clip item : clips(now)) if (item.id.equals(id)) return item;
        return null;
    }

    public void updateClassification(ClipData data, long now) {
        if (data == null || data.getItemCount() == 0 || sensitive(data.getDescription())) return;
        ClipData.Item item = data.getItemAt(0);
        CharSequence raw = item.getText();
        if (raw == null || raw.length() > MAX_TEXT) return;
        List<Clip> items = clips(now);
        for (int i = 0; i < items.size(); i++) {
            Clip old = items.get(i);
            if (old.time != data.getDescription().getTimestamp() || !old.text.contentEquals(raw)) continue;
            List<ClipParts.Part> enriched = ClipParts.extract(old.text, item);
            if (!old.parts.equals(enriched)) {
                items.set(i, new Clip(old.id, old.text, old.time, old.pinned, enriched));
                write(items).apply();
            }
            return;
        }
    }

    public String resolve(Clip displayed, ClipParts.Part part, long now) {
        Clip current = find(displayed.id, now);
        if (current == null || !current.text.equals(displayed.text)) return null;
        if (part == null) return current.text;
        return part.valid(current.text) && current.parts.contains(part) ? part.text(current.text) : null;
    }

    public void change(Set<String> ids, Boolean pinned, long now) {
        List<Clip> items = clips(now);
        for (var it = items.listIterator(); it.hasNext();) {
            Clip c = it.next();
            if (!ids.contains(c.id)) continue;
            if (pinned == null) {
                it.remove();
                if (c.image()) ClipboardImages.remove(context, c.id);
            }
            else if (pinned != c.pinned) it.set(new Clip(c.id, c.text, now, pinned, c.parts, c.screenshot, c.screenshotOnly));
        }
        write(items).apply();
    }

    public boolean edit(String id, String text, long now) {
        if (text.isEmpty() || text.length() > MAX_TEXT) return false;
        List<Clip> items = clips(now);
        for (var it = items.listIterator(); it.hasNext();) {
            Clip c = it.next();
            if (c.id.equals(id) && !c.image()) {
                it.set(new Clip(id, text, now, c.pinned));
                write(items).apply();
                return true;
            }
        }
        return false;
    }

    public void clear(boolean pinned, long now) {
        List<Clip> items = clips(now);
        items.removeIf(c -> {
            if (c.pinned != pinned) return false;
            if (c.image()) ClipboardImages.remove(context, c.id);
            return true;
        });
        write(items).putLong("seen", Math.max(now, lastSeen()))
                .putLong("image_generation", imageGeneration() + 1).apply();
    }
}
