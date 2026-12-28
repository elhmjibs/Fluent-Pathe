#include "native_transcription.h"

#include "whisper.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <mutex>
#include <new>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

#if defined(__ANDROID__)
#include <android/log.h>
#define FP_LOG_TAG "FluentPathWhisper"
#define FP_LOGI(...) __android_log_print(ANDROID_LOG_INFO, FP_LOG_TAG, __VA_ARGS__)
#define FP_LOGW(...) __android_log_print(ANDROID_LOG_WARN, FP_LOG_TAG, __VA_ARGS__)
#define FP_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, FP_LOG_TAG, __VA_ARGS__)
#else
#define FP_LOGI(...) do { std::fprintf(stderr, "[FP-INFO] "); std::fprintf(stderr, __VA_ARGS__); std::fprintf(stderr, "\n"); } while (0)
#define FP_LOGW(...) do { std::fprintf(stderr, "[FP-WARN] "); std::fprintf(stderr, __VA_ARGS__); std::fprintf(stderr, "\n"); } while (0)
#define FP_LOGE(...) do { std::fprintf(stderr, "[FP-ERR ] "); std::fprintf(stderr, __VA_ARGS__); std::fprintf(stderr, "\n"); } while (0)
#endif

namespace fluentpath {
namespace {

constexpr int kSampleRate = 16000;
// Process long recordings in 5-minute chunks (~19 MB float32 buffer in RAM at a time)
// so peak memory stays controlled on mobile devices even for multi-hour recordings.
constexpr int64_t kMaxChunkSeconds = 300;
constexpr int64_t kMaxChunkSamples = static_cast<int64_t>(kSampleRate) * kMaxChunkSeconds;
constexpr int64_t kMinSamplesToProcess = 1600;  // 0.1 s

std::mutex g_mutex;
whisper_context* g_ctx = nullptr;
std::string g_loaded_path;
std::string g_model_type;
bool g_multilingual = false;
std::atomic<bool> g_cancel_requested{false};
std::once_flag g_log_once;

struct CallbackContext {
    const ProgressCallback* progressCb = nullptr;
    int chunkIndex = 0;
    int chunkCount = 1;
    int lastReported = -1;
};

void whisperLogCallback(ggml_log_level level, const char* text, void* /*user_data*/) {
    if (!text) return;
    if (level == GGML_LOG_LEVEL_ERROR) {
        FP_LOGE("%s", text);
    } else if (level == GGML_LOG_LEVEL_WARN) {
        FP_LOGW("%s", text);
    }
    // Suppress noisy debug/info per-tensor logs to avoid logcat spam.
}

bool abortCallback(void* /*user_data*/) {
    return g_cancel_requested.load(std::memory_order_relaxed);
}

void progressTrampoline(whisper_context* /*ctx*/, whisper_state* /*state*/, int progress, void* user_data) {
    auto* cbCtx = static_cast<CallbackContext*>(user_data);
    if (!cbCtx || !cbCtx->progressCb || !(*cbCtx->progressCb)) return;
    const int clamped = std::max(0, std::min(100, progress));
    const int overall = cbCtx->chunkCount > 0
        ? std::max(0, std::min(100, (cbCtx->chunkIndex * 100 + clamped) / cbCtx->chunkCount))
        : clamped;
    if (overall != cbCtx->lastReported) {
        cbCtx->lastReported = overall;
        (*cbCtx->progressCb)(overall, cbCtx->chunkIndex, cbCtx->chunkCount);
    }
}

void ensureLogInstalled() {
    std::call_once(g_log_once, []() {
        whisper_log_set(whisperLogCallback, nullptr);
    });
}

// Safely escape arbitrary UTF-8 (including occasional broken byte sequences from BPE token pieces)
// into a valid JSON string value with surrounding double quotes.
std::string jsonEscape(const char* raw) {
    if (!raw) return "\"\"";
    std::string out;
    out.reserve(std::strlen(raw) + 8);
    out.push_back('"');

    const unsigned char* p = reinterpret_cast<const unsigned char*>(raw);
    while (*p) {
        const unsigned char c = *p;
        if (c == '"') {
            out.append("\\\"");
            ++p;
        } else if (c == '\\') {
            out.append("\\\\");
            ++p;
        } else if (c == '\b') {
            out.append("\\b");
            ++p;
        } else if (c == '\f') {
            out.append("\\f");
            ++p;
        } else if (c == '\n') {
            out.append("\\n");
            ++p;
        } else if (c == '\r') {
            out.append("\\r");
            ++p;
        } else if (c == '\t') {
            out.append("\\t");
            ++p;
        } else if (c < 0x20) {
            char buf[8];
            std::snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned int>(c));
            out.append(buf);
            ++p;
        } else if (c < 0x80) {
            out.push_back(static_cast<char>(c));
            ++p;
        } else {
            // Validate multi-byte UTF-8 sequence; replace invalid lone bytes with U+FFFD
            size_t seqLen = 0;
            if ((c & 0xE0) == 0xC0) seqLen = 2;
            else if ((c & 0xF0) == 0xE0) seqLen = 3;
            else if ((c & 0xF8) == 0xF0) seqLen = 4;

            bool valid = seqLen >= 2;
            if (valid) {
                for (size_t i = 1; i < seqLen; ++i) {
                    if (p[i] == 0 || (p[i] & 0xC0) != 0x80) {
                        valid = false;
                        break;
                    }
                }
            }
            if (valid) {
                for (size_t i = 0; i < seqLen; ++i) {
                    out.push_back(static_cast<char>(p[i]));
                }
                p += seqLen;
            } else {
                out.append("\xEF\xBF\xBD");  // U+FFFD replacement char
                ++p;
            }
        }
    }

