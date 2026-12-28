# FluentPath — Personal English Learning System

FluentPath is a native Android application built with Kotlin, Jetpack Compose, Material 3, Room, Coroutines/Flow, DataStore, WorkManager, Android TextToSpeech, Media3 ExoPlayer, and optional Firebase AI Logic (Gemini).

## Core Features
- **Offline-First Architecture:** All vocabulary, learning materials, subtitles, reading positions, FSRS review history, analytics, and reminders are stored locally in Room (`fluentpath.db`). No account or login is required.
- **Personal Content Library:** Save YouTube links (including direct Android Share sheet support), stories, articles, plain text, and local PDF/TXT/SRT/VTT/audio files using Android's zero-permission Storage Access Framework picker.
- **Video & Synchronized Transcripts:** Official YouTube IFrame Player embed alongside timestamp-synced transcripts, playback speed controls, transcript search, word-level highlighting when timing spans allow, and tap-to-pause word popups. Local audio files play via Media3 ExoPlayer.
- **Reading & Listening:** Clean `Source Serif 4` reader with adjustable font size, American English (`en-US`) TextToSpeech preference, sentence-by-sentence playback, offline voice checks, auto-saved reading position, and AI vocabulary discovery.
- **Intelligent Vocabulary Database:** Supports single words, phrasal verbs, idioms, and expressions with English definitions, Arabic word translations only, IPA pronunciation, 3 synonyms, 3 examples, duplicate detection that preserves review history, search, filters, sorting, and manual editing.
- **FSRS Spaced Repetition Review:** Real FSRS-4.5 inspired scheduler with `Again`, `Hard`, `Good`, and `Easy` ratings, strict mastery criteria based on repeated recalls over time, and 6 exercise formats (Word to Meaning, Arabic to English, Fill in the Blank, Sentence Completion, Listening Recognition, Context Quiz).
- **Progress & Smart Reminders:** Real Room-backed charts (7-day activity, mastery donut, vocabulary growth, accuracy trend), personalized recommendations, and offline WorkManager reminders respecting quiet hours without repeating the same word consecutively.
- **Optional Gemini AI Assistance:** Powered by Firebase AI Logic with App Check attestation (no API key hardcoded in the APK) and local Room response caching.

## Known Limitations
- **YouTube Captions:** Direct automatic scraping of protected YouTube caption streams is intentionally avoided to comply with YouTube policies. If captions are not attached, the app clearly prompts the user to import an `.srt`/`.vtt` file or paste transcript text.
- **PDF Extraction:** Uses a lightweight offline text extractor for uncompressed PDFs. Scanned/image-only or heavily compressed PDFs show a clear notice to paste text manually or import a `.txt` version.
- **Offline TTS:** Depends on whether the device has an offline `en-US` voice pack installed in Android Text-to-Speech settings.

## Building & Testing
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

GitHub Actions (`.github/workflows/android-build.yml`) runs tests, builds the APK, uploads it as an artifact, and publishes releases on `v*` tags.
