package com.dugcanlift.liftwear

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import com.dugcanlift.liftkit.face.GoalField
import com.dugcanlift.liftkit.face.GoalsDraft
import com.dugcanlift.liftkit.face.GoalsState

/**
 * What the Goals screen does, apart from drawing it. Opening the screen writes nothing: the
 * prefilled defaults become the lifter's goals only when [save] is tapped, so a face never reads
 * "1,420 / 1,748 kcal" for a goal nobody chose.
 */
class GoalsScreenModel(private val store: GoalsStore, private val refresh: ComplicationRefresher) {
    var draft: GoalsDraft by mutableStateOf(GoalsDraft(store.state.goals))
        private set

    /** Whether the stored state was confirmed when the screen opened (what the footnote follows). */
    val confirmed: Boolean = store.state.confirmed

    fun adjust(field: GoalField, steps: Int) { draft = draft.adjusted(field, steps) }

    fun save() {
        store.state = draft.confirm()
        refresh.refresh()
    }
}

/** The string the Home chip's second line uses: "Not set", or the calorie goal ("%1$s kcal"). */
fun goalsHomeSubtitleKey(state: GoalsState): Int =
    if (state.effective == null) R.string.home_goals_not_set else R.string.face_calories_total

@Composable
fun GoalsScreen(store: GoalsStore, refresh: ComplicationRefresher, onDone: () -> Unit) {
    val model = remember { GoalsScreenModel(store, refresh) }
    val words = faceWords()
    val list = rememberScalingLazyListState()
    val rows = listOf(
        GoalField.KCAL to R.string.goals_calories, GoalField.PROTEIN to R.string.goals_protein,
        GoalField.CARBS to R.string.goals_carbs, GoalField.FAT to R.string.goals_fat, GoalField.STEPS to R.string.goals_steps,
    )
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(scalingLazyListState = list) }) {
        ScalingLazyColumn(modifier = Modifier.fillMaxSize(), state = list) {
            item { ListHeader { Text(stringResource(R.string.goals_title)) } }
            rows.forEach { (field, label) ->
                item {
                    val g = model.draft.goals
                    val value = when (field) {
                        GoalField.KCAL -> g.kcal; GoalField.PROTEIN -> g.proteinG; GoalField.CARBS -> g.carbsG
                        GoalField.FAT -> g.fatG; GoalField.STEPS -> g.steps
                    }
                    Stepper(
                        label = stringResource(label), value = words.number(value),
                        onDown = { model.adjust(field, -1) }, onUp = { model.adjust(field, 1) },
                    )
                }
            }
            if (!model.confirmed) item {
                Text(
                    stringResource(R.string.goals_footnote_unconfirmed),
                    style = MaterialTheme.typography.caption3, color = DclColors.Muted,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
            }
            item {
                Chip(
                    onClick = { model.save(); onDone() },
                    label = { Text(stringResource(R.string.goals_save)) },
                    colors = ChipDefaults.primaryChipColors(), modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