    out.push_back('"');
    return out;
}

std::string formatFloat(float v) {
    if (!std::isfinite(v)) return "0.0";
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%.4f", v);
    return std::string(buf);
}

int clampThreads(int requested) {
    const unsigned hw = std::thread::hardware_concurrency();
    const int maxAllowed = hw > 0 ? std::min(8, static_cast<int>(hw)) : 4;
    if (requested <= 0) {
        return std::max(1, std::min(4, maxAllowed));
    }
    return std::max(1, std::min(requested, maxAllowed));
}

void releaseModelLocked() {
    if (g_ctx != nullptr) {
        whisper_free(g_ctx);
        g_ctx = nullptr;
    }
    g_loaded_path.clear();
    g_model_type.clear();
    g_multilingual = false;
}

}  // namespace

NativeTranscriptionEngine::~NativeTranscriptionEngine() {
    // Keep model ownership explicit via releaseModel(); do not unexpectedly tear down
    // the shared process-level context if a temporary wrapper is destroyed.
}

NativeStatus NativeTranscriptionEngine::loadModel(const std::string& modelPath, std::string& outError) {
    outError.clear();
    if (modelPath.empty()) {
        outError = "Model path is empty.";
        return NativeStatus::INVALID_ARGUMENT;
    }

    ensureLogInstalled();

    // Verify file exists and is non-empty before invoking whisper.cpp
    std::ifstream probe(modelPath, std::ios::binary | std::ios::ate);
    if (!probe.is_open()) {
        outError = "Model file could not be opened: " + modelPath;
        return NativeStatus::FILE_ERROR;
    }
    const std::streamoff size = probe.tellg();
    probe.close();
    if (size < 1024 * 1024) {
        outError = "Model file appears incomplete or corrupted (too small).";
        return NativeStatus::FILE_ERROR;
    }

    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_ctx != nullptr && g_loaded_path == modelPath) {
        return NativeStatus::OK;
    }

    releaseModelLocked();

    try {
        whisper_context_params cparams = whisper_context_default_params();
        cparams.use_gpu = false;
        cparams.flash_attn = false;
        cparams.dtw_token_timestamps = false;

        whisper_context* ctx = whisper_init_from_file_with_params(modelPath.c_str(), cparams);
        if (!ctx) {
            outError = "whisper.cpp failed to initialize model. The file may be corrupted or incompatible.";
            return NativeStatus::INIT_FAILED;
        }

        g_ctx = ctx;
        g_loaded_path = modelPath;
        g_multilingual = whisper_is_multilingual(ctx) != 0;
        const char* typeStr = whisper_model_type_readable(ctx);
        g_model_type = typeStr ? typeStr : "unknown";
        FP_LOGI("Loaded whisper model: type=%s multilingual=%d", g_model_type.c_str(), g_multilingual ? 1 : 0);
        return NativeStatus::OK;
    } catch (const std::bad_alloc&) {
        releaseModelLocked();
        outError = "Insufficient memory to load this Whisper model. Try a smaller model (Base or Tiny).";
        return NativeStatus::OUT_OF_MEMORY;
    } catch (const std::exception& e) {
        releaseModelLocked();
        outError = std::string("Model initialization error: ") + e.what();
        return NativeStatus::INIT_FAILED;
    }
}

