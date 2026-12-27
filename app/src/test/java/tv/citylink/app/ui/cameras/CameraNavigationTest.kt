package tv.citylink.app.ui.cameras

import org.junit.Assert.*
import org.junit.Test

class CameraNavigationTest {
    @Test fun noOutOfBoundsAndNoHolesAtEnd() {
        for (columns in 2..3) {
            for (size in listOf(0, 1, 5, 6, 7, 17)) {
                val grid = CameraNavigation(size, columns)
                if (size == 0) {
                    assertEquals(-1, grid.page(0, 1))
                    continue
                }
                for (i in 0 until size) {
                    for (d in listOf(-1, 1)) {
                        assertTrue(grid.horizontal(i, d) in 0 until size)
                        assertTrue(grid.vertical(i, d) in 0 until size)
                        assertTrue(grid.page(i, d) in 0 until size)
                    }
                }
            }
        }
        val grid = CameraNavigation(17, 3)
        assertEquals(2, grid.horizontal(2, 1))
        assertEquals(3, grid.horizontal(3, -1))
        assertEquals(6, grid.vertical(3, 1))
        assertEquals(16, grid.vertical(14, 1))
        assertEquals(16, grid.vertical(16, 1))
        assertEquals(13, grid.vertical(16, -1))
        assertEquals(6, CameraNavigation(7, 3).vertical(5, 1))
    }

    @Test fun pagePreservesCellAndClampsOnIncompletePage() {
        val grid = CameraNavigation(17, 3)
        assertEquals(8, grid.page(2, 1))
        assertEquals(16, grid.page(11, 1))
        assertEquals(16, grid.page(16, 1))
        assertEquals(10, grid.page(16, -1))
        assertEquals(3, grid.page(3, -1))
        assertEquals(6, CameraNavigation(7, 2).page(1, 1))
        assertEquals(4, CameraNavigation(5, 3).page(4, 1))
    }

    @Test fun longPressConsumesReleaseAndAllRepeats() {
        val press = CameraOkPress()
        assertTrue(press.down())
        assertFalse(press.down())
        assertTrue(press.hold())
        assertFalse(press.hold())
        assertEquals(CameraOkAction.None, press.up(held = true))
        assertEquals(CameraOkAction.None, press.up(held = false))
        press.down()
        assertEquals(CameraOkAction.Toggle, press.up(held = true))
        press.down()
        assertEquals(CameraOkAction.Open, press.up(held = false))
        press.down()
        press.cancel()
        assertEquals(CameraOkAction.None, press.up(held = false))
    }
}
