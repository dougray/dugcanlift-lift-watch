package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dugcanlift.liftkit.face.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GoalsScreenModelTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private class Counting : ComplicationRefresher { var n = 0; override fun refresh() { n++ } }

    @Before fun clear() { ctx.getSharedPreferences("liftwear_face", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun `Home says Not set until the goals are confirmed`() {
        assertEquals(R.string.home_goals_not_set, goalsHomeSubtitleKey(GoalsState()))
        assertEquals(R.string.home_goals_not_set, goalsHomeSubtitleKey(GoalsState(FaceGoals.DEFAULT.copy(kcal = 0), true)))
        assertEquals(R.string.face_calories_total, goalsHomeSubtitleKey(GoalsState(FaceGoals.DEFAULT, true)))
    }

    @Test fun `saving writes a confirmed state and requests a refresh exactly once`() {
        val store = GoalsStore(ctx); val refresh = Counting()
        val m = GoalsScreenModel(store, refresh)
        m.adjust(GoalField.KCAL, 4)
        m.save()
        assertTrue(GoalsStore(ctx).state.confirmed)
        assertEquals(1948, GoalsStore(ctx).state.goals.kcal)
        assertEquals(1, refresh.n)
    }

    @Test fun `saving defaults unchanged still confirms`() {
        val refresh = Counting()
        GoalsScreenModel(GoalsStore(ctx), refresh).save()
        val s = GoalsStore(ctx).state
        assertTrue(s.confirmed)
        assertEquals(FaceGoals.DEFAULT, s.effective)
        assertEquals(1, refresh.n)
    }

    @Test fun `abandoning the screen without Save leaves the store unconfirmed`() {
        val refresh = Counting()
        val m = GoalsScreenModel(GoalsStore(ctx), refresh)
        m.adjust(GoalField.PROTEIN, 3)
        assertEquals(175, m.draft.goals.proteinG)
        val stored = GoalsStore(ctx).state
        assertFalse(stored.confirmed)
        assertEquals(FaceGoals.DEFAULT, stored.goals)
        assertEquals(0, refresh.n)
    }

    @Test fun `the screen opens on the saved goals, not the defaults`() {
        GoalsStore(ctx).state = GoalsDraft(FaceGoals.DEFAULT).adjusted(GoalField.STEPS, 2).confirm()
        assertEquals(11_000, GoalsScreenModel(GoalsStore(ctx), NoRefresh).draft.goals.steps)
    }
}
