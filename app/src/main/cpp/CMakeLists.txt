cmake_minimum_required(VERSION 3.22.1)
project(fluentpath_whisper C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Static CPU-only ggml + whisper.cpp v1.9.6 inside a single libwhisper_jni.so
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_CPU_REPACK ON CACHE BOOL "" FORCE)

add_subdirectory(whisper/ggml)

set(WHISPER_DIR "${CMAKE_CURRENT_SOURCE_DIR}/whisper")

add_library(whisper STATIC
    "${WHISPER_DIR}/src/whisper.cpp"
    "${WHISPER_DIR}/src/aneforge/whisper-aneforge.cpp"
)

target_include_directories(whisper
    PUBLIC
        "${WHISPER_DIR}/include"
    PRIVATE
        "${WHISPER_DIR}/src"
        "${WHISPER_DIR}/ggml/include"
)

target_compile_definitions(whisper
    PRIVATE
        WHISPER_VERSION="1.9.6"
        GGML_USE_CPU
)

target_link_libraries(whisper
    PUBLIC
        ggml
)

# Force Release-level optimization for whisper/ggml even in debug APK builds so
# on-device transcription speed remains practical while testing.
target_compile_options(ggml-base PRIVATE -O3 -DNDEBUG)
if (TARGET ggml-cpu)
    target_compile_options(ggml-cpu PRIVATE -O3 -DNDEBUG)
endif()
target_compile_options(whisper PRIVATE -O3 -DNDEBUG)

add_library(whisper_jni SHARED
    native_transcription.cpp
    whisper_jni.cpp
)

target_include_directories(whisper_jni
    PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}"
        "${WHISPER_DIR}/include"
        "${WHISPER_DIR}/ggml/include"
)

target_compile_options(whisper_jni PRIVATE -O2 -Wall -Wextra)

if (ANDROID)
    # Android 15+ 16 KB ELF page-size alignment compliance
    target_link_options(whisper_jni PRIVATE "-Wl,-z,max-page-size=16384")
    target_link_libraries(whisper_jni
        PRIVATE
            whisper
            android
            log
    )
else()
    target_link_libraries(whisper_jni
        PRIVATE
            whisper
    )
endif()
