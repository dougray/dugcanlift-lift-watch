package com.dugcanlift.liftwear

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.*
import com.dugcanlift.liftkit.*
import com.dugcanlift.liftkit.link.LogSide
import kotlinx.coroutines.delay

/**
 * The guided session on the wrist: what to lift, which set it is, the prescription in digits big
 * enough to read mid-set, what was actually done last time, and the heart rate.
 *
 * Everything it says comes from `:liftkit`'s value types — [GuidedSession.positionText],
 * `PrescribedSet.headline`, `LastPerformed.summary` — so what this file does is lay them out. The one
 * rule it must not break is the one those types exist to keep: **a blank prescription is a dash, never
 * a zero.**
 *
 * Round display: a [ScalingLazyColumn] insets its own ends, and the horizontal padding is the extra a
 * chord above the centre needs, the same allowance `AmountScreen` makes for long food names.
 */
@Composable
fun SessionScreen(
    session: SessionController,
    heart: HeartRateRecorder?,
    onLogSet: (String) -> Unit,
    onRest: () -> Unit,
    onExercises: () -> Unit,
    onSummary: () -> Unit,
) {
    val draft by session.draft.collectAsState()
    val guided by session.guided.collectAsState()
    val unit by session.unit.collectAsState()
    val effort by session.effort.collectAsState()
    val bpm = heart?.bpm?.collectAsState()?.value
    val words = liftWords()

    val current = draft ?: return
    val plan = guided

    Scaffold(timeText = { TimeText() }) {
        ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
            val exercise = plan?.currentExercise
            if (plan != null && exercise != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = plan.plan.name.uppercase(),
                            style = MaterialTheme.typography.caption3,
                            color = DclColors.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(plan.positionText(words), style = MaterialTheme.typography.caption1)
                    }
                }
                // "Superset A · A1" over a grouped exercise: which group, and where in it, on one short
                // line, so the name below keeps its two lines on a round screen.
                plan.currentExerciseIndex?.let { plan.plan.groupLabels(words).getOrNull(it) }?.let { label ->
                    item { SetTypeCaption(label.line) }
                }
                item {
                    Text(
                        text = exercise.displayName,
                        style = MaterialTheme.typography.title3,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    )
                }
                item {
                    // The prescription, in the size the spec draws it. "6 reps" is a set with no
                    // weight prescribed and "—" is a set that prescribes nothing at all; neither is
                    // ever a zero.
                    Text(
                        text = plan.currentPrescription?.headline(unit, plan.currentSide, words) ?: "—",
                        style = MaterialTheme.typography.display2,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    )
                }
                // "Drop" or "Rest-pause" under the digits rather than inside them: the headline is one
                // line at display size, and "185 x 5 · L drop" would not fit a round face.
                plan.currentKind?.let { kind -> item { SetTypeCaption(kind.title(words)) } }
                // "RPE 8", or "RIR 2" with the home screen's toggle on. The plan still says RPE 8.
                plan.currentPrescription?.rpe?.let { rpe ->
                    item { SessionCaption(Effort.labeled(rpe, effort)) }
                }
                exercise.lastPerformed?.summary(unit, effort, words)?.let { last ->
                    item { SessionCaption(stringResource(R.string.session_last, last)) }
                }
                exercise.note?.takeIf { it.isNotBlank() }?.let { note ->
                    item {
                        Text(
                            text = note,
                            style = MaterialTheme.typography.caption2,
                            color = DclColors.Accent2,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        )
                    }
                }
                // No number until a sample has actually landed: a watch on a table produces none, and
                // a zero pretending to be a reading is worse than a line that is not there.
                if (bpm != null) item { SessionCaption("$bpm bpm") }
                item {
                    val exerciseId = session.guidedExerciseId()
                    Chip(
                        onClick = { exerciseId?.let(onLogSet) },
                        enabled = exerciseId != null,
                        label = { Text(stringResource(R.string.session_log_set)) },
                        colors = ChipDefaults.primaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                item { ListHeader { Text(if (plan == null) current.name else stringResource(R.string.session_plan_done)) } }
                if (plan != null) {
                    item {
                        val total = plan.plan.totalSetCount
                        SessionCaption(pluralStringResource(R.plurals.session_sets_of, total, plan.completedSetCount, total))
                    }
                    item { SessionCaption(stringResource(R.string.session_finish_or_keep)) }
                } else {
                    item {
                        val done = current.completedSetCount
                        SessionCaption(pluralStringResource(R.plurals.session_sets_logged, done, done))
                    }
                }
            }

            item { SecondaryChip(stringResource(R.string.session_sets), onExercises) }
            item { SecondaryChip(stringResource(R.string.session_rest), onRest) }
            item { SecondaryChip(stringResource(R.string.session_finish), onSummary) }
        }
    }
}

