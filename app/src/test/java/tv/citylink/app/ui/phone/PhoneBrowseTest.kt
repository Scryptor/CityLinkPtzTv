package tv.citylink.app.ui.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneBrowseTest {
    @Test fun phonesGetReadablePosters() {
        assertEquals(2, posterColumns(320))
        assertEquals(2, posterColumns(360))
        assertEquals(2, posterColumns(393))
        assertEquals(3, posterColumns(480))
        assertEquals(1, posterColumns(240))
    }
}
