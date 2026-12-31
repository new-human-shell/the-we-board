package org.weboard.ime.data;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;

/** Optional evidence for completions outside the short next-word lists. Worker only. */
final class EnglishPairs {
    static final int MAX_BONUS = 40;
    private static final EnglishPairs EMPTY = new EnglishPairs(0, 0);
    private final int[] start, entries;

    private EnglishPairs(int words, int pairs) {
        start = new int[words + 1];
        entries = new int[pairs];
    }

    static EnglishPairs load(TypingModel.Assets assets, int words, long checksum) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(assets.open("typing/english-pairs.bin.gzip"), 16384), 16384))) {
            // A word list update changes the row IDs. Ignore a stale or incomplete supplement.
            if (in.readInt() != 0x57425031 || in.readInt() != (int) checksum || in.readInt() != words) return EMPTY;
            int pairs = in.readInt();
            if (pairs <= 0 || pairs > 500000) return EMPTY;
            EnglishPairs result = new EnglishPairs(words, pairs);
            int previous = -1, last = -1, count = 0;
            while (count < pairs) {
                int entry = in.readInt();
                if (entry < 0) {
                    int row = entry & Integer.MAX_VALUE;
                    if (row <= previous || row >= words) return EMPTY;
                    Arrays.fill(result.start, previous + 1, row + 1, count);
                    previous = row;
                    last = -1;
                } else {
                    int word = entry >>> 8;
                    if (previous < 0 || word <= last || word >= words || (entry & 255) > MAX_BONUS) return EMPTY;
                    result.entries[count++] = entry;
                    last = word;
                }
            }
            if (in.read() != -1) return EMPTY;
            Arrays.fill(result.start, previous + 1, result.start.length, pairs);
            return result;
        } catch (IOException unavailable) {
            return EMPTY;
        }
    }

    int bonus(int previous, int word) {
        if (previous < 0 || previous >= start.length - 1) return 0;
        int lo = start[previous], hi = start[previous + 1];
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            int id = entries[mid] >>> 8;
            if (id < word) lo = mid + 1;
            else if (id > word) hi = mid;
            else return entries[mid] & 255;
        }
        return 0;
    }
}
