# FluentPath — Personal English Learning System

FluentPath is a native Android application built with Kotlin, Jetpack Compose, Material 3, Room, Coroutines/Flow, DataStore, WorkManager, Android TextToSpeech, Media3 ExoPlayer, and optional Firebase AI Logic (Gemini).

## Core Features
- **Offline-First Architecture:** All vocabulary, learning materials, subtitles, reading positions, FSRS review history, analytics, and reminders are stored locally in Room (`fluentpath.db`). No account or login is required.
- **Personal Content Library:** Save YouTube links (including direct Android Share sheet support), stories, articles, plain text, and local PDF/TXT/SRT/VTT/audio files using Android's zero-permission Storage Access Framework picker.
- **Video & Synchronized Transcripts:** Official YouTube IFrame Player embed (`origin` + `strict-origin-when-cross-origin` referrer policy for Error 153 compatibility, lifecycle cleanup, fullscreen support, offline/error overlays with Retry and Open in YouTube recovery) alongside strict transcript parsing (`.srt`, `.vtt` including genuine inline WebVTT word-level timestamps, and honestly flagged untimed plain text). Word-level highlighting activates **only** when real per-word timestamps exist; sentence-only cues never simulate word timing. Tapping any word pauses playback and resumes from the paused position when the popup closes. Local audio files play via Media3 ExoPlayer.
- **Optional Whisper / WhisperX Backend:** Modular Retrofit client (`TranscriptionApiService.kt`) supports user-hosted HTTPS `whisperx`, `faster-whisper`, or `whisper-large-v3` servers for local audio transcription and authorized caption alignment (see [`docs/TRANSCRIPTION_BACKEND.md`](docs/TRANSCRIPTION_BACKEND.md)). No fake endpoints or unauthorized YouTube scraping are included.
- **Reading & Listening:** Clean `Source Serif 4` reader with adjustable font size, American English (`en-US`) TextToSpeech preference, sentence-by-sentence playback, offline voice checks, auto-saved reading position, and AI vocabulary discovery.
- **Intelligent Vocabulary Database:** Supports single words, phrasal verbs, idioms, and expressions with English definitions, Arabic word translations only, IPA pronunciation, 3 synonyms, 3 examples, duplicate detection that preserves review history, search, filters, sorting, and manual editing.
- **FSRS Spaced Repetition Review:** Real FSRS-4.5 inspired scheduler with `Again`, `Hard`, `Good`, and `Easy` ratings, strict mastery criteria based on repeated recalls over time, and 6 exercise formats (Word to Meaning, Arabic to English, Fill in the Blank, Sentence Completion, Listening Recognition, Context Quiz).
- **Progress & Smart Reminders:** Real Room-backed charts (7-day activity, mastery donut, vocabulary growth, accuracy trend), personalized recommendations, and offline WorkManager reminders respecting quiet hours without repeating the same word consecutively.
- **Optional Gemini AI Assistance:** Powered by Firebase AI Logic with App Check attestation (no API key hardcoded in the APK) and local Room response caching.

## Database Migrations
- Room database `fluentpath.db` uses non-destructive migrations (`MIGRATION_1_2` adds `timingSource` to `subtitles` and creates `subtitle_words` for genuine word-level timestamps without touching vocabulary or review history).

## Known Limitations
- **YouTube Captions:** Arbitrary YouTube captions cannot be scraped directly without violating platform policies. Use imported `.srt`/`.vtt` files, pasted transcripts, or a self-hosted Whisper/WhisperX backend for authorized media.
- **Transcription Backend:** Not bundled or pre-hosted. Requires your own HTTPS backend URL configured in **Settings → Transcription Backend** (see `docs/TRANSCRIPTION_BACKEND.md`).
- **YouTube Embedding Restrictions:** Videos whose owners disable embedding (Error 101/150) or private/deleted videos (Error 100) cannot play inline; FluentPath provides a direct **Open in YouTube** recovery button while keeping the transcript usable.
- **PDF Extraction:** Uses a lightweight offline text extractor for uncompressed PDFs. Scanned/image-only or heavily compressed PDFs show a clear notice to paste text manually or import a `.txt` version.
- **Offline TTS:** Depends on whether the device has an offline `en-US` voice pack installed in Android Text-to-Speech settings.

## Building & Testing
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

GitHub Actions (`.github/workflows/android-build.yml`) runs tests on JDK 21, builds the debug APK, uploads it as an artifact, and publishes releases on `v*` tags.
