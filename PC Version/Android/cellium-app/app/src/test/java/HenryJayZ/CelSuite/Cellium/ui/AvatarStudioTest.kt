package HenryJayZ.CelSuite.Cellium.ui

import android.widget.TextView
import HenryJayZ.CelSuite.Cellium.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Avatar Studio must see the 76 bundled base expressions, not "0 bases". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AvatarStudioTest {

    @Test
    fun studio_shows76Bases() {
        val activity = Robolectric.buildActivity(AvatarStudioActivity::class.java).setup().get()
        val count = activity.findViewById<TextView>(R.id.studio_count).text.toString()
        assertTrue("expected 76 bases, got: $count", count.startsWith("76 bases"))
    }
}
