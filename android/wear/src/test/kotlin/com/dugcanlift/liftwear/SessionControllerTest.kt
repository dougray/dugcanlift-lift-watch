package com.dugcanlift.liftwear

import androidx.test.core.app.ApplicationProvider
import com.dugcanlift.liftkit.Effort
import com.dugcanlift.liftkit.EffortScale
import com.dugcanlift.liftkit.EffortStepper
import com.dugcanlift.liftkit.HeartRatePerSet
import com.dugcanlift.liftkit.RestTimer
import com.dugcanlift.liftkit.SessionHeartRate
import com.dugcanlift.liftkit.WeightUnit
import com.dugcanlift.liftkit.headline
import com.dugcanlift.liftkit.link.LogSide
import com.dugcanlift.liftkit.link.Plan
import com.dugcanlift.liftkit.link.PlanExercise
import com.dugcanlift.liftkit.link.PlanSource
import com.dugcanlift.liftkit.link.PrescribedSet
import com.dugcanlift.liftkit.link.SetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The session the watch is training, end to end, with a real [SessionStore] on Robolectric's
 * SharedPreferences — so "it comes back after the process is killed" is actually exercised rather
 * than asserted about a value in memory.
 *
 * The radio is a real [PhoneLinkPeripheral] with nothing connected, which is the state a watch spends
 * most of its life in: every send returns early, and nothing about logging a set depends on it.
 */
@RunWith(RobolectricTestRunner::class)
class SessionControllerTest {
    /** The local day the fake clock sits on, so a plan can be "today". */
    private val nowMillis = 1_758_800_000_000L
    private val today = com.dugcanlift.liftkit.dayKey(nowMillis / 1000)

    private lateinit var store: SessionStore
    private lateinit var link: PhoneLinkPeripheral
    private var ids = 0

    private fun controller() = SessionController(
        store = store,
        link = link,
        heart = null,
        clockMillis = { nowMillis },
        idFactory = { "id-${ids++}" },
    )

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("liftwear_session", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        store = SessionStore(context)
        link = PhoneLinkPeripheral(context, PhoneLinkStore(context))
        ids = 0
    }

    private fun push(plan: Plan) = store.receive(plan, nowMillis / 1000)

    private fun pushPlan(vararg exercises: PlanExercise) =
        push(Plan("plan-1", 1, "Push", PlanSource.ROUTINE, today, exercises.toList()))

    @Test fun `starting a lifting session tells a run's heart rate to step aside, before its own exercise starts`() {
        val order = mutableListOf<String>()
        val heart = object : HeartRateSource {
            override var onReadings: ((List<HeartRatePerSet.Sample>) -> Unit)? = null
            override fun start() { order += "lifting exercise" }
            override fun resume() = Unit
            override fun stop() = Unit
        }
        val c = SessionController(store, link, heart, { nowMillis }, { "id-${ids++}" })
        c.onLiftingExerciseStarting = { order += "run steps aside" }
        c.startFreeWorkout()
        assertEquals(listOf("run steps aside", "lifting exercise"), order)
    }

    // ---- a plan reaching the watch ----------------------------------------------------------------

    @Test fun `a pushed plan is today's plan, and yesterday's is not`() {
        pushPlan(PlanExercise("Bench Press", sets = List(4) { PrescribedSet(reps = 6) }))
        assertEquals("Push", controller().todaysPlan()?.name)

        push(Plan("plan-2", 1, "Old", PlanSource.ROUTINE, "2020-01-01", emptyList()))
        assertNull(controller().todaysPlan())
    }

    @Test fun `a plan survives the app being killed`() {
        pushPlan(PlanExercise("Bench Press", sets = List(4) { PrescribedSet(reps = 6) }))
        // A whole new store over the same preferences is what a fresh process sees.
        val reopened = SessionStore(ApplicationProvider.getApplicationContext())
        assertEquals("Push", reopened.plan?.plan()?.name)
    }

    // ---- Doug's routine: four sets of six reps, no weight -------------------------------------------

