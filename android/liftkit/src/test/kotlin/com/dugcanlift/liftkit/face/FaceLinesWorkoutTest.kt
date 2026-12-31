package com.dugcanlift.liftkit.face

import com.dugcanlift.liftkit.*
import com.dugcanlift.liftkit.link.LogSide
import com.dugcanlift.liftkit.link.Plan
import com.dugcanlift.liftkit.link.PlanExercise
import com.dugcanlift.liftkit.link.PlanSource
import com.dugcanlift.liftkit.link.PrescribedSet
import org.junit.Assert.*
import org.junit.Test

class FaceLinesWorkoutTest {
    private val bench = PrescribedSet(weightKg = 83.9, reps = 8)
    private fun plan(vararg exercises: PlanExercise) = Plan("p1", 1, "Push", PlanSource.ROUTINE, "2026-12-29", exercises.toList())
    private val benchPlan = plan(PlanExercise("Bench press", sets = List(4) { bench }))
    private fun draft(finished: Boolean = false) = WorkoutDraft(
        id = "w1", name = "Push", startedAtEpochSeconds = 1_000, updatedAtEpochSeconds = 1_000,
        finishedAtEpochSeconds = if (finished) 2_000 else null,
    )
    private fun guided(plan: Plan, logged: Int, side: LogSide? = null): GuidedSession {
        var s = GuidedSession.start(plan)
        repeat(logged) { s = s.recordSet(side).session }
        return s
    }
    private fun snap(g: GuidedSession?, rest: RestTimer = RestTimer(), d: WorkoutDraft = draft()) = SessionSnapshot.of(d, g, rest)
    private val now = 1_000_000L
    private fun workout(s: SessionSnapshot, unit: WeightUnit = WeightUnit.POUNDS, at: Long = now) = FaceState.workout(s, unit, at)

    @Test fun `guided shows the set, the prescription and the rest, with an end time`() {
        val rest = RestTimer(90, startedAtMillis = now - 18_000)
        val f = workout(snap(guided(benchPlan, 2), rest))
        assertEquals(FaceMode.WORKOUT, f.mode)
        assertEquals("Bench press · set 3 of 4", f.headline)
        assertEquals("185 x 8  rest 01:12", f.detail)
        assertEquals(now - 18_000 + 90_000, f.restEndsAtEpochMillis)
        assertEquals(FaceProgress(2f, 4f), f.progress)
        assertEquals("3/4", f.shortText)
        assertEquals("set", f.shortTitle)
    }

    @Test fun `the prescription is carried on its own so a surface can put its own countdown beside it`() {
        val rest = RestTimer(90, startedAtMillis = now - 18_000)
        assertEquals("185 x 8", workout(snap(guided(benchPlan, 2), rest)).prescription)
        assertNull(workout(snap(null)).prescription)
        assertNull(FaceState.day(DayTotals.EMPTY, GoalsState(), StepsState.Unavailable, "2026-12-29").prescription)
    }

    @Test fun `no rest running leaves the prescription alone and no end time`() {
        val f = workout(snap(guided(benchPlan, 2)))
        assertEquals("185 x 8", f.detail)
        assertNull(f.restEndsAtEpochMillis)
    }

    @Test fun `a rest that has ended says nothing about rest`() {
        val rest = RestTimer(90, startedAtMillis = now - 91_000)
        val f = workout(snap(guided(benchPlan, 2), rest))
        assertEquals("185 x 8", f.detail)
        assertNull(f.restEndsAtEpochMillis)
    }

    @Test fun `each-side positions are counted the way the session counts them`() {
        val p = plan(PlanExercise("Split squat", sets = List(3) { bench }, eachSide = true))
        val g = guided(p, 0)
        val f = workout(snap(g))
        assertEquals(6, g.currentSetCount)
        assertEquals("Split squat · set ${g.currentSetNumber} of ${g.currentSetCount} · ${g.currentSide!!.shortLabel}", f.headline)
        assertEquals("Split squat · set 1 of 6 · L", f.headline)
        val after = guided(p, 3, side = null)
        val g3 = after
        assertEquals("Split squat · set ${g3.currentSetNumber} of ${g3.currentSetCount} · ${g3.currentSide!!.shortLabel}", workout(snap(g3)).headline)
    }

    @Test fun `freestyle counts every logged set and shows the last one without effort`() {
        var d = draft().addExercise("ref", "Bench press", null, 1_001) { "ex1" }
        d = d.logSet("ex1", 83.9, 8, rpe = 8.0, nowEpochSeconds = 1_002) { "s1" }
        d = d.logSet("ex1", 83.9, 8, rpe = 9.0, nowEpochSeconds = 1_003) { "s2" }
        val f = workout(snap(null, d = d))
        assertEquals("Freestyle · set 3", f.headline)
        assertEquals("185 x 8", f.detail)
        assertFalse(f.headline.contains(" of "))
        assertEquals("3", f.shortText)
        assertEquals("set", f.shortTitle)
        assertNull(f.progress)
    }

    @Test fun `freestyle shows the most recently logged set, not the last exercise in the list`() {
        var d = draft().addExercise("ref1", "Bench press", null, 1_001) { "ex1" }
        d = d.addExercise("ref2", "Row", null, 1_002) { "ex2" }
        d = d.logSet("ex2", 27.2155422, 12, rpe = null, nowEpochSeconds = 1_003) { "s1" }   // Row 60 x 12 first
        d = d.logSet("ex1", 45.359237, 5, rpe = null, nowEpochSeconds = 1_004) { "s2" }    // Bench 100 x 5 after
        assertEquals("100 x 5", workout(snap(null, d = d)).detail)
    }

    @Test fun `freestyle with nothing logged leaves the detail out, never a dash`() {
        val f = workout(snap(null))
        assertEquals("Freestyle · set 1", f.headline)
        assertNull(f.detail)
    }

    @Test fun `a prescription with reps and no weight shows no weight`() {
        val p = plan(PlanExercise("Pull-up", sets = List(3) { PrescribedSet(reps = 8) }))
        val f = workout(snap(guided(p, 0)))
        assertEquals("8 reps", f.detail)
        assertFalse(f.detail!!.contains("0 x"))
    }

    @Test fun `a completed plan says so and offers no set position`() {
        val f = workout(snap(guided(benchPlan, 4)))
        assertEquals("Push · all sets done", f.headline)
        assertEquals("a short slot cannot hold a sentence", "4/4", f.shortText)
        assertEquals("set", f.shortTitle)
        assertNull(f.progress)
        assertNull(f.restEndsAtEpochMillis)
    }

    @Test fun `kilograms read in kilograms`() {
        assertEquals("83.9 x 8", workout(snap(guided(benchPlan, 0)), unit = WeightUnit.KILOGRAMS).detail)
    }

    @Test fun `a finished draft is not workout mode`() {
        assertFalse(FaceState.isWorkout(snap(guided(benchPlan, 0), d = draft(finished = true))))
        assertFalse(FaceState.isWorkout(null))
        assertTrue(FaceState.isWorkout(snap(guided(benchPlan, 0))))
    }
}
