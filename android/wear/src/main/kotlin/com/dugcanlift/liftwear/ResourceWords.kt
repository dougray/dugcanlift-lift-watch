package com.dugcanlift.liftwear

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.dugcanlift.liftkit.LiftWords
import com.dugcanlift.liftkit.link.LogSide
import com.dugcanlift.liftkit.link.PlanSource
import com.dugcanlift.liftkit.link.SetKind

/**
 * [LiftWords] from this app's string table, so a line `:liftkit` builds ("30 x 8 · L drop") reads in
 * the watch's language. In English these are [LiftWords.English] word for word; `ResourceWordsTest`
 * checks that.
 */
class ResourceWords(private val res: Resources) : LiftWords {
    override fun sideShort(side: LogSide): String =
        res.getString(if (side == LogSide.LEFT) R.string.side_left_short else R.string.side_right_short)

    override fun reps(count: Int): String = res.getQuantityString(R.plurals.reps_count, count, count)

    override fun group(letter: String, size: Int): String =
        res.getString(if (size >= 3) R.string.group_circuit else R.string.group_superset, letter)

    override fun kind(kind: SetKind): String = res.getString(
        when (kind) {
            SetKind.DROP -> R.string.kind_drop
            SetKind.REST_PAUSE -> R.string.kind_rest_pause
        }
    )

    override fun kindTitle(kind: SetKind): String = res.getString(
        when (kind) {
            SetKind.DROP -> R.string.kind_drop_title
            SetKind.REST_PAUSE -> R.string.kind_rest_pause_title
        }
    )

    override fun planSource(source: PlanSource): String = res.getString(
        when (source) {
            PlanSource.ROUTINE -> R.string.plan_source_routine
            PlanSource.COACH_PLAN -> R.string.plan_source_coach
        }
    )

    override fun heartRateSet(maxBpm: Int): String = res.getString(R.string.heart_rate_set, maxBpm)

    override fun heartRateSession(averageBpm: Int?, maxBpm: Int?): String = when {
        averageBpm != null && maxBpm != null -> res.getString(R.string.heart_rate_session_both, averageBpm, maxBpm)
        averageBpm != null -> res.getString(R.string.heart_rate_session_average, averageBpm)
        else -> res.getString(R.string.heart_rate_session_max, maxBpm ?: 0)
    }
}

/** The words for the language the screen is showing, rebuilt when the configuration changes. */
@Composable
fun liftWords(): LiftWords {
    val configuration = LocalConfiguration.current
    val resources = LocalContext.current.resources
    return remember(configuration, resources) { ResourceWords(resources) }
}

/** A meal's name on the Which meal? screen. */
fun mealName(res: Resources, meal: com.dugcanlift.liftkit.FoodLogMeal): String = res.getString(
    when (meal) {
        com.dugcanlift.liftkit.FoodLogMeal.BREAKFAST -> R.string.meal_breakfast
        com.dugcanlift.liftkit.FoodLogMeal.LUNCH -> R.string.meal_lunch
        com.dugcanlift.liftkit.FoodLogMeal.DINNER -> R.string.meal_dinner
        com.dugcanlift.liftkit.FoodLogMeal.SNACK -> R.string.meal_snack
    }
)
