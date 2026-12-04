package HenryJayZ.CelSuite.Cellium.ui

import HenryJayZ.CelSuite.Cellium.R
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Model Hub (redesigned layout) must inflate and launch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HubLaunchTest {

    @Test
    fun hub_launchesWithoutCrashing() {
        val activity = Robolectric.buildActivity(ModelHubActivity::class.java).setup().get()
        assertNotNull(activity)
        assertNotNull(activity.findViewById<android.view.View>(R.id.hub_ping))
    }
}
