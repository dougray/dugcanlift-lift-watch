package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Until the goals are saved once, the face shows the day's totals with no "of": it never prints the
 * words "goal not set". The note on the Goals screen must say what the face really does.
 */
@RunWith(RobolectricTestRunner::class)
class GoalsFootnoteTextTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private fun note() = ctx.getString(R.string.goals_footnote_unconfirmed)

    @Test fun `the English note does not promise a goal not set message the face never prints`() {
        assertFalse(note(), note().contains("goal not set", ignoreCase = true))
        assertTrue(note(), note().contains("totals"))
    }

    @Test @Config(qualifiers = "es") fun `the Spanish note does not promise a goal not set message the face never prints`() {
        assertFalse(note(), note().contains("meta sin definir", ignoreCase = true))
        assertTrue(note(), note().contains("totales"))
    }
}
