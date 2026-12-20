package com.aimemefactory.domain.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleTimelineTest {

    @Test
    fun `activeSegmentAt matches inclusive timestamps and ignores blanks`() {
        val cues = listOf(
            SubtitleSegment("1", "पहली लाइन", startMs = 500L, endMs = 2000L),
            SubtitleSegment("2", "   ", startMs = 2100L, endMs = 3000L),
            SubtitleSegment("3", "Second Cue", startMs = 2500L, endMs = 4500L),
        )

        assertNull(SubtitleTimeline.activeSegmentAt(cues, 200L))
        assertEquals("1", SubtitleTimeline.activeSegmentAt(cues, 1500L)?.id)
        assertNull(SubtitleTimeline.activeSegmentAt(cues, 2200L))
        assertEquals("3", SubtitleTimeline.activeSegmentAt(cues, 3000L)?.id)
    }
}