/**
 * Weight, reps, effort (RPE, or RIR with the home screen's toggle on) and a side, on the rotary
 * crown — the lifter is holding a bar.
 *
 * The fields start at [SetEntrySeed], which is where the whole pre-fill rule lives and is tested. What
 * this screen adds is that **no weight stays no weight**: the field has a real dash state, and a set
 * logged there travels with no `weightKg` at all rather than a zero somebody has to interpret.
 */
@Composable
fun LogSetScreen(session: SessionController, exerciseId: String, onLogged: (restStarted: Boolean) -> Unit) {
    val draft by session.draft.collectAsState()
    val unit by session.unit.collectAsState()
    val effort by session.effort.collectAsState()
    val words = liftWords()
    val exercise = draft?.exercise(exerciseId) ?: return
    val prescription = session.prescription(exerciseId)
    val kind = session.prescribedKind(exerciseId)
    val groupLabel = session.groupLabel(exerciseId, words)
    val step = SetEntrySeed.step(unit)

    // Seeded once per exercise-and-set-count, so logging a set and coming back re-seeds from the set
    // just logged rather than from where the screen was left.
    val seed = remember(exerciseId, exercise.sets.size, unit) {
        SetEntrySeed.of(
            unit = unit,
            prescription = prescription,
            previousSet = exercise.sets.lastOrNull(),
            lastPerformed = session.guided.value
                ?.takeIf { session.guidedExerciseId() == exerciseId }
                ?.currentExercise?.lastPerformed,
            side = session.suggestedSide(exerciseId),
        )
    }

    var shownWeight by remember(seed) { mutableStateOf(seed.weightKg?.let { unit.fromKilograms(it) }) }
    var reps by remember(seed) { mutableStateOf(seed.reps) }
    var rpe by remember(seed) { mutableStateOf(seed.rpe) }
    var side by remember(seed) { mutableStateOf(seed.side) }

    // Whether there is a side to ask about at all. A bench press screen is exactly what it was.
    val showsSide = seed.side != null || side != null

    fun nudgeWeight(direction: Int) {
        val currentValue = shownWeight
        shownWeight = when {
            currentValue == null -> if (direction > 0) step else null   // a dash steps up to one plate
            else -> (currentValue + direction * step).let { if (it < step) null else it }
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(exerciseId) { focus.requestFocus() }

    Scaffold(timeText = { TimeText() }) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .onRotaryScrollEvent { nudgeWeight(if (it.verticalScrollPixels > 0) 1 else -1); true }
                .focusRequester(focus)
                .focusable()
        ) {
            item {
                Text(
                    // "A1 · Bench Press (Barbell)" in a superset: LIFT Android's heading.
                    text = SetTypeLabels.heading(exercise.displayName, groupLabel),
                    style = MaterialTheme.typography.caption1,
                    color = DclColors.Muted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                )
            }
            prescription?.let { item { SessionCaption(stringResource(R.string.session_asked, it.summary(unit, side, kind, effort, words))) } }
            exercise.sets.lastOrNull()?.let { item { SessionCaption(stringResource(R.string.session_before, it.display(unit, effort, words))) } }

            item {
                // A dash, not a zero: a set with no weight is a real set, and this is the field that
                // has to be able to say so.
                Stepper(
                    label = stringResource(R.string.session_weight),
                    value = shownWeight?.let { "${PlanFormat.weight(unit.toKilograms(it), unit)} ${unit.abbreviation}" }
                        ?: "—",
                    onDown = { nudgeWeight(-1) },
                    onUp = { nudgeWeight(1) },
                )
            }
            item {
                Stepper(
                    label = stringResource(R.string.session_reps),
                    value = "$reps",
                    onDown = { reps = (reps - 1).coerceAtLeast(1) },
                    onUp = { reps = (reps + 1).coerceAtMost(50) },
                )
            }
            item {
                // Holds RPE in either scale, which is what is logged; under RIR it reads 4...0 and
                // plus means more in reserve (EffortStepper).
                Stepper(
                    label = Effort.label(effort),
                    value = rpe?.let { Effort.text(it, effort) } ?: "—",
                    onDown = { rpe = EffortStepper.down(rpe, effort) },
                    onUp = { rpe = EffortStepper.up(rpe, effort) },
                )
            }
            if (showsSide) item { SideControl(side, words) { side = it } }

            item {
                Chip(
                    onClick = {
                        val restStarted = session.logSet(
                            exerciseId = exerciseId,
                            // Null becomes 0.0 in the draft, which `toLoggedSet` sends as absent --
                            // `DraftSet.weightKg` is the unit-free store and 0 is its "not weighed".
                            weightKg = shownWeight?.let(unit::toKilograms) ?: 0.0,
                            reps = reps,
                            rpe = rpe,
                            side = side,
                        )
                        onLogged(restStarted)
                    },
                    label = { Text(stringResource(R.string.session_log_set)) },
                    colors = ChipDefaults.primaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                CompactChip(
                    onClick = { session.setUnit(unit.other) },
                    label = { Text(stringResource(R.string.session_show_unit, unit.other.abbreviation)) },
                    colors = ChipDefaults.secondaryChipColors(),
                )
            }

            // The exercise's sets so far, each with the heart rate around it once its window has
            // closed. Below the controls, because the next set is what this screen is for.
            if (exercise.sets.isNotEmpty()) {
                item { ListHeader { Text(stringResource(R.string.session_sets)) } }
                exercise.sets.forEachIndexed { index, set ->
                    item { LoggedSetRow(index + 1, set, unit, effort, words) }
                }
            }
        }
    }
}

/**
 * "2. 60 x 8 @8" ("2. 60 x 8 RIR 2" under RIR), and under it, muted, "max 142 bpm" — only when the
 * set has a figure. Shown, never graded: no color, no zone, nothing said about what the number means.
 */
@Composable
private fun LoggedSetRow(number: Int, set: DraftSet, unit: WeightUnit, effort: EffortScale, words: LiftWords) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("$number. ${set.display(unit, effort, words)}", style = MaterialTheme.typography.caption1, maxLines = 1)
        HeartRateLabels.set(set.maxBpm, words)?.let { line ->
            Text(line, style = MaterialTheme.typography.caption3, color = DclColors.Muted, maxLines = 1)
        }
    }
}

