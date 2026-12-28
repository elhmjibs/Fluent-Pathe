# FluentPath — Personal English Learning System

FluentPath is a native Android application built with Kotlin, Jetpack Compose, Material 3, Room, Coroutines/Flow, DataStore, WorkManager, Android TextToSpeech, Media3 ExoPlayer, and optional Gemini AI via the free REST API (learner's own key).

## Vocabulary-First Rebuild (2026-12-28)
FluentPath is now organized around one goal: **growing vocabulary**.
Tabs are **Today · Read · Words · Speak · Library** (Review and Progress open from Today/Words).

- **Today:** due words, daily goal, streak, today's article, weakest words, audiobook and speaking shortcuts.
- **Read:** a new article every day on mixed topics at your level. Tap any unknown word to see its meaning/Arabic and save it. With a free Gemini key (Settings, from https://aistudio.google.com) the article is AI-generated and cached for the day in Room; without a key, a bundled offline article pack is used.
- **Words:** smart FSRS review queue (due + weakest first, new words capped per day in Settings), weak-word insight, and a **vocabulary audiobook** that reads saved words with meaning + example (play/pause/next/previous).
- **Speak:** AI speaking chat — speak or type, the teacher replies out loud (TTS), gently corrects you, and asks the next question. Works with the same free Gemini key; offline fallback prompts without one.
- **Reminders:** one daily notification at the time you choose in Settings, listing how many words are due and which weak words to focus on.
- **Settings:** Gemini key (stored only on-device, never hardcoded), English level, article topics, new words per day, reminder time.

Removed in the rebuild: the old Home screen (replaced by Today) and the separate Review/Progress tabs (same screens, now opened from Today/Words). No user data, tables, or migrations were removed.

## Core Features
- **Offline-First Architecture:** All vocabulary, learning materials, subtitles, reading positions, FSRS review history, analytics, and reminders are stored locally in Room (`fluentpath.db`). No account or login is required.
- **Personal Content Library:** Save YouTube links (including direct Android Share sheet support), stories, articles, plain text, and local PDF/TXT/SRT/VTT/audio/video files using Android's zero-permission Storage Access Framework picker.
- **Video & Synchronized Transcripts:** Official YouTube IFrame Player embed (`origin` + `strict-origin-when-cross-origin` referrer policy for Error 153 compatibility, lifecycle cleanup, fullscreen support, offline/error overlays with Retry and Open in YouTube recovery) alongside local video/audio playback via Media3 ExoPlayer and strict transcript parsing (`.srt`, `.vtt` including genuine inline WebVTT word-level timestamps, and honestly flagged untimed plain text). The transcript is complete flowing text with word-by-word highlighting following the speech: genuine per-word timestamps when the track provides them, otherwise an honestly labeled estimate distributed across the sentence. Position is interpolated between player polls, and a sync offset (−2s…+2s, in the player and Settings) calibrates timing per device/video. Tapping any word pauses playback and resumes from the paused position when the popup closes.
- **On-Device AI Transcription (`whisper.cpp v1.9.6`):** Fully offline local speech-to-text built natively via Android NDK/JNI (`arm64-v8a` and `armeabi-v7a`, 16 KB ELF page-aligned). Audio/video files (`mp3`, `m4a`, `aac`, `wav`, `flac`, `ogg`, `opus`, `mp4`, `mov`, `mkv`, `webm`) are decoded locally in streaming mode to 16 kHz mono float32 PCM and transcribed on-device with zero external servers or cloud uploads. Quantized GGML models (`ggml-base.en-q5_1` default, `ggml-tiny.en-q5_1`, `ggml-base-q5_1`, `ggml-small.en-q5_1`) are never bundled in the APK and are downloaded only after explicit user confirmation from `https://huggingface.co/ggerganov/whisper.cpp` with resumable HTTPS downloads, exact byte-size checks, and SHA-256 verification. Token-derived timestamps are honestly labeled `ENGINE_TOKEN_DERIVED` (never `FORCED_ALIGNMENT`) and fall back to `SENTENCE_ONLY` when sparse or unreliable.
- **Reading & Listening:** Clean `Source Serif 4` reader with adjustable font size, American English (`en-US`) TextToSpeech preference, sentence-by-sentence playback, offline voice checks, auto-saved reading position, and AI vocabulary discovery.
- **Intelligent Vocabulary Database:** Supports single words, phrasal verbs, idioms, and expressions with English definitions, Arabic word translations only, IPA pronunciation, 3 synonyms, 3 examples, duplicate detection that preserves review history, search, filters, sorting, and manual editing.
- **FSRS Spaced Repetition Review:** Real FSRS-4.5 inspired scheduler with `Again`, `Hard`, `Good`, and `Easy` ratings, strict mastery criteria based on repeated recalls over time, and 6 exercise formats (Word to Meaning, Arabic to English, Fill in the Blank, Sentence Completion, Listening Recognition, Context Quiz).
- **Progress & Smart Reminders:** Real Room-backed charts (7-day activity, mastery donut, vocabulary growth, accuracy trend), personalized recommendations, and offline WorkManager reminders respecting quiet hours without repeating the same word consecutively.
- **Optional Gemini AI Assistance:** Powered by the free Gemini REST API using the learner's own key pasted in Settings (never hardcoded), with local Room response caching. Word info is layered so it always returns something: Gemini AI with your key, then a free no-key dictionary (dictionaryapi.dev) + free Arabic translation (MyMemory), then the built-in offline glossary — the source is always shown. Daily articles, speaking chat, and the optional natural AI voice use the Gemini path; everything else works offline. No Firebase / google-services.json needed.

## Database Migrations
- Room database `fluentpath.db` (version 3) uses non-destructive migrations:
  - `MIGRATION_1_2`: adds `timingSource` to `subtitles` and creates `subtitle_words` for genuine word-level timestamps.
  - `MIGRATION_2_3`: adds `timingProvenance` to `subtitles` (mapping existing `UNTIMED` rows accurately) and creates `transcription_jobs` for on-device Whisper job tracking without touching vocabulary or review history.

## Known Limitations
- **YouTube Audio & Captions:** Arbitrary YouTube audio/video is never downloaded. Pasting or sharing a YouTube link now tries to fetch that video's caption track automatically (English auto-generated captions first for genuine per-word timing, then English creator captions) via YouTube's unofficial Innertube/timedtext endpoints — there is no official public API for this, so it may break or be rate-limited when YouTube changes its clients, and it should be reviewed against YouTube's Terms before any public release. Fetched cues are stored in Room for offline study; ASR per-word offsets are labeled as caption-track timing, never as forced alignment. When fetching fails or a video has no captions, import `.srt`/`.vtt` files, paste text, or import a local audio/video file for offline Whisper transcription.
- **Whisper Token Timestamps:** Per-word timestamps come from `whisper.cpp` token timing (`ENGINE_TOKEN_DERIVED`), not wav2vec2 forced alignment, so individual word boundaries can drift slightly on fast or noisy speech.
- **YouTube Embedding Restrictions:** Videos whose owners disable embedding (Error 101/150) or private/deleted videos (Error 100) cannot play inline; FluentPath provides a direct **Open in YouTube** recovery button while keeping the transcript usable.
- **PDF Extraction:** Uses a lightweight offline text extractor for uncompressed PDFs. Scanned/image-only or heavily compressed PDFs show a clear notice to paste text manually or import a `.txt` version.
- **Offline TTS:** Depends on whether the device has an offline `en-US` voice pack installed in Android Text-to-Speech settings.

## Building & Testing
Requires Android NDK `28.2.13676358` and CMake `3.22.1`.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

GitHub Actions (`.github/workflows/android-build.yml`) installs the NDK/CMake toolchain, runs unit & Robolectric tests, builds the debug APK, uploads it as an artifact, and publishes releases on `v*` tags.
