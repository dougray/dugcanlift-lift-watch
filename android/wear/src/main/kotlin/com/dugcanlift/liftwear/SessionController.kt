package com.dugcanlift.liftwear

import com.dugcanlift.liftkit.GuidedSession
import com.dugcanlift.liftkit.HeartRatePerSet
import com.dugcanlift.liftkit.RestTimer
import com.dugcanlift.liftkit.SetTypeLabels
import com.dugcanlift.liftkit.LiftWords
import com.dugcanlift.liftkit.groupLabels
import com.dugcanlift.liftkit.SessionHeartRate
import com.dugcanlift.liftkit.SessionSnapshot
import com.dugcanlift.liftkit.SetHeartRates
import com.dugcanlift.liftkit.EffortScale
import com.dugcanlift.liftkit.WeightUnit
import com.dugcanlift.liftkit.WorkoutDraft
import com.dugcanlift.liftkit.isScheduledFor
import com.dugcanlift.liftkit.dayKey
import com.dugcanlift.liftkit.lastSetReport
import com.dugcanlift.liftkit.link.LogSide
import com.dugcanlift.liftkit.link.Plan
import com.dugcanlift.liftkit.link.PrescribedSet
import com.dugcanlift.liftkit.link.SetKind
import com.dugcanlift.liftkit.toFinishedSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * The workout the watch is training right now.
 *
 * Everything in here is a thin shell over the value types in `:liftkit` — [WorkoutDraft],
 * [GuidedSession], [RestTimer] — which hold every rule and are unit tested without an Android
 * runtime. This class owns three things those cannot: the current values, writing them to disk after
 * every edit, and handing a set to the radio.
 *
 * **It writes locally first and only then tells the phone.** A send that fails must never cost the
 * lifter their set, and the phone is a Bluetooth peripheral away with a body between the two.
 *
 * **A session is persisted after every single edit.** Not on a timer and not on pause: Wear will kill
 * this process while the watch is on a wrist between sets, and there is no `transferUserInfo` queue
 * behind this link to re-deliver anything.
 *
 * **Heart rate rides along and never leads.** Readings from [HeartRateRecorder] go into a
 * [SetHeartRates] held here, in memory only; each set's figure lands on its draft set once its
 * window has closed, and the session's average and maximum travel with the finished session. A
 * process death loses the readings and nothing else — a set whose window was still open then simply
 * has no figure — and a watch with no heart rate at all logs exactly as it did before. The session's
 * average and maximum do survive one, as a running total in the snapshot rather than as readings,
 * and a restored session picks the sensor back up ([HeartRateSource.resume]).
 */
