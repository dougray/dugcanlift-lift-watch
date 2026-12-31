package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Android stops showing the permission dialog after two refusals and answers "denied" at once, so a
 * button that only asks would do nothing. The Allow steps chip sends the lifter to Settings then.
 */
@RunWith(RobolectricTestRunner::class)
class StepsAskTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    @Before fun clear() { ctx.getSharedPreferences("liftwear_face", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun `a first and a second ask go to the system dialog`() {
        val ask = StepsAsk(StepsStore(ctx))
        assertEquals(StepsAskAction.ASK, ask.action)
        ask.refused()
        assertEquals(StepsAskAction.ASK, ask.action)
    }

    @Test fun `after two refusals the chip opens Settings instead`() {
        val ask = StepsAsk(StepsStore(ctx))
        ask.refused(); ask.refused()
        assertEquals(StepsAskAction.OPEN_SETTINGS, ask.action)
    }

    @Test fun `the count survives leaving the screen`() {
        StepsAsk(StepsStore(ctx)).apply { refused(); refused() }
        assertEquals(StepsAskAction.OPEN_SETTINGS, StepsAsk(StepsStore(ctx)).action)
    }

    @Test fun `granting forgets the refusals`() {
        val ask = StepsAsk(StepsStore(ctx))
        ask.refused(); ask.refused()
        ask.granted()
        assertEquals(StepsAskAction.ASK, StepsAsk(StepsStore(ctx)).action)
    }
}
