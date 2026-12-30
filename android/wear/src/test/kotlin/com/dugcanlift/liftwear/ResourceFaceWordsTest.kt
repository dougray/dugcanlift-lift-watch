package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dugcanlift.liftkit.face.FaceWords
import com.dugcanlift.liftkit.face.MacroFigure
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class ResourceFaceWordsTest {
    private fun res() = ApplicationProvider.getApplicationContext<Context>().resources

    @Config(qualifiers = "en")
    @Test fun `in English the table says exactly what FaceWords English says`() {
        val t: FaceWords = ResourceFaceWords(res(), Locale.US)
        val e = FaceWords.English
        listOf(0, 7, 1420, 12345).forEach { assertEquals(e.number(it), t.number(it)) }
        assertEquals(e.caloriesOfGoal(1420, 2300, false), t.caloriesOfGoal(1420, 2300, false))
        assertEquals(e.caloriesOfGoal(0, 2300, true), t.caloriesOfGoal(0, 2300, true))
        assertEquals(e.caloriesTotal(1420), t.caloriesTotal(1420))
        val p = MacroFigure(98, 160); val c = MacroFigure(142, 167); val f = MacroFigure(44, 49)
        assertEquals(e.macros(p, c, f), t.macros(p, c, f))
        val bare = MacroFigure(98, null)
        assertEquals(e.macros(bare, c, f), t.macros(bare, c, f))
        assertEquals(e.macros(bare, bare, bare), t.macros(bare, bare, bare))
        assertEquals(e.steps(6240), t.steps(6240))
        assertEquals(e.stepsAllow(), t.stepsAllow())
        assertEquals(e.fromThisWatch(), t.fromThisWatch())
        assertEquals(e.stepsTitle(), t.stepsTitle())
        assertEquals(e.stepsAllowShort(), t.stepsAllowShort())
        assertEquals(e.caloriesTitle(), t.caloriesTitle())
        assertEquals(e.workoutHeadline("Bench press", 3, 4, null), t.workoutHeadline("Bench press", 3, 4, null))
        assertEquals(e.workoutHeadline("Split squat", 1, 6, "L"), t.workoutHeadline("Split squat", 1, 6, "L"))
        assertEquals(e.freestyleHeadline(3), t.freestyleHeadline(3))
        assertEquals(e.allSetsDone("Push"), t.allSetsDone("Push"))
        assertEquals(e.setTitle(), t.setTitle())
        assertEquals(e.prescriptionWithRest("185 x 8", "01:12"), t.prescriptionWithRest("185 x 8", "01:12"))
        assertEquals(e.prescriptionWithRest(null, "01:12"), t.prescriptionWithRest(null, "01:12"))
        assertEquals(e.prescriptionWithRest("185 x 8", null), t.prescriptionWithRest("185 x 8", null))
        assertEquals(e.prescriptionWithRest(null, null), t.prescriptionWithRest(null, null))
    }

    @Config(qualifiers = "es")
    @Test fun `under es the face's words resolve to Spanish`() {
        assertEquals("de este reloj", res().getString(R.string.face_from_this_watch))
        assertEquals("Libre · serie 3", res().getString(R.string.face_freestyle_set, "3"))
        assertNotEquals("from this watch", res().getString(R.string.face_from_this_watch))
        assertEquals("LIFT Hoy", res().getString(R.string.complication_name))
    }
}
