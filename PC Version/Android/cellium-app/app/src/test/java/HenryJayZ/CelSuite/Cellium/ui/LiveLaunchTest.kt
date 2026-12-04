package HenryJayZ.CelSuite.Cellium.ui

import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Live call (redesigned layout) must inflate and launch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveLaunchTest {

    @Test
    fun live_launchesWithoutCrashing() {
        val activity = Robolectric.buildActivity(LiveCallActivity::class.java).setup().get()
        assertNotNull(activity)
    }
}
