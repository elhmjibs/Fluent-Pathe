#include "native_transcription.h"

#include <jni.h>
#include <string>

namespace {

fluentpath::NativeTranscriptionEngine g_engine;
std::string g_last_error;

std::string jstringToStd(JNIEnv* env, jstring value) {
    if (!value) return "";
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return "";
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_com_example_core_transcription_WhisperNative_nativeLoadModel(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring modelPath
) {
    const std::string path = jstringToStd(env, modelPath);
    std::string err;
    const auto status = g_engine.loadModel(path, err);
    g_last_error = err;
    return static_cast<jint>(status);
}

JNIEXPORT void JNICALL
Java_com_example_core_transcription_WhisperNative_nativeReleaseModel(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    g_engine.releaseModel();
}

JNIEXPORT void JNICALL
Java_com_example_core_transcription_WhisperNative_nativeRequestCancel(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    g_engine.requestCancel();
}

JNIEXPORT jboolean JNICALL
Java_com_example_core_transcription_WhisperNative_nativeIsModelLoaded(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    return g_engine.getModelInfo().loaded ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_example_core_transcription_WhisperNative_nativeIsMultilingual(
    JNIEnv* /*env*/,
    jobject /*thiz*/
) {
    return g_engine.getModelInfo().multilingual ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_example_core_transcription_WhisperNative_nativeGetModelType(
    JNIEnv* env,
    jobject /*thiz*/
) {
    return env->NewStringUTF(g_engine.getModelInfo().modelType.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_core_transcription_WhisperNative_nativeGetVersion(
    JNIEnv* env,
    jobject /*thiz*/
) {
    return env->NewStringUTF(fluentpath::getEngineVersion().c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_core_transcription_WhisperNative_nativeGetSystemInfo(
    JNIEnv* env,
    jobject /*thiz*/
) {
    return env->NewStringUTF(fluentpath::getEngineSystemInfo().c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_core_transcription_WhisperNative_nativeGetLastError(
    JNIEnv* env,
    jobject /*thiz*/
) {
    return env->NewStringUTF(g_last_error.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_core_transcription_WhisperNative_nativeTranscribePcmFile(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring pcmFilePath,
    jstring language,
    jboolean autoDetect,
    jint nThreads,
    jboolean useTokenTimestamps,
    jobject progressListener
) {
    const std::string pcmPath = jstringToStd(env, pcmFilePath);
    const std::string lang = jstringToStd(env, language);

    jmethodID onProgressMethod = nullptr;
    if (progressListener != nullptr) {
        jclass listenerClass = env->GetObjectClass(progressListener);
        if (listenerClass != nullptr) {
            onProgressMethod = env->GetMethodID(listenerClass, "onProgress", "(III)V");
            env->DeleteLocalRef(listenerClass);
        }
    }

    auto progressCb = [&](int percent, int chunkIndex, int chunkCount) {
        if (progressListener != nullptr && onProgressMethod != nullptr) {
            env->CallVoidMethod(
                progressListener,
                onProgressMethod,
                static_cast<jint>(percent),
                static_cast<jint>(chunkIndex),
                static_cast<jint>(chunkCount)
            );
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
        }
    };

    std::string outJson;
    std::string err;
    const auto status = g_engine.transcribePcmFile(
        pcmPath,
        lang,
        autoDetect == JNI_TRUE,
        static_cast<int>(nThreads),
        useTokenTimestamps == JNI_TRUE,
        onProgressMethod ? fluentpath::ProgressCallback(progressCb) : fluentpath::ProgressCallback{},
        outJson,
        err
    );
    g_last_error = err;

    if (status == fluentpath::NativeStatus::OK) {
        return env->NewStringUTF(outJson.c_str());
    }

    // Encode non-OK status explicitly so Kotlin reads both status code and native error message.
    std::string errCode = std::to_string(static_cast<int>(status));
    std::string payload = "__ERR__:" + errCode + ":" + err;
    return env->NewStringUTF(payload.c_str());
}

}  // extern "C"