class SessionController(
    private val store: SessionStore,
    private val link: PhoneLinkPeripheral,
    private val heart: HeartRateSource?,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
    /** Told after every change the watch face shows (a set, a rest, the session ending). */
    private val onChanged: () -> Unit = {},
) {
    private val _draft = MutableStateFlow<WorkoutDraft?>(null)
    val draft: StateFlow<WorkoutDraft?> = _draft.asStateFlow()

    private val _guided = MutableStateFlow<GuidedSession?>(null)
    val guided: StateFlow<GuidedSession?> = _guided.asStateFlow()

    private val _rest = MutableStateFlow(RestTimer())
    val rest: StateFlow<RestTimer> = _rest.asStateFlow()

    private val _unit = MutableStateFlow(store.unit)
    val unit: StateFlow<WeightUnit> = _unit.asStateFlow()

    /** RPE or RIR, for every effort the screens print. Display only, like [unit]. */
    private val _effort = MutableStateFlow(store.effort)
    val effort: StateFlow<EffortScale> = _effort.asStateFlow()

    /** Readings of the last few minutes and each set's figure. Never stored: see the class comment. */
    private val heartRates = SetHeartRates()

    /** The session's average and maximum so far, for the summary page. `null` until a reading lands. */
    private val _heartRate = MutableStateFlow<SessionHeartRate?>(null)
    val heartRate: StateFlow<SessionHeartRate?> = _heartRate.asStateFlow()

    /** How many finished sessions the phone has not acknowledged. Shown on the summary page. */
    private val _pending = MutableStateFlow(store.outbox.count)
    val pending: StateFlow<Int> = _pending.asStateFlow()

    init {
        // A session interrupted mid-set comes back exactly where it was, plan and all.
        store.session?.let { snapshot ->
            _draft.value = snapshot.draft.takeIf { !it.isFinished }
            _guided.value = if (snapshot.draft.isFinished) null else snapshot.guidedSession()
            _rest.value = snapshot.restTimer()
        }
        link.onPlan = { plan -> store.receive(plan, nowSeconds()) }
        link.onSessionAcknowledged = { sessionId ->
            store.acknowledge(sessionId)
            _pending.value = store.outbox.count
        }
        link.onReady = { flushOutbox() }
        heart?.onReadings = ::heartReadings
        // Last, once readings have somewhere to go. A session still running when the process died
        // gets its heart rate back; a finished one, or none, leaves the sensor alone.
        _draft.value?.let { restored ->
            heartRates.resume(store.session?.heartRateTotals, restored)
            _heartRate.value = heartRates.session
            heart?.resume()
        }
    }

    private fun nowSeconds(): Long = clockMillis() / 1000

    /** Today's plan, when the phone has pushed one for today. `null` is not a failure. */
    fun todaysPlan(): Plan? {
        val plan = store.plan?.plan() ?: return null
        return plan.takeIf { it.isScheduledFor(dayKey(nowSeconds())) }
    }

    fun setUnit(value: WeightUnit) {
        store.unit = value
        _unit.value = value
        onChanged() // the face prints a prescribed weight in this unit
    }

    fun setEffort(value: EffortScale) {
        store.effort = value
        _effort.value = value
    }

    // ---- starting ---------------------------------------------------------------------------------

    /**
     * Starts today's plan: one draft exercise per planned exercise, in the plan's own order, and a
     * [GuidedSession] tracking position through it.
     *
     * What gets logged is an ordinary [WorkoutDraft] — the plan decides what to put in front of the
     * lifter, never what a set *is* — so everything downstream behaves exactly as it does for a
     * workout with no plan at all.
     */
    fun startPlanned(): Boolean {
        val plan = todaysPlan()?.takeIf { it.exercises.isNotEmpty() } ?: return false
        var workout = WorkoutDraft(
            id = idFactory(), name = plan.name,
            startedAtEpochSeconds = nowSeconds(), updatedAtEpochSeconds = nowSeconds(),
        )
        plan.exercises.forEachIndexed { index, exercise ->
            workout = workout.addExercise(
                // The plan carries no exercise ids (PLAN-FORMAT gives workouts none), so position is
                // the reference -- and it is stable, because the draft is built from the plan once and
                // the plan is never swapped underneath a running session.
                refId = "plan:$index", name = exercise.name, equipment = exercise.equipment,
                nowEpochSeconds = nowSeconds(),
            ) { "${workout.id}:$index" }
        }
        _draft.value = workout
        _guided.value = GuidedSession.start(plan)
        _rest.value = RestTimer()
        startHeartRate()
        persist()
        return true
    }

    /** A workout with no plan: the free-entry flow, with exercises added as they are trained. */
    fun startFreeWorkout(name: String = "Workout") {
        _draft.value = WorkoutDraft(
            id = idFactory(), name = name,
            startedAtEpochSeconds = nowSeconds(), updatedAtEpochSeconds = nowSeconds(),
        )
        _guided.value = null
        _rest.value = RestTimer()
        startHeartRate()
        persist()
    }

    /**
     * Called as a lifting session is about to start its heart-rate exercise, which replaces any other
     * of this app's. A run's heart rate (`RunHeartRateMode`) lets go here rather than ending its
     * exercise: an end issued now could land on the one that is starting.
     */
    var onLiftingExerciseStarting: (() -> Unit)? = null

    private fun startHeartRate() {
        heartRates.reset()
        _heartRate.value = null
        onLiftingExerciseStarting?.invoke()
        heart?.start()
    }

    /**
     * Readings from the sensor, timed when they were taken. Each set whose window a reading has now
     * passed gets its figure — the highest reading in that window, or none — and keeps it. Called on
     * the main thread, like every other edit here.
     */
    fun heartReadings(readings: List<HeartRatePerSet.Sample>) {
        val current = _draft.value ?: return
        readings.forEach { heartRates.record(it.atSeconds, it.bpm) }
        _heartRate.value = heartRates.session
        val settled = heartRates.settle(current, nowSeconds())
        if (settled !== current) {
            _draft.value = settled
            persist()
        }
    }

    fun addExercise(name: String, equipment: String?, refId: String) {
        val current = _draft.value ?: return
        _draft.value = current.addExercise(refId, name, equipment, nowSeconds(), idFactory)
        persist()
    }

    // ---- where the guided session is ---------------------------------------------------------------

    /** The draft exercise the guided session is on, or `null` when nothing is being guided. */
    fun guidedExerciseId(): String? {
        val guided = _guided.value ?: return null
        val draft = _draft.value ?: return null
        val index = guided.currentExerciseIndex ?: return null
        return draft.exercises.getOrNull(index)?.id
    }

    /** The prescription for the set about to be logged, or `null` when this is not the guided exercise. */
    fun prescription(exerciseId: String): PrescribedSet? =
        if (guidedExerciseId() == exerciseId) _guided.value?.currentPrescription else null

    /**
     * Whether the set about to be logged is a drop or rest-pause set, or `null` for straight or when
     * this is not the guided exercise. A word beside the prescription, nothing more: the set is
     * logged and sent home exactly as any other (SHARE-FORMAT carries no set type).
     */
    fun prescribedKind(exerciseId: String): SetKind? =
        if (guidedExerciseId() == exerciseId) _guided.value?.currentKind else null

    /**
     * The superset or circuit a draft exercise belongs to, or `null`. Draft exercise *n* is plan
     * exercise *n* (see [startPlanned]); an exercise added off plan, past the end, is in no group.
     */
    fun groupLabel(exerciseId: String, words: LiftWords = LiftWords.English): SetTypeLabels.GroupLabel? {
        val plan = _guided.value?.plan ?: return null
        val index = _draft.value?.exercises?.indexOfFirst { it.id == exerciseId } ?: return null
        return plan.groupLabels(words).getOrNull(index)
    }

    /**
     * The side the next set should be logged on — a **suggestion**, not a decision: the log records
     * what happened while the plan only asked, so the screen starts here and the lifter can move it.
     */
    fun suggestedSide(exerciseId: String): LogSide? =
        if (guidedExerciseId() == exerciseId) _guided.value?.currentSide else null

    /** Moves the guided session to whichever exercise the lifter opened, so training out of order is a
     *  tap rather than a wrong prescription. */
    fun focus(exerciseId: String) {
        val guided = _guided.value ?: return
        val index = _draft.value?.exercises?.indexOfFirst { it.id == exerciseId } ?: return
        if (index >= 0) _guided.value = guided.select(index)
        persist()
    }

    // ---- logging ------------------------------------------------------------------------------------

    /**
     * Logs one set, starts the rest the **set just performed** prescribed, and tells the phone.
     *
     * The rest is that set's, not the next set's and not the next exercise's, which is why
     * [GuidedSession.recordSet] hands the performed prescription back. A prescription with no rest
     * seconds gets [RestTimer.DEFAULT_SECONDS] — never zero rest.
     *
     * **Set types change which rest, not whether the set is logged** ([GuidedSession.RestAfter]):
     * inside a superset round, or before a drop set, no rest starts at all and this returns `false`,
     * so the caller goes straight back to the session screen, which is already showing the round's
     * next exercise or the word "Drop". Before a rest-pause set the rest is 15 seconds.
     *
     * @return whether a rest started.
     */
    fun logSet(exerciseId: String, weightKg: Double, reps: Int, rpe: Double?, side: LogSide?): Boolean {
        val current = _draft.value ?: return false
        val updated = current.logSet(
            exerciseId = exerciseId, weightKg = weightKg, reps = reps, rpe = rpe, side = side,
            nowEpochSeconds = nowSeconds(), idFactory = idFactory,
        )
        if (updated === current) return false
        _draft.value = updated

        var rest: GuidedSession.RestAfter = GuidedSession.RestAfter.Rest(null)
        if (guidedExerciseId() == exerciseId) {
            val recorded = _guided.value!!.recordSet(side)
            _guided.value = recorded.session
            rest = recorded.rest
        }
        _rest.value = when (rest) {
            is GuidedSession.RestAfter.Rest -> RestTimer().forInterval(rest.seconds).started(clockMillis())
            GuidedSession.RestAfter.None -> RestTimer().stopped()
        }
        persist()
        // Optional and last: a phone on the bench stays in step, and nothing is lost if it does not
        // arrive -- the finished session is the source of truth and it is already on disk.
        updated.lastSetReport(exerciseId)?.let(link::reportSet)
        return rest is GuidedSession.RestAfter.Rest
    }

    /** Undoes the last set of an exercise — the one edit a wrist needs, for a mis-tap. */
    fun removeLastSet(exerciseId: String) {
        val current = _draft.value ?: return
        _draft.value = current.removeLastSet(exerciseId, nowSeconds())
        persist()
    }

    fun startRest() {
        _rest.value = _rest.value.started(clockMillis())
        persist()
    }

    fun skipRest() {
        _rest.value = _rest.value.stopped()
        persist()
    }

    // ---- finishing -----------------------------------------------------------------------------------

    /**
     * Ends the workout: on disk as a finished session first, then handed to the radio, then off the
     * screen. In that order, because everything after the first step can fail silently.
     */
    fun finish() {
        val current = _draft.value ?: return
        // Every window still open closes here, with the readings there are: there will be no more.
        val finished = heartRates.settle(current, nowSeconds(), finishing = true).finished(nowSeconds())
        store.enqueue(finished.toFinishedSession(heartRate = heartRates.session))
        _pending.value = store.outbox.count
        heart?.stop()
        heartRates.reset()
        _heartRate.value = null
        _draft.value = null
        _guided.value = null
        _rest.value = RestTimer()
        store.session = null
        onChanged()
        flushOutbox()
    }

    /** Asks the phone to push today's plan. Fire and forget: the answer arrives when it arrives. */
    fun requestPlan() = link.requestPlan()

    /** Everything the phone has not acknowledged, offered again. Safe to call at any time: sending a
     *  session twice is safe, and the phone acknowledges a stored one again. */
    fun flushOutbox() {
        store.outbox.sessions().forEach(link::sendFinishedSession)
        _pending.value = store.outbox.count
    }

    private fun persist() {
        val current = _draft.value
        store.session = current?.let { SessionSnapshot.of(it, _guided.value, _rest.value, heartRates.totals) }
        onChanged()
    }
}
