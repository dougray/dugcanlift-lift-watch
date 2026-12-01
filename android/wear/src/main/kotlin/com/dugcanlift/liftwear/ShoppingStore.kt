package com.dugcanlift.liftwear

import android.content.SharedPreferences
import com.dugcanlift.liftkit.WatchShoppingList
import com.dugcanlift.liftkit.link.ShoppingSnapshot
import com.dugcanlift.liftkit.link.ShoppingTick
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The shopping list the phone pushed (LIFT Link version 6), kept on the watch so it is there when the
 * phone is not, with the ticks made here that the phone has not had yet. The rules are `:liftkit`'s
 * [WatchShoppingList]; this is only the slot it is kept in, in SharedPreferences like every other
 * store here (`allowBackup="false"`, so it is in no backup).
 *
 * `commit()`, not `apply()`, for [SessionStore]'s reason: this arrives over a radio, and the app may
 * be killed the moment the screen goes off.
 */
class ShoppingStore(private val prefs: SharedPreferences) {
    private val _list = MutableStateFlow(WatchShoppingList.decode(prefs.getString(KEY, null)))
    val list: StateFlow<WatchShoppingList> = _list.asStateFlow()

    val state: WatchShoppingList.State get() = _list.value.state

    @Synchronized fun receive(snapshot: ShoppingSnapshot) = save(_list.value.receive(snapshot))

    /** Flips [key] as shown and returns the tick to send, or null for a key not on the list. */
    @Synchronized fun toggle(key: String, nowEpochSec: Long): ShoppingTick? {
        val (next, tick) = _list.value.toggle(key, nowEpochSec) ?: return null
        save(next)
        return tick
    }

    @Synchronized fun sent(tick: ShoppingTick) = save(_list.value.sent(tick))

    val unsent: List<ShoppingTick> get() = _list.value.unsent

    private fun save(next: WatchShoppingList) {
        if (next == _list.value) return
        prefs.edit().putString(KEY, WatchShoppingList.encode(next)).commit()
        _list.value = next
    }

    companion object {
        const val PREFS = "liftwear_shopping"
        private const val KEY = "shopping_list"
    }
}