    @Test fun `Doug's routine starts, reads six reps and no weight, and logs four sets`() {
        pushPlan(PlanExercise("Bench Press", equipment = "barbell", sets = List(4) { PrescribedSet(reps = 6) }))
        val session = controller()
        assertTrue(session.startPlanned())

        val exerciseId = session.guidedExerciseId()!!
        assertEquals("1/4", session.guided.value!!.positionText)
        assertEquals("6 reps", session.guided.value!!.currentPrescription!!.headline(WeightUnit.POUNDS))
        assertNull(session.suggestedSide(exerciseId))

        repeat(4) { session.logSet(exerciseId, weightKg = 0.0, reps = 6, rpe = null, side = null) }
        assertTrue(session.guided.value!!.isComplete)
        assertEquals(4, session.draft.value!!.completedSetCount)
        // Weightless in, weightless out: the volume is zero because nothing was weighed, and the
        // wire carries no weight at all rather than a lift of nothing.
        assertEquals(0.0, session.draft.value!!.totalVolumeKg, 1e-9)
        assertNull(session.draft.value!!.exercises.single().sets.first().weightKg.takeIf { it > 0.0 })
    }

    // ---- rest ---------------------------------------------------------------------------------------

    @Test fun `rest starts by itself from the seconds the set just performed prescribed`() {
        pushPlan(
            PlanExercise(
                "Bench Press",
                sets = listOf(
                    PrescribedSet(reps = 5, restSeconds = 180),
                    PrescribedSet(reps = 5, restSeconds = 60),
                ),
            )
        )
        val session = controller()
        session.startPlanned()
        val id = session.guidedExerciseId()!!

        session.logSet(id, 40.0, 5, null, null)
        assertEquals(180, session.rest.value.intervalSeconds)
        assertTrue(session.rest.value.isRunning)

        session.logSet(id, 40.0, 5, null, null)
        assertEquals(60, session.rest.value.intervalSeconds)
    }

    @Test fun `a prescription with no rest seconds gets the default, never zero`() {
        pushPlan(PlanExercise("Bench Press", sets = List(2) { PrescribedSet(reps = 6) }))
        val session = controller()
        session.startPlanned()
        session.logSet(session.guidedExerciseId()!!, 0.0, 6, null, null)
        assertEquals(RestTimer.DEFAULT_SECONDS, session.rest.value.intervalSeconds)
    }

    @Test fun `skipping rest stops it and leaves the workout alone`() {
        pushPlan(PlanExercise("Bench Press", sets = List(2) { PrescribedSet(reps = 6) }))
        val session = controller()
        session.startPlanned()
        session.logSet(session.guidedExerciseId()!!, 0.0, 6, null, null)
        session.skipRest()
        assertEquals(false, session.rest.value.isRunning)
        assertEquals(1, session.draft.value!!.completedSetCount)
    }

    // ---- the next exercise follows on ----------------------------------------------------------------

    @Test fun `the next exercise follows on when this one's sets are done`() {
        pushPlan(
            PlanExercise("Bench Press", sets = List(2) { PrescribedSet(reps = 6) }),
            PlanExercise("Lat Pulldown", equipment = "cable", sets = List(3) { PrescribedSet(reps = 10) }),
        )
        val session = controller()
        session.startPlanned()
        val bench = session.guidedExerciseId()!!
        repeat(2) { session.logSet(bench, 40.0, 6, null, null) }

        val pulldown = session.guidedExerciseId()!!
        assertEquals("Lat Pulldown", session.draft.value!!.exercise(pulldown)!!.name)
        assertEquals("1/3", session.guided.value!!.positionText)
    }

    @Test fun `opening an exercise out of order moves the guided session with it`() {
        pushPlan(
            PlanExercise("Bench Press", sets = List(2) { PrescribedSet(reps = 6) }),
            PlanExercise("Lat Pulldown", sets = List(2) { PrescribedSet(weightKg = 50.0, reps = 10) }),
        )
        val session = controller()
        session.startPlanned()
        val second = session.draft.value!!.exercises[1].id
        session.focus(second)
        assertEquals(second, session.guidedExerciseId())
        assertEquals(50.0, session.prescription(second)!!.weightKg!!, 1e-9)
    }

    // ---- per side -------------------------------------------------------------------------------------

    @Test fun `an each-side exercise counts per side and offers the sides in turn`() {
        pushPlan(PlanExercise("Split Squat", sets = List(3) { PrescribedSet(weightKg = 20.0, reps = 8) }, eachSide = true))
        val session = controller()
        session.startPlanned()
        val id = session.guidedExerciseId()!!

        assertEquals("1/6 · L", session.guided.value!!.positionText)
        assertEquals(LogSide.LEFT, session.suggestedSide(id))

        session.logSet(id, 20.0, 8, null, LogSide.LEFT)
        assertEquals("2/6 · R", session.guided.value!!.positionText)
        assertEquals(LogSide.RIGHT, session.suggestedSide(id))

        session.logSet(id, 20.0, 8, null, LogSide.RIGHT)
        assertEquals("3/6 · L", session.guided.value!!.positionText)
    }

