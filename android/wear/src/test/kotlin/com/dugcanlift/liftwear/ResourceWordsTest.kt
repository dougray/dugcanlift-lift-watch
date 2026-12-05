package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dugcanlift.liftkit.HeartRateLabels
import com.dugcanlift.liftkit.LiftWords
import com.dugcanlift.liftkit.WeightUnit
import com.dugcanlift.liftkit.link.LogSide
import com.dugcanlift.liftkit.link.PlanSource
import com.dugcanlift.liftkit.link.PrescribedSet
import com.dugcanlift.liftkit.link.SetKind
import com.dugcanlift.liftkit.summary
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The string table's words for `:liftkit`'s lines: in English exactly [LiftWords.English], so moving
 * them changed no English screen, and in Spanish the glossary's.
 */
@RunWith(RobolectricTestRunner::class)
class ResourceWordsTest {
    private fun words() = ResourceWords(ApplicationProvider.getApplicationContext<Context>().resources)
    private fun res() = ApplicationProvider.getApplicationContext<Context>().resources

    @Config(qualifiers = "en")
    @Test fun `in English the table says exactly what liftkit always said`() {
        val table = words()
        val english = LiftWords.English
        LogSide.entries.forEach { assertEquals(english.sideShort(it), table.sideShort(it)) }
        listOf(0, 1, 2, 12).forEach { assertEquals(english.reps(it), table.reps(it)) }
        listOf(2, 3, 5).forEach { assertEquals(english.group("B", it), table.group("B", it)) }
        SetKind.entries.forEach {
            assertEquals(english.kind(it), table.kind(it))
            assertEquals(english.kindTitle(it), table.kindTitle(it))
        }
        PlanSource.entries.forEach { assertEquals(english.planSource(it), table.planSource(it)) }
        assertEquals(english.heartRateSet(142), table.heartRateSet(142))
        assertEquals(english.heartRateSession(118, 156), table.heartRateSession(118, 156))
        assertEquals(english.heartRateSession(118, null), table.heartRateSession(118, null))
        assertEquals(english.heartRateSession(null, 156), table.heartRateSession(null, 156))
    }

    @Config(qualifiers = "es")
    @Test fun `a home screen word resolves to Spanish under es`() {
        assertEquals("Registrar comida", res().getString(R.string.home_log_food))
        assertEquals("1 serie", res().getQuantityString(R.plurals.sets_count, 1, 1))
        assertEquals("3 series", res().getQuantityString(R.plurals.sets_count, 3, 3))
    }

    @Config(qualifiers = "es")
    @Test fun `a set's line reads in the glossary's Spanish`() {
        val set = PrescribedSet(weightKg = WeightUnit.POUNDS.toKilograms(30.0), reps = 12)
        assertEquals("30 x 12 · I descendente", set.summary(WeightUnit.POUNDS, LogSide.LEFT, SetKind.DROP, words = words()))
        assertEquals("1 rep", words().reps(1))
        assertEquals("Superserie A", words().group("A", 2))
        assertEquals("Frecuencia cardíaca: promedio 118 · máx 156 bpm", HeartRateLabels.session(118, 156, words()))
    }
}
