package com.nuvio.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RonStreamQualityTest {
    @Test
    fun `reads the resolution from the text`() {
        assertEquals("1080p", RonStreamQuality.resolutionLabel("Addon\nOne Piece 1080p WEB-DL"))
        assertEquals("4K", RonStreamQuality.resolutionLabel("Film 2160p HDR"))
        assertEquals("4K", RonStreamQuality.resolutionLabel("Film 4K"))
        assertNull(RonStreamQuality.resolutionLabel("Film senza dati"))
    }

    @Test
    fun `reads the size from the text`() {
        assertEquals((2.5 * (1L shl 30)).toLong(), RonStreamQuality.sizeBytes("💾 2.5 GB · ITA"))
        assertEquals(700L * (1L shl 20), RonStreamQuality.sizeBytes("700MB"))
        assertEquals((1.5 * (1L shl 30)).toLong(), RonStreamQuality.sizeBytes("1,5 GiB"))
        assertNull(RonStreamQuality.sizeBytes("Audio 5.1 ITA"))
    }
}
