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

@RunWith(RobolectricTestRunner::class)
class AppContainerLogFoodTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val rice = WatchFood("Rice", 130.0, 2.7, 0.3, 28.0, 0.4)
    private val nowSecs = 1_758_800_000L
    private val today = dayKey(nowSecs)
    private fun entry(offset: Long = 0) = LoggedFood(rice, 100.0, FoodLogMeal.LUNCH, nowSecs + offset)

    private class Counting : ComplicationRefresher { var n = 0; override fun refresh() { n++ } }

    @Before fun clear() {
        listOf("liftwear", "liftwear_face").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    private fun container(refresher: ComplicationRefresher = NoRefresh, ledger: DayLedger? = null) =
        AppContainer(ctx, complications = refresher, ledgerOverride = ledger)

    @Test fun `logging a food writes the food log and the ledger, then tells the complication`() {
        val counting = Counting()
        val c = container(counting)
        c.logFood(entry())
        assertEquals(1, c.log.entries.size)
        assertEquals(130.0, c.ledger.totals(today).kcal, 1e-9)
        assertEquals(1, counting.n)
    }

    @Test fun `export, clear and remove on the food log leave the ledger's totals`() {
        val c = container()
        c.logFood(entry(0)); c.logFood(entry(60))
        val before = c.ledger.totals(today)
        c.log.remove(listOf(entry(0)))
        assertEquals(before, c.ledger.totals(today))
        c.log.clear()
        assertTrue(c.log.entries.isEmpty())
        assertEquals(before, c.ledger.totals(today))
        assertEquals(2, before.entryCount)
    }

    @Test fun `a throwing ledger still leaves the food in the log`() {
        val broken = DayLedger(object : LedgerStorage {
            override fun read(): ByteArray? = null
            override fun write(bytes: ByteArray) { throw IllegalStateException("disk full") }
            override fun quarantine(bytes: ByteArray) = Unit
        })
        val counting = Counting()
        val c = container(counting, broken)
        c.logFood(entry())
        assertEquals(1, c.log.entries.size)
        assertEquals("the complication is still told", 1, counting.n)
    }
}
