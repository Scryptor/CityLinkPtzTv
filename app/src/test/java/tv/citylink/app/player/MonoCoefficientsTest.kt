package tv.citylink.app.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MonoCoefficientsTest {
    @Test fun stereoAveragesIntoBothOutputs() {
        assertArrayEquals(floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f), ExoEngine.monoCoefficients(2), 1e-6f)
    }

    @Test fun surroundSumsToOnePerOutputAndDropsLfe() {
        val c = ExoEngine.monoCoefficients(6)
        for (out in 0..1) assertEquals(1f, (0 until 6).sumOf { c[it * 2 + out].toDouble() }.toFloat(), 1e-5f)
        assertEquals(0f, c[3 * 2], 0f) // LFE
        assertEquals(true, c[2 * 2] > c[0]) // центр весомее L
    }
}
