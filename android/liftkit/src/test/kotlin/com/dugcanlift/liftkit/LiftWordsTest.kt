package com.dugcanlift.liftkit

import com.dugcanlift.liftkit.link.LastPerformed
import com.dugcanlift.liftkit.link.LogSide
import com.dugcanlift.liftkit.link.Plan
import com.dugcanlift.liftkit.link.PlanExercise
import com.dugcanlift.liftkit.link.PlanSource
import com.dugcanlift.liftkit.link.PrescribedSet
import com.dugcanlift.liftkit.link.SetKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The words reach every line that carries them, and only the words change: the rules (side then
 * kind, " · ", an ASCII `x`, a dash for nothing) stay this module's. A made-up vocabulary, so a word
 * that slipped past [LiftWords] would show up as English here. The English defaults are pinned by
 * every other test in this module.
 */
class LiftWordsTest {
    private object Marked : LiftWords {
        override fun sideShort(side: LogSide) = if (side == LogSide.LEFT) "<l>" else "<r>"
        override fun reps(count: Int) = "<$count reps>"
        override fun group(letter: String, size: Int) = "<group $size $letter>"
        override fun kind(kind: SetKind) = "<${kind.name}>"
        override fun kindTitle(kind: SetKind) = "<Title ${kind.name}>"
        override fun planSource(source: PlanSource) = "<${source.name}>"
        override fun heartRateSet(maxBpm: Int) = "<max $maxBpm>"
        override fun heartRateSession(averageBpm: Int?, maxBpm: Int?) = "<hr $averageBpm $maxBpm>"
    }

    private val lb = WeightUnit.POUNDS

    @Test fun `every line a set is written into takes the words`() {
        assertEquals("<6 reps>", PrescribedSet(reps = 6).headline(lb, words = Marked))
        assertEquals("<6 reps> · <l>", PrescribedSet(reps = 6).headline(lb, LogSide.LEFT, Marked))
        assertEquals("—", PrescribedSet().headline(lb, words = Marked))
        assertEquals(
            "<8 reps> @8 · <r> <DROP>",
            PrescribedSet(reps = 8, rpe = 8.0).summary(lb, LogSide.RIGHT, SetKind.DROP, EffortScale.RPE, Marked),
        )
        assertEquals("<5 reps>", LastPerformed(reps = 5).summary(lb, words = Marked))
        assertEquals(
            "60 x 8 · <l>",
            DraftSet(id = "s", orderIndex = 0, weightKg = WeightUnit.POUNDS.toKilograms(60.0), reps = 8, side = LogSide.LEFT).display(lb, words = Marked),
        )
    }

    @Test fun `groups, kinds, sources and heart rate take the words`() {
        val plan = Plan(
            "p", 1, "Day", PlanSource.COACH_PLAN, null,
            listOf(PlanExercise("A", group = 1), PlanExercise("B", group = 1), PlanExercise("C", group = 1)),
        )
        assertEquals("<group 3 A> · A2", plan.groupLabels(Marked)[1]!!.line)
        assertEquals("<Title REST_PAUSE>", SetKind.REST_PAUSE.title(Marked))
        assertEquals("<COACH_PLAN>", PlanSource.COACH_PLAN.displayName(Marked))
        assertEquals("<max 142>", HeartRateLabels.set(142, Marked))
        assertEquals("<hr null 156>", HeartRateLabels.session(0, 156, Marked))
    }

    @Test fun `the position line takes the side's word`() {
        val plan = Plan(
            "p", 1, "Day", PlanSource.ROUTINE, null,
            listOf(PlanExercise("Split Squat", sets = listOf(PrescribedSet(reps = 8)), eachSide = true)),
        )
        val session = GuidedSession.start(plan)
        assertEquals(session.positionText.replace(" · L", " · <l>").replace(" · R", " · <r>"), session.positionText(Marked))
    }
}
