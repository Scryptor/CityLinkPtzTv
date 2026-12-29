package tv.citylink.app.ui.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLayoutTest {
    @Test fun touchPhoneInLocalUsesMobileLayout() {
        assertTrue(usePhoneUi(true, false, false, true, 393))
        assertTrue(usePhoneUi(true, false, false, true, 599))
    }

    @Test fun smallTvAndX4qWithoutLeanbackStillUseRemoteLayout() {
        assertFalse(usePhoneUi(true, true, false, true, 360))
        assertFalse(usePhoneUi(true, false, true, true, 360))
        assertFalse(usePhoneUi(true, false, false, false, 360))
    }

    @Test fun tabletsUnknownSizeAndServerKeepTheirCurrentNavigation() {
        assertFalse(usePhoneUi(true, false, false, true, 600))
        assertFalse(usePhoneUi(true, false, false, true, 0))
        assertFalse(usePhoneUi(false, false, false, true, 393))
    }
}
