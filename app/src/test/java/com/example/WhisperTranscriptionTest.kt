package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import com.example.core.transcription.AudioPreprocessResult
import com.example.core.transcription.AudioPreprocessor
import com.example.core.transcription.LocalTranscriptionErrorCode
import com.example.core.transcription.ModelDownloadManager
import com.example.core.transcription.ModelDownloadResult
import com.example.core.transcription.ModelRegistry
import com.example.core.transcription.ModelSpec
import com.example.core.transcription.ModelProfile
import com.example.core.transcription.RawWhisperToken
import com.example.core.transcription.TimingProvenance
import com.example.core.transcription.TranscriptPostProcessor
import com.example.core.transcription.WordTimestampProcessor
import com.example.data.local.FluentPathDatabase
import com.example.data.local.TranscriptionJobEntity
import com.example.data.repository.FluentPathRepository
import com.example.data.repository.SaveVocabResult
import com.example.data.repository.VocabDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WhisperTranscriptionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // --- ModelRegistry ---

    @Test
    fun modelRegistry_containsVerifiedHttpsModelsAndSafeDefault() {
        val defaultModel = ModelRegistry.defaultModel()
        assertEquals("ggml-base.en-q5_1", defaultModel.id)
        assertEquals(ModelProfile.BALANCED, defaultModel.profile)
        assertTrue(defaultModel.isDefault)

        val hex64 = Regex("^[0-9a-f]{64}$")
        for (model in ModelRegistry.MODELS) {
            assertTrue("Expected HTTPS URL for ${model.id}", model.downloadUrl.startsWith("https://"))
            assertTrue("Expected valid SHA-256 for ${model.id}", hex64.matches(model.sha256))
            assertTrue("Expected positive byte size for ${model.id}", model.expectedSizeBytes > 10_000_000L)
            assertTrue("Expected safe filename for ${model.id}", ModelRegistry.isSafeFileName(model.fileName))
        }

        assertFalse(ModelRegistry.isSafeFileName("../evil.bin"))
        assertFalse(ModelRegistry.isSafeFileName("sub/dir.bin"))
        assertFalse(ModelRegistry.isSafeFileName("model.exe"))
        assertFalse(ModelRegistry.isSafeFileName(""))
    }

    // --- ModelDownloadManager ---

    @Test
    fun modelDownloadManager_downloadsVerifiesAndAtomicallyInstalls() = runBlocking {
        val payload = "whisper-model-test-payload-1234567890".toByteArray(Charsets.UTF_8)
        val sha256 = sha256Hex(payload)
        val spec = testSpec(payload.size.toLong(), sha256)
        val modelsDir = tempFolder.newFolder("models_ok")

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        val manager = ModelDownloadManager(
            modelsDir = modelsDir,
            freeSpaceProvider = { 500L * 1024L * 1024L },
            client = client
        )

        var verifyingCalled = false
        val result = manager.downloadAndVerify(
            spec = spec,
            onProgress = {},
            onVerifying = { verifyingCalled = true }
        )

        assertTrue(result is ModelDownloadResult.Success)
        assertTrue(verifyingCalled)
        val ok = result as ModelDownloadResult.Success
        assertEquals(sha256, ok.sha256)
        assertEquals(payload.size.toLong(), ok.sizeBytes)
        assertTrue(ok.modelFile.exists())
        assertFalse(manager.getPartialModelFile(spec).exists())
    }

    @Test
    fun modelDownloadManager_resumesPartialDownloadViaRangeHeader() = runBlocking {
        val payload = "abcdefghijklmnopqrstuvwxyz0123456789".toByteArray(Charsets.UTF_8)
        val sha256 = sha256Hex(payload)
        val spec = testSpec(payload.size.toLong(), sha256)
        val modelsDir = tempFolder.newFolder("models_resume")

        val partFile = File(modelsDir, "${spec.fileName}.part")
        partFile.writeBytes(payload.copyOfRange(0, 10))

        var sawRangeHeader: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                sawRangeHeader = chain.request().header("Range")
                val tail = payload.copyOfRange(10, payload.size)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .body(tail.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        val manager = ModelDownloadManager(
            modelsDir = modelsDir,
            freeSpaceProvider = { 500L * 1024L * 1024L },
            client = client
        )
        val result = manager.downloadAndVerify(spec, {}, {})
        assertEquals("bytes=10-", sawRangeHeader)
        assertTrue(result is ModelDownloadResult.Success)
        assertTrue(manager.getFinalModelFile(spec).readBytes().contentEquals(payload))
    }

    @Test
    fun modelDownloadManager_rejectsChecksumMismatchAndSizeMismatchAndDeletesPartFile() = runBlocking {
        val payload = "corrupted-bytes-payload".toByteArray(Charsets.UTF_8)
        val wrongHash = "0".repeat(64)
        val modelsDir = tempFolder.newFolder("models_bad")

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        val manager = ModelDownloadManager(
            modelsDir = modelsDir,
            freeSpaceProvider = { 500L * 1024L * 1024L },
            client = client
        )

        val badHashSpec = testSpec(payload.size.toLong(), wrongHash)
        val hashFail = manager.downloadAndVerify(badHashSpec, {}, {})
        assertTrue(hashFail is ModelDownloadResult.Failure)
        assertEquals(
            LocalTranscriptionErrorCode.CHECKSUM_MISMATCH,
            (hashFail as ModelDownloadResult.Failure).error.code
        )
        assertFalse(manager.getPartialModelFile(badHashSpec).exists())
        assertFalse(manager.getFinalModelFile(badHashSpec).exists())

        val badSizeSpec = testSpec(payload.size.toLong() + 10L, sha256Hex(payload))
        val sizeFail = manager.downloadAndVerify(badSizeSpec, {}, {})
        assertTrue(sizeFail is ModelDownloadResult.Failure)
        assertEquals(
            LocalTranscriptionErrorCode.CHECKSUM_MISMATCH,
            (sizeFail as ModelDownloadResult.Failure).error.code
        )
        assertFalse(manager.getPartialModelFile(badSizeSpec).exists())
    }

    @Test
    fun modelDownloadManager_checksStorageAndHttpsAndHttpErrors() = runBlocking {
        val modelsDir = tempFolder.newFolder("models_err")
        var requestCount = 0
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requestCount++
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(503)
                    .message("Unavailable")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        val lowSpaceManager = ModelDownloadManager(
            modelsDir = modelsDir,
            freeSpaceProvider = { 1024L * 1024L }, // 1 MB < 32 MB margin
            client = client
        )
        val spec = testSpec(1024L, "a".repeat(64))
        val spaceErr = lowSpaceManager.downloadAndVerify(spec, {}, {})
        assertTrue(spaceErr is ModelDownloadResult.Failure)
        assertEquals(LocalTranscriptionErrorCode.INSUFFICIENT_STORAGE, (spaceErr as ModelDownloadResult.Failure).error.code)
        assertEquals(0, requestCount)

        val okSpaceManager = ModelDownloadManager(
            modelsDir = modelsDir,
            freeSpaceProvider = { 500L * 1024L * 1024L },
            client = client
        )
        val httpErr = okSpaceManager.downloadAndVerify(spec, {}, {})
        assertTrue(httpErr is ModelDownloadResult.Failure)
        assertEquals(LocalTranscriptionErrorCode.DOWNLOAD_FAILED, (httpErr as ModelDownloadResult.Failure).error.code)

        val insecureSpec = spec.copy(downloadUrl = "http://example.com/model.bin")
        val insecureErr = okSpaceManager.downloadAndVerify(insecureSpec, {}, {})
        assertTrue(insecureErr is ModelDownloadResult.Failure)
        assertEquals(LocalTranscriptionErrorCode.DOWNLOAD_FAILED, (insecureErr as ModelDownloadResult.Failure).error.code)
    }

    // --- AudioPreprocessor ---

    @Test
    fun streamingResampler_preservesLengthAndSineContinuityAcrossChunks() {
        val sampleRate = 48000
        val totalInputSamples = sampleRate // 1.0 s
        val freq = 440.0
        val resampler = AudioPreprocessor.Companion.StreamingResampler(sampleRate, 16000)

        val outputs = ArrayList<Float>(16000)
        val chunkSize = 1337 // intentionally uneven chunk boundary
        var offset = 0
        while (offset < totalInputSamples) {
            val count = minOf(chunkSize, totalInputSamples - offset)
            val chunk = FloatArray(count) { i ->
                sin(2.0 * PI * freq * (offset + i) / sampleRate.toDouble()).toFloat()
            }
            resampler.process(chunk, count) { outputs.add(it) }
            offset += count
        }

        assertEquals(16000, outputs.size)

        // Compare against ideal 16 kHz 440 Hz sine wave (linear interpolation attenuates slightly, max diff < 0.02)
        var maxErr = 0f
        for (i in 10 until outputs.size - 10) {
            val expected = sin(2.0 * PI * freq * i / 16000.0).toFloat()
            val err = abs(outputs[i] - expected)
            if (err > maxErr) maxErr = err
        }
        assertTrue("Expected smooth resampled sine wave, maxErr=$maxErr", maxErr < 0.02f)
    }

    @Test
    fun wavDecoder_decodesStereo48kAnd24BitAndFloat32AndRejectsInvalidFiles() {
        // Stereo 48 kHz 16-bit PCM (0.5 s)
        val stereo48k = buildPcm16Wav(sampleRate = 48000, channels = 2, durationMs = 500)
        val out1 = tempFolder.newFile("stereo48k.f32")
        val res1 = AudioPreprocessor.decodeWavStreamToF32(ByteArrayInputStream(stereo48k), out1)
        assertTrue(res1 is AudioPreprocessResult.Success)
        val ok1 = (res1 as AudioPreprocessResult.Success).audio
        assertEquals(48000, ok1.sourceSampleRate)
        assertEquals(2, ok1.sourceChannels)
        assertTrue("Expected ~8000 samples, got ${ok1.sampleCount}", ok1.sampleCount in 7990..8010)
        assertEquals(ok1.sampleCount * 4L, out1.length())

        // Signed 24-bit mono 16 kHz WAV containing both positive and negative values
        val wav24 = buildPcm24Wav(sampleRate = 16000, samples = intArrayOf(4_000_000, -4_000_000).repeatToLength(2000))
        val out2 = tempFolder.newFile("pcm24.f32")
        val res2 = AudioPreprocessor.decodeWavStreamToF32(ByteArrayInputStream(wav24), out2)
        assertTrue(res2 is AudioPreprocessResult.Success)
        val f2 = ByteBuffer.wrap(out2.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val s0 = f2.getFloat(0)
        val s1 = f2.getFloat(4)
        assertTrue("Expected positive sample ~0.477, got $s0", s0 in 0.47f..0.48f)
        assertTrue("Expected negative sample ~-0.477 (sign extended), got $s1", s1 in -0.48f..-0.47f)

        // IEEE float32 mono 16 kHz WAV
        val wavFloat = buildFloat32Wav(sampleRate = 16000, sampleCount = 3200)
        val out3 = tempFolder.newFile("float32.f32")
        val res3 = AudioPreprocessor.decodeWavStreamToF32(ByteArrayInputStream(wavFloat), out3)
        assertTrue(res3 is AudioPreprocessResult.Success)
        assertEquals(3200L, (res3 as AudioPreprocessResult.Success).audio.sampleCount)

        // Corrupt header
        val outBad = tempFolder.newFile("bad.f32")
        val badRes = AudioPreprocessor.decodeWavStreamToF32(ByteArrayInputStream("NOT_A_WAV_FILE".toByteArray()), outBad)
        assertTrue(badRes is AudioPreprocessResult.Failure)
        assertEquals(LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED, (badRes as AudioPreprocessResult.Failure).error.code)

        // Missing data chunk
        val noData = buildHeaderOnlyWav()
        val noDataRes = AudioPreprocessor.decodeWavStreamToF32(ByteArrayInputStream(noData), tempFolder.newFile("nodata.f32"))
        assertTrue(noDataRes is AudioPreprocessResult.Failure)
        assertEquals(LocalTranscriptionErrorCode.MISSING_AUDIO_TRACK, (noDataRes as AudioPreprocessResult.Failure).error.code)

        // Too short (< 0.1s)
        val tooShort = buildPcm16Wav(sampleRate = 16000, channels = 1, durationMs = 20)
        val shortRes = AudioPreprocessor.decodeWavStreamToF32(ByteArrayInputStream(tooShort), tempFolder.newFile("short.f32"))
        assertTrue(shortRes is AudioPreprocessResult.Failure)
        assertEquals(LocalTranscriptionErrorCode.EMPTY_AUDIO, (shortRes as AudioPreprocessResult.Failure).error.code)

        // Cancellation
        val cancelRes = AudioPreprocessor.decodeWavStreamToF32(
            inputStream = ByteArrayInputStream(stereo48k),
            outputFile = tempFolder.newFile("cancel.f32"),
            shouldCancel = { true }
        )
        assertTrue(cancelRes is AudioPreprocessResult.Failure)
        assertEquals(LocalTranscriptionErrorCode.CANCELLED, (cancelRes as AudioPreprocessResult.Failure).error.code)
    }

    // --- WordTimestampProcessor ---

    @Test
    fun wordTimestampProcessor_groupsSubwordsContractionsHyphensNumbersAndRepeatedWords() {
        val tokens = listOf(
            RawWhisperToken("[_BEG_]", 50363, 1f, 1f, 1f, 0, 0),
            RawWhisperToken(" Don", 1, 0.9f, 0.9f, 0.9f, 100, 260),
            RawWhisperToken("'t", 2, 0.95f, 0.95f, 0.95f, 260, 380),
            RawWhisperToken(" say", 3, 0.9f, 0.9f, 0.9f, 400, 620),
            RawWhisperToken(" well", 4, 0.8f, 0.8f, 0.8f, 650, 820),
            RawWhisperToken("-known", 5, 0.85f, 0.85f, 0.85f, 820, 1100),
            RawWhisperToken(" 3", 6, 0.9f, 0.9f, 0.9f, 1150, 1300),
            RawWhisperToken(".14", 7, 0.9f, 0.9f, 0.9f, 1300, 1600),
            RawWhisperToken(" say", 8, 0.9f, 0.9f, 0.9f, 1650, 1900),
            RawWhisperToken("!", 9, 0.9f, 0.9f, 0.9f, 1900, 1950),
            RawWhisperToken("[_TT_100]", 50463, 1f, 1f, 1f, 1950, 2000)
        )

        val result = WordTimestampProcessor.processSegmentTokens(
            segmentText = "Don't say well-known 3.14 say!",
            segmentStartMs = 0L,
            segmentEndMs = 2000L,
            tokens = tokens,
            tokenTimestampsEnabled = true
        )

        assertEquals(TimingProvenance.ENGINE_TOKEN_DERIVED, result.provenance)
        assertEquals(listOf("Don't", "say", "well-known", "3.14", "say"), result.words.map { it.word })
        assertEquals(100L, result.words[0].startMs)
        assertEquals(380L, result.words[0].endMs)
        assertEquals(400L, result.words[1].startMs)
        assertEquals(1650L, result.words[4].startMs) // repeated "say" preserved strictly in order
    }

    @Test
    fun wordTimestampProcessor_honestlyFallsBackToSentenceOnlyWhenInvalidOrCollapsed() {
        // Collapsed identical timestamps across 4 words
        val collapsed = listOf(
            RawWhisperToken(" One", 1, 0.9f, 0.5f, 0.5f, 1000, 1000),
            RawWhisperToken(" two", 2, 0.9f, 0.5f, 0.5f, 1000, 1000),
            RawWhisperToken(" three", 3, 0.9f, 0.5f, 0.5f, 1000, 1000),
            RawWhisperToken(" four", 4, 0.9f, 0.5f, 0.5f, 1000, 1000)
        )
        val r1 = WordTimestampProcessor.processSegmentTokens("One two three four", 0L, 3000L, collapsed, true)
        assertEquals(TimingProvenance.SENTENCE_ONLY, r1.provenance)
        assertTrue(r1.words.isEmpty())

        // Out-of-bounds token timestamp
        val outOfBounds = listOf(
            RawWhisperToken(" Hello", 1, 0.9f, 0.9f, 0.9f, 9500, 9900)
        )
        val r2 = WordTimestampProcessor.processSegmentTokens("Hello", 0L, 2000L, outOfBounds, true)
        assertEquals(TimingProvenance.SENTENCE_ONLY, r2.provenance)
        assertTrue(r2.words.isEmpty())

        // Missing timestamps (-1)
        val missing = listOf(
            RawWhisperToken(" Hello", 1, 0.9f, 0.0f, 0.0f, -1, -1)
        )
        val r3 = WordTimestampProcessor.processSegmentTokens("Hello", 0L, 2000L, missing, true)
        assertEquals(TimingProvenance.SENTENCE_ONLY, r3.provenance)
        assertTrue(r3.words.isEmpty())
    }

    // --- TranscriptPostProcessor ---

    @Test
    fun transcriptPostProcessor_parsesNativeJsonFiltersHallucinationsAndSorts() {
        val json = """
            {
              "language": "en",
              "auto_detected": false,
              "duration_ms": 5000,
              "elapsed_ms": 1200,
              "threads_used": 4,
              "token_timestamps": true,
              "whisper_version": "1.9.6",
              "multilingual": false,
              "segments": [
                {
                  "t0_ms": 2500,
                  "t1_ms": 4800,
                  "text": "Fluency grows daily.",
                  "no_speech_prob": 0.05,
                  "tokens": [
                    {"text": " Fl", "id": 1, "p": 0.9, "pt": 0.8, "ptsum": 1.0, "t0_ms": 2500, "t1_ms": 2800},
                    {"text": "uency", "id": 2, "p": 0.9, "pt": 0.8, "ptsum": 1.0, "t0_ms": 2800, "t1_ms": 3300},
                    {"text": " grows", "id": 3, "p": 0.9, "pt": 0.8, "ptsum": 1.0, "t0_ms": 3400, "t1_ms": 3900},
                    {"text": " daily.", "id": 4, "p": 0.9, "pt": 0.8, "ptsum": 1.0, "t0_ms": 4000, "t1_ms": 4700}
                  ]
                },
                {
                  "t0_ms": 2000,
                  "t1_ms": 2400,
                  "text": "[BLANK_AUDIO]",
                  "no_speech_prob": 0.98,
                  "tokens": []
                },
                {
                  "t0_ms": 200,
                  "t1_ms": 1900,
                  "text": "Hello learner.",
                  "no_speech_prob": 0.02,
                  "tokens": []
                }
              ]
            }
        """.trimIndent()

        val raw = TranscriptPostProcessor.parseRawJson(json).getOrThrow()
        val result = TranscriptPostProcessor.buildResult(raw, ModelRegistry.defaultModel())

        assertEquals(2, result.cues.size)
        assertEquals("Hello learner.", result.cues[0].text)
        assertEquals(TimingProvenance.SENTENCE_ONLY, result.cues[0].provenance)
        assertEquals("Fluency grows daily.", result.cues[1].text)
        assertEquals(TimingProvenance.ENGINE_TOKEN_DERIVED, result.cues[1].provenance)
        assertEquals(listOf("Fluency", "grows", "daily"), result.cues[1].words.map { it.word })
        assertEquals(TimingProvenance.ENGINE_TOKEN_DERIVED, result.overallProvenance)
    }

    // --- Room MIGRATION_2_3 & Atomic Persistence ---

    @Test
    fun roomMigration2To3_preservesExistingDataMapsUntimedAndCreatesJobsTable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_2_3_test.db"
        context.deleteDatabase(dbName)

        // Create a real v2 schema database manually and populate rows
        val helperFactory = FrameworkSQLiteOpenHelperFactory()
        val openHelper = helperFactory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE learning_materials (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, contentType TEXT NOT NULL, sourceRef TEXT NOT NULL, youtubeVideoId TEXT, localUri TEXT, extractedText TEXT NOT NULL, processingStatus TEXT NOT NULL, statusNote TEXT NOT NULL, collectionId INTEGER, category TEXT NOT NULL, dateAdded INTEGER NOT NULL, lastOpenedAt INTEGER NOT NULL, totalDurationMs INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE subtitles (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, materialId INTEGER NOT NULL, orderIndex INTEGER NOT NULL, startMs INTEGER NOT NULL, endMs INTEGER NOT NULL, text TEXT NOT NULL, timingSource TEXT NOT NULL DEFAULT 'SENTENCE', FOREIGN KEY(materialId) REFERENCES learning_materials(id) ON DELETE CASCADE)")
                        db.execSQL("CREATE TABLE vocabulary (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, term TEXT NOT NULL, normalizedTerm TEXT NOT NULL, arabicTranslation TEXT NOT NULL, englishDefinition TEXT NOT NULL, partOfSpeech TEXT NOT NULL, ipaPronunciation TEXT NOT NULL, difficultyLevel TEXT NOT NULL, entryType TEXT NOT NULL, sourceLabel TEXT NOT NULL, sourceMaterialId INTEGER, collectionId INTEGER, contextSentence TEXT NOT NULL, notes TEXT NOT NULL, dateAdded INTEGER NOT NULL, lastReviewedAt INTEGER, nextReviewAt INTEGER NOT NULL, stability REAL NOT NULL, difficulty REAL NOT NULL, elapsedDays REAL NOT NULL, intervalDays REAL NOT NULL, reps INTEGER NOT NULL, lapses INTEGER NOT NULL, consecutiveSuccesses INTEGER NOT NULL, successfulRecalls INTEGER NOT NULL, totalAttempts INTEGER NOT NULL, status TEXT NOT NULL, isFavorite INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO learning_materials (id, title, contentType, sourceRef, extractedText, processingStatus, statusNote, category, dateAdded, lastOpenedAt, totalDurationMs) VALUES (10, 'Legacy Audio', 'AUDIO', 'file://a.mp3', 'Old text', 'READY', 'ok', 'Audio', 1000, 1000, 5000)")
                        db.execSQL("INSERT INTO subtitles (id, materialId, orderIndex, startMs, endMs, text, timingSource) VALUES (100, 10, 0, 0, 2000, 'Timed cue', 'SENTENCE')")
                        db.execSQL("INSERT INTO subtitles (id, materialId, orderIndex, startMs, endMs, text, timingSource) VALUES (101, 10, 1, -1, -1, 'Plain line', 'UNTIMED')")
                        db.execSQL("INSERT INTO vocabulary (id, term, normalizedTerm, arabicTranslation, englishDefinition, partOfSpeech, ipaPronunciation, difficultyLevel, entryType, sourceLabel, sourceMaterialId, contextSentence, notes, dateAdded, nextReviewAt, stability, difficulty, elapsedDays, intervalDays, reps, lapses, consecutiveSuccesses, successfulRecalls, totalAttempts, status, isFavorite) VALUES (50, 'Resilience', 'resilience', 'المرونة', 'Recovery strength', 'noun', '', 'Intermediate', 'Single Word', 'Legacy Audio', 10, 'Timed cue', '', 1000, 2000, 2.5, 5.0, 0.0, 1.0, 1, 0, 1, 1, 1, 'LEARNING', 0)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        openHelper.writableDatabase.close()
        openHelper.close()

        // Apply MIGRATION_2_3 via SupportSQLiteOpenHelper v2 -> v3 upgrade callback
        val upgradeHelper = helperFactory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        assertEquals(2, oldVersion)
                        assertEquals(3, newVersion)
                        FluentPathDatabase.MIGRATION_2_3.migrate(db)
                    }
                })
                .build()
        )
        upgradeHelper.writableDatabase.close()
        upgradeHelper.close()

        val rawDb = SQLiteDatabase.openDatabase(context.getDatabasePath(dbName).absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        rawDb.rawQuery("SELECT timingProvenance FROM subtitles WHERE id = 100", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("SENTENCE_ONLY", c.getString(0))
        }
        rawDb.rawQuery("SELECT timingProvenance FROM subtitles WHERE id = 101", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("UNTIMED", c.getString(0))
        }
        rawDb.rawQuery("SELECT term, reps FROM vocabulary WHERE id = 50", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Resilience", c.getString(0))
            assertEquals(1, c.getInt(1))
        }
        // Verify transcription_jobs table exists and accepts inserts
        rawDb.execSQL("INSERT INTO transcription_jobs (workId, materialId, modelId, stage, progressPercent, message, cueCount, wordTimedCueCount, elapsedMs, startedAt, updatedAt) VALUES ('w1', 10, 'ggml-base.en-q5_1', 'COMPLETED', 100, 'Done', 2, 1, 1500, 1000, 2500)")
        rawDb.rawQuery("SELECT modelId FROM transcription_jobs WHERE workId = 'w1'", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ggml-base.en-q5_1", c.getString(0))
        }
        rawDb.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun saveLocalTranscriptionResult_replacesCuesAtomicallyAndPreservesVocabulary() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, FluentPathDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = FluentPathRepository(db)

        val matId = repo.addLearningMaterial(
            title = "Local Lecture",
            contentType = "AUDIO",
            sourceRef = "content://media/lecture.mp3",
            extractedText = ""
        )
        val savedVocab = repo.saveNewVocab(
            VocabDraft(
                term = "momentum",
                arabicTranslation = "زخم",
                englishDefinition = "Impetus gained by motion.",
                sourceMaterialId = matId,
                sourceLabel = "Local Lecture"
            )
        )
        assertTrue(savedVocab is SaveVocabResult.Created)

        val json = """
            {
              "language": "en",
              "auto_detected": false,
              "duration_ms": 4000,
              "elapsed_ms": 950,
              "threads_used": 4,
              "token_timestamps": true,
              "whisper_version": "1.9.6",
              "multilingual": false,
              "segments": [
                {
                  "t0_ms": 0,
                  "t1_ms": 2200,
                  "text": "Build momentum daily.",
                  "no_speech_prob": 0.01,
                  "tokens": [
                    {"text": " Build", "id": 1, "p": 0.9, "pt": 0.8, "ptsum": 1.0, "t0_ms": 0, "t1_ms": 500},
                    {"text": " momentum", "id": 2, "p": 0.9, "pt": 0.8, "ptsum": 1.0, "t0_ms": 550, "t1_ms": 1300},
                    {"text": " daily.", "id": 3, "p": 0.9, "pt": 0.8, "ptsum": 1.0, "t0_ms": 1350, "t1_ms": 2100}
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = TranscriptPostProcessor.buildResult(
            TranscriptPostProcessor.parseRawJson(json).getOrThrow(),
            ModelRegistry.defaultModel()
        )
        val saveRes = repo.saveLocalTranscriptionResult(matId, parsed)
        assertTrue(saveRes is com.example.data.repository.AttachTranscriptResult.Success)
        val okSave = saveRes as com.example.data.repository.AttachTranscriptResult.Success
        val cueCount = okSave.cueCount
        val wordTimedCount = okSave.wordTimedCueCount
        assertEquals(1, cueCount)
        assertEquals(1, wordTimedCount)

        val cues = repo.observeSubtitlesWithWords(matId).first()
        assertEquals(1, cues.size)
        assertEquals("ENGINE_TOKEN_DERIVED", cues[0].cue.timingProvenance)
        assertEquals(listOf("Build", "momentum", "daily"), cues[0].sortedWords.map { it.word })

        val vocabStillPresent = repo.vocabulary.first()
        assertTrue(vocabStillPresent.any { it.vocab.normalizedTerm == "momentum" })

        repo.upsertTranscriptionJob(
            TranscriptionJobEntity(
                workId = "job-1",
                materialId = matId,
                modelId = ModelRegistry.DEFAULT_MODEL_ID,
                stage = "COMPLETED",
                progressPercent = 100,
                message = "Completed",
                detectedLanguage = "en",
                timingProvenance = "ENGINE_TOKEN_DERIVED",
                cueCount = cueCount,
                wordTimedCueCount = wordTimedCount,
                elapsedMs = 950L,
                startedAt = 1000L,
                updatedAt = 2000L
            )
        )
        assertNotNull(repo.getLatestTranscriptionJob(matId))
        db.close()
    }

    // --- Helpers ---

    private fun testSpec(size: Long, sha256: String) = ModelSpec(
        id = "test-model",
        displayName = "Test Model",
        fileName = "test-model.bin",
        downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/test-model.bin",
        sha256 = sha256,
        expectedSizeBytes = size,
        languageSupport = "English only",
        isEnglishOnly = true,
        isMultilingual = false,
        profile = ModelProfile.BALANCED,
        recommendedRamMb = 256,
        recommendedFor = "Unit test"
    )

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun buildPcm16Wav(sampleRate: Int, channels: Int, durationMs: Int): ByteArray {
        val frames = (sampleRate * durationMs) / 1000
        val dataSize = frames * channels * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * 2)
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        out.write(header.array())
        val data = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val v = (sin(2.0 * PI * 440.0 * i / sampleRate) * 16000.0).toInt().toShort()
            repeat(channels) { data.putShort(v) }
        }
        out.write(data.array())
        return out.toByteArray()
    }

    private fun buildPcm24Wav(sampleRate: Int, samples: IntArray): ByteArray {
        val dataSize = samples.size * 3
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(sampleRate)
        header.putInt(sampleRate * 3)
        header.putShort(3)
        header.putShort(24)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        val out = ByteArrayOutputStream(44 + dataSize)
        out.write(header.array())
        for (s in samples) {
            out.write(s and 0xFF)
            out.write((s shr 8) and 0xFF)
            out.write((s shr 16) and 0xFF)
        }
        return out.toByteArray()
    }

    private fun buildFloat32Wav(sampleRate: Int, sampleCount: Int): ByteArray {
        val dataSize = sampleCount * 4
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(3) // IEEE float
        header.putShort(1)
        header.putInt(sampleRate)
        header.putInt(sampleRate * 4)
        header.putShort(4)
        header.putShort(32)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        val data = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            data.putFloat(sin(2.0 * PI * 440.0 * i / sampleRate).toFloat() * 0.5f)
        }
        val out = ByteArrayOutputStream(44 + dataSize)
        out.write(header.array())
        out.write(data.array())
        return out.toByteArray()
    }

    private fun buildHeaderOnlyWav(): ByteArray {
        val header = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(28)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(16000)
        header.putInt(32000)
        header.putShort(2)
        header.putShort(16)
        return header.array()
    }

    private fun IntArray.repeatToLength(target: Int): IntArray {
        return IntArray(target) { i -> this[i % this.size] }
    }
}
