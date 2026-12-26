package org.weboard.ime.data;

import android.content.ClipData;
import android.os.Build;
import android.text.SpannableString;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.util.Patterns;
import android.view.textclassifier.TextLinks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Exact, UTF-16 ranges into the copied text. No URL is opened or normalized. */
public final class ClipParts {
    private ClipParts() {}
    public static final int LIMIT = 12;
    public record Part(int start, int end, String kind) {
        public boolean valid(String text) { return start >= 0 && end > start && end <= text.length(); }
        public String text(String source) { return source.substring(start, end); }
    }
    private static final Pattern STREET = Pattern.compile(
            "\\b\\d{1,6}[ \\t]+(?:[\\p{L}\\d.'’-]{1,30}[ \\t]+){1,6}"
            + "(?:avenue|ave|boulevard|blvd|circle|court|ct|drive|dr|lane|ln|parkway|pkwy|place|pl|road|rd|street|st|terrace|way)\\b\\.?"
            + "(?:,[ \\t]*[\\p{L} .'’-]{1,40},[ \\t]*[a-z]{2}[ \\t]+\\d{5}(?:-\\d{4})?)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    public static List<Part> extract(String text, ClipData.Item item) {
        List<Part> parts = new ArrayList<>();
        if (text.isEmpty() || text.length() > ClipboardHistory.MAX_TEXT) return parts;
        if (Build.VERSION.SDK_INT >= 31 && item != null) {
            TextLinks links = item.getTextLinks();
            if (links != null && text.contentEquals(links.getText())) {
                for (TextLinks.TextLink link : links.getLinks()) {
                    if (link.getEntityCount() == 0) continue;
                    String label = switch (link.getEntity(0)) {
                        case "url" -> "URL";
                        case "email" -> "Email";
                        case "phone" -> "Phone";
                        case "address" -> "Address";
                        case "date", "datetime" -> "Date";
                        case "flight" -> "Flight";
                        default -> null;
                    };
                    if (label != null) add(parts, text, new Part(link.getStart(), link.getEnd(), label));
                }
            }
        }
        SpannableString linked = new SpannableString(text);
        Linkify.addLinks(linked, Linkify.EMAIL_ADDRESSES | Linkify.WEB_URLS);
        for (URLSpan span : linked.getSpans(0, linked.length(), URLSpan.class)) {
            int start = linked.getSpanStart(span), end = linked.getSpanEnd(span);
            boolean email = span.getURL().startsWith("mailto:");
            if (!email) {
                // Linkify can stop at a word boundary before a trailing slash when
                // the URL is followed by whitespace. Keep that slash as copied.
                while (end < text.length() && text.charAt(end) == '/') end++;
                while (end > start && ".,;!:".indexOf(text.charAt(end - 1)) >= 0) end--;
                if (end > start && text.charAt(end - 1) == ')' &&
                        text.substring(start, end).chars().filter(c -> c == ')').count()
                        > text.substring(start, end).chars().filter(c -> c == '(').count()) end--;
            }
            add(parts, text, new Part(start, end, email ? "Email" : "URL"));
        }
        Matcher addresses = STREET.matcher(text);
        while (parts.size() < LIMIT && addresses.find()) {
            add(parts, text, new Part(addresses.start(), addresses.end(), "Address"));
        }
        Matcher phones = Patterns.PHONE.matcher(text);
        while (parts.size() < LIMIT && phones.find()) {
            String value = phones.group();
            long digits = value.chars().filter(Character::isDigit).count();
            if (digits >= 7 && digits <= 15 && !ISO_DATE.matcher(value).matches()) {
                add(parts, text, new Part(phones.start(), phones.end(), "Phone"));
            }
        }
        parts.sort(Comparator.comparingInt(Part::start));
        return Collections.unmodifiableList(parts);
    }

    private static void add(List<Part> parts, String source, Part part) {
        if (parts.size() >= LIMIT || !part.valid(source) || part.end - part.start == source.length()) return;
        for (Part previous : parts) {
            if (previous.start < part.end && part.start < previous.end) return;
            if (previous.text(source).equals(part.text(source))) return;
        }
        parts.add(part);
    }
}
