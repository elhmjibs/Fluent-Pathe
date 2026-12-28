#ifndef FLUENTPATH_NATIVE_TRANSCRIPTION_H
#define FLUENTPATH_NATIVE_TRANSCRIPTION_H

#include <cstdint>
#include <functional>
#include <string>

namespace fluentpath {

enum class NativeStatus : int {
    OK = 0,
    CANCELLED = 1,
    MODEL_NOT_LOADED = 2,
    FILE_ERROR = 3,
    INIT_FAILED = 4,
    TRANSCRIBE_FAILED = 5,
    INVALID_ARGUMENT = 6,
    OUT_OF_MEMORY = 7
};

struct NativeModelInfo {
    bool loaded = false;
    bool multilingual = false;
    std::string modelType;
    std::string modelPath;
    std::string whisperVersion;
    std::string systemInfo;
};

using ProgressCallback = std::function<void(int percent, int chunkIndex, int chunkCount)>;

class NativeTranscriptionEngine {
public:
    NativeTranscriptionEngine() = default;
    ~NativeTranscriptionEngine();

    NativeTranscriptionEngine(const NativeTranscriptionEngine&) = delete;
    NativeTranscriptionEngine& operator=(const NativeTranscriptionEngine&) = delete;

    NativeStatus loadModel(const std::string& modelPath, std::string& outError);
    void releaseModel();
    NativeModelInfo getModelInfo() const;
    void requestCancel();
    bool isCancelRequested() const;

    /**
     * Transcribes a mono 16 kHz IEEE float32 little-endian PCM file.
     * Writes a structured JSON document to outJson containing:
     *   { "language", "auto_detected", "duration_ms", "elapsed_ms",
     *     "model_type", "whisper_version", "multilingual",
     *     "segments": [ { "t0_ms", "t1_ms", "text", "no_speech_prob",
     *                     "tokens": [ { "text", "id", "p", "pt", "ptsum", "t0_ms", "t1_ms" } ] } ] }
     *
     * Note: whisper.cpp exposes token timestamps in centiseconds (10 ms units).
     * All timestamps written into outJson are strictly converted to milliseconds (raw * 10).
     */
    NativeStatus transcribePcmFile(
        const std::string& pcmFilePath,
        const std::string& language,
        bool autoDetect,
        int nThreads,
        bool useTokenTimestamps,
        const ProgressCallback& onProgress,
        std::string& outJson,
        std::string& outError
    );
};

std::string getEngineVersion();
std::string getEngineSystemInfo();

}  // namespace fluentpath

#endif  // FLUENTPATH_NATIVE_TRANSCRIPTION_H
