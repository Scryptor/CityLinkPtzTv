package tv.citylink.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPlaybackFactoryTest {
    @Test fun androidTvUsesVlcOnBothPackagedArmArchitectures() {
        for (abi in listOf("armeabi-v7a", "arm64-v8a")) {
            assertTrue(preferVlcForTv(abi, television = true, x4q = false, touchscreen = false))
            assertTrue(preferVlcForTv(abi, television = true, x4q = false, touchscreen = true))
        }
    }

    @Test fun tvBoxesWithoutLeanbackIncludeX4qAndNonTouchAndroid() {
        assertTrue(preferVlcForTv("armeabi-v7a", television = false, x4q = true, touchscreen = true))
        assertTrue(preferVlcForTv("arm64-v8a", television = false, x4q = false, touchscreen = false))
    }

    @Test fun touchPhonesAndTabletsKeepExoPlayer() {
        assertFalse(preferVlcForTv("arm64-v8a", television = false, x4q = false, touchscreen = true))
    }

    @Test fun unsupportedOrUnknownAbiDoesNotLoadNativeVlc() {
        for (abi in listOf("x86", "x86_64", null)) {
            assertFalse(preferVlcForTv(abi, television = true, x4q = false, touchscreen = false))
        }
    }
}
