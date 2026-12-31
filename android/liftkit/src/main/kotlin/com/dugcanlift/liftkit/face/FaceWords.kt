package com.dugcanlift.liftkit.face

import java.text.NumberFormat
import java.util.Locale

data class MacroFigure(val eaten: Int, val goal: Int?)

/**
 * Every word the face prints, so the same sentence is one function whether a unit test, the Wear app
 * (`ResourceFaceWords`, from string resources) or a Spanish watch is asking. The English here is the
 * reference the resources are checked against, and it is the Apple watch's wording too.
 */
interface FaceWords {
    fun number(value: Int): String
    fun caloriesOfGoal(eaten: Int, goal: Int, nothingLogged: Boolean): String
    fun caloriesTotal(eaten: Int): String
    fun macros(protein: MacroFigure, carbs: MacroFigure, fat: MacroFigure): String
    fun steps(count: Int): String
    fun stepsAllow(): String
    fun fromThisWatch(): String
    fun stepsTitle(): String
    fun stepsAllowShort(): String
    fun caloriesTitle(): String
    /** "Bench press · set 3 of 4", with " · L" appended when the next set is on a side. */
    fun workoutHeadline(exercise: String, number: Int, count: Int, side: String?): String
    fun freestyleHeadline(number: Int): String
    fun allSetsDone(workout: String): String
    /**
     * The workout's second line: the set's prescription and, while a rest is running, "rest 01:12" —
     * the readable twin of the live countdown a surface can draw from the end time. `null` when
     * there is neither.
     */
    fun prescriptionWithRest(prescription: String?, clock: String?): String?
    fun setTitle(): String

    companion object {
        /** American English, numbers grouped as the US groups them. */
        val English: FaceWords = EnglishFaceWords(Locale.US)

        /** The same words with another locale's digit grouping, for tests and for [Locale]-aware callers. */
        fun English(locale: Locale): FaceWords = EnglishFaceWords(locale)
    }
}

internal class EnglishFaceWords(private val locale: Locale) : FaceWords {
    override fun number(value: Int): String = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = true }.format(value)
    override fun caloriesOfGoal(eaten: Int, goal: Int, nothingLogged: Boolean): String =
        if (nothingLogged) "${number(eaten)} of ${number(goal)} kcal" else "${number(eaten)} / ${number(goal)} kcal"
    override fun caloriesTotal(eaten: Int): String = "${number(eaten)} kcal"
    override fun macros(protein: MacroFigure, carbs: MacroFigure, fat: MacroFigure): String =
        listOf("P" to protein, "C" to carbs, "F" to fat).joinToString("  ") { (letter, m) ->
            if (m.goal != null) "$letter ${number(m.eaten)}/${number(m.goal)}" else "$letter ${number(m.eaten)}"
        }
    override fun steps(count: Int): String = "${number(count)} steps"
    override fun stepsAllow(): String = "Steps: allow in LIFT"
    override fun fromThisWatch(): String = "from this watch"
    override fun stepsTitle(): String = "steps"
    override fun stepsAllowShort(): String = "allow"
    override fun caloriesTitle(): String = "kcal"
    override fun workoutHeadline(exercise: String, number: Int, count: Int, side: String?): String =
        "$exercise · set ${this.number(number)} of ${this.number(count)}" + (side?.let { " · $it" } ?: "")
    override fun freestyleHeadline(number: Int): String = "Freestyle · set ${this.number(number)}"
    override fun allSetsDone(workout: String): String = "$workout · all sets done"
    override fun prescriptionWithRest(prescription: String?, clock: String?): String? = when {
        prescription != null && clock != null -> "$prescription  rest $clock"
        prescription != null -> prescription
        clock != null -> "rest $clock"
        else -> null
    }
    override fun setTitle(): String = "set"
}
