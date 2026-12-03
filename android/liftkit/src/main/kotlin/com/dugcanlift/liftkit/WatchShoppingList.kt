package com.dugcanlift.liftkit

import com.dugcanlift.liftkit.link.LinkPayloads
import com.dugcanlift.liftkit.link.ShoppingSnapshot
import com.dugcanlift.liftkit.link.ShoppingTick
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * The shopping list as the watch holds it (LIFT Link version 6): the newest list the phone pushed,
 * and the ticks made here that the phone has not had yet. The rules live here, with no Android in
 * them, so they are unit tested; `:wear`'s `ShoppingStore` is only the slot it is kept in.
 *
 * **The phone's list is the truth.** The watch shows it and ticks it, and never adds, renames or
 * removes a line. A tick shows at once ([shown] lays the waiting ticks over the list) and goes to the
 * phone when there is a link; the phone applies it, or finds its own change newer and ignores it, and
 * pushes the list again. So once a tick has been handed to the radio, the next list that arrives
 * replaces it, whatever it says: that is how a stale watch tick is corrected. A tick made with no link
 * waits, shown, and is offered on the next settle.
 *
 * Immutable: every change returns the next value, which is what the store persists.
 */
data class WatchShoppingList(
    val snapshot: ShoppingSnapshot? = null,
    val waiting: List<WaitingTick> = emptyList(),
) {
    /** A tick made here. [sent] once it has been handed to the radio. */
    data class WaitingTick(val tick: ShoppingTick, val sent: Boolean = false)

    sealed interface State {
        /** Nothing has ever come from the phone: "Open LIFT on your phone to load the list." */
        data object NoList : State

        /** The phone's plan makes nothing to buy, in the phone's own words. */
        data object Empty : State

        data class Lines(val snapshot: ShoppingSnapshot) : State
    }

    /** The list as it should look on the watch: the phone's, with the ticks made here laid over it. */
    val shown: ShoppingSnapshot?
        get() {
            val s = snapshot ?: return null
            if (waiting.isEmpty()) return s
            val ticked = waiting.associate { it.tick.key to it.tick.ticked }
            return s.copy(
                sections = s.sections.map { section ->
                    section.copy(lines = section.lines.map { line ->
                        ticked[line.key]?.let { line.copy(ticked = it) } ?: line
                    })
                }
            )
        }

    val state: State
        get() {
            val s = shown ?: return State.NoList
            return if (s.isEmpty) State.Empty else State.Lines(s)
        }

    /** Ticks still to offer the phone, oldest first. */
    val unsent: List<ShoppingTick> get() = waiting.filterNot { it.sent }.map { it.tick }

    /**
     * Takes a pushed list, unless it is strictly older than the one held (two pushes in one second are
     * both newest; the later one wins). Ticks already sent are done with -- this list is the phone's
     * answer to them -- and a waiting tick for a line no longer on the list is dropped, as the phone
     * would drop it.
     */
    fun receive(pushed: ShoppingSnapshot): WatchShoppingList {
        val held = snapshot
        if (held != null && pushed.generatedAtEpochSec < held.generatedAtEpochSec) return this
        val keys = pushed.sections.flatMap { s -> s.lines.map { it.key } }.toSet()
        return WatchShoppingList(pushed, waiting.filter { !it.sent && it.tick.key in keys })
    }

    /**
     * Flips [key] as shown and returns the tick to send, or null for a key that is not on the list. A
     * second toggle of one line replaces the first's waiting tick rather than queueing both.
     */
    fun toggle(key: String, nowEpochSec: Long): Pair<WatchShoppingList, ShoppingTick>? {
        val line = shown?.sections?.flatMap { it.lines }?.firstOrNull { it.key == key } ?: return null
        val tick = ShoppingTick(key, !line.ticked, nowEpochSec)
        return copy(waiting = waiting.filterNot { it.tick.key == key } + WaitingTick(tick)) to tick
    }

    /** [tick] has been handed to the radio. A newer tick of the same line since then is left alone. */
    fun sent(tick: ShoppingTick): WatchShoppingList =
        copy(waiting = waiting.map { if (it.tick == tick) it.copy(sent = true) else it })

    /**
     * On disk as `LinkPayloads`' own bytes, base64, for the reason [SessionOutbox] keeps a session that
     * way: one encoding, already pinned by `LinkWireFixtureTest` and strict on the way back in.
     */
    @Serializable
    private data class Stored(
        val snapshot: String? = null,
        val ticks: List<String> = emptyList(),
        val sent: List<Boolean> = emptyList(),
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val b64e = Base64.getEncoder()
        private val b64d = Base64.getDecoder()

        fun encode(list: WatchShoppingList): String = json.encodeToString(
            Stored(
                snapshot = list.snapshot?.let { b64e.encodeToString(LinkPayloads.encodeShoppingList(it)) },
                ticks = list.waiting.map { b64e.encodeToString(LinkPayloads.encodeShoppingTick(it.tick)) },
                sent = list.waiting.map { it.sent },
            )
        )

        /** Anything unreadable reads as nothing held: the next push puts the list back. */
        fun decode(text: String?): WatchShoppingList {
            val stored = text?.let { runCatching { json.decodeFromString<Stored>(it) }.getOrNull() }
                ?: return WatchShoppingList()
            val snapshot = stored.snapshot?.let {
                runCatching { LinkPayloads.decodeShoppingList(b64d.decode(it)) }.getOrNull()
            } ?: return WatchShoppingList()
            val waiting = stored.ticks.mapIndexedNotNull { i, encoded ->
                runCatching { LinkPayloads.decodeShoppingTick(b64d.decode(encoded)) }.getOrNull()
                    ?.let { WaitingTick(it, stored.sent.getOrElse(i) { false }) }
            }
            return WatchShoppingList(snapshot, waiting)
        }
    }
}
