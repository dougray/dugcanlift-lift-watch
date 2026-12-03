package com.dugcanlift.liftkit

import com.dugcanlift.liftkit.link.LastPerformed
import com.dugcanlift.liftkit.link.LogSide
import com.dugcanlift.liftkit.link.PrescribedSet
import com.dugcanlift.liftkit.link.SetKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * [Effort] against dugcanlift-kit's `data/effort-cases.json`, the hand-written table the Swift and
 * Kotlin kits, LIFT web and Coach web are all checked against. The file and its `.sha256` are the
 * kit's bytes, copied from `week-tools-kit` together.
 *
 * **Never edit or regenerate either from this code.** When a case fails, [Effort] is wrong.
 */
class EffortTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/fixtures/$name")!!.readBytes()

    private val bytes: ByteArray by lazy { resource("effort-cases.json") }
    private val table: JsonObject by lazy { Json.parseToJsonElement(bytes.decodeToString()).jsonObject }

    @Test fun `the fixture is the kit's bytes`() {
        val pinned = resource("effort-cases.sha256").decodeToString().trim()
        assertTrue("effort-cases.sha256 should be one bare sha256", pinned.matches(Regex("[0-9a-f]{64}")))
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(
            "effort-cases.json does not match effort-cases.sha256. Copy dugcanlift-kit/data/effort-cases.json " +
                "AND effort-cases.sha256 over together; never edit either here.",
            pinned, actual,
        )
    }

    @Test fun `every label, display and typed case in the kit's table`() {
        val failures = ArrayList<String>()
        val labels = table.getValue("labels").jsonObject
        for (scale in EffortScale.entries) {
            if (Effort.label(scale) != labels.getValue(scale.id).jsonPrimitive.content) failures += "label ${scale.id}"
            if (EffortScale.fromId(scale.id) != scale) failures += "fromId ${scale.id}"
        }
        val display = table.getValue("display").jsonArray
        assertTrue("the table should hold its display cases", display.size >= 19)
        for (element in display) {
            val c = element.jsonObject
            val rpe = c.getValue("rpe").jsonPrimitive.double
            val scale = EffortScale.fromId(c.getValue("scale").jsonPrimitive.content)!!
            val actual = listOf(Effort.text(rpe, scale), Effort.inline(rpe, scale), Effort.labeled(rpe, scale))
            val want = listOf("text", "inline", "labeled").map { c.getValue(it).jsonPrimitive.content }
            if (actual != want) failures += "$rpe ${scale.id}: $actual, expected $want"
        }
        val typed = table.getValue("typed").jsonArray
        assertTrue("the table should hold its typed cases", typed.size >= 12)
        for (element in typed) {
            val c = element.jsonObject
            val value = c.getValue("typed").jsonPrimitive.double
            val scale = EffortScale.fromId(c.getValue("scale").jsonPrimitive.content)!!
            val expect = c.getValue("expect").takeIf { it != JsonNull }?.jsonPrimitive?.double
            val actual = Effort.rpe(value, scale)
            if (actual != expect) failures += "typed $value ${scale.id}: $actual, expected $expect"
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test fun `an unknown or missing stored id is not a scale`() {
        assertNull(EffortScale.fromId(null))
        assertNull(EffortScale.fromId("RIR"))
        assertNull(EffortScale.fromId(""))
    }

    @Test fun `a typed value that is not a number is refused`() {
        assertNull(Effort.rpe(Double.NaN, EffortScale.RPE))
        assertNull(Effort.rpe(Double.POSITIVE_INFINITY, EffortScale.RIR))
    }

    // ---- the stepper: reads RIR 4...0, still logs RPE 6...10 ---------------------------------------

    private val rpe = EffortScale.RPE
    private val rir = EffortScale.RIR

    @Test fun `under RPE the stepper is what it always was`() {
        assertEquals(6.0, EffortStepper.up(null, rpe))
        assertEquals(8.5, EffortStepper.up(8.0, rpe))
        assertEquals(10.0, EffortStepper.up(10.0, rpe))
        assertEquals(10.0, EffortStepper.up(9.8, rpe))
        assertEquals(7.5, EffortStepper.down(8.0, rpe))
        assertNull("below 6 is a dash", EffortStepper.down(6.0, rpe))
        assertNull("a dash stays a dash", EffortStepper.down(null, rpe))
    }

    @Test fun `under RIR plus raises the number shown and minus lowers it`() {
        // RPE 8 reads RIR 2; + reads RIR 2.5, which is RPE 7.5 stored.
        assertEquals(7.5, EffortStepper.up(8.0, rir))
        assertEquals("2.5", Effort.text(EffortStepper.up(8.0, rir)!!, rir))
        assertEquals(8.5, EffortStepper.down(8.0, rir))
        assertEquals("1.5", Effort.text(EffortStepper.down(8.0, rir)!!, rir))
    }

    @Test fun `under RIR the stepper reads 4 to 0 and logs RPE 6 to 10`() {
        assertEquals("RIR 4 is the top", 6.0, EffortStepper.up(6.0, rir))
        assertEquals(6.0, EffortStepper.up(6.2, rir))
        assertNull("minus past RIR 0 is a dash, as minus past RPE 6 is", EffortStepper.down(10.0, rir))
        assertEquals("plus from a dash reads the smallest number shown", 10.0, EffortStepper.up(null, rir))
        assertNull(EffortStepper.down(null, rir))

        var value: Double? = 6.0
        val shown = mutableListOf(Effort.text(value!!, rir))
        while (true) {
            value = EffortStepper.down(value, rir) ?: break
            shown += Effort.text(value, rir)
        }
        assertEquals(listOf("4", "3.5", "3", "2.5", "2", "1.5", "1", "0.5", "0"), shown)
    }

    @Test fun `the stepper never leaves RPE 6 to 10 in either scale`() {
        for (scale in EffortScale.entries) {
            var start = 6.0
            while (start <= 10.0) {
                for (next in listOf(EffortStepper.up(start, scale), EffortStepper.down(start, scale))) {
                    if (next != null) assertTrue("$scale from $start gave $next", next in 6.0..10.0)
                }
                start += 0.1
            }
        }
    }

    // ---- every place the watch prints RPE ----------------------------------------------------------

    @Test fun `the caption under the prescription reads RIR`() {
        assertEquals("RPE 8", Effort.labeled(8.0, rpe))
        assertEquals("RIR 2", Effort.labeled(8.0, rir))
    }

    @Test fun `asked, last time and a logged set all read RIR, and the stored value does not move`() {
        val asked = PrescribedSet(weightKg = 13.608, reps = 8, rpe = 8.0)
        assertEquals("30 x 8 @8 · L drop", asked.summary(WeightUnit.POUNDS, LogSide.LEFT, SetKind.DROP))
        assertEquals("30 x 8 RIR 2 · L drop", asked.summary(WeightUnit.POUNDS, LogSide.LEFT, SetKind.DROP, rir))
        assertEquals(8.0, asked.rpe)

        val last = LastPerformed(weightKg = 13.608, reps = 8, rpe = 7.5)
        assertEquals("30x8 @7.5", last.summary(WeightUnit.POUNDS))
        assertEquals("30x8 RIR 2.5", last.summary(WeightUnit.POUNDS, rir))

        val set = DraftSet(id = "s", orderIndex = 0, weightKg = 13.608, reps = 8, rpe = 9.0, side = LogSide.RIGHT, completedAtEpochSeconds = 0)
        assertEquals("30 x 8 @9 · R", set.display(WeightUnit.POUNDS))
        assertEquals("30 x 8 RIR 1 · R", set.display(WeightUnit.POUNDS, rir))
        assertEquals(9.0, set.rpe)
    }

    @Test fun `no RPE prints no effort in either scale`() {
        val asked = PrescribedSet(weightKg = 13.608, reps = 8)
        assertEquals("30 x 8", asked.summary(WeightUnit.POUNDS, scale = rir))
        val last = LastPerformed(reps = 6)
        assertEquals("6 reps", last.summary(WeightUnit.POUNDS, rir))
    }
}
