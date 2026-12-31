package com.dugcanlift.liftkit.face

import kotlinx.serialization.Serializable

/**
 * The lifter's daily goals as this watch holds them. A goal of zero calories is no goal at all, the
 * phone's own `goalIsSet`: a day measured against nothing is shown as totals only, never as 0 of 0.
 */
@Serializable
data class FaceGoals(val kcal: Int, val proteinG: Int, val carbsG: Int, val fatG: Int, val steps: Int) {
    val isSet: Boolean get() = kcal > 0

    companion object { val DEFAULT = FaceGoals(1748, 160, 167, 49, 10_000) }
}

/**
 * [goals] is what the Goals screen prefills; [confirmed] is whether the lifter has saved it once.
 * The face reads goals through [effective] and nothing else: until the screen is saved once the
 * face says "goal not set", whatever the prefilled defaults are.
 */
@Serializable
data class GoalsState(val goals: FaceGoals = FaceGoals.DEFAULT, val confirmed: Boolean = false) {
    val effective: FaceGoals? get() = if (confirmed && goals.isSet) goals else null
}

enum class GoalField(val step: Int, val max: Int) {
    KCAL(50, 10_000), PROTEIN(5, 1_000), CARBS(5, 1_000), FAT(5, 1_000), STEPS(500, 100_000)
}

fun GoalsState.value(of: GoalField): Int = goals.value(of)

private fun FaceGoals.value(of: GoalField): Int = when (of) {
    GoalField.KCAL -> kcal
    GoalField.PROTEIN -> proteinG
    GoalField.CARBS -> carbsG
    GoalField.FAT -> fatG
    GoalField.STEPS -> steps
}

/** A goals screen's work in progress: nothing is stored until [confirm] is saved by the caller. */
data class GoalsDraft(val goals: FaceGoals) {
    /** Moves [field] by [steps] of its own step size, clamped to `0..max`. */
    fun adjusted(field: GoalField, steps: Int): GoalsDraft {
        val next = (goals.value(field) + steps * field.step).coerceIn(0, field.max)
        return GoalsDraft(when (field) {
            GoalField.KCAL -> goals.copy(kcal = next)
            GoalField.PROTEIN -> goals.copy(proteinG = next)
            GoalField.CARBS -> goals.copy(carbsG = next)
            GoalField.FAT -> goals.copy(fatG = next)
            GoalField.STEPS -> goals.copy(steps = next)
        })
    }

    fun confirm(): GoalsState = GoalsState(goals, confirmed = true)
}
