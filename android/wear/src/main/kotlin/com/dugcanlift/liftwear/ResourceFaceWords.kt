package com.dugcanlift.liftwear

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.dugcanlift.liftkit.face.FaceWords
import com.dugcanlift.liftkit.face.MacroFigure
import java.text.NumberFormat
import java.util.Locale

/**
 * [FaceWords] from this app's string table, so the face reads in the watch's language. In English
 * these are [FaceWords.English] word for word (`ResourceFaceWordsTest`). Numbers group by [locale]:
 * Spanish prints 1420 as the platform does, the same rule the Apple watch follows.
 */
class ResourceFaceWords(private val res: Resources, private val locale: Locale) : FaceWords {
    override fun number(value: Int): String = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = true }.format(value)

    override fun caloriesOfGoal(eaten: Int, goal: Int, nothingLogged: Boolean): String =
        res.getString(if (nothingLogged) R.string.face_calories_nothing_logged else R.string.face_calories_of_goal, number(eaten), number(goal))

    override fun caloriesTotal(eaten: Int): String = res.getString(R.string.face_calories_total, number(eaten))

    override fun macros(protein: MacroFigure, carbs: MacroFigure, fat: MacroFigure): String {
        val all = listOf(protein, carbs, fat)
        // One goal missing prints that macro's total alone, so the sentence is built per macro, not from one string.
        return if (all.all { it.goal != null }) {
            res.getString(R.string.face_macros_with_goals,
                number(protein.eaten), number(protein.goal!!), number(carbs.eaten), number(carbs.goal!!), number(fat.eaten), number(fat.goal!!))
        } else if (all.none { it.goal != null }) {
            res.getString(R.string.face_macros_total, number(protein.eaten), number(carbs.eaten), number(fat.eaten))
        } else {
            listOf(R.string.face_macro_p to protein, R.string.face_macro_c to carbs, R.string.face_macro_f to fat)
                .joinToString("  ") { (letter, m) ->
                    if (m.goal != null) res.getString(R.string.face_macro_of, res.getString(letter), number(m.eaten), number(m.goal!!))
                    else res.getString(R.string.face_macro_alone, res.getString(letter), number(m.eaten))
                }
        }
    }

    override fun steps(count: Int): String = res.getString(R.string.face_steps, number(count))
    override fun stepsAllow(): String = res.getString(R.string.face_steps_allow)
    override fun fromThisWatch(): String = res.getString(R.string.face_from_this_watch)
    override fun stepsTitle(): String = res.getString(R.string.face_title_steps)
    override fun stepsAllowShort(): String = res.getString(R.string.face_allow_short)
    override fun caloriesTitle(): String = res.getString(R.string.face_title_kcal)

    override fun workoutHeadline(exercise: String, number: Int, count: Int, side: String?): String =
        if (side == null) res.getString(R.string.face_set_of, exercise, number(number), number(count))
        else res.getString(R.string.face_set_of_side, exercise, number(number), number(count), side)

    override fun freestyleHeadline(number: Int): String = res.getString(R.string.face_freestyle_set, number(number))
    override fun allSetsDone(workout: String): String = res.getString(R.string.face_plan_done, workout)
    override fun setTitle(): String = res.getString(R.string.face_title_set)

    override fun prescriptionWithRest(prescription: String?, clock: String?): String? = when {
        prescription != null && clock != null -> res.getString(R.string.face_prescription_rest, prescription, clock)
        prescription != null -> prescription
        clock != null -> res.getString(R.string.face_rest, clock)
        else -> null
    }
}

/** The face's words for the language the screen is showing, rebuilt when the configuration changes. */
@Composable
fun faceWords(): FaceWords {
    val configuration = LocalConfiguration.current
    val resources = LocalContext.current.resources
    return remember(configuration, resources) { ResourceFaceWords(resources, configuration.locales[0] ?: Locale.getDefault()) }
}
