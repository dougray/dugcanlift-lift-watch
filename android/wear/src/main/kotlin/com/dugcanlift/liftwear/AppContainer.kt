package com.dugcanlift.liftwear
import android.content.Context
import com.dugcanlift.liftkit.*
import com.dugcanlift.liftkit.face.DayLedger
import kotlinx.coroutines.*

/** One instance per process. The library parse is 634 KB of JSON, so it is started once, off the main thread. */
class AppContainer(
    context: Context,
    /** Tells the watch face something changed. A test passes its own. */
    val complications: ComplicationRefresher = SystemComplicationRefresher(context),
    ledgerOverride: DayLedger? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val library: Deferred<WatchFoodLibrary> = scope.async { WatchFoodLibrary.bundled() }
    val log: StandaloneFoodLog = StandaloneFoodLog(PrefsLogStorage(context))

    /** What the face shows of the day: kept apart from [log], so exporting or clearing the log never moves it. */
    val ledger: DayLedger = ledgerOverride ?: DayLedger(PrefsLedgerStorage(context))

    /** The lifter's goals for the face; unconfirmed until the Goals screen is saved once. */
    val goals: GoalsStore = GoalsStore(context)

    /** Today's steps from Health Services, for the face. Registered by the activity once the permission is held. */
    val steps: StepsFeed = StepsFeed(context, StepsStore(context), complications)

    /**
     * Logs a food. The food log is written first and is never put at risk by the ledger: a ledger
     * that throws loses the face a number, never the lifter a food.
     */
    fun logFood(entry: LoggedFood) {
        log.append(entry)
        runCatching { ledger.record(entry) }
        complications.refresh()
    }

    /** One lock for every call into Health Services' exercise client: lifting's and a run's. */
    private val exerciseGate = kotlinx.coroutines.sync.Mutex()

    /** The phone link. Constructing it touches no radio — [PhoneLinkPeripheral.start] does, and
     *  only the Phone screen and a session call that, so a watch that never pairs pays nothing. */
    val linkStore: PhoneLinkStore = PhoneLinkStore(context)
    val phoneLink: PhoneLinkPeripheral = PhoneLinkPeripheral(context, linkStore)

    /** The plan, the session in progress, and what the phone has not acknowledged. */
    val sessionStore: SessionStore = SessionStore(context)

    /** Heart rate and a real exercise session. Constructing it binds nothing — [HeartRateRecorder.start]
     *  does — so a watch that never lifts pays nothing for it either. */
    val heartRate: HeartRateRecorder = HeartRateRecorder(context, exerciseGate)

    /** One per process, like everything else here: it holds the workout being trained, and a second
     *  copy would be a second opinion about where the lifter is. */
    val session: SessionController = SessionController(sessionStore, phoneLink, heartRate, onChanged = complications::refresh)

    /**
     * Heart rate for a run, started and stopped by the phone. Constructing it binds nothing; only a
     * `RUN_HR_START` does, and only while no lifting session is running (see [RunHeartRateMode]).
     */
    val runHeartRate: RunHeartRateMode = RunHeartRateMode(
        exercise = HealthServicesExerciseClient(context),
        send = phoneLink::sendRunHeartRate,
        scope = scope,
        liftingActive = { session.draft.value != null },
        clientCalls = exerciseGate,
    ).also {
        phoneLink.runMode = it
        session.onLiftingExerciseStarting = it::yieldToLifting
        // A run a killed process left behind is adopted by the next start or ended after a grace period.
        it.checkForOrphan()
    }

    /**
     * The shopping list the phone pushes (LIFT Link version 6), kept here so it is there when the
     * phone is not. Ticks made with no link wait in it and are offered on every settle, after the
     * session outbox; the phone pushes the list again on the same settle, which answers them.
     */
    val shopping: ShoppingStore = ShoppingStore(
        context.getSharedPreferences(ShoppingStore.PREFS, Context.MODE_PRIVATE)
    ).also { store ->
        phoneLink.onShoppingList = store::receive
        val sessionReady = phoneLink.onReady
        phoneLink.onReady = {
            sessionReady?.invoke()
            flushShoppingTicks()
        }
    }

    /** The watch's own tick: shown at once, and sent now when there is a link, or on the next settle. */
    fun toggleShopping(key: String) {
        val tick = shopping.toggle(key, System.currentTimeMillis() / 1000) ?: return
        if (phoneLink.sendShoppingTick(tick)) shopping.sent(tick)
    }

    fun flushShoppingTicks() {
        shopping.unsent.forEach { tick -> if (phoneLink.sendShoppingTick(tick)) shopping.sent(tick) }
    }

    companion object {
        @Volatile private var instance: AppContainer? = null
        fun get(context: Context) = instance ?: synchronized(this) { instance ?: AppContainer(context.applicationContext).also { instance = it } }
    }
}
