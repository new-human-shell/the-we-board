// Run with: c++ -std=c++17 tests/dictation-pcm.cpp -o /tmp/dictation-pcm && /tmp/dictation-pcm
#include "../app/src/main/cpp/dictation_pcm.h"
#include <cassert>
#include <vector>

constexpr int rate = 10;
using Samples = std::vector<int16_t>;

static Samples compact(Samples samples) {
    samples.resize(dictation::compactDigitalSilence(samples.data(), static_cast<int>(samples.size()), rate));
    return samples;
}

int main() {
    Samples ordinary(12 * rate - 1, 0);
    assert(compact(ordinary) == ordinary);

    Samples quietSpeech(12 * rate, 2);
    quietSpeech.insert(quietSpeech.end(), 12 * rate, -2);
    assert(compact(quietSpeech) == quietSpeech);

    Samples take{9, -43, 31}, expected = take;
    take.insert(take.end(), 30 * rate, 1);
    expected.insert(expected.end(), rate, 1);
    const Samples second{12, 0, -1, 1, -15};
    take.insert(take.end(), second.begin(), second.end());
    expected.insert(expected.end(), second.begin(), second.end());
    take.insert(take.end(), 12 * rate, -1);
    expected.insert(expected.end(), rate, -1);
    assert(compact(take) == expected);
    assert(compact({}).empty());
}
