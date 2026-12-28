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
        assertNull(SubtitleParser.extractYouTubeVideoId("https://example.com/not-youtube"))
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
        val cues = SubtitleParser.parseSubtitles(srt)
        assertEquals(2, cues.size)
        assertEquals(1500L, cues[0].startMs)
        assertEquals(4200L, cues[0].endMs)
        assertEquals("Eventually it becomes effortless.", cues[1].text)

        val vtt = """
            WEBVTT

            00:02.000 --> 00:05.500
            <i>Clear</i> context helps memory.
        """.trimIndent()
        val vttCues = SubtitleParser.parseSubtitles(vtt)
        assertEquals(1, vttCues.size)
        assertEquals(2000L, vttCues[0].startMs)
        assertEquals("Clear context helps memory.", vttCues[0].text)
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