/**
 * Two buttons and a clear, exactly as the phone's set row does it: a segmented picker cannot express
 * "neither", and a set done on both limbs at once has no side at all. Tapping the highlighted side
 * clears it back to both, so nothing here is a one-way door.
 */
@Composable
private fun SideControl(side: LogSide?, words: LiftWords, onChange: (LogSide?) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Text(stringResource(R.string.session_side), style = MaterialTheme.typography.caption3, color = DclColors.Muted)
        Row(modifier = Modifier.fillMaxWidth()) {
            LogSide.entries.forEach { option ->
                val selected = side == option
                CompactChip(
                    onClick = { onChange(if (selected) null else option) },
                    label = {
                        Text(
                            option.shortLabel(words),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    colors = if (selected) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                )
            }
        }
    }
}

/** Rest, with the buzz at zero that is the whole reason not to have to look at it. */
@Composable
fun RestScreen(session: SessionController, onBack: () -> Unit) {
    val rest by session.rest.collectAsState()
    val context = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var buzzed by remember { mutableStateOf(false) }

    // One loop, and the buzz decided inside it. Keying a LaunchedEffect on `now` would tear down and
    // restart a coroutine twice a second for no reason, and reads worse than the thing it does.
    //
    // Everything is derived from the start instant (`RestTimer` holds no ticking state of its own),
    // so a screen that was off for a minute shows the right number the moment it comes back.
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            val current = session.rest.value
            buzzed = when {
                !current.isRunning -> false
                current.hasFinished(now) -> {
                    if (!buzzed) buzzRestOver(context)
                    true
                }
                else -> false
            }
            delay(500)
        }
    }

    Scaffold(timeText = { TimeText() }) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = rest.progress(now).toFloat(),
                indicatorColor = DclColors.Accent,
                trackColor = DclColors.Rule,
                modifier = Modifier.fillMaxSize().padding(6.dp),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 36.dp),
            ) {
                Text(stringResource(R.string.rest_heading), style = MaterialTheme.typography.caption3, color = DclColors.Muted)
                Text(
                    text = RestTimer.format(
                        rest.remainingSeconds(now) ?: rest.intervalSeconds.toDouble()
                    ),
                    style = MaterialTheme.typography.display1,
                )
                Spacer(Modifier.height(4.dp))
                if (rest.isRunning) {
                    CompactChip(
                        onClick = { session.skipRest(); onBack() },
                        label = { Text(stringResource(R.string.rest_skip)) },
                        colors = ChipDefaults.secondaryChipColors(),
                    )
                } else {
                    CompactChip(
                        onClick = { session.startRest() },
                        label = { Text(stringResource(R.string.rest_start)) },
                        colors = ChipDefaults.primaryChipColors(),
                    )
                }
            }
        }
    }
}

/**
 * Every exercise of the session, with what was last done on it. Opening one out of order moves the
 * guided session with it, so the prescription on the next screen belongs to the exercise the lifter
 * actually opened.
 */
