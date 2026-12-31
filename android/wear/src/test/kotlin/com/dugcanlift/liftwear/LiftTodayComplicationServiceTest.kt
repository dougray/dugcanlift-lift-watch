package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.data.*
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService.ComplicationRequestListener
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import com.dugcanlift.liftkit.*
import com.dugcanlift.liftkit.face.*
import com.dugcanlift.liftkit.link.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class LiftTodayComplicationServiceTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val res get() = ctx.resources
    private val chicago: ZoneId = ZoneId.of("America/Chicago")
    private val rice = WatchFood("Rice", 130.0, 2.7, 0.3, 28.0, 0.4)

    @Before fun clear() {
        listOf("liftwear", "liftwear_face", "liftwear_session").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    private fun service(at: ZonedDateTime): LiftTodayComplicationService =
        Robolectric.setupService(LiftTodayComplicationService::class.java).also {
            it.clockMillis = { at.toInstant().toEpochMilli() }
            it.zone = { chicago }
        }

    private fun timeline(s: LiftTodayComplicationService, type: ComplicationType = ComplicationType.LONG_TEXT): ComplicationDataTimeline {
        var got: ComplicationDataTimeline? = null
        s.onComplicationRequest(ComplicationRequest(1, type, false), object : ComplicationRequestListener {
            override fun onComplicationData(data: ComplicationData?) { fail("expected a timeline") }
            override fun onComplicationDataTimeline(timeline: ComplicationDataTimeline?) { got = timeline }
        })
        return got!!
    }

    private fun title(d: ComplicationData, at: Instant): String? = (d as LongTextComplicationData).title?.getTextAt(res, at)?.toString()
    private fun body(d: ComplicationData, at: Instant): String? = (d as LongTextComplicationData).text.getTextAt(res, at).toString()

    private fun at(iso: String) = ZonedDateTime.parse(iso)

    @Test fun `a day request on a fresh install shows goal not set, not the defaults`() {
        val now = at("2026-12-29T12:00:00-06:00")
        val d = timeline(service(now)).defaultComplicationData
        assertEquals("0 kcal", title(d, now.toInstant()))
    }

    @Test fun `with confirmed goals the day reads against them`() {
        GoalsStore(ctx).state = GoalsDraft(FaceGoals.DEFAULT).confirm()
        val now = at("2026-12-29T12:00:00-06:00")
        DayLedger(PrefsLedgerStorage(ctx)) { chicago }.record(LoggedFood(rice, 200.0, FoodLogMeal.LUNCH, now.toEpochSecond()))
        assertEquals("260 / 1,748 kcal", title(timeline(service(now)).defaultComplicationData, now.toInstant()))
    }

    @Test fun `a workout request wins over day while a session runs`() {
        val now = at("2026-12-29T12:00:00-06:00")
        val draft = WorkoutDraft("w", "Push", startedAtEpochSeconds = now.toEpochSecond(), updatedAtEpochSeconds = now.toEpochSecond())
        SessionStore(ctx).session = SessionSnapshot.of(draft, null, RestTimer())
        // Nothing logged yet and no rest: the headline stands alone, as the text.
        assertEquals("Freestyle · set 1", body(timeline(service(now)).defaultComplicationData, now.toInstant()))
    }

    @Test fun `the day timeline carries an entry at the next local midnight, on a DST fall-back day too`() {
        val now = at("2026-11-01T12:00:00-06:00") // the day the clocks fell back
        val entries = timeline(service(now)).timelineEntries.toList()
        assertEquals(1, entries.size)
        assertEquals(at("2026-11-02T00:00:00-06:00").toInstant(), entries[0].validity.start)
    }

    @Test fun `the entry at midnight is that day's empty ledger, so just after midnight never shows yesterday`() {
        GoalsStore(ctx).state = GoalsDraft(FaceGoals.DEFAULT).confirm()
        val now = at("2026-12-29T22:00:00-06:00")
        DayLedger(PrefsLedgerStorage(ctx)) { chicago }.record(LoggedFood(rice, 200.0, FoodLogMeal.DINNER, now.toEpochSecond()))
        val t = timeline(service(now))
        assertEquals("260 / 1,748 kcal", title(t.defaultComplicationData, now.toInstant()))
        val tomorrow = t.timelineEntries.single()
        assertEquals("0 of 1,748 kcal", title(tomorrow.complicationData, tomorrow.validity.start))
    }

    @Test fun `a running rest adds an entry at its end time without the rest`() {
        val now = at("2026-12-29T12:00:00-06:00")
        val nowMs = now.toInstant().toEpochMilli()
        val plan = Plan("p", 1, "Push", PlanSource.ROUTINE, "2026-12-29",
            listOf(PlanExercise("Bench press", sets = List(4) { PrescribedSet(weightKg = 83.9, reps = 8) })))
        var g = GuidedSession.start(plan); g = g.recordSet(null).session
        val draft = WorkoutDraft("w", "Push", startedAtEpochSeconds = 1, updatedAtEpochSeconds = 1)
        SessionStore(ctx).session = SessionSnapshot.of(draft, g, RestTimer(90, startedAtMillis = nowMs - 10_000))
        val t = timeline(service(now))
        val end = Instant.ofEpochMilli(nowMs - 10_000 + 90_000)
        assertTrue(body(t.defaultComplicationData, now.toInstant())!!.contains("rest"))
        val after = t.timelineEntries.single()
        assertEquals(end, after.validity.start)
        assertEquals("185 x 8", body(after.complicationData, end))
    }

    @Test fun `preview data never contains the lifter's numbers`() {
        GoalsStore(ctx).state = GoalsDraft(FaceGoals.DEFAULT.copy(kcal = 3333)).confirm()
        val now = at("2026-12-29T12:00:00-06:00")
        DayLedger(PrefsLedgerStorage(ctx)) { chicago }.record(LoggedFood(rice, 1000.0, FoodLogMeal.LUNCH, now.toEpochSecond()))
        val s = service(now)
        val p = s.getPreviewData(ComplicationType.LONG_TEXT) as LongTextComplicationData
        val shown = p.title!!.getTextAt(res, now.toInstant()).toString() + p.text.getTextAt(res, now.toInstant())
        assertFalse(shown, shown.contains("3,333") || shown.contains("1,300") || shown.contains("1300"))
        assertEquals("1,420 / 2,300 kcal", p.title!!.getTextAt(res, now.toInstant()).toString())
        assertNotNull(s.getPreviewData(ComplicationType.SHORT_TEXT))
        assertTrue(s.getPreviewData(ComplicationType.RANGED_VALUE) is RangedValueComplicationData)
    }

    // ---- steps ---------------------------------------------------------------------------------------

    private fun shortText(d: ComplicationData, at: Instant): Pair<String, String?> {
        val c = d as ShortTextComplicationData
        return c.text.getTextAt(res, at).toString() to c.title?.getTextAt(res, at)?.toString()
    }

    private fun grantSteps() {
        org.robolectric.Shadows.shadowOf(ctx as android.app.Application).grantPermissions(android.Manifest.permission.ACTIVITY_RECOGNITION)
    }

    @Test fun `the short slot shows today's steps once they are allowed and known`() {
        val now = at("2026-12-29T12:00:00-06:00")
        grantSteps()
        StepsStore(ctx).save(StepsReading("2026-12-29", 6240, now.toEpochSecond()))
        assertEquals("6,240" to "steps", shortText(timeline(service(now), ComplicationType.SHORT_TEXT).defaultComplicationData, now.toInstant()))
    }

    @Test fun `without the permission the short slot says allow, never a zero`() {
        val now = at("2026-12-29T12:00:00-06:00")
        StepsStore(ctx).save(StepsReading("2026-12-29", 6240, now.toEpochSecond()))
        assertEquals("allow" to "steps", shortText(timeline(service(now), ComplicationType.SHORT_TEXT).defaultComplicationData, now.toInstant()))
    }

    @Test fun `after midnight yesterday's count is not today's`() {
        val now = at("2026-12-29T12:00:00-06:00")
        grantSteps()
        StepsStore(ctx).save(StepsReading("2026-12-29", 6240, now.toEpochSecond()))
        val t = timeline(service(now), ComplicationType.SHORT_TEXT)
        val midnight = t.timelineEntries.single()
        // The next day's entry has no reading of its own yet: the title falls back, the number is never carried over.
        assertNotEquals("6,240", shortText(midnight.complicationData, midnight.validity.start).first)
    }
}
