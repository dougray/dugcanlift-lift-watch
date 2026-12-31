package com.dugcanlift.liftkit.face

import org.junit.Assert.*
import org.junit.Test

class FaceGoalsTest {
    @Test fun `defaults are 1748, 160, 167, 49 and 10,000`() {
        val d = FaceGoals.DEFAULT
        assertEquals(listOf(1748, 160, 167, 49, 10_000), listOf(d.kcal, d.proteinG, d.carbsG, d.fatG, d.steps))
    }

    @Test fun `an unconfirmed state reads as no goals even with defaults prefilled`() {
        assertNull(GoalsState().effective)
        assertEquals(FaceGoals.DEFAULT, GoalsState().goals)
    }

    @Test fun `confirming once makes the defaults the lifter's goals`() {
        assertEquals(FaceGoals.DEFAULT, GoalsDraft(FaceGoals.DEFAULT).confirm().effective)
    }

    @Test fun `a confirmed zero calorie goal is not set`() {
        assertNull(GoalsState(FaceGoals.DEFAULT.copy(kcal = 0), true).effective)
    }

    @Test fun `adjusting clamps at zero and at the field maximum`() {
        val down = GoalsDraft(FaceGoals.DEFAULT).adjusted(GoalField.KCAL, -100)
        assertEquals(0, down.goals.kcal)
        val up = GoalsDraft(FaceGoals.DEFAULT).adjusted(GoalField.STEPS, +1000)
        assertEquals(100_000, up.goals.steps)
    }

    @Test fun `adjusting moves by the field's step`() {
        val g = GoalsDraft(FaceGoals.DEFAULT)
            .adjusted(GoalField.KCAL, 2).adjusted(GoalField.PROTEIN, -1).adjusted(GoalField.STEPS, 1).goals
        assertEquals(1848, g.kcal); assertEquals(155, g.proteinG); assertEquals(10_500, g.steps)
    }

    @Test fun `editing after confirming keeps it confirmed`() {
        val confirmed = GoalsDraft(FaceGoals.DEFAULT).confirm()
        val again = GoalsDraft(confirmed.goals).adjusted(GoalField.FAT, 2).confirm()
        assertTrue(again.confirmed)
        assertEquals(59, again.value(GoalField.FAT))
    }
}
