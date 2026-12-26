#pragma once
#include <cstdint>
#include <cstring>

namespace dictation {
// Shorten only sustained digital silence in the in-memory decoder input. Keep
// normal pauses and every sample outside the +/-1 PCM noise floor unchanged.
inline int compactDigitalSilence(int16_t *pcm, int count, int sampleRate) {
    int output = 0;
    int run = 0;
    for (int i = 0; i <= count; ++i) {
        if (i < count && pcm[i] >= -1 && pcm[i] <= 1) {
            ++run;
            continue;
        }
        const int keep = run >= sampleRate * 12 ? sampleRate : run;
        if (keep > 0 && output != i - run)
            std::memmove(pcm + output, pcm + i - run, keep * sizeof(int16_t));
        output += keep;
        if (i < count) pcm[output++] = pcm[i];
        run = 0;
    }
    return output;
}
}