    @Test fun `the side the lifter actually chose is what gets logged and counted`() {
        pushPlan(PlanExercise("Split Squat", sets = List(2) { PrescribedSet(reps = 8) }, eachSide = true))
        val session = controller()
        session.startPlanned()
        val id = session.guidedExerciseId()!!
        // Offered left, but they did the right first. The log records what happened.
        session.logSet(id, 0.0, 8, null, LogSide.RIGHT)
        assertEquals(LogSide.RIGHT, session.draft.value!!.exercise(id)!!.sets.single().side)
        assertEquals(LogSide.LEFT, session.suggestedSide(id))
    }

    // ---- set types --------------------------------------------------------------------------------------

    @Test fun `a superset's members carry their label, and a drop set says so while it is next`() {
        pushPlan(
            PlanExercise("Dumbbell Bench Press", equipment = "dumbbell", sets = List(2) { PrescribedSet(reps = 10) }, group = 1),
            PlanExercise("Seated Cable Row", equipment = "cable", sets = List(2) { PrescribedSet(reps = 12) }, group = 1),
            PlanExercise(
                "Triceps Pushdown",
                sets = listOf(PrescribedSet(reps = 12), PrescribedSet(reps = 10, kind = SetKind.DROP)),
            ),
        )
        val session = controller()
        session.startPlanned()
        val ids = session.draft.value!!.exercises.map { it.id }
        assertEquals("Superset A · A1", session.groupLabel(ids[0])!!.line)
        assertEquals("Superset A · A2", session.groupLabel(ids[1])!!.line)
        assertNull(session.groupLabel(ids[2]))

        session.focus(ids[2])
        assertNull(session.prescribedKind(ids[2]))
        session.logSet(ids[2], 30.0, 12, null, null)
        assertEquals(SetKind.DROP, session.prescribedKind(ids[2]))
        // Asked about an exercise that is not the guided one, there is nothing to say.
        assertNull(session.prescribedKind(ids[0]))
    }

    @Test fun `set types survive the app being killed mid-session`() {
        pushPlan(
            PlanExercise("Curl", sets = listOf(PrescribedSet(reps = 8), PrescribedSet(reps = 4, kind = SetKind.REST_PAUSE)), group = 1),
            PlanExercise("Hammer Curl", sets = List(2) { PrescribedSet(reps = 8) }, group = 1),
        )
        val first = controller()
        first.startPlanned()
        val id = first.guidedExerciseId()!!
        // Round by round: the curl's first set is followed at once by the hammer curl's, with no rest.
        assertEquals(false, first.logSet(id, 15.0, 8, null, null))
        val hammer = first.guidedExerciseId()!!
        assertEquals("Hammer Curl", first.draft.value!!.exercise(hammer)!!.name)
        assertEquals(false, first.rest.value.isRunning)
        // The round's last set rests, and then it is the curl again: its rest-pause set.
        assertEquals(true, first.logSet(hammer, 12.5, 8, null, null))

        val resumed = SessionController(
            SessionStore(ApplicationProvider.getApplicationContext()), link, null,
            clockMillis = { nowMillis }, idFactory = { "id-x" },
        )
        assertEquals(SetKind.REST_PAUSE, resumed.prescribedKind(id))
        assertEquals("Superset A · A2", resumed.groupLabel(resumed.draft.value!!.exercises[1].id)!!.line)
    }

    @Test fun `an exercise added off plan is in no group`() {
        pushPlan(
            PlanExercise("Bench", sets = List(1) { PrescribedSet(reps = 5) }, group = 1),
            PlanExercise("Row", sets = List(1) { PrescribedSet(reps = 5) }, group = 1),
        )
        val session = controller()
        session.startPlanned()
        session.addExercise("Pull Up", "bodyweight", "pullup-bodyweight")
        assertNull(session.groupLabel(session.draft.value!!.exercises.last().id))
    }

    // ---- surviving a process death ---------------------------------------------------------------------

