package com.dugcanlift.liftkit.face

import com.dugcanlift.liftkit.LiftWords
import com.dugcanlift.liftkit.RestTimer
import com.dugcanlift.liftkit.SessionSnapshot
import com.dugcanlift.liftkit.WeightUnit
import com.dugcanlift.liftkit.headline
import com.dugcanlift.liftkit.link.PrescribedSet
import com.dugcanlift.liftkit.shortLabel
import com.dugcanlift.liftkit.totalSetCount

enum class FaceMode { DAY, WORKOUT }

/** [value] against [max], already clamped so a `RangedValue` data object never refuses it. */
data class FaceProgress(val value: Float, val max: Float)

/**
 * What the face says, as plain strings and numbers: the three lines of the design, plus the short
 * forms a small slot needs. [overGoal] exists because the arc is clamped to the goal and so cannot
 * show it; the words ("2,400 / 2,300 kcal") read correctly without any colour.
 */
data class FaceLines(
    val mode: FaceMode,
    val headline: String,
    val detail: String?,
    val steps: String?,
    val source: String?,
    val restEndsAtEpochMillis: Long?,
    val progress: FaceProgress?,
    val overGoal: Boolean,
    val shortText: String,
    val shortTitle: String?,
    /** The set's own prescription, apart from any rest text, so a surface can draw its own countdown beside it. */
    val prescription: String? = null,
    /**
     * What an arc's own text says, when that differs from [shortText]. In day mode the arc is calories
     * against the goal, so its text is calories even while the short slot shows steps; null means
     * "same as [shortText]" (the workout's set position).
     */
    val progressText: String? = null,
    val progressTitle: String? = null,
)

object FaceState {
    /**
     * The day's food against the lifter's goals, for the local day [today] ([totals] is that day's
     * ledger sum, so a day with nothing in it is `DayTotals.EMPTY`, never yesterday's). Rounded once,
     * half up, from the unrounded sums.
     */
    fun day(totals: DayTotals, goals: GoalsState, steps: StepsState, today: String, words: FaceWords = FaceWords.English): FaceLines {
        val eaten = Math.round(totals.kcal).toInt()
        val effective = goals.effective
        val nothingLogged = totals.entryCount == 0
        fun figure(sum: Double, goal: Int?): MacroFigure = MacroFigure(Math.round(sum).toInt(), goal?.takeIf { it > 0 })
        val macros = words.macros(
            figure(totals.proteinG, effective?.proteinG),
            figure(totals.carbsG, effective?.carbsG),
            figure(totals.fatG, effective?.fatG),
        )
        val stepsLine: String? = when (steps) {
            is StepsState.Count -> words.steps(steps.steps)
            StepsState.Unauthorized -> words.stepsAllow()
            StepsState.Unavailable -> null
        }
        val (shortText, shortTitle) = when (steps) {
            is StepsState.Count -> words.number(steps.steps) to words.stepsTitle()
            StepsState.Unauthorized -> words.stepsAllowShort() to words.stepsTitle()
            StepsState.Unavailable -> words.number(eaten) to words.caloriesTitle()
        }
        return FaceLines(
            mode = FaceMode.DAY,
            headline = if (effective != null) words.caloriesOfGoal(eaten, effective.kcal, nothingLogged) else words.caloriesTotal(eaten),
            detail = macros,
            steps = stepsLine,
            source = words.fromThisWatch(),
            restEndsAtEpochMillis = null,
            progress = effective?.let { FaceProgress(minOf(eaten, it.kcal).toFloat(), it.kcal.toFloat()) },
            overGoal = effective != null && eaten > effective.kcal,
            shortText = shortText,
            shortTitle = shortTitle,
            progressText = words.number(eaten),
            progressTitle = words.caloriesTitle(),
        )
    }

    /** Workout mode is a session that has started and not finished. */
    fun isWorkout(snapshot: SessionSnapshot?): Boolean = snapshot != null && !snapshot.draft.isFinished

    /**
     * The running session as the face reads it. [nowMillis] decides only whether a rest is still
     * running: a rest that has ended says nothing about rest, so a watch that was off for an hour
     * never shows a countdown that finished long ago. The rest is given as its end time so the
     * surface counts it itself and nothing has to wake the app each second.
     */
    fun workout(
        snapshot: SessionSnapshot,
        unit: WeightUnit,
        nowMillis: Long,
        words: FaceWords = FaceWords.English,
        liftWords: LiftWords = LiftWords.English,
    ): FaceLines {
        val guided = snapshot.guidedSession()
        val rest: RestTimer = snapshot.restTimer()
        val restEnd: Long? = rest.startedAtMillis
            ?.takeIf { !rest.hasFinished(nowMillis) }
            ?.let { it + rest.intervalSeconds * 1000L }

        if (guided != null && guided.isComplete) {
            return FaceLines(
                mode = FaceMode.WORKOUT, headline = words.allSetsDone(guided.plan.name), detail = null, steps = null,
                source = null, restEndsAtEpochMillis = null, progress = null, overGoal = false,
                shortText = "${guided.completedSetCount}/${guided.plan.totalSetCount}", shortTitle = words.setTitle(),
            )
        }

        if (guided != null) {
            val exercise = guided.currentExercise
            val side = guided.currentSide?.shortLabel(liftWords)
            val number = guided.currentSetNumber
            val count = guided.currentSetCount
            val prescription = guided.currentPrescription?.takeIf { it.weightKg != null || it.reps != null }
                ?.headline(unit, words = liftWords)
            val detail = words.prescriptionWithRest(prescription, restEnd?.let { RestTimer.format((it - nowMillis) / 1000.0) })
            return FaceLines(
                mode = FaceMode.WORKOUT,
                headline = words.workoutHeadline(exercise?.name ?: guided.plan.name, number, count, side),
                detail = detail, steps = null, source = null,
                restEndsAtEpochMillis = restEnd,
                progress = FaceProgress(guided.completedSets(guided.exerciseIndex).toFloat(), count.toFloat()),
                overGoal = false,
                shortText = "$number/$count", shortTitle = words.setTitle(), prescription = prescription,
            )
        }

        val draft = snapshot.draft
        val number = draft.totalSetCount + 1
        // The set logged most recently, not the last exercise in the list: a lifter who goes back to an
        // earlier lift must see that set. A tie (or no timestamps) falls back to list order, later first.
        val last = draft.exercises.flatMap { it.sets }
            .withIndex().maxWithOrNull(compareBy({ it.value.completedAtEpochSeconds ?: Long.MIN_VALUE }, { it.index }))?.value
        val lastLine = last?.let {
            PrescribedSet(weightKg = it.weightKg.takeIf { w -> w > 0.0 }, reps = it.reps.takeIf { r -> r > 0 })
        }?.takeIf { it.weightKg != null || it.reps != null }?.headline(unit, words = liftWords)
        val detail = words.prescriptionWithRest(lastLine, restEnd?.let { RestTimer.format((it - nowMillis) / 1000.0) })
        return FaceLines(
            mode = FaceMode.WORKOUT, headline = words.freestyleHeadline(number), detail = detail, steps = null,
            source = null, restEndsAtEpochMillis = restEnd, progress = null, overGoal = false,
            shortText = words.number(number), shortTitle = words.setTitle(), prescription = lastLine,
        )
    }
}
