package com.dugcanlift.liftwear

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The home screen's RIR toggle in the spec's words (LIFT superproject
 * `2026-12-02-train-from-alpha-progression-design.md`, item 27), which every LIFT build shares.
 * Change them in every build or in none.
 */
class EffortSettingTextTest {
    @Test fun `the toggle and its footer are the spec's words`() {
        assertEquals("Show effort as RIR", EFFORT_TOGGLE)
        assertEquals(
            "RIR is reps in reserve: how many more you could have done. LIFT shows it as 10 − RPE " +
                "and still saves RPE, so your log and your coach read the same.",
            EFFORT_FOOTER,
        )
    }
}
