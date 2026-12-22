package io.putdotio.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MainActivityFontScaleTest {
    @Test
    fun tvTextStopsAtTheLargeStep() {
        val previous = RuntimeEnvironment.getApplication().resources.configuration.fontScale
        try {
            RuntimeEnvironment.setFontScale(2f)
            val activity = Robolectric.buildActivity(MainActivity::class.java).get()
            assertEquals(1.15f, activity.resources.configuration.fontScale)
        } finally {
            RuntimeEnvironment.setFontScale(previous)
        }
    }
}