void NativeTranscriptionEngine::releaseModel() {
    std::lock_guard<std::mutex> lock(g_mutex);
    releaseModelLocked();
}

NativeModelInfo NativeTranscriptionEngine::getModelInfo() const {
    std::lock_guard<std::mutex> lock(g_mutex);
    NativeModelInfo info;
    info.loaded = (g_ctx != nullptr);
    info.multilingual = g_multilingual;
    info.modelType = g_model_type;
    info.modelPath = g_loaded_path;
    info.whisperVersion = getEngineVersion();
    info.systemInfo = getEngineSystemInfo();
    return info;
}

void NativeTranscriptionEngine::requestCancel() {
    g_cancel_requested.store(true, std::memory_order_relaxed);
}

bool NativeTranscriptionEngine::isCancelRequested() const {
    return g_cancel_requested.load(std::memory_order_relaxed);
}

NativeStatus NativeTranscriptionEngine::transcribePcmFile(
    const std::string& pcmFilePath,
    const std::string& language,
    bool autoDetect,
    int nThreads,
    bool useTokenTimestamps,
    const ProgressCallback& onProgress,
    std::string& outJson,
    std::string& outError
) {
    outJson.clear();
    outError.clear();
    g_cancel_requested.store(false, std::memory_order_relaxed);

    if (pcmFilePath.empty()) {
        outError = "PCM audio path is empty.";
        return NativeStatus::INVALID_ARGUMENT;
    }

    std::ifstream pcmFile(pcmFilePath, std::ios::binary | std::ios::ate);
    if (!pcmFile.is_open()) {
        outError = "Could not open preprocessed audio file.";
        return NativeStatus::FILE_ERROR;
    }

    const std::streamoff totalBytes = pcmFile.tellg();
    if (totalBytes <= 0 || (totalBytes % static_cast<std::streamoff>(sizeof(float))) != 0) {
        outError = "Preprocessed audio file is empty or malformed.";
        return NativeStatus::FILE_ERROR;
    }

    const int64_t totalSamples = static_cast<int64_t>(totalBytes) / static_cast<int64_t>(sizeof(float));
    if (totalSamples < kMinSamplesToProcess) {
        outError = "Audio clip is too short to transcribe (minimum 0.1 seconds).";
        return NativeStatus::INVALID_ARGUMENT;
    }

    pcmFile.seekg(0, std::ios::beg);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_ctx == nullptr) {
        outError = "No Whisper model is currently loaded.";
        return NativeStatus::MODEL_NOT_LOADED;
    }

    const auto startWall = std::chrono::steady_clock::now();
    const int64_t totalDurationMs = (totalSamples * 1000LL) / kSampleRate;
    const int chunkCount = static_cast<int>((totalSamples + kMaxChunkSamples - 1) / kMaxChunkSamples);
    const int threads = clampThreads(nThreads);

    std::string effectiveLang;
    bool effectiveAutoDetect = false;
    if (!g_multilingual) {
        effectiveLang = "en";
        effectiveAutoDetect = false;
    } else if (autoDetect || language.empty() || language == "auto") {
        effectiveLang = "auto";
        effectiveAutoDetect = true;
    } else {
        const int langId = whisper_lang_id(language.c_str());
        if (langId >= 0) {
            effectiveLang = language;
            effectiveAutoDetect = false;
        } else {
            effectiveLang = "auto";
            effectiveAutoDetect = true;
        }
    }

    std::string detectedLangCode = effectiveAutoDetect ? "" : effectiveLang;
    std::ostringstream segmentsJson;
    bool firstSegment = true;

    try {
        std::vector<float> chunkBuffer;
        int64_t samplesReadTotal = 0;
        const whisper_token eotToken = whisper_token_eot(g_ctx);

        for (int chunkIdx = 0; chunkIdx < chunkCount; ++chunkIdx) {
            if (g_cancel_requested.load(std::memory_order_relaxed)) {
                outError = "Transcription cancelled by user.";
                return NativeStatus::CANCELLED;
            }

            const int64_t remaining = totalSamples - samplesReadTotal;
            const int64_t chunkSamples = std::min(remaining, kMaxChunkSamples);
            if (chunkSamples <= 0) break;

            chunkBuffer.resize(static_cast<size_t>(chunkSamples));
            pcmFile.read(
                reinterpret_cast<char*>(chunkBuffer.data()),
                static_cast<std::streamsize>(chunkSamples * static_cast<int64_t>(sizeof(float)))
            );
            if (!pcmFile) {
                outError = "Failed reading preprocessed PCM audio chunk.";
                return NativeStatus::FILE_ERROR;
            }

            // Guard against NaN/Inf samples
            for (float& s : chunkBuffer) {
                if (!std::isfinite(s)) s = 0.0f;
            }

            const int64_t chunkOffsetMs = (samplesReadTotal * 1000LL) / kSampleRate;
            samplesReadTotal += chunkSamples;

            CallbackContext cbCtx;
            cbCtx.progressCb = onProgress ? &onProgress : nullptr;
            cbCtx.chunkIndex = chunkIdx;
            cbCtx.chunkCount = chunkCount;

            whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
            params.n_threads = threads;
            params.translate = false;
            params.no_context = false;
            params.no_timestamps = false;
            params.single_segment = false;
            params.print_special = false;
            params.print_progress = false;
            params.print_realtime = false;
            params.print_timestamps = false;
            params.suppress_blank = true;
            params.suppress_nst = true;
            params.token_timestamps = useTokenTimestamps;
            params.thold_pt = 0.01f;
            params.thold_ptsum = 0.01f;
            params.max_len = 0;
            params.split_on_word = true;
            params.language = effectiveAutoDetect ? "auto" : effectiveLang.c_str();
            params.detect_language = false;  // Passing "auto" triggers auto-detect + full decode.
            params.progress_callback = onProgress ? progressTrampoline : nullptr;
            params.progress_callback_user_data = onProgress ? &cbCtx : nullptr;
            params.abort_callback = abortCallback;
            params.abort_callback_user_data = nullptr;

            const int rc = whisper_full(
                g_ctx,
                params,
                chunkBuffer.data(),
                static_cast<int>(chunkSamples)
            );

            if (g_cancel_requested.load(std::memory_order_relaxed)) {
                outError = "Transcription cancelled by user.";
                return NativeStatus::CANCELLED;
            }
            if (rc != 0) {
                outError = "whisper.cpp failed to transcribe audio (error code " + std::to_string(rc) + ").";
                return NativeStatus::TRANSCRIBE_FAILED;
            }

            if (chunkIdx == 0 && effectiveAutoDetect) {
                const int langId = whisper_full_lang_id(g_ctx);
                const char* langStr = langId >= 0 ? whisper_lang_str(langId) : nullptr;
                if (langStr) detectedLangCode = langStr;
            }

            const int nSegments = whisper_full_n_segments(g_ctx);
            for (int si = 0; si < nSegments; ++si) {
                const char* segText = whisper_full_get_segment_text(g_ctx, si);
                if (!segText || segText[0] == '\0') continue;

                // whisper.cpp segment timestamps are in centiseconds (10 ms units).
                const int64_t segT0Ms = chunkOffsetMs + whisper_full_get_segment_t0(g_ctx, si) * 10LL;
                const int64_t segT1Ms = chunkOffsetMs + whisper_full_get_segment_t1(g_ctx, si) * 10LL;
                const float noSpeechProb = whisper_full_get_segment_no_speech_prob(g_ctx, si);

                if (!firstSegment) segmentsJson << ",";
                firstSegment = false;

                segmentsJson << "{"
                             << "\"t0_ms\":" << segT0Ms << ","
                             << "\"t1_ms\":" << segT1Ms << ","
                             << "\"text\":" << jsonEscape(segText) << ","
                             << "\"no_speech_prob\":" << formatFloat(noSpeechProb) << ","
                             << "\"tokens\":[";

                const int nTokens = whisper_full_n_tokens(g_ctx, si);
                bool firstTok = true;
                for (int ti = 0; ti < nTokens; ++ti) {
                    const whisper_token tokId = whisper_full_get_token_id(g_ctx, si, ti);
                    if (tokId >= eotToken) {
                        continue;
                    }
                    const char* tokText = whisper_full_get_token_text(g_ctx, si, ti);
                    if (!tokText || tokText[0] == '\0') continue;

                    const whisper_token_data data = whisper_full_get_token_data(g_ctx, si, ti);
                    // Convert centiseconds (10 ms units) -> milliseconds strictly at native boundary.
                    const int64_t tokT0Ms = useTokenTimestamps ? (chunkOffsetMs + data.t0 * 10LL) : -1LL;
                    const int64_t tokT1Ms = useTokenTimestamps ? (chunkOffsetMs + data.t1 * 10LL) : -1LL;

                    if (!firstTok) segmentsJson << ",";
                    firstTok = false;

                    segmentsJson << "{"
                                 << "\"text\":" << jsonEscape(tokText) << ","
                                 << "\"id\":" << tokId << ","
                                 << "\"p\":" << formatFloat(data.p) << ","
                                 << "\"pt\":" << formatFloat(data.pt) << ","
                                 << "\"ptsum\":" << formatFloat(data.ptsum) << ","
                                 << "\"t0_ms\":" << tokT0Ms << ","
                                 << "\"t1_ms\":" << tokT1Ms
                                 << "}";
                }
                segmentsJson << "]}";
            }

            if (onProgress) {
                const int overall = ((chunkIdx + 1) * 100) / chunkCount;
                onProgress(std::min(100, overall), chunkIdx, chunkCount);
            }
        }
    } catch (const std::bad_alloc&) {
        outError = "Out of memory during transcription. Close other apps or select a smaller Whisper model.";
        return NativeStatus::OUT_OF_MEMORY;
    } catch (const std::exception& e) {
        outError = std::string("Transcription error: ") + e.what();
        return NativeStatus::TRANSCRIBE_FAILED;
    }

    const auto endWall = std::chrono::steady_clock::now();
    const int64_t elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(endWall - startWall).count();

    std::ostringstream root;
    root << "{"
         << "\"language\":" << jsonEscape(detectedLangCode.empty() ? "en" : detectedLangCode.c_str()) << ","
         << "\"auto_detected\":" << (effectiveAutoDetect ? "true" : "false") << ","
         << "\"duration_ms\":" << totalDurationMs << ","
         << "\"elapsed_ms\":" << elapsedMs << ","
         << "\"threads_used\":" << threads << ","
         << "\"token_timestamps\":" << (useTokenTimestamps ? "true" : "false") << ","
         << "\"model_type\":" << jsonEscape(g_model_type.c_str()) << ","
         << "\"whisper_version\":" << jsonEscape(getEngineVersion().c_str()) << ","
         << "\"multilingual\":" << (g_multilingual ? "true" : "false") << ","
         << "\"segments\":[" << segmentsJson.str() << "]"
         << "}";

    outJson = root.str();
    return NativeStatus::OK;
}

std::string getEngineVersion() {
    const char* v = whisper_version();
    return v ? std::string(v) : "1.9.6";
}

std::string getEngineSystemInfo() {
    const char* info = whisper_print_system_info();
    return info ? std::string(info) : "";
}

}  // namespace fluentpath
