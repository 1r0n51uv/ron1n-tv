package com.nuvio.tv.data.repository

import com.nuvio.tv.data.remote.api.IntroDbSegment
import com.nuvio.tv.data.remote.api.IntroDbSegmentsResponse
import org.junit.Assert.assertEquals
import org.junit.Test

class IntroDbEpisodeSegmentsTest {
    private fun seg(start: Double, end: Double) = IntroDbSegment(startSec = start, endSec = end)

    @Test
    fun `episodes keep intro, recap, outro and the post-credits scene`() {
        val intervals = IntroDbSegmentsResponse(
            intro = seg(60.0, 90.0), recap = seg(0.0, 50.0),
            outro = seg(2_700.0, 2_760.0), postCredits = seg(2_770.0, 2_800.0)
        ).toSkipIntervals(movie = false)
        assertEquals(listOf("intro", "recap", "outro", "post-credits"), intervals.map { it.type })
    }

    @Test
    fun `an episode outro overlapping the post-credits scene stops where the scene starts`() {
        val intervals = IntroDbSegmentsResponse(
            outro = seg(2_700.0, 2_800.0), postCredits = seg(2_760.0, 2_790.0)
        ).toSkipIntervals(movie = false)
        assertEquals(2_760.0, intervals.single { it.type == "outro" }.endTime, 0.0)
    }
}
