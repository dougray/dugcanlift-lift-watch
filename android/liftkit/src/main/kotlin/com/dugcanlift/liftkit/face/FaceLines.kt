package com.dugcanlift.liftkit.face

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
        )
    }
}
