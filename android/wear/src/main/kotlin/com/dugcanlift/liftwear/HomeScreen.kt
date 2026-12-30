package com.dugcanlift.liftwear
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dugcanlift.liftkit.EffortScale
import com.dugcanlift.liftkit.StandaloneFoodLog
import com.dugcanlift.liftkit.displayName
import com.dugcanlift.liftkit.totalSetCount

/**
 * wear-compose-navigation keeps Home composed across the single hop to Export, so a
 * remember { } count only ever reflects the first composition. The NavHost provides each
 * destination its own back-stack-entry-scoped LocalLifecycleOwner, which re-fires ON_RESUME
 * when swiping back from Export — observe that instead of relying on recomposition.
 *
 * The same observer is what refreshes **today's plan**: it arrives over the radio while this screen
 * is showing, and a plan that landed a second ago must be on the screen the next time it is looked at.
 */
@Composable fun HomeScreen(
    log: StandaloneFoodLog,
    linkStore: PhoneLinkStore,
    link: PhoneLinkPeripheral,
    session: SessionController,
    onLog: () -> Unit,
    onExport: () -> Unit,
    onPhone: () -> Unit,
    onShopping: () -> Unit,
    goals: GoalsStore,
    onGoals: () -> Unit,
    onStartPlan: () -> Unit,
    onResume: () -> Unit,
    onFreeWorkout: () -> Unit,
) {
    var count by remember { mutableStateOf(log.entries.size) }
    // A discarded quarantine is a second corruption that "first wins" refused to keep — surfaced
    // here so a user or a future support path can tell something was dropped rather than the loss
    // being invisible.
    var corrupted by remember { mutableStateOf(log.quarantineDiscardedCount) }
    var plan by remember { mutableStateOf(session.todaysPlan()) }
    var goalsState by remember { mutableStateOf(goals.state) }
    val draft by session.draft.collectAsState()
    val effort by session.effort.collectAsState()
    // A plan arrives over the radio while this screen is the one showing -- that is the whole point
    // of "Send today's workout" on the phone -- so it must appear here without the lifter having to
    // navigate away and back. The ON_RESUME refresh below still covers a plan that landed while some
    // other screen was up, and one delivered before this composition existed.
    val pushed by link.plan.collectAsState()
    LaunchedEffect(pushed) { plan = session.todaysPlan() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                count = log.entries.size; corrupted = log.quarantineDiscardedCount
                goalsState = goals.state
                plan = session.todaysPlan()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val list = rememberScalingLazyListState()
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(scalingLazyListState = list) }) {
        ScalingLazyColumn(modifier = Modifier.fillMaxSize(), state = list) {
            item { ListHeader { Text("LIFT") } }

            // A workout in progress owns the top of the screen: it is the thing the lifter came back
            // to the app for, and it survived the process being killed to be here.
            val inProgress = draft
            if (inProgress != null) {
                item {
                    Chip(
                        onClick = onResume,
                        // Two lines, not one: "Resume workout" fits one line on any watch, and the
                        // Spanish does not.
                        label = { Text(stringResource(R.string.home_resume_workout), maxLines = 2) },
                        secondaryLabel = {
                            val sets = inProgress.completedSetCount
                            Text(pluralStringResource(R.plurals.home_resume_detail, sets, inProgress.name, sets))
                        },
                        colors = ChipDefaults.primaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                // Today's plan, when the phone has pushed one for today. Everything below is
                // unchanged: a day with no plan is the app this has always been.
                val today = plan
                if (today != null) {
                    item {
                        Chip(
                            onClick = onStartPlan,
                            label = { Text(today.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            secondaryLabel = {
                                val exercises = today.exercises.size
                                val sets = today.totalSetCount
                                Text(
                                    pluralStringResource(R.plurals.home_plan_exercises, exercises, exercises) + " · " +
                                        pluralStringResource(R.plurals.sets_count, sets, sets)
                                )
                            },
                            colors = ChipDefaults.primaryChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item { PlanFooter(today.source.displayName(liftWords())) }
                }
                item {
                    Chip(
                        onClick = onFreeWorkout,
                        label = { Text(stringResource(R.string.home_start_workout)) },
                        colors = if (today == null) ChipDefaults.primaryChipColors()
                                 else ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                // Asking costs one message and answers the question the session screen needs answered
                // before the lifter starts. Only offered when there is a phone to ask.
                if (linkStore.isPaired) {
                    item {
                        Chip(
                            onClick = { session.requestPlan() },
                            label = { Text(stringResource(if (plan == null) R.string.home_get_plan else R.string.home_refresh_plan)) },
                            colors = ChipDefaults.secondaryChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item { Chip(onClick = onLog, label = { Text(stringResource(R.string.home_log_food)) }, colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.fillMaxWidth()) }
            // The phone's shopping list (LIFT Link version 6), offered whether or not one has arrived:
            // the screen says how to get it.
            item { Chip(onClick = onShopping, label = { Text(stringResource(R.string.shopping)) }, colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.fillMaxWidth()) }
            // The daily goals the LIFT Face measures against: "Not set" until the Goals screen is saved once.
            item {
                Chip(onClick = onGoals, label = { Text(stringResource(R.string.home_goals)) },
                     secondaryLabel = {
                         val key = goalsHomeSubtitleKey(goalsState)
                         Text(if (key == R.string.home_goals_not_set) stringResource(key)
                              else stringResource(key, faceWords().number(goalsState.goals.kcal)))
                     },
                     colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.fillMaxWidth())
            }
            // "Nothing logged yet" means exactly that: since 2026-09-13 nothing is hidden by age,
            // so a non-empty log always has something to export.
            item { Chip(onClick = onExport, label = { Text(stringResource(R.string.home_export)) },
                        secondaryLabel = { Text(when {
                            count > 0 -> pluralStringResource(R.plurals.home_to_export, count, count)
                            else -> stringResource(R.string.home_nothing_logged)
                        }) },
                        colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.fillMaxWidth()) }
            // The QR export above stays the watch's own route out, paired or not: pairing adds a
            // way in for the day's workout, it does not replace the way out for the food log.
            item { Chip(onClick = onPhone, label = { Text(stringResource(R.string.home_phone)) },
                        secondaryLabel = { Text(linkStore.pairedName ?: stringResource(R.string.home_not_paired)) },
                        colors = ChipDefaults.secondaryChipColors(), modifier = Modifier.fillMaxWidth()) }
            // The watch's own setting, as the spec gives it: LIFT Link carries no setting, so the
            // phone's toggle does not reach here. Display only -- every set still logs RPE.
            item {
                ToggleChip(
                    checked = effort == EffortScale.RIR,
                    onCheckedChange = { on -> session.setEffort(if (on) EffortScale.RIR else EffortScale.RPE) },
                    label = { Text(stringResource(R.string.effort_toggle), maxLines = 2) },
                    toggleControl = { Switch(checked = effort == EffortScale.RIR) },
                    colors = ToggleChipDefaults.toggleChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item { SettingFooter(stringResource(R.string.effort_footer)) }
            if (corrupted > 0) item {
                Text(pluralStringResource(R.plurals.home_corrupted_logs, corrupted, corrupted), color = DclColors.Muted)
            }
        }
    }
}

@Composable private fun SettingFooter(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.caption3,
        color = DclColors.Muted,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    )
}

@Composable private fun PlanFooter(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.caption3,
        color = DclColors.Accent2,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    )
}
