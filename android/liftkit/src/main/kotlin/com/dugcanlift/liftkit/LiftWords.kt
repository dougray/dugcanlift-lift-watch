package com.dugcanlift.liftkit

import com.dugcanlift.liftkit.link.LogSide
import com.dugcanlift.liftkit.link.PlanSource
import com.dugcanlift.liftkit.link.SetKind

/**
 * The words `:liftkit` writes into a line of text, so `:wear` can say them in the watch's language
 * from its own string table (`ResourceWords`).
 *
 * Only the words move here. The rules stay where they were and are tested where they were: a blank
 * prescription is a dash, a side comes before a kind, the separators are " · ", and the multiplication
 * sign is an ASCII `x`. Every function that takes a [LiftWords] defaults to [English], which is exactly
 * what this module wrote before, so every test that reads English reads it unchanged.
 */
interface LiftWords {
    /** "L" or "R": the side a set is on. */
    fun sideShort(side: LogSide): String

    /** "5 reps": a set with reps and no weight. English has always said "1 reps"; kept as it was. */
    fun reps(count: Int): String

    /** "Superset A" for two exercises done round by round, "Circuit A" for three or more. */
    fun group(letter: String, size: Int): String

    /** "drop" or "rest-pause", said after a set's side. */
    fun kind(kind: SetKind): String

    /** The same word on a line of its own, under the prescription: "Drop", "Rest-pause". */
    fun kindTitle(kind: SetKind): String

    /** "Routine" or "From your coach", under today's plan. */
    fun planSource(source: PlanSource): String

    /** "max 142 bpm", beside a set. */
    fun heartRateSet(maxBpm: Int): String

    /**
     * "Heart rate: average 118 · max 156 bpm", or one half alone. At least one is non-null; the caller
     * has already dropped a zero.
     */
    fun heartRateSession(averageBpm: Int?, maxBpm: Int?): String

    /** The words this module has always written. */
    object English : LiftWords {
        override fun sideShort(side: LogSide): String = if (side == LogSide.LEFT) "L" else "R"
        override fun reps(count: Int): String = "$count reps"
        override fun group(letter: String, size: Int): String =
            (if (size >= 3) "Circuit " else "Superset ") + letter
        override fun kind(kind: SetKind): String = when (kind) {
            SetKind.DROP -> "drop"
            SetKind.REST_PAUSE -> "rest-pause"
        }
        override fun kindTitle(kind: SetKind): String = kind(kind).replaceFirstChar { it.uppercase() }
        override fun planSource(source: PlanSource): String = when (source) {
            PlanSource.ROUTINE -> "Routine"
            PlanSource.COACH_PLAN -> "From your coach"
        }
        override fun heartRateSet(maxBpm: Int): String = "max $maxBpm bpm"
        override fun heartRateSession(averageBpm: Int?, maxBpm: Int?): String {
            val parts = listOfNotNull(averageBpm?.let { "average $it" }, maxBpm?.let { "max $it" })
            return "Heart rate: ${parts.joinToString(" · ")} bpm"
        }
    }
}
