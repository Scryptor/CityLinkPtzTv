package tv.citylink.app.ai

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReviewKeyTest {
    @Test fun separateKeystoreAliasesSurviveReopenAndDeleteIndependently() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun personal() = ReviewKey(context, "citylink.test.sber", "test_sber")
        fun cloud() = ReviewKey(context, "citylink.test.cloud", "test_cloud")
        val prefs = context.getSharedPreferences("ai_reviews", Context.MODE_PRIVATE)
        try {
            personal().write("first-test-value")
            cloud().write("second-test-value")
            assertNotEquals("first-test-value", prefs.getString("test_sber", null))
            assertNotEquals("second-test-value", prefs.getString("test_cloud", null))
            assertEquals("second-test-value", cloud().read())
            cloud().write("")
            assertFalse(cloud().exists())
            assertEquals("first-test-value", personal().read())
            cloud().write("third-test-value")
            personal().write("")
            assertEquals("third-test-value", cloud().read())
        } finally {
            personal().write("")
            cloud().write("")
        }
    }
}
