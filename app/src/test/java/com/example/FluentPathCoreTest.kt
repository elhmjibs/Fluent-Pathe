package com.example

import com.example.core.FsrsCardState
import com.example.core.FsrsScheduler
import com.example.core.LearningStatus
import com.example.core.NotificationScheduler
import com.example.core.ReviewRating
import com.example.core.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FluentPathCoreTest {

    @Test
    fun fsrs_firstGoodReview_schedulesLearningAndPositiveStability() {
        val now = 1_700_000_000_000L
        val res = FsrsScheduler.schedule(FsrsCardState(), ReviewRating.GOOD, now)
        assertEquals(LearningStatus.LEARNING, res.updatedState.status)
        assertEquals(1, res.updatedState.reps)
        assertEquals(1, res.updatedState.successfulRecalls)
        assertTrue(res.updatedState.stability > 2.0)
        assertTrue(res.updatedState.nextReviewAt > now)
    }

    @Test
    fun fsrs_repeatedGoodReviewsOverTime_reachMasteredStrictCriteria() {
        var state = FsrsCardState()
        var clock = 1_700_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L

        repeat(5) {
            val res = FsrsScheduler.schedule(state, ReviewRating.GOOD, clock)
            state = res.updatedState
            clock = state.nextReviewAt + dayMs
        }
        assertEquals(LearningStatus.MASTERED, state.status)
        assertTrue(state.stability >= 14.0)
        assertTrue(FsrsScheduler.calculateMasteryScore(state, clock) >= 60)
    }

    @Test
    fun fsrs_againRating_resetsConsecutiveAndIncreasesLapses() {
        val now = 1_700_000_000_000L
        val afterGood = FsrsScheduler.schedule(FsrsCardState(), ReviewRating.GOOD, now).updatedState
        val afterAgain = FsrsScheduler.schedule(afterGood, ReviewRating.AGAIN, now + 86_400_000L).updatedState
        assertEquals(1, afterAgain.lapses)
        assertEquals(0, afterAgain.consecutiveSuccesses)
        assertEquals(LearningStatus.LEARNING, afterAgain.status)
        assertEquals("10 min", FsrsScheduler.formatInterval(afterAgain.intervalDays, isAgain = true))
    }

    @Test
    fun youtubeUrlValidation_parsesCommonFormatsAndRejectsInvalid() {
        assertEquals("dQw4w9WgXcQ", SubtitleParser.extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", SubtitleParser.extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ?t=12"))
        assertEquals("dQw4w9WgXcQ", SubtitleParser.extractYouTubeVideoId("https://youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", SubtitleParser.extractYouTubeVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", SubtitleParser.extractYouTubeVideoId("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", SubtitleParser.extractYouTubeVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RD123"))
        assertEquals("dQw4w9WgXcQ", SubtitleParser.extractYouTubeVideoId("https://www.youtube.com/live/dQw4w9WgXcQ?feature=share"))
        assertNull(SubtitleParser.extractYouTubeVideoId("https://example.com/not-youtube"))
        assertNull(SubtitleParser.extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQEXTRA"))
        assertNull(SubtitleParser.extractYouTubeVideoId("https://www.youtube.com/watch?v=short"))
        assertFalse(SubtitleParser.isValidYouTubeUrl("hello world"))
    }

    @Test
    fun subtitleParser_parsesSrtAndVttTimestampsAccurately() {
        val srt = """
            1
            00:00:01,500 --> 00:00:04,200
            Keep practicing every single day.

            2
            00:00:05,000 --> 00:00:08,100
            Eventually it becomes effortless.
        """.trimIndent()
        val res = SubtitleParser.parseStrict(srt, "lesson.srt")
        assertTrue(res is com.example.core.SubtitleParseResult.Success)
        val ok = res as com.example.core.SubtitleParseResult.Success
        assertEquals(com.example.core.SubtitleFormat.SRT, ok.format)
        assertFalse(ok.hasWordTimings)
        assertEquals(2, ok.cues.size)
        assertEquals(1500L, ok.cues[0].startMs)
        assertEquals(4200L, ok.cues[0].endMs)
        assertEquals(com.example.core.TimingSource.SENTENCE, ok.cues[0].timingSource)
        assertEquals("Eventually it becomes effortless.", ok.cues[1].text)

        val vtt = """
            WEBVTT

            00:02.000 --> 00:05.500
            <i>Clear</i> context helps memory.
        """.trimIndent()
        val vttRes = SubtitleParser.parseStrict(vtt, "lesson.vtt") as com.example.core.SubtitleParseResult.Success
        assertEquals(com.example.core.SubtitleFormat.VTT, vttRes.format)
        assertFalse(vttRes.hasWordTimings)
        assertEquals(1, vttRes.cues.size)
        assertEquals(2000L, vttRes.cues[0].startMs)
        assertEquals("Clear context helps memory.", vttRes.cues[0].text)
    }

    @Test
    fun subtitleParser_extractsGenuineInlineVttWordTimings() {
        val vtt = """
            WEBVTT

            00:00:01.000 --> 00:00:03.200
            Hello <00:00:01.500><c>world</c> <00:00:02.200><c>today</c>
        """.trimIndent()
        val res = SubtitleParser.parseStrict(vtt, "aligned.vtt")
        assertTrue(res is com.example.core.SubtitleParseResult.Success)
        val ok = res as com.example.core.SubtitleParseResult.Success
        assertTrue(ok.hasWordTimings)
        assertEquals(com.example.core.TimingSource.WORD, ok.cues[0].timingSource)
        assertEquals(3, ok.cues[0].words.size)
        assertEquals("Hello", ok.cues[0].words[0].word)
        assertEquals(1000L, ok.cues[0].words[0].startMs)
        assertEquals("world", ok.cues[0].words[1].word)
        assertEquals(1500L, ok.cues[0].words[1].startMs)
        assertEquals("today", ok.cues[0].words[2].word)
        assertEquals(2200L, ok.cues[0].words[2].startMs)
    }

    @Test
    fun subtitleParser_rejectsInvalidTimestampsAndUnsupportedFormats() {
        val brokenSrt = """
            1
            00:00:05,000 --> 00:00:02,000
            Reversed cue should fail.
        """.trimIndent()
        val err = SubtitleParser.parseStrict(brokenSrt, "broken.srt")
        assertTrue(err is com.example.core.SubtitleParseResult.Error)
        assertEquals(
            com.example.core.SubtitleErrorReason.INVALID_TIMESTAMPS,
            (err as com.example.core.SubtitleParseResult.Error).reason
        )

        val ass = "[Script Info]\nTitle: Test\n[Events]\nDialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Hi"
        val assErr = SubtitleParser.parseStrict(ass, "captions.ass")
        assertTrue(assErr is com.example.core.SubtitleParseResult.Error)
        assertEquals(
            com.example.core.SubtitleErrorReason.UNSUPPORTED_FORMAT,
            (assErr as com.example.core.SubtitleParseResult.Error).reason
        )
    }

    @Test
    fun subtitleParser_flagsPlainTextAsUntimedWithoutFabricatingTimestamps() {
        val res = SubtitleParser.parseStrict("Consistency builds real fluency. Every word counts.")
        assertTrue(res is com.example.core.SubtitleParseResult.Success)
        val ok = res as com.example.core.SubtitleParseResult.Success
        assertEquals(com.example.core.SubtitleFormat.UNTIMED_TEXT, ok.format)
        assertFalse(ok.hasWordTimings)
        assertEquals(-1L, ok.cues[0].startMs)
        assertEquals("--:--", SubtitleParser.formatTimestamp(ok.cues[0].startMs))
        assertEquals(com.example.core.TimingSource.UNTIMED, ok.cues[0].timingSource)
    }

    @Test
    fun transcriptSyncEngine_neverFakesWordHighlightForSentenceOnlyCues() {
        val sentenceOnly = com.example.data.local.SubtitleCueWithWords(
            cue = com.example.data.local.SubtitleCueEntity(
                id = 1,
                materialId = 1,
                orderIndex = 0,
                startMs = 1000L,
                endMs = 4000L,
                text = "Learning takes calm daily effort.",
                timingSource = com.example.core.TimingSource.SENTENCE.name
            ),
            words = emptyList()
        )
        assertEquals(0, com.example.core.TranscriptSyncEngine.findActiveCueIndex(listOf(sentenceOnly), 2000L))
        assertEquals(-1, com.example.core.TranscriptSyncEngine.findActiveWordIndex(sentenceOnly, 2000L))

        val wordTimed = com.example.data.local.SubtitleCueWithWords(
            cue = sentenceOnly.cue.copy(timingSource = com.example.core.TimingSource.WORD.name),
            words = listOf(
                com.example.data.local.SubtitleWordEntity(1, 1, 0, "Learning", 1000L, 1600L),
                com.example.data.local.SubtitleWordEntity(2, 1, 1, "takes", 1600L, 2100L),
                com.example.data.local.SubtitleWordEntity(3, 1, 2, "calm", 2100L, 2700L)
            )
        )
        assertEquals(1, com.example.core.TranscriptSyncEngine.findActiveWordIndex(wordTimed, 1800L))
        assertEquals(2, com.example.core.TranscriptSyncEngine.findActiveWordIndex(wordTimed, 2300L))
    }

    @Test
    fun youtubeErrorMapper_providesActionableMessagesForStandardCodes() {
        assertEquals("Embedding Disabled", com.example.core.YouTubeErrorMapper.fromCode(101).title)
        assertEquals("Embedding Disabled", com.example.core.YouTubeErrorMapper.fromCode(150).title)
        assertEquals("Video Unavailable", com.example.core.YouTubeErrorMapper.fromCode(100).title)
        assertEquals("Invalid Video ID", com.example.core.YouTubeErrorMapper.fromCode(2).title)
        assertEquals("Player Configuration Rejected", com.example.core.YouTubeErrorMapper.fromCode(153).title)
        assertEquals("No Internet Connection", com.example.core.YouTubeErrorMapper.fromCode(com.example.core.YouTubeErrorMapper.ERROR_OFFLINE).title)
    }

    @Test
    fun quietHours_handlesOvernightRange() {
        assertTrue(NotificationScheduler.isInQuietHours(23, enabled = true, startHour = 22, endHour = 7))
        assertTrue(NotificationScheduler.isInQuietHours(5, enabled = true, startHour = 22, endHour = 7))
        assertFalse(NotificationScheduler.isInQuietHours(10, enabled = true, startHour = 22, endHour = 7))
        assertFalse(NotificationScheduler.isInQuietHours(23, enabled = false, startHour = 22, endHour = 7))
    }

    @Test
    fun notificationDelay_isAlwaysPositiveFutureInterval() {
        val delay = NotificationScheduler.computeDelayMs(hour = 9, minute = 0)
        assertTrue(delay >= 1_000L)
        assertNotNull(delay)
    }
}
