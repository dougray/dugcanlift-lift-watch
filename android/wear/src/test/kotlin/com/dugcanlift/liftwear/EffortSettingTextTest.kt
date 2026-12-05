package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The home screen's RIR toggle in the spec's words (LIFT superproject
 * `2026-12-02-train-from-alpha-progression-design.md`, item 27), which every LIFT build shares.
 * Change them in every build or in none.
 *
 * Read from the string table pinned to English.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en")
class EffortSettingTextTest {
    @Test fun `the toggle and its footer are the spec's words`() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        assertEquals("Show effort as RIR", res.getString(R.string.effort_toggle))
        assertEquals(
            "RIR is reps in reserve: how many more you could have done. LIFT shows it as 10 − RPE " +
                "and still saves RPE, so your log and your coach read the same.",
            res.getString(R.string.effort_footer),
        )
    }
}
