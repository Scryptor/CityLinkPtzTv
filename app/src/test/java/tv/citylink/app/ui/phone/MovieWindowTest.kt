package tv.citylink.app.ui.phone

import android.content.pm.ActivityInfo
import org.junit.Assert.*
import org.junit.Test

class MovieWindowTest {
    @Test fun playerFollowsSystemUnlessExplicitlyOverridden() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, MovieOrientation.AUTO.request)
        assertFalse(MovieOrientation.AUTO.fullscreen(landscape = false))
        assertTrue(MovieOrientation.AUTO.fullscreen(landscape = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, MovieOrientation.FULL.request)
        assertTrue(MovieOrientation.FULL.fullscreen(landscape = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, MovieOrientation.INLINE.request)
        assertFalse(MovieOrientation.INLINE.fullscreen(landscape = true))
    }

    @Test fun returnToAutoOnlyAfterSensorMatchesManualChoice() {
        assertTrue(MovieOrientation.FULL.matchesSensor(90))
        assertTrue(MovieOrientation.FULL.matchesSensor(268))
        assertFalse(MovieOrientation.FULL.matchesSensor(4))
        assertTrue(MovieOrientation.INLINE.matchesSensor(355))
        assertTrue(MovieOrientation.INLINE.matchesSensor(3))
        assertFalse(MovieOrientation.INLINE.matchesSensor(-1))
        assertFalse(MovieOrientation.INLINE.matchesSensor(180))
        assertFalse(MovieOrientation.INLINE.matchesSensor(271))
    }
}
