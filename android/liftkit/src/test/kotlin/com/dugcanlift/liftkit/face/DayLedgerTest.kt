package com.dugcanlift.liftkit.face

import com.dugcanlift.liftkit.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DayLedgerTest {
    private val chicago: ZoneId = ZoneId.of("America/Chicago")
    private val rice = WatchFood("Rice", kcal = 130.0, protein = 2.7, fat = 0.3, carbs = 28.0, fibre = 0.4)
    private fun at(iso: String) = ZonedDateTime.parse(iso).toEpochSecond()
    private fun food(secs: Long, grams: Double = 100.0, f: WatchFood = rice) = LoggedFood(f, grams, FoodLogMeal.LUNCH, secs)
    private fun ledger(storage: InMemoryLedgerStorage = InMemoryLedgerStorage()) = DayLedger(storage) { chicago }

    @Test fun `a food is scaled from per 100 g to its grams`() {
        val l = ledger()
        l.record(food(at("2026-12-29T12:00:00-06:00"), grams = 150.0))
        val t = l.totals("2026-12-29")
        assertEquals(195.0, t.kcal, 1e-9)
        assertEquals(4.05, t.proteinG, 1e-9)
        assertEquals(42.0, t.carbsG, 1e-9)
        assertEquals(0.45, t.fatG, 1e-9)
        assertEquals(1, t.entryCount)
    }

    @Test fun `totals sum the day before anything is rounded`() {
        val l = ledger()
        val small = WatchFood("Pinch", kcal = 0.4, protein = 0.0, fat = 0.0, carbs = 0.0, fibre = 0.0)
        repeat(3) { l.record(food(at("2026-12-29T08:0$it:00-06:00"), f = small)) }
        assertEquals(1.2, l.totals("2026-12-29").kcal, 1e-9)
    }

    @Test fun `a day with nothing logged is EMPTY, not an error`() {
        assertEquals(DayTotals.EMPTY, ledger().totals("2026-12-29"))
    }

    @Test fun `days are local, and a fall-back day is one day`() {
        val l = ledger()
        l.record(food(at("2026-11-01T00:30:00-05:00")))
        l.record(food(at("2026-11-01T23:30:00-06:00")))
        assertEquals(2, l.totals("2026-11-01").entryCount)
    }

    @Test fun `entries more than six days before the day being recorded are dropped, seven days kept`() {
        val l = ledger()
        l.record(food(at("2026-12-22T12:00:00-06:00")))
        l.record(food(at("2026-12-23T12:00:00-06:00")))
        l.record(food(at("2026-12-29T12:00:00-06:00")))
        assertEquals(DayTotals.EMPTY, l.totals("2026-12-22"))
        assertEquals(1, l.totals("2026-12-23").entryCount)
        assertEquals(1, l.totals("2026-12-29").entryCount)
        assertEquals(7, l.retainedDays)
    }

    @Test fun `a food stamped by a wrong clock does not erase newer days`() {
        val l = ledger()
        l.record(food(at("2026-12-28T12:00:00-06:00")))
        l.record(food(at("2026-12-29T12:00:00-06:00")))
        val before28 = l.totals("2026-12-28"); val before29 = l.totals("2026-12-29")
        l.record(food(at("2016-01-01T12:00:00-06:00")))
        assertEquals(before28, l.totals("2026-12-28"))
        assertEquals(before29, l.totals("2026-12-29"))
        assertEquals(1, l.totals("2016-01-01").entryCount)
    }

    @Test fun `reading never writes`() {
        val storage = InMemoryLedgerStorage()
        val l = ledger(storage)
        l.record(food(at("2026-12-29T12:00:00-06:00")))
        val bytes = storage.read()!!.copyOf()
        l.totals("2026-12-29"); l.totals("2026-12-30")
        assertArrayEquals(bytes, storage.read())
    }

    @Test fun `the food log's export, clear and remove cannot reach the ledger`() {
        val log = StandaloneFoodLog(InMemoryLogStorage())
        val l = ledger()
        val entries = listOf("08", "12", "18").map { food(at("2026-12-29T$it:00:00-06:00")) }
        entries.forEach { log.append(it); l.record(it) }
        val before = l.totals("2026-12-29")
        log.remove(listOf(entries[0]))
        log.clear()
        assertEquals(before, l.totals("2026-12-29"))
        assertEquals(3, before.entryCount)
    }

    @Test fun `unreadable ledger bytes are set aside, not overwritten`() {
        val storage = InMemoryLedgerStorage()
        storage.write("not json".toByteArray())
        val l = ledger(storage)
        l.record(food(at("2026-12-29T12:00:00-06:00")))
        assertArrayEquals("not json".toByteArray(), storage.quarantined)
        assertEquals(1, l.totals("2026-12-29").entryCount)
    }
}