    @Test fun `a session interrupted mid-set comes back exactly where it was`() {
        pushPlan(PlanExercise("Split Squat", sets = List(3) { PrescribedSet(reps = 8, restSeconds = 45) }, eachSide = true))
        val first = controller()
        first.startPlanned()
        val id = first.guidedExerciseId()!!
        first.logSet(id, 0.0, 8, null, LogSide.LEFT)
        first.logSet(id, 0.0, 8, null, LogSide.RIGHT)

        // A new controller over the same store is what the next process sees.
        val resumed = SessionController(
            SessionStore(ApplicationProvider.getApplicationContext()), link, null,
            clockMillis = { nowMillis }, idFactory = { "id-x" },
        )
        assertEquals("3/6 · L", resumed.guided.value!!.positionText)
        assertEquals(2, resumed.draft.value!!.completedSetCount)
        assertEquals(45, resumed.rest.value.intervalSeconds)
        assertTrue(resumed.rest.value.isRunning)
        assertEquals("Split Squat", resumed.draft.value!!.exercises.single().name)
    }

    // ---- free entry -------------------------------------------------------------------------------------

    @Test fun `a workout with no plan logs sets with nothing guiding it`() {
        val session = controller()
        session.startFreeWorkout("Evening")
        assertNull(session.guided.value)
        session.addExercise("Bench Press", "barbell", "bench-barbell")
        val id = session.draft.value!!.exercises.single().id
        session.logSet(id, 40.0, 8, 8.0, null)
        assertEquals(1, session.draft.value!!.completedSetCount)
        assertNull(session.prescription(id))
        assertNull(session.suggestedSide(id))
        assertEquals(RestTimer.DEFAULT_SECONDS, session.rest.value.intervalSeconds)
    }

    @Test fun `the last set of an exercise can be taken back off, for a mis-tap`() {
        val session = controller()
        session.startFreeWorkout()
        session.addExercise("Squat", "barbell", "squat-barbell")
        val id = session.draft.value!!.exercises.single().id
        session.logSet(id, 100.0, 5, null, null)
        session.logSet(id, 100.0, 5, null, null)
        session.removeLastSet(id)
        assertEquals(1, session.draft.value!!.completedSetCount)
    }

    // ---- finishing, and what the phone has not acknowledged -----------------------------------------------

    @Test fun `finishing puts the whole session in the outbox and clears the screen`() {
        pushPlan(PlanExercise("Bench Press", equipment = "barbell", sets = List(2) { PrescribedSet(reps = 6) }))
        val session = controller()
        session.startPlanned()
        val id = session.guidedExerciseId()!!
        session.logSet(id, 0.0, 6, null, null)
        session.finish()

        assertNull(session.draft.value)
        assertNull(session.guided.value)
        assertEquals(1, session.pending.value)
        val finished = store.outbox.sessions().single()
        assertEquals("Push", finished.name)
        assertEquals(today, finished.day)
        assertEquals("barbell", finished.exercises.single().equipment)
        // Six reps, no weight -- absent on the wire, not a zero.
        assertNull(finished.exercises.single().sets.single().weightKg)
        assertEquals(6, finished.exercises.single().sets.single().reps)
        // And nothing is left in progress to resume.
        assertNull(store.session)
    }

    @Test fun `a finished session is kept until the phone acknowledges it`() {
        val session = controller()
        session.startFreeWorkout()
        session.addExercise("Squat", "barbell", "squat-barbell")
        session.logSet(session.draft.value!!.exercises.single().id, 100.0, 5, null, null)
        session.finish()

        val sessionId = store.outbox.sessions().single().sessionId
        // A new process still owes it, because a send is not a receipt.
        assertEquals(1, SessionStore(ApplicationProvider.getApplicationContext()).outbox.count)
        store.acknowledge(sessionId)
        assertEquals(0, SessionStore(ApplicationProvider.getApplicationContext()).outbox.count)
    }

    // ---- heart rate per set ------------------------------------------------------------------------------

    /** A controller whose clock moves, because a set's window is measured in seconds. */
    private var clock = nowMillis

    private fun movingController() = SessionController(
        store = store, link = link, heart = null, clockMillis = { clock }, idFactory = { "id-${ids++}" },
    )

    private fun reading(secondsAfterStart: Long, bpm: Double) =
        HeartRatePerSet.Sample((nowMillis / 1000 + secondsAfterStart).toDouble(), bpm)

    private fun at(secondsAfterStart: Long) { clock = nowMillis + secondsAfterStart * 1000 }

