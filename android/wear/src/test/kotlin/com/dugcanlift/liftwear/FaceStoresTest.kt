package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dugcanlift.liftkit.*
import com.dugcanlift.liftkit.face.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class FaceStoresTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val rice = WatchFood("Rice", 130.0, 2.7, 0.3, 28.0, 0.4)
    private val zone = ZoneId.of("America/Chicago")

    @Before fun clear() { ctx.getSharedPreferences("liftwear_face", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun `a ledger written through PrefsLedgerStorage reads back`() {
        val secs = ZonedDateTime.parse("2026-12-29T12:00:00-06:00").toEpochSecond()
        DayLedger(PrefsLedgerStorage(ctx)) { zone }.record(LoggedFood(rice, 200.0, FoodLogMeal.LUNCH, secs))
        val again = DayLedger(PrefsLedgerStorage(ctx)) { zone }
        assertEquals(260.0, again.totals("2026-12-29").kcal, 1e-9)
    }

    @Test fun `GoalsStore starts unconfirmed with the defaults`() {
        val s = GoalsStore(ctx).state
        assertFalse(s.confirmed)
        assertEquals(FaceGoals.DEFAULT, s.goals)
        assertNull(s.effective)
    }

    @Test fun `confirmed goals survive a new GoalsStore`() {
        GoalsStore(ctx).state = GoalsDraft(FaceGoals.DEFAULT).adjusted(GoalField.KCAL, 10).confirm()
        val s = GoalsStore(ctx).state
        assertTrue(s.confirmed)
        assertEquals(2248, s.effective!!.kcal)
    }

    @Test fun `a corrupt ledger blob is quarantined once and the first one wins`() {
        val storage = PrefsLedgerStorage(ctx)
        storage.quarantine("first".toByteArray())
        storage.quarantine("second".toByteArray())
        val prefs = ctx.getSharedPreferences("liftwear_face", Context.MODE_PRIVATE)
        val parked = android.util.Base64.decode(prefs.getString("day_ledger.corrupt", null)!!, android.util.Base64.NO_WRAP)
        assertEquals("first", String(parked))
    }

    @Test fun `the face's prefs are not the food log's`() {
        PrefsLogStorage(ctx).write("log".toByteArray())
        assertNull(PrefsLedgerStorage(ctx).read())
    }

    @Test fun `a ledger value that is not base64 reads as no day and is quarantined on the next record`() {
        val prefs = ctx.getSharedPreferences("liftwear_face", Context.MODE_PRIVATE)
        prefs.edit().putString("day_ledger", "!!not base64!!").commit()
        val ledger = DayLedger(PrefsLedgerStorage(ctx)) { zone }
        assertEquals(DayTotals.EMPTY, ledger.totals("2026-12-29"))
        val secs = ZonedDateTime.parse("2026-12-29T12:00:00-06:00").toEpochSecond()
        ledger.record(LoggedFood(rice, 200.0, FoodLogMeal.LUNCH, secs))
        assertEquals(260.0, DayLedger(PrefsLedgerStorage(ctx)) { zone }.totals("2026-12-29").kcal, 1e-9)
        assertNotNull(prefs.getString("day_ledger.corrupt", null))
    }
}