@Composable
fun ExercisesScreen(
    session: SessionController,
    onLogSet: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val draft by session.draft.collectAsState()
    val unit by session.unit.collectAsState()
    val effort by session.effort.collectAsState()
    val words = liftWords()
    val current = draft ?: return

    Scaffold(timeText = { TimeText() }) {
        ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
            current.exercises.forEach { exercise ->
                val label = session.groupLabel(exercise.id, words)
                // "Superset A" once, above the group's first member, as LIFT Android's GroupHeading.
                if (label != null && label.first) item { SetTypeCaption(label.group) }
                item {
                    Chip(
                        onClick = { session.focus(exercise.id); onLogSet(exercise.id) },
                        label = {
                            Text(
                                SetTypeLabels.heading(exercise.displayName, label),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = {
                            Text(exercise.sets.lastOrNull()?.display(unit, effort, words) ?: stringResource(R.string.exercises_no_sets))
                        },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            item { SecondaryChip(stringResource(R.string.exercises_add), onAdd) }
        }
    }
}

/**
 * A short, fixed list, which is the right shape for a wrist: the full reference database is on the
 * phone, and scrolling thousands of rows is not a feature. The same six lifts LIFT for Apple Watch
 * offers, so the two wrists agree about what "off plan" can start from.
 */
@Composable
fun AddExerciseScreen(session: SessionController, onAdded: () -> Unit) {
    Scaffold(timeText = { TimeText() }) {
        ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text(stringResource(R.string.exercises_pick)) } }
            items(COMMON_LIFTS) { lift ->
                Chip(
                    onClick = {
                        session.addExercise(lift.name, lift.equipment, lift.refId)
                        onAdded()
                    },
                    label = { Text(lift.name) },
                    colors = ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private data class CommonLift(val refId: String, val name: String, val equipment: String?)

private val COMMON_LIFTS = listOf(
    CommonLift("bench-barbell", "Bench Press", "barbell"),
    CommonLift("squat-barbell", "Squat", "barbell"),
    CommonLift("deadlift-barbell", "Deadlift", "barbell"),
    CommonLift("ohp-barbell", "Overhead Press", "barbell"),
    CommonLift("row-barbell", "Bent Over Row", "barbell"),
    CommonLift("pullup-bodyweight", "Pull Up", "bodyweight"),
)

/** Sets, volume, whether the phone has it, and Finish. */
@Composable
fun SessionSummaryScreen(session: SessionController, linkStatus: String, onFinished: () -> Unit) {
    val draft by session.draft.collectAsState()
    val unit by session.unit.collectAsState()
    val pending by session.pending.collectAsState()
    val heartRate by session.heartRate.collectAsState()
    val words = liftWords()
    val current = draft ?: return

    Scaffold(timeText = { TimeText() }) {
        ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text(stringResource(R.string.summary_heading)) } }
            item {
                val sets = current.completedSetCount
                SessionCaption(pluralStringResource(R.plurals.sets_count, sets, sets))
            }
            item {
                SessionCaption(
                    stringResource(
                        R.string.summary_lifted,
                        Math.round(unit.fromKilograms(current.totalVolumeKg)),
                        unit.abbreviation,
                    )
                )
            }
            // Only once something was measured: a watch on a bench has no line, never a zero.
            HeartRateLabels.session(heartRate, words)?.let { line -> item { SessionCaption(line) } }
            item { SessionCaption(linkStatus) }
            if (pending > 0) {
                item { SessionCaption(pluralStringResource(R.plurals.summary_waiting, pending, pending)) }
            }
            item {
                Chip(
                    onClick = { session.finish(); onFinished() },
                    label = { Text(stringResource(R.string.summary_finish_workout)) },
                    colors = ChipDefaults.primaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

// ---- small shared pieces ----------------------------------------------------------------------

@Composable
private fun SessionCaption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.caption2,
        color = DclColors.Muted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 1.dp),
    )
}

/** A group label or a set's kind: the rust the phone gives "Superset A", one line, centered. */
@Composable
private fun SetTypeCaption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.caption2,
        color = DclColors.AccentText,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 1.dp),
    )
}

@Composable
private fun SecondaryChip(label: String, onClick: () -> Unit) {
    Chip(
        onClick = onClick,
        label = { Text(label) },
        colors = ChipDefaults.secondaryChipColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** A label, its value, and a button each side — the shape a crown-less finger needs. */
@Composable
internal fun Stepper(label: String, value: String, onDown: () -> Unit, onUp: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompactButton(onClick = onDown) { Text("−") }
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, style = MaterialTheme.typography.caption3, color = DclColors.Muted)
            Text(value, style = MaterialTheme.typography.title3, maxLines = 1)
        }
        CompactButton(onClick = onUp) { Text("+") }
    }
}
