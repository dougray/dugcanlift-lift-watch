package com.dugcanlift.liftwear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.data.*
import com.dugcanlift.liftkit.*
import com.dugcanlift.liftkit.face.*
import com.dugcanlift.liftkit.link.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class FaceComplicationContentTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val res get() = ctx.resources
    private val words = FaceWords.English
    private val tap: PendingIntent get() = PendingIntent.getActivity(ctx, 1, Intent(), PendingIntent.FLAG_IMMUTABLE)
    private val goals = GoalsState(FaceGoals.DEFAULT.copy(kcal = 2300), true)
    private val totals = DayTotals(1420.4, 98.2, 142.1, 44.4, 3)
    private val now = Instant.parse("2026-12-29T18:00:00Z")

    private fun day(t: DayTotals = totals, g: GoalsState = goals, steps: StepsState = StepsState.Count(6240)) =
        FaceState.day(t, g, steps, "2026-12-29", words)

    private fun text(t: ComplicationText?, at: Instant = now): String? = t?.getTextAt(res, at)?.toString()

    private fun build(type: ComplicationType, lines: FaceLines, at: Long = now.toEpochMilli()) =
        FaceComplicationContent.build(type, lines, tap, words, at)

    @Test fun `long text carries the day lines over the macros`() {
        val d = build(ComplicationType.LONG_TEXT, day()) as LongTextComplicationData
        assertEquals("1,420 / 2,300 kcal", text(d.title))
        assertEquals("P 98/160  C 142/167  F 44/49", text(d.text))
    }

    @Test fun `long text with no detail reads the source, and with neither the headline alone`() {
        val noDetail = day().copy(detail = null)
        val a = build(ComplicationType.LONG_TEXT, noDetail) as LongTextComplicationData
        assertEquals("from this watch", text(a.text))
        val bare = day().copy(detail = null, source = null)
        val b = build(ComplicationType.LONG_TEXT, bare) as LongTextComplicationData
        assertEquals("1,420 / 2,300 kcal", text(b.text))
        assertNull(b.title)
    }

    @Test fun `short text carries steps titled steps and falls back to kcal`() {
        val steps = build(ComplicationType.SHORT_TEXT, day()) as ShortTextComplicationData
        assertEquals("6,240", text(steps.text)); assertEquals("steps", text(steps.title))
        val kcal = build(ComplicationType.SHORT_TEXT, day(steps = StepsState.Unavailable)) as ShortTextComplicationData
        assertEquals("1,420", text(kcal.text)); assertEquals("kcal", text(kcal.title))
    }

    @Test fun `ranged value is eaten against goal, clamped when over`() {
        val under = build(ComplicationType.RANGED_VALUE, day()) as RangedValueComplicationData
        assertEquals(1420f, under.value, 0f); assertEquals(0f, under.min, 0f); assertEquals(2300f, under.max, 0f)
        val over = build(ComplicationType.RANGED_VALUE, day(t = totals.copy(kcal = 2400.0))) as RangedValueComplicationData
        assertEquals(2300f, over.value, 0f)
        assertTrue("the words still say it is over", text(over.contentDescription)!!.startsWith("2,400 / 2,300 kcal"))
    }

    @Test fun `the arc is labeled with calories, never with steps`() {
        listOf(StepsState.Count(6240), StepsState.Unauthorized, StepsState.Unavailable).forEach { steps ->
            val r = build(ComplicationType.RANGED_VALUE, day(steps = steps)) as RangedValueComplicationData
            assertEquals("1,420", text(r.text)); assertEquals("kcal", text(r.title))
        }
    }

    @Test fun `ranged value with no goal is NoData, never a zero arc`() {
        val d = build(ComplicationType.RANGED_VALUE, day(g = GoalsState()))
        assertTrue(d is NoDataComplicationData)
    }

    @Test fun `an unsupported type is NoData`() {
        assertTrue(build(ComplicationType.MONOCHROMATIC_IMAGE, day()) is NoDataComplicationData)
        assertTrue(build(ComplicationType.SMALL_IMAGE, day()) is NoDataComplicationData)
    }

    @Test fun `every data carries the tap action`() {
        listOf(ComplicationType.LONG_TEXT, ComplicationType.SHORT_TEXT, ComplicationType.RANGED_VALUE).forEach { type ->
            val d = build(type, day())
            val got = when (d) {
                is LongTextComplicationData -> d.tapAction
                is ShortTextComplicationData -> d.tapAction
                is RangedValueComplicationData -> d.tapAction
                else -> null
            }
            assertNotNull("$type", got)
        }
    }

    @Test fun `workout long text counts down to the rest end time in stopwatch style`() {
        val plan = Plan("p", 1, "Push", PlanSource.ROUTINE, "2026-12-29",
            listOf(PlanExercise("Bench press", sets = List(4) { PrescribedSet(weightKg = 83.9, reps = 8) })))
        var g = GuidedSession.start(plan); repeat(2) { g = g.recordSet(null).session }
        val nowMs = now.toEpochMilli()
        val rest = RestTimer(90, startedAtMillis = nowMs - 18_000)
        val draft = WorkoutDraft("w", "Push", startedAtEpochSeconds = 1, updatedAtEpochSeconds = 1)
        val lines = FaceState.workout(SessionSnapshot.of(draft, g, rest), WeightUnit.POUNDS, nowMs, words)
        val d = build(ComplicationType.LONG_TEXT, lines, nowMs) as LongTextComplicationData
        assertEquals("Bench press · set 3 of 4", text(d.title))
        val end = Instant.ofEpochMilli(lines.restEndsAtEpochMillis!!)
        assertEquals("185 x 8  rest 01:12", text(d.text, end.minusSeconds(72)))
        assertEquals("185 x 8  rest 00:30", text(d.text, end.minusSeconds(30)))
    }

    @Test fun `the content description is the full lines`() {
        val d = build(ComplicationType.SHORT_TEXT, day()) as ShortTextComplicationData
        val desc = text(d.contentDescription)!!
        listOf("1,420 / 2,300 kcal", "P 98/160", "6,240 steps", "from this watch").forEach { assertTrue(desc, desc.contains(it)) }
    }
}
