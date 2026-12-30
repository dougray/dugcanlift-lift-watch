package com.dugcanlift.liftwear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a tap on the complication lands, decided at tap time from what is true then (Review Focus 4). */
class FaceRoutingTest {
    private fun resolve(requested: String?, running: Boolean, guided: Boolean) = FaceRouting.resolve(requested, running, guided)

    @Test fun `food log requested, no session, opens the food log`() =
        assertEquals(FaceDestination.FOOD_LOG, resolve("food_log", running = false, guided = false))

    @Test fun `food log requested but a guided session is running lands on the session, never over it`() =
        assertEquals(FaceDestination.SESSION, resolve("food_log", running = true, guided = true))

    @Test fun `food log requested while a free workout runs lands on its exercises`() =
        assertEquals(FaceDestination.EXERCISES, resolve("food_log", running = true, guided = false))

    @Test fun `session requested but it has ended goes Home`() {
        assertNull(resolve("workout", running = false, guided = false))
        assertNull(resolve("workout", running = false, guided = true))
    }

    @Test fun `session requested, guided or free`() {
        assertEquals(FaceDestination.SESSION, resolve("workout", running = true, guided = true))
        assertEquals(FaceDestination.EXERCISES, resolve("workout", running = true, guided = false))
    }

    @Test fun `junk or an absent extra goes Home`() {
        assertNull(resolve(null, running = false, guided = false))
        assertNull(resolve("", running = true, guided = true))
        assertNull(resolve("delete_everything", running = false, guided = false))
    }
}
