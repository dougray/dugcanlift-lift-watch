package com.dugcanlift.liftwear
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.dialog.Confirmation
import androidx.wear.compose.material.dialog.Dialog
import androidx.wear.compose.foundation.lazy.*
import androidx.wear.compose.material.*
import com.dugcanlift.liftkit.*
import java.time.LocalTime

/**
 * Which meal a given hour suggests. **Matches watchOS's `FoodLogMeal.forHour` exactly**
 * (5/11/16/22), settled 2026-09-13 so the two watches agree.
 *
 * This deliberately differs from LIFT Android's own `mealForHour` (11/15/21), which these
 * thresholds used to copy. Two consequences, both intended:
 *
 * - Before 05:00 is a **snack, not breakfast**. Food logged at 3am is far more likely to be a
 *   night shift or a bad night than the first meal of the day, and watchOS has always said so.
 * - Lunch runs to 16:00 and dinner to 22:00, an hour later than the phone on each.
 *
 * So the same food logged at 15:30 lands in Lunch on the watch and Dinner on LIFT Android.
 * The suggestion is only ever a pre-selection -- every screen that uses it lets the meal be
 * changed before anything is written -- but if the phone is ever brought into line, this is the
 * function it should be brought into line *with*.
 */
fun defaultMeal(hour: Int): FoodLogMeal = when {
    hour < 5 -> FoodLogMeal.SNACK
    hour < 11 -> FoodLogMeal.BREAKFAST
    hour < 16 -> FoodLogMeal.LUNCH
    hour < 22 -> FoodLogMeal.DINNER
    else -> FoodLogMeal.SNACK
}

@Composable fun MealScreen(draft: Draft, log: StandaloneFoodLog, onDone: () -> Unit) {
    val food = draft.food ?: return
    val suggested = remember { defaultMeal(LocalTime.now().hour) }
    val list = rememberScalingLazyListState()
    val haptics = LocalHapticFeedback.current
    val res = LocalContext.current.resources
    // A silent pop back to Home reads the same as backing out, which is how a food gets logged
    // twice. Show a short "Logged" confirmation with a tick first, then leave.
    var logged by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    fun leave() {
        if (left) return
        left = true
        onDone()
        draft.food = null; draft.grams = 100.0
    }
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(scalingLazyListState = list) }) {
        ScalingLazyColumn(modifier = Modifier.fillMaxSize(), state = list) {
            item { ListHeader { Text(stringResource(R.string.meal_which)) } }
            items(FoodLogMeal.values().toList()) { meal ->
                Chip(onClick = {
                    if (logged) return@Chip
                    log.append(LoggedFood(food, draft.grams, meal, System.currentTimeMillis() / 1000))
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    logged = true
                }, label = { Text(mealName(res, meal)) },
                   colors = if (meal == suggested) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
                   modifier = Modifier.fillMaxWidth())
            }
        }
    }
    Dialog(showDialog = logged, onDismissRequest = { leave() }) {
        Confirmation(onTimeout = { leave() }, durationMillis = 1200L) {
            Text(stringResource(R.string.meal_logged), textAlign = TextAlign.Center)
        }
    }
}
