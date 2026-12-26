#include "dictation_pcm.h"
#include "whisper.h"
#include <jni.h>
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <fstream>
#include <memory>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>

namespace {
using StopFlag = std::atomic<bool>;
constexpr int sampleRate = 16000;

std::string path(JNIEnv *env, jstring value) {
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) throw std::runtime_error("Could not open dictation");
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool stopped(void *flag) { return static_cast<StopFlag *>(flag)->load(); }

// The recorder owns the WAV format: a canonical 44-byte header, mono PCM16 at 16 kHz.
std::string decode(const std::string &model, const std::string &recording, StopFlag *stop) {
    std::ifstream audio(recording, std::ios::binary | std::ios::ate);
    const auto size = static_cast<std::streamoff>(audio.tellg());
    if (size <= 44 || (size - 44) % 2) throw std::runtime_error("Empty or incomplete recording");
    audio.seekg(0);
    char header[44];
    audio.read(header, sizeof header);
    if (std::string(header, 4) != "RIFF" || std::string(header + 8, 4) != "WAVE" ||
        std::string(header + 36, 4) != "data" || header[20] != 1 || header[22] != 1 ||
        static_cast<unsigned char>(header[24]) != 0x80 || header[25] != 0x3e || header[34] != 16)
        throw std::runtime_error("Unrecognized recording format");

    auto options = whisper_context_default_params();
    options.use_gpu = false;
    std::unique_ptr<whisper_context, decltype(&whisper_free)> ctx(
        whisper_init_from_file_with_params(model.c_str(), options), whisper_free);
    if (!ctx) throw std::runtime_error("Could not open the speech model");
    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::clamp(static_cast<int>(std::thread::hardware_concurrency()), 1, 4);
    params.language = "auto";
    params.print_progress = params.print_realtime = params.print_timestamps = false;
    params.print_special = false;
    params.no_context = true;
    params.abort_callback = stopped;
    params.abort_callback_user_data = stop;

    const int64_t total = (size - 44) / 2;
    std::string transcript;
    for (int64_t start = 0; start < total;) {
        if (stopped(stop)) throw std::runtime_error("Canceled");
        // Bound memory on long recordings. Select a quiet 300ms interval near the end
        // of each block and read from exactly that sample on the following pass.
        int count = static_cast<int>(std::min<int64_t>(sampleRate * 240, total - start));
        std::vector<int16_t> pcm(count);
        audio.seekg(44 + 2 * start);
        if (!audio.read(reinterpret_cast<char *>(pcm.data()), count * 2))
            throw std::runtime_error("Could not read the complete recording");
        if (start + count < total) {
            int end = count;
            double lowest = 1e30;
            for (int i = count - 10 * sampleRate; i + 4800 <= count; i += 320) {
                double energy = 0;
                for (int j = 0; j < 4800; ++j) energy += double(pcm[i+j]) * pcm[i+j];
                if (energy <= lowest) { lowest = energy; end = i + 2400; }
            }
            count = end;
        }
        // Digital silence needs no recognition (and should never produce invented words).
        if (std::all_of(pcm.begin(), pcm.begin() + count, [](int16_t v) { return v >= -1 && v <= 1; })) {
            start += count;
            continue;
        }
        const int kept = dictation::compactDigitalSilence(pcm.data(), count, sampleRate);
        std::vector<float> samples(std::max(kept, sampleRate + 1600), 0);
        std::transform(pcm.begin(), pcm.begin() + kept, samples.begin(),
                       [](int16_t value) { return value / 32768.f; });
        if (whisper_full(ctx.get(), params, samples.data(), static_cast<int>(samples.size())) != 0 || stopped(stop))
            throw std::runtime_error("Transcription interrupted");
        for (int i = 0; i < whisper_full_n_segments(ctx.get()); ++i)
            transcript += whisper_full_get_segment_text(ctx.get(), i);
        start += count;
    }
    return transcript;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_weboard_ime_speech_SpeechDecoder_newJob(JNIEnv *, jclass) {
    return reinterpret_cast<jlong>(new StopFlag(false));
}
extern "C" JNIEXPORT void JNICALL
Java_org_weboard_ime_speech_SpeechDecoder_stopJob(JNIEnv *, jclass, jlong job) {
    reinterpret_cast<StopFlag *>(job)->store(true);
}
extern "C" JNIEXPORT void JNICALL
Java_org_weboard_ime_speech_SpeechDecoder_freeJob(JNIEnv *, jclass, jlong job) {
    delete reinterpret_cast<StopFlag *>(job);
}
extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_weboard_ime_speech_SpeechDecoder_decode(JNIEnv *env, jclass, jlong job,
                                                jstring model, jstring recording) {
    try {
        auto words = decode(path(env, model), path(env, recording), reinterpret_cast<StopFlag *>(job));
        jbyteArray bytes = env->NewByteArray(static_cast<jsize>(words.size()));
        if (bytes) env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(words.size()),
                                         reinterpret_cast<const jbyte *>(words.data()));
        return bytes;
    } catch (const std::exception &e) {
        if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/io/IOException"), e.what());
        return nullptr;
    }
}
