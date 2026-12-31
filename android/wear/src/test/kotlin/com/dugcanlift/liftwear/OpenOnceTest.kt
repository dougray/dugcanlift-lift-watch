package com.dugcanlift.liftwear

import android.content.Context
import androidx.navigation.NavHostController
import androidx.wear.compose.navigation.WearNavigator
import androidx.wear.compose.navigation.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A second tap on a chip that is already opening a screen must not stack another copy of it. */
@RunWith(RobolectricTestRunner::class)
class OpenOnceTest {
    private fun controller(): NavHostController {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val nav = NavHostController(ctx)
        nav.navigatorProvider.addNavigator(WearNavigator())
        nav.graph = nav.createGraph(startDestination = Routes.HOME) {
            composable(Routes.HOME) { }
            composable(Routes.GOALS) { }
            composable(Routes.SEARCH) { }
        }
        return nav
    }

    private fun NavHostController.depth() = currentBackStack.value.count { it.destination.route != null }

    @Test fun `tapping the same chip twice opens one screen`() {
        val nav = controller()
        nav.openOnce(Routes.GOALS)
        nav.openOnce(Routes.GOALS)
        assertEquals(Routes.GOALS, nav.currentDestination?.route)
        assertEquals(2, nav.depth()) // home, goals
    }

    @Test fun `a different screen still opens on top`() {
        val nav = controller()
        nav.openOnce(Routes.GOALS)
        nav.openOnce(Routes.SEARCH)
        assertEquals(3, nav.depth())
    }
}
