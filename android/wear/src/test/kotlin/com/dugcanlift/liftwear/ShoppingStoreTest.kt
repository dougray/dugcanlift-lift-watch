package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dugcanlift.liftkit.WatchShoppingList
import com.dugcanlift.liftkit.link.ShoppingSnapshot
import com.dugcanlift.liftkit.link.ShoppingTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Plan 4's Task 3 store tests, Kotlin spelling, against real SharedPreferences. */
@RunWith(RobolectricTestRunner::class)
class ShoppingStoreTest {
    private fun prefs() = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences(ShoppingStore.PREFS, Context.MODE_PRIVATE)

    private fun store() = ShoppingStore(prefs())

    private val list = ShoppingSnapshot(
        1_796_040_000L,
        listOf(
            ShoppingSnapshot.Section(
                "produce", "Produce",
                listOf(
                    ShoppingSnapshot.Line("garlic", "garlic", "3 cloves", ticked = false),
                    ShoppingSnapshot.Line("added:4c1d9e2a-8b3f-4f6e-a1d0-5e7b9c2f3a81", "Lemons", "", ticked = true, note = "unwaxed"),
                ),
            ),
        ),
    )

    @Test fun `noSnapshotIsNoList`() = assertEquals(WatchShoppingList.State.NoList, store().state)

    @Test fun `anEmptySnapshotIsEmpty`() {
        val store = store()
        store.receive(ShoppingSnapshot(1L, emptyList()))
        assertEquals(WatchShoppingList.State.Empty, store.state)
    }

    @Test fun `anOlderSnapshotIsIgnored`() {
        val store = store()
        store.receive(list)
        store.receive(ShoppingSnapshot(list.generatedAtEpochSec - 1, emptyList()))
        assertEquals(WatchShoppingList.State.Lines(list), store.state)
    }

    @Test fun `toggleFlipsLocallyAndMakesATick`() {
        val store = store()
        store.receive(list)
        val tick = store.toggle("garlic", 1_796_040_125L)
        assertEquals(ShoppingTick("garlic", true, 1_796_040_125L), tick)
        val shown = (store.state as WatchShoppingList.State.Lines).snapshot
        assertTrue(shown.sections.single().lines.first().ticked)
        assertEquals(listOf(tick), store.unsent)
        store.sent(tick!!)
        assertTrue(store.unsent.isEmpty())
        assertNull(store.toggle("not on the list", 1L))
    }

    @Test fun `theSnapshotSurvivesARelaunch`() {
        val first = store()
        first.receive(list)
        val tick = first.toggle("added:4c1d9e2a-8b3f-4f6e-a1d0-5e7b9c2f3a81", 1_796_040_200L)!!
        val reopened = store()
        assertEquals(first.list.value, reopened.list.value)
        assertEquals(listOf(tick), reopened.unsent)
        assertEquals("unwaxed", reopened.list.value.snapshot!!.sections.single().lines[1].note)
    }

    /** Read from the string table in English, which is where the words live now. */
    @Config(qualifiers = "en")
    @Test fun `the words are Doug's, verbatim`() {
        val res = ApplicationProvider.getApplicationContext<Context>().resources
        assertEquals("Shopping", res.getString(R.string.shopping))
        assertEquals("Open LIFT on your phone to load the list.", res.getString(R.string.shopping_no_list))
        assertEquals(
            "Nothing planned for the next week, so there is nothing to buy yet.",
            res.getString(R.string.shopping_nothing_to_buy),
        )
    }
}
