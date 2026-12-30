package com.dugcanlift.liftwear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.TimeInterval
import androidx.wear.watchface.complications.datasource.TimelineEntry
import com.dugcanlift.liftkit.dayKey
import com.dugcanlift.liftkit.face.*
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * LIFT Today: the day (or, while a session runs, the workout) as a complication on any watch face.
 *
 * It only ever reads what the app wrote — the session, the day ledger and the goals, all
 * SharedPreferences — so a request answers on the main thread without a wait. Updates are pushed by
 * the app (`UPDATE_PERIOD_SECONDS` is 0): [ComplicationRefresher] on every change, and two timeline
 * entries cover what time itself changes: the next local midnight, and the end of a rest.
 */
class LiftTodayComplicationService : ComplicationDataSourceService() {
    /** Overridable so a test can hold the clock and the zone still. */
    internal var clockMillis: () -> Long = System::currentTimeMillis
    internal var zone: () -> ZoneId = { ZoneId.systemDefault() }

    private fun words(): FaceWords = ResourceFaceWords(resources, resources.configuration.locales[0] ?: Locale.getDefault())

    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        val now = clockMillis()
        val timeline = FaceTimeline.build(
            type = request.complicationType, context = this, words = words(), nowMillis = now, zone = zone(),
            tap = { mode -> FaceTap.intent(this, mode) },
        )
        listener.onComplicationDataTimeline(timeline)
    }

    /** Fixed sample content, never the lifter's own numbers: the picker shows this before anything is chosen. */
    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val sample = FaceState.day(
            DayTotals(1420.0, 98.0, 142.0, 44.0, entryCount = 3),
            GoalsState(FaceGoals.DEFAULT.copy(kcal = 2300), confirmed = true),
            StepsState.Count(6240), "", words(),
        )
        return FaceComplicationContent.build(type, sample, null, words(), clockMillis())
    }
}

/** How the face's state becomes a complication timeline. */
internal object FaceTimeline {
    fun build(
        type: ComplicationType, context: Context, words: FaceWords, nowMillis: Long, zone: ZoneId,
        tap: (mode: String) -> PendingIntent?,
    ): ComplicationDataTimeline {
        val store = SessionStore(context)
        val snapshot = store.session
        if (FaceState.isWorkout(snapshot) && snapshot != null) {
            val unit = store.unit
            val now = FaceState.workout(snapshot, unit, nowMillis, words)
            val pendingTap = tap(FaceRouting.WORKOUT)
            val entries = mutableListOf<TimelineEntry>()
            now.restEndsAtEpochMillis?.let { end ->
                // The rest is over at `end`: the same workout, drawn as of then, says nothing about rest.
                val after = FaceState.workout(snapshot, unit, end, words)
                entries += entry(end, FaceComplicationContent.build(type, after, pendingTap, words, end))
            }
            return ComplicationDataTimeline(FaceComplicationContent.build(type, now, pendingTap, words, nowMillis), entries)
        }

        val ledger = DayLedger(PrefsLedgerStorage(context)) { zone }
        val goals = GoalsStore(context).state
        val today = dayKey(nowMillis / 1000, zone)
        val pendingTap = tap(FaceRouting.FOOD_LOG)
        val steps = StepsFeed(context)
        val lines = FaceState.day(ledger.totals(today), goals, steps.state(today), today, words)
        val midnight = midnightAfter(nowMillis, zone)
        // From midnight the face is the next day's, read from that day's own ledger, so 00:05 never shows yesterday.
        val tomorrow = dayKey(midnight / 1000, zone)
        val next = FaceState.day(ledger.totals(tomorrow), goals, steps.state(tomorrow), tomorrow, words)
        return ComplicationDataTimeline(
            FaceComplicationContent.build(type, lines, pendingTap, words, nowMillis),
            listOf(entry(midnight, FaceComplicationContent.build(type, next, pendingTap, words, midnight))),
        )
    }

    private fun entry(startMillis: Long, data: ComplicationData) =
        TimelineEntry(TimeInterval(Instant.ofEpochMilli(startMillis), Instant.MAX), data)
}

/** The tap: opens LIFT on the screen the face's mode points at. Distinct request codes keep the two intents apart. */
internal object FaceTap {
    fun intent(context: Context, mode: String): PendingIntent {
        val code = if (mode == FaceRouting.WORKOUT) 2 else 1
        val launch = Intent(context, MainActivity::class.java)
            .putExtra(FaceRouting.EXTRA, mode)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, code, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
