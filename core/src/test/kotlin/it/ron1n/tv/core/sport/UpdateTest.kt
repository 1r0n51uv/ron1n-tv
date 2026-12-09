package it.ron1n.tv.core.sport

import it.ron1n.tv.core.update.isNewer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {
    @Test
    fun `confronto versioni`() {
        assertTrue(isNewer("0.10.0", "0.9.3"))
        assertTrue(isNewer("v0.4.1", "0.4.0"))
        assertFalse(isNewer("0.4.0", "0.4.0"))
        assertFalse(isNewer("0.3.9", "0.4.0"))
    }
}