    @Test fun `a set gets the highest heart rate around it once its window closes, and keeps it`() {
        clock = nowMillis
        val session = movingController()
        session.startFreeWorkout()
        session.addExercise("Squat", "barbell", "squat-barbell")
        val id = session.draft.value!!.exercises.single().id
        at(60); session.logSet(id, 100.0, 5, null, null)
        at(70); session.heartReadings(listOf(reading(55, 128.0), reading(65, 141.4)))
        assertNull(session.draft.value!!.exercises.single().sets.single().maxBpm)    // still open
        at(85); session.heartReadings(listOf(reading(81, 150.0)))
        assertEquals(141, session.draft.value!!.exercises.single().sets.single().maxBpm)
        // On disk too, so a process death after the window closed keeps it.
        assertEquals(141, store.session!!.draft.exercises.single().sets.single().maxBpm)
        // And the session's pair is there for the summary page.
        assertEquals(SessionHeartRate(averageBpm = 140, maxBpm = 150), session.heartRate.value)
    }

    @Test fun `finishing closes every open window and sends the figures and the session's pair home`() {
        clock = nowMillis
        val session = movingController()
        session.startFreeWorkout()
        session.addExercise("Squat", "barbell", "squat-barbell")
        val id = session.draft.value!!.exercises.single().id
        at(60); session.logSet(id, 100.0, 5, null, null)
        at(120); session.logSet(id, 100.0, 5, null, null)
        at(125); session.heartReadings(listOf(reading(70, 130.0), reading(121, 160.0)))
        session.finish()

        val finished = store.outbox.sessions().single()
        assertEquals(listOf(130, 160), finished.exercises.single().sets.map { it.maxBpm })
        assertEquals(145, finished.averageBpm)
        assertEquals(160, finished.maxBpm)
        assertNull(session.heartRate.value)
    }

    @Test fun `a watch that measured nothing logs exactly as before, with no heart rate anywhere`() {
        val session = controller()
        session.startFreeWorkout()
        session.addExercise("Squat", "barbell", "squat-barbell")
        session.logSet(session.draft.value!!.exercises.single().id, 100.0, 5, null, null)
        session.finish()
        val finished = store.outbox.sessions().single()
        assertEquals(false, finished.recordsHeartRate)
        assertEquals(5, finished.exercises.single().sets.single().reps)
    }

    /** Counts what the controller asks of the wrist, which a real recorder cannot show on the JVM. */
    private class FakeHeart : HeartRateSource {
        override var onReadings: ((List<HeartRatePerSet.Sample>) -> Unit)? = null
        val calls = mutableListOf<String>()
        override fun start() { calls += "start" }
        override fun resume() { calls += "resume" }
        override fun stop() { calls += "stop" }
    }

    private fun controller(heart: HeartRateSource) = SessionController(
        store = store, link = link, heart = heart, clockMillis = { clock }, idFactory = { "id-${ids++}" },
    )

    @Test fun `a session restored after the process was killed picks its heart rate back up`() {
        clock = nowMillis
        val first = FakeHeart()
        val session = controller(first)
        session.startFreeWorkout()
        session.addExercise("Squat", "barbell", "squat-barbell")
        val id = session.draft.value!!.exercises.single().id
        at(60); session.logSet(id, 100.0, 5, null, null)
        at(85); session.heartReadings(listOf(reading(55, 120.0), reading(81, 160.0)))
        assertEquals(listOf("start"), first.calls)

        // Wear kills the process between sets; the next launch builds a new controller from disk.
        val again = FakeHeart()
        val restored = controller(again)
        assertEquals(listOf("resume"), again.calls)
        assertNotNull(again.onReadings)
        // The session's pair covers the readings from before the restart.
        assertEquals(SessionHeartRate(averageBpm = 140, maxBpm = 160), restored.heartRate.value)
        assertEquals(120, restored.draft.value!!.exercises.single().sets.single().maxBpm)

        at(200); restored.logSet(id, 100.0, 5, null, null)
        at(225); restored.heartReadings(listOf(reading(195, 150.0), reading(221, 100.0)))
        restored.finish()
        assertEquals(listOf("resume", "stop"), again.calls)
        val finished = store.outbox.sessions().single()
        assertEquals(listOf(120, 150), finished.exercises.single().sets.map { it.maxBpm })
        assertEquals(133, finished.averageBpm)    // (120 + 160 + 150 + 100) / 4 = 132.5
        assertEquals(160, finished.maxBpm)
    }

