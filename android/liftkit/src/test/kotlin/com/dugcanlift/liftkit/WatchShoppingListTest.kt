package com.dugcanlift.liftkit

import com.dugcanlift.liftkit.link.ShoppingSnapshot
import com.dugcanlift.liftkit.link.ShoppingTick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchShoppingListTest {
    private fun list(at: Long, vararg lines: Pair<String, Boolean>) = ShoppingSnapshot(
        at,
        listOf(ShoppingSnapshot.Section("produce", "Produce", lines.map { (k, t) -> ShoppingSnapshot.Line(k, k, "1", t) })),
    )

    private fun WatchShoppingList.ticked(key: String) =
        shown!!.sections.flatMap { it.lines }.single { it.key == key }.ticked

    @Test fun `noSnapshotIsNoList`() = assertEquals(WatchShoppingList.State.NoList, WatchShoppingList().state)

    @Test fun `anEmptySnapshotIsEmpty`() =
        assertEquals(WatchShoppingList.State.Empty, WatchShoppingList().receive(ShoppingSnapshot(5, emptyList())).state)

    @Test fun `anOlderSnapshotIsIgnored`() {
        val held = WatchShoppingList().receive(list(100, "garlic" to false))
        assertEquals(held, held.receive(list(99, "garlic" to true)))
        // Two pushes in one second are both newest: the later one wins.
        assertTrue(held.receive(list(100, "garlic" to true)).ticked("garlic"))
    }

    @Test fun `toggleFlipsLocallyAndMakesATick`() {
        val held = WatchShoppingList().receive(list(100, "garlic" to false, "eggs" to true))
        val (after, tick) = held.toggle("garlic", 200)!!
        assertEquals(ShoppingTick("garlic", true, 200), tick)
        assertTrue(after.ticked("garlic"))
        assertEquals(listOf(tick), after.unsent)
        val (again, untick) = after.toggle("garlic", 201)!!
        assertEquals(false, untick.ticked)
        assertEquals(listOf(untick), again.unsent)          // replaced, not queued twice
        assertEquals(false, again.toggle("eggs", 202)!!.second.ticked)
        assertNull(held.toggle("not on the list", 200))
        assertNull(WatchShoppingList().toggle("garlic", 200))
    }

    @Test fun `a sent tick gives way to the next list, which is the phone's answer`() {
        val held = WatchShoppingList().receive(list(100, "garlic" to false))
        val (ticked, tick) = held.toggle("garlic", 200)!!
        val sent = ticked.sent(tick)
        assertTrue(sent.unsent.isEmpty())
        assertTrue(sent.ticked("garlic"))                     // still shown until the phone answers
        // aStaleWatchTickIsIgnored, from the watch's side: the phone kept its own newer untick, and
        // the list it pushes back corrects the watch.
        val answered = sent.receive(list(101, "garlic" to false))
        assertEquals(false, answered.ticked("garlic"))
        assertTrue(answered.waiting.isEmpty())
    }

    @Test fun `a tick made with no link waits, shown, through a push, until it is sent`() {
        val held = WatchShoppingList().receive(list(100, "garlic" to false, "eggs" to false))
        val (offline, tick) = held.toggle("garlic", 200)!!
        val pushed = offline.receive(list(150, "garlic" to false, "eggs" to true))
        assertTrue(pushed.ticked("garlic"))
        assertTrue(pushed.ticked("eggs"))
        assertEquals(listOf(tick), pushed.unsent)
        // A line the phone no longer lists takes its waiting tick with it.
        assertTrue(pushed.receive(list(160, "eggs" to true)).waiting.isEmpty())
    }

    @Test fun `theSnapshotSurvivesARelaunch`() {
        val held = WatchShoppingList().receive(
            ShoppingSnapshot(
                100,
                listOf(ShoppingSnapshot.Section("dairy", "Dairy & eggs", listOf(ShoppingSnapshot.Line("eggs", "eggs", "12", false, note = "free range")))),
            )
        )
        val (ticked, tick) = held.toggle("eggs", 200)!!
        val state = ticked.sent(tick).toggle("eggs", 201)!!.first
        assertEquals(state, WatchShoppingList.decode(WatchShoppingList.encode(state)))
        assertEquals(WatchShoppingList(), WatchShoppingList.decode(null))
        assertEquals(WatchShoppingList(), WatchShoppingList.decode("{not json"))
        assertEquals(WatchShoppingList(), WatchShoppingList.decode("""{"snapshot":"AAAA"}"""))
    }
}
