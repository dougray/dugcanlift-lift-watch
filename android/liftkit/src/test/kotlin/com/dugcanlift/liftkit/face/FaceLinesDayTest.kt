package com.dugcanlift.liftkit.face

import com.dugcanlift.liftkit.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class FaceLinesDayTest {
    private val chicago: ZoneId = ZoneId.of("America/Chicago")
    private val goals = GoalsState(FaceGoals.DEFAULT.copy(kcal = 2300), confirmed = true)
    private val totals = DayTotals(1420.4, 98.2, 142.1, 44.4, entryCount = 3)
    private val today = "2026-12-29"

    private fun day(
        t: DayTotals = totals, g: GoalsState = goals, steps: StepsState = StepsState.Count(6240),
        forDay: String = today, words: FaceWords = FaceWords.English,
    ): FaceLines = FaceState.day(t, g, steps, forDay, words)

    @Test fun `with goals the day reads against them`() {
        val f = day()
        assertEquals(FaceMode.DAY, f.mode)
        assertEquals("1,420 / 2,300 kcal", f.headline)
        assertEquals("P 98/160  C 142/167  F 44/49", f.detail)
        assertEquals("6,240 steps", f.steps)
        assertEquals("from this watch", f.source)
        assertNull(f.restEndsAtEpochMillis)
    }

    @Test fun `nothing logged shows the goal and zeroed macros`() {
        val f = day(t = DayTotals.EMPTY)
        assertEquals("0 of 2,300 kcal", f.headline)
        assertEquals("P 0/160  C 0/167  F 0/49", f.detail)
    }

    @Test fun `goal not set shows totals only, still labeled from this watch`() {
        val f = day(g = GoalsState())
        assertEquals("1,420 kcal", f.headline)
        assertEquals("P 98  C 142  F 44", f.detail)
        assertNull(f.progress)
        assertEquals("from this watch", f.source)
    }

    @Test fun `a macro with no goal prints its total alone`() {
        val f = day(g = GoalsState(FaceGoals.DEFAULT.copy(kcal = 2300, proteinG = 0), true))
        assertEquals("P 98  C 142/167  F 44/49", f.detail)
    }

    @Test fun `steps without permission read Steps allow in LIFT, never 0`() {
        val f = day(steps = StepsState.Unauthorized)
        assertEquals("Steps: allow in LIFT", f.steps)
        assertEquals("allow", f.shortText)
        assertEquals("steps", f.shortTitle)
    }

    @Test fun `steps with no reading, or a reading from yesterday, leave the line out`() {
        val yesterday = StepsReading("2026-12-28", 9000, 0L)
        assertEquals(StepsState.Unavailable, StepsState.resolve(true, yesterday, today))
        assertEquals(StepsState.Unavailable, StepsState.resolve(true, null, today))
        assertEquals(StepsState.Unauthorized, StepsState.resolve(false, StepsReading(today, 5, 0L), today))
        assertEquals(StepsState.Count(5), StepsState.resolve(true, StepsReading(today, 5, 0L), today))
        val f = day(steps = StepsState.Unavailable)
        assertNull(f.steps)
        assertEquals("1,420", f.shortText)
        assertEquals("kcal", f.shortTitle)
    }

    @Test fun `short text carries steps when there are some`() {
        val f = day()
        assertEquals("6,240", f.shortText)
        assertEquals("steps", f.shortTitle)
    }

    @Test fun `progress is eaten against the calorie goal, clamped to it, and overGoal says so`() {
        val f = day(t = totals.copy(kcal = 2400.0))
        assertEquals(FaceProgress(2300f, 2300f), f.progress)
        assertTrue(f.overGoal)
        assertEquals("2,400 / 2,300 kcal", f.headline)
        val under = day()
        assertEquals(FaceProgress(1420f, 2300f), under.progress)
        assertFalse(under.overGoal)
    }

    @Test fun `rounding is half up on the sum`() {
        assertEquals("1,421 / 2,300 kcal", day(t = totals.copy(kcal = 1420.5)).headline)
    }

    @Test fun `numbers group by locale`() {
        val de = FaceWords.English(Locale.GERMANY)
        assertEquals("1.420 / 2.300 kcal", day(words = de).headline)
    }

    @Test fun `day state is for the day it is asked about`() {
        val ledger = DayLedger(InMemoryLedgerStorage()) { chicago }
        ledger.record(LoggedFood(WatchFood("Rice", 130.0, 2.7, 0.3, 28.0, 0.4), 100.0, FoodLogMeal.LUNCH,
            ZonedDateTime.parse("2026-12-29T12:00:00-06:00").toEpochSecond()))
        val tomorrow = "2026-12-30"
        val f = day(t = ledger.totals(tomorrow), forDay = tomorrow)
        assertEquals("0 of 2,300 kcal", f.headline)
    }

    @Test fun `a goal pushed to zero calories after confirming is goal not set`() {
        val f = day(g = GoalsState(FaceGoals.DEFAULT.copy(kcal = 0), true))
        assertEquals("1,420 kcal", f.headline)
        assertNull(f.progress)
    }

    @Test fun `the arc's own text is calories, whatever the short slot says about steps`() {
        val totals = DayTotals(874.0, 50.0, 90.0, 20.0, entryCount = 2)
        val goals = GoalsState(FaceGoals.DEFAULT, confirmed = true)
        val withSteps = FaceState.day(totals, goals, StepsState.Count(6240), "2026-12-29")
        assertEquals("6,240", withSteps.shortText)
        assertEquals("874", withSteps.progressText)
        assertEquals("kcal", withSteps.progressTitle)
        val noPermission = FaceState.day(totals, goals, StepsState.Unauthorized, "2026-12-29")
        assertEquals("874", noPermission.progressText)
        assertEquals("kcal", noPermission.progressTitle)
    }
}