    @Test fun `with no session to restore, or a finished one, the sensor is left alone`() {
        val heart = FakeHeart()
        controller(heart)
        assertEquals(emptyList<String>(), heart.calls)

        val session = controller(FakeHeart())
        session.startFreeWorkout()
        session.finish()
        val after = FakeHeart()
        controller(after)
        assertEquals(emptyList<String>(), after.calls)
    }

    @Test fun `a set taken back off takes its heart rate with it`() {
        clock = nowMillis
        val session = movingController()
        session.startFreeWorkout()
        session.addExercise("Squat", "barbell", "squat-barbell")
        val id = session.draft.value!!.exercises.single().id
        at(60); session.logSet(id, 100.0, 5, null, null)
        at(100); session.logSet(id, 100.0, 5, null, null)
        at(130); session.heartReadings(listOf(reading(70, 130.0), reading(110, 150.0), reading(125, 120.0)))
        assertEquals(listOf(130, 150), session.draft.value!!.exercises.single().sets.map { it.maxBpm })
        session.removeLastSet(id)
        assertEquals(listOf(130), session.draft.value!!.exercises.single().sets.map { it.maxBpm })
    }

    @Test fun `the unit is the lifter's own and outlives the session`() {
        val session = controller()
        assertEquals(WeightUnit.POUNDS, session.unit.value)
        session.setUnit(WeightUnit.KILOGRAMS)
        assertEquals(WeightUnit.KILOGRAMS, controller().unit.value)
    }

    @Test fun `effort reads RPE until the lifter turns RIR on, and the choice is kept on the watch`() {
        val session = controller()
        assertEquals(EffortScale.RPE, session.effort.value)
        session.setEffort(EffortScale.RIR)
        assertEquals(EffortScale.RIR, controller().effort.value)
        session.setEffort(EffortScale.RPE)
        assertEquals(EffortScale.RPE, controller().effort.value)
    }

    @Test fun `RIR changes what is shown, never what is logged or sent`() {
        val session = controller()
        session.setEffort(EffortScale.RIR)
        session.startFreeWorkout()
        session.addExercise("Squat", "barbell", "squat-barbell")
        val id = session.draft.value!!.exercises.single().id
        // The stepper under RIR reads 2 and holds RPE 8, which is what the screen hands over.
        val held = EffortStepper.down(EffortStepper.up(8.0, EffortScale.RIR), EffortScale.RIR)
        session.logSet(id, 100.0, 5, held, null)
        val set = session.draft.value!!.exercises.single().sets.single()
        assertEquals(8.0, set.rpe!!, 0.0)
        assertEquals("RIR 2", Effort.inline(set.rpe!!, session.effort.value))
        session.finish()
        assertEquals(8.0, store.outbox.sessions().single().exercises.single().sets.single().rpe!!, 0.0)
    }

    @Test fun `starting a plan needs a plan, and an empty one is not one`() {
        assertEquals(false, controller().startPlanned())
        pushPlan()
        assertEquals(false, controller().startPlanned())
        assertNotNull(controller().todaysPlan())
    }

    // ---- the face is told when the session changes ----------------------------------------------------

    @Test fun `logging a set, resting and finishing each tell the refresher`() {
        pushPlan(PlanExercise("Bench Press", sets = List(4) { PrescribedSet(reps = 6) }))
        var told = 0
        val c = SessionController(store, link, null, { nowMillis }, { "id-${ids++}" }, onChanged = { told++ })
        c.startPlanned()
        val afterStart = told
        assertTrue("starting tells it", afterStart > 0)
        c.logSet(c.guidedExerciseId()!!, 0.0, 6, null, null)
        assertTrue("a logged set tells it", told > afterStart)
        val afterSet = told
        c.skipRest()
        assertTrue("ending a rest tells it", told > afterSet)
        val beforeFinish = told
        c.finish()
        assertTrue("finishing tells it", told > beforeFinish)
        assertNull(store.session)
    }

    @Test fun `changing the weight unit tells the refresher, because the face prints weights in it`() {
        var told = 0
        val c = SessionController(store, link, null, { nowMillis }, { "id-${ids++}" }, onChanged = { told++ })
        val other = if (c.unit.value == WeightUnit.KILOGRAMS) WeightUnit.POUNDS else WeightUnit.KILOGRAMS
        c.setUnit(other)
        assertEquals(1, told)
        assertEquals(other, store.unit)
    }
}
